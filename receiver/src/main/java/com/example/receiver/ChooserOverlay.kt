package com.example.receiver

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.doOnPreDraw
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Shows the navigation chooser drawn over the other apps ("Display over other apps" permission)
 * instead of as an activity. Opening an activity pauses the apps below it and gives it a task of its
 * own, which makes a split screen flicker when the chooser closes; an overlay leaves them untouched.
 * Must be used from the main thread.
 */
object ChooserOverlay {
    @SuppressLint("StaticFieldLeak") // Holds only the application context, and only while shown
    private var current: OverlayWindow? = null

    /** See [showWarning]. */
    @SuppressLint("StaticFieldLeak") // As above
    private var warning: OverlayWindow? = null

    /** A window was opened already, in this process. */
    private var isWarm = false

    private const val WARM_UP_MS = 1000L

    fun canShow(context: Context): Boolean = Settings.canDrawOverlays(context)

    /** Shows the chooser over the other apps, or as [ChooserActivity] without the overlay permission. */
    fun open(context: Context, url: String, title: String, options: ChooserOptions = ChooserOptions()) {
        if (canShow(context)) {
            show(context, url, title, options)
        } else {
            val intent = Intent(context, ChooserActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra("url", url)
                putExtra("title", title)
                options.putIn(this)
            }
            context.startActivity(intent)
        }
    }

    /** Replaces the chooser being shown, if any. [shortcutId]: the shortcut that opens it (see [closeIfOpenedBy]). */
    fun show(
        context: Context,
        url: String,
        title: String,
        options: ChooserOptions = ChooserOptions(),
        shortcutId: String? = null,
    ) {
        showWindow(context, shortcutId) { window ->
            val appContext = context.applicationContext
            val launcher = NavigatorLauncher(appContext, url, title, window.scope, options.fromReceived, options.navigator)
            val settings = NavigatorLauncher.loadSettings(appContext, url, options.navigator)
            if (settings.opensAtOnce) {
                launcher.open(settings.preferredApp)
                window.close()
            } else {
                window.show { ChooserContent(url, title, settings, launcher, onClose = window::close, fadesIn = false) }
            }
        }
    }

    /** A shortcut's places to choose from (see [PlaceChooser]); the one tapped opens as the shortcut says. */
    fun showPlaces(context: Context, shortcut: HomeShortcut) {
        showWindow(context, shortcut.id) { window ->
            val appContext = context.applicationContext
            // Read while the window gets ready, which takes a while the first time
            val places = window.scope.async(Dispatchers.Default) {
                val sources = PlaceSources.load(appContext)
                sources to shortcut.shownPages(sources)
            }
            window.prepare()
            val (sources, pages) = places.await()
            window.show {
                PlaceChooser(
                    title = shortcut.label(appContext),
                    pages = pages,
                    icons = sources.icons,
                    compact = shortcut.compactPlaces,
                    scrolls = !shortcut.noScrolling,
                    navigatorSettings = { shortcut.navigatorSettings(ReceiverRepository(appContext).navigatorSettings.first()) },
                    onClose = window::close,
                    onOpening = window::releaseKeys,
                    fadesIn = false
                )
            }
        }
    }

    /**
     * Closes the window being shown if the shortcut [shortcutId] opened it. Some launchers have an app
     * bar that stays visible and working under the window: a second tap on the shortcut there closes
     * what the first one opened. A window that isn't there yet, or has just been opened, is left as it
     * is, so that a quick double tap still opens it. False if the shortcut has no window.
     */
    fun closeIfOpenedBy(shortcutId: String): Boolean {
        val window = current?.takeIf { it.shortcutId == shortcutId } ?: return false
        if (window.isShown && !window.isJustOpened) window.close()
        return true
    }

    fun dismiss() {
        current?.remove()
        current = null
    }

    /**
     * Shows a [text] about the place [title] until OK is tapped, or another place opens. It's as big as
     * its card, and the apps around it can still be used, e.g. to check the destination.
     */
    fun showWarning(context: Context, title: String, text: String) {
        dismissWarning()
        val window = OverlayWindow(context.applicationContext, shortcutId = null, isWarning = true)
        warning = window
        window.start()
        window.show { WarningContent(title, text, onOk = window::close) }
    }

    fun dismissWarning() {
        warning?.remove()
        warning = null
    }

    /** Waits until the window being opened, if any, is on screen or closed. */
    suspend fun awaitDrawn() {
        current?.drawn?.join()
    }

    /**
     * Goes through opening the first place chooser there is in the shortcuts, without showing it: the
     * first time takes several times longer, as Android loads the code it needs. Called ahead by
     * [NtfyListenerService], whose process stays. Without such a shortcut it does nothing, to spare memory.
     */
    suspend fun warmUp(context: Context) {
        val appContext = context.applicationContext
        if (isWarm || !canShow(appContext)) return
        // With the app open it could make it stutter, and most of the code is loaded already
        val process = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        if (process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) return
        val shortcut = ShortcutsRepository(appContext).shortcuts.first().firstOrNull { it.kind == ShortcutKind.CHOOSER } ?: return
        val sources = PlaceSources.load(appContext)
        val pages = withContext(Dispatchers.Default) { shortcut.shownPages(sources) }
        // One was opened in the meantime
        if (isWarm) return
        val window = OverlayWindow(appContext, shortcutId = null)
        window.start()
        try {
            window.prepare {
                PlaceChooser(
                    title = shortcut.label(appContext),
                    pages = pages,
                    icons = sources.icons,
                    compact = shortcut.compactPlaces,
                    scrolls = !shortcut.noScrolling,
                    navigatorSettings = { NavigatorSettings() },
                    onClose = {},
                    fadesIn = false
                )
            }
            delay(WARM_UP_MS)
        } finally {
            window.remove()
        }
    }

    /** Replaces the window being shown, if any, with a new one that [start] fills in or closes. */
    private fun showWindow(context: Context, shortcutId: String?, start: suspend (OverlayWindow) -> Unit) {
        dismiss()
        val window = OverlayWindow(context.applicationContext, shortcutId)
        current = window
        window.start()
        window.scope.launch { start(window) }
    }

    private fun onClosed(window: OverlayWindow) {
        if (current === window) dismiss()
        if (warning === window) dismissWarning()
    }

    /** One window over the other apps. It provides the lifecycle that an activity would give to its Compose UI. */
    private class OverlayWindow(
        private val context: Context,
        /** The shortcut that opened it, if any. */
        val shortcutId: String?,
        /** See [showWarning]: the others cover the whole screen, and close when something else is tapped. */
        private val isWarning: Boolean = false,
    ) : LifecycleOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        /** Cancelled when the window closes. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val windowManager = context.getSystemService(WindowManager::class.java)
        private var root: FrameLayout? = null
        private var content by mutableStateOf<(@Composable () -> Unit)?>(null)
        val isShown: Boolean get() = content != null

        private val openedAt = SystemClock.uptimeMillis()

        /** A tap now is the second one of a double tap on what opened it, not meant for the window. */
        val isJustOpened: Boolean get() = SystemClock.uptimeMillis() - openedAt < ViewConfiguration.getDoubleTapTimeout()

        /** Completes when it's on screen, or closed. */
        val drawn: CompletableJob = Job()

        fun start() {
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun close() = onClosed(this)

        /** Draws [content] over the other apps. */
        fun show(content: @Composable () -> Unit) {
            this.content = content
            prepare()
            root?.apply {
                visibility = View.VISIBLE
                doOnPreDraw { post { drawn.complete() } }
            }
        }

        /**
         * Adds the window, invisible until there's something to [show]. With [warmUpContent] (see
         * [warmUp]) it stays so, and leaves the keys and the touches to the other windows.
         */
        fun prepare(warmUpContent: (@Composable () -> Unit)? = null) {
            if (root != null) return
            isWarm = true
            if (warmUpContent != null) content = warmUpContent
            val composeView = ComposeView(context).apply {
                setContent { content?.let { ReceiverTheme { it() } } }
            }
            root = object : FrameLayout(context) {
                // The Back button closes the window, as it would close an activity
                override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                    if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                        if (event.action == KeyEvent.ACTION_UP) close()
                        return true
                    }
                    return super.dispatchKeyEvent(event)
                }

                // The window gets the taps on the system bars and the launcher's app bar too, which it
                // doesn't cover: they close it, as those around the card do
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.action == MotionEvent.ACTION_DOWN) {
                        if (isJustOpened) return true
                        if (event.x < 0 || event.y < 0 || event.x >= width || event.y >= height) {
                            close()
                            return true
                        }
                    }
                    return super.dispatchTouchEvent(event)
                }
            }.apply {
                visibility = View.INVISIBLE
                addView(composeView)
                setViewTreeLifecycleOwner(this@OverlayWindow)
                setViewTreeSavedStateRegistryOwner(this@OverlayWindow)
            }
            windowManager.addView(root, layoutParams(isWarmUp = warmUpContent != null))
        }

        /** Leaves the keys to the app that is opening, while something is still shown over it. */
        fun releaseKeys() {
            val root = root ?: return
            val params = root.layoutParams as WindowManager.LayoutParams
            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            windowManager.updateViewLayout(root, params)
        }

        fun remove() {
            // Immediately and without animation, so nothing lingers on screen
            root?.let { windowManager.removeViewImmediate(it) }
            root = null
            drawn.complete()
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            scope.cancel()
        }

        private fun layoutParams(isWarmUp: Boolean) = WindowManager.LayoutParams(
            if (isWarning) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT,
            if (isWarning) WindowManager.LayoutParams.WRAP_CONTENT else WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            when {
                isWarmUp -> WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                // The keys, and the touches around it, go to the other windows
                isWarning -> WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                // Focusable, so it gets the Back button
                else -> 0
            },
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = if (isWarning) "ScreenMate warning" else "ScreenMate chooser"
            // Run by Android once the window is drawn: it stays smooth however long that takes
            windowAnimations = R.style.Animation_Receiver_Chooser
        }
    }
}
