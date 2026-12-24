package com.example.receiver

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Shows the navigation chooser drawn over the other apps ("Display over other apps" permission)
 * instead of as an activity. Opening an activity pauses the apps below it and gives it a task of its
 * own, which makes a split screen flicker when the chooser closes; an overlay leaves them untouched.
 * Must be used from the main thread.
 */
object ChooserOverlay {
    @SuppressLint("StaticFieldLeak") // Holds only the application context, and only while shown
    private var current: OverlayWindow? = null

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
            if (settings.delaySeconds == 0 && settings.preferredApp != ReceiverRepository.APP_NONE) {
                launcher.open(settings.preferredApp)
                window.close()
            } else {
                window.setContent { ChooserContent(url, title, settings, launcher, onClose = window::close) }
            }
        }
    }

    /**
     * A shortcut's places to choose from (see [PlaceChooserContent]); the one tapped opens with the
     * shortcut's [navigator] settings, replacing them with the navigation app chooser if there is one.
     */
    fun showPlaces(context: Context, shortcut: HomeShortcut, navigator: NavigatorSettings) {
        showWindow(context, shortcut.id) { window ->
            val appContext = context.applicationContext
            val sources = PlaceSources.load(appContext)
            val pages = shortcut.shownPages(sources)
            var picked = false
            window.setContent {
                PlaceChooserContent(
                    title = shortcut.label(appContext),
                    pages = pages,
                    icons = sources.icons,
                    onPick = { place ->
                        // Once, also when tapped twice quickly
                        if (!picked) {
                            picked = true
                            show(appContext, place.url, place.title, ChooserOptions(navigator = navigator), shortcut.id)
                        }
                    },
                    onClose = window::close
                )
            }
        }
    }

    /**
     * Closes the window being shown if the shortcut [shortcutId] opened it, and tells whether it did.
     * Some launchers have an app bar that stays visible and working under the window: a second tap on
     * the shortcut there closes what the first one opened. A window not drawn yet doesn't count, so
     * that a quick double tap still opens it.
     */
    fun closeIfOpenedBy(shortcutId: String): Boolean {
        val window = current?.takeIf { it.shortcutId == shortcutId && it.isDrawn } ?: return false
        window.close()
        return true
    }

    fun dismiss() {
        current?.remove()
        current = null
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
    }

    /** One window over the other apps. It provides the lifecycle that an activity would give to its Compose UI. */
    private class OverlayWindow(
        private val context: Context,
        /** The shortcut that opened it, if any. */
        val shortcutId: String?,
    ) : LifecycleOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val savedStateController = SavedStateRegistryController.create(this)
        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        /** Cancelled when the window closes. */
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val windowManager = context.getSystemService(WindowManager::class.java)
        private var root: FrameLayout? = null
        val isDrawn: Boolean get() = root != null

        fun start() {
            savedStateController.performRestore(null)
            lifecycleRegistry.currentState = Lifecycle.State.RESUMED
        }

        fun close() = onClosed(this)

        /** Draws [content] over the other apps. */
        fun setContent(content: @Composable () -> Unit) {
            val composeView = ComposeView(context).apply {
                setContent { ReceiverTheme { content() } }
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
            }.apply {
                addView(composeView)
                setViewTreeLifecycleOwner(this@OverlayWindow)
                setViewTreeSavedStateRegistryOwner(this@OverlayWindow)
            }
            windowManager.addView(root, layoutParams())
        }

        fun remove() {
            // Immediately and without animation, so nothing lingers on screen
            root?.let { windowManager.removeViewImmediate(it) }
            root = null
            lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
            scope.cancel()
        }

        private fun layoutParams() = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            0, // Focusable, so it gets the Back button
            PixelFormat.TRANSLUCENT,
        ).apply {
            title = "ScreenMate chooser"
        }
    }
}
