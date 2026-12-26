package com.example.receiver

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/**
 * The navigation chooser as an activity, when the "Display over other apps" permission is missing.
 * The notification's "Reopen" button opens it too, because only an activity makes the notification
 * shade close: with the permission it just hands over to [ChooserOverlay] without being drawn.
 * The shortcuts on the Home screen open it (see [HomeShortcuts]), and so does the notification, which
 * opens the app or a shortcut as set (see [NotificationTap]): only an activity, again, closes the shade.
 */
class ChooserActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val shortcutId = intent.getStringExtra(HomeShortcuts.EXTRA_SHORTCUT_ID)
        val url = intent.getStringExtra("url") ?: ""
        val title = intent.getStringExtra("title") ?: ""

        when {
            intent.getBooleanExtra(MainActivity.EXTRA_FROM_NOTIFICATION, false) -> openFromNotification()
            // Tapped again with its window still open: it closes
            shortcutId != null -> if (ChooserOverlay.closeIfOpenedBy(shortcutId)) closeInstant() else openShortcut(shortcutId)
            url.isBlank() -> finish()
            intent.getBooleanExtra(HomeShortcuts.EXTRA_FROM_SHORTCUT, false) -> lifecycleScope.launch {
                // As the shortcuts in the Shortcuts screen with no delay
                open(url, title, appNavigatorSettings().copy(delaySeconds = 0))
            }
            else -> showChooser(url, title, ChooserOptions.from(intent))
        }
    }

    /** The notification was tapped: the shortcut set for it, or else the app (see [MainActivity.EXTRA_FROM_NOTIFICATION]). */
    private fun openFromNotification() {
        lifecycleScope.launch {
            val tap = ReceiverRepository(this@ChooserActivity).notificationTap.first()
            val shortcut = (tap as? NotificationTap.Shortcut)?.let { ShortcutsRepository(this@ChooserActivity).get(it.id) }
            if (shortcut != null) {
                openShortcut(shortcut)
            } else {
                // In its own task: in this activity's one it would be left out of the recent apps
                startActivity(
                    Intent(this@ChooserActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        .putExtra(MainActivity.EXTRA_FROM_NOTIFICATION, true)
                )
                closeInstant()
            }
        }
    }

    /** A shortcut on the Home screen was tapped. */
    private fun openShortcut(id: String) {
        // Read at once, so that for a place chooser this activity closes before it's even shown: the apps
        // below, paused while it's open, go on right away
        val shortcut = runBlocking { ShortcutsRepository(this@ChooserActivity).get(id) }
        if (shortcut?.kind == ShortcutKind.CHOOSER && ChooserOverlay.canShow(this)) {
            ChooserOverlay.showPlaces(this, shortcut)
            if (NtfyListenerService.status.value == ListenerStatus.Stopped) {
                // Without the listener, only this activity keeps Android from slowing the app down as one in
                // the background, until the window is there: it would take twice as long
                lifecycleScope.launch {
                    ChooserOverlay.awaitDrawn()
                    closeInstant()
                }
            } else {
                closeInstant()
            }
        } else {
            lifecycleScope.launch { openShortcut(shortcut) }
        }
    }

    private suspend fun openShortcut(shortcut: HomeShortcut?) {
        val destination = shortcut?.destination
        when {
            shortcut?.kind == ShortcutKind.CHOOSER -> showPlaces(shortcut, shortcut.navigatorSettings(appNavigatorSettings()))
            shortcut == null || destination == null -> {
                Toast.makeText(this, R.string.shortcut_not_found, Toast.LENGTH_LONG).show()
                closeInstant()
            }
            else -> open(destination.url, destination.title, shortcut.navigatorSettings(appNavigatorSettings()), shortcut.id)
        }
    }

    /** A shortcut's places to choose from: the one tapped opens as the shortcut says. */
    private suspend fun showPlaces(shortcut: HomeShortcut, navigator: NavigatorSettings) {
        if (ChooserOverlay.canShow(this)) {
            // Over the Home screen, with this activity closed right away: some launchers (HyperOS) blur
            // and hide the Home screen behind an activity opened from it, even a transparent one
            ChooserOverlay.showPlaces(this, shortcut)
            closeInstant()
            return
        }
        val sources = PlaceSources.load(this)
        val pages = shortcut.shownPages(sources)
        enableEdgeToEdge() // Keeps the status bar transparent too
        setContent {
            ReceiverTheme {
                PlaceChooser(
                    title = shortcut.label(this),
                    pages = pages,
                    icons = sources.icons,
                    compact = shortcut.compactPlaces,
                    scrolls = !shortcut.noScrolling,
                    navigatorSettings = { navigator },
                    onClose = ::closeInstant
                )
            }
        }
    }

    private suspend fun appNavigatorSettings() = ReceiverRepository(this).navigatorSettings.first()

    /**
     * For a shortcut, with its [navigator] settings: as a link that arrives, but with the default app
     * opened from here when there's no delay, without drawing the chooser over the other apps.
     */
    private suspend fun open(url: String, title: String, navigator: NavigatorSettings, shortcutId: String? = null) {
        val settings = navigator.forUrl(url)
        if (settings.opensAtOnce) {
            NavigatorLauncher(this, url, title, lifecycleScope, navigator = navigator).open(settings.preferredApp)
            closeInstant()
        } else {
            showChooser(url, title, ChooserOptions(navigator = navigator), shortcutId)
        }
    }

    private fun showChooser(url: String, title: String, options: ChooserOptions, shortcutId: String? = null) {
        if (ChooserOverlay.canShow(this)) {
            ChooserOverlay.show(this, url, title, options, shortcutId)
            closeInstant()
            return
        }

        enableEdgeToEdge() // Keeps the status bar transparent too
        val launcher = NavigatorLauncher(this, url, title, lifecycleScope, options.fromReceived, options.navigator)
        lifecycleScope.launch {
            val settings = NavigatorLauncher.loadSettings(this@ChooserActivity, url, options.navigator)
            if (settings.opensAtOnce) {
                launcher.open(settings.preferredApp)
                closeInstant()
                return@launch
            }

            setContent {
                ReceiverTheme {
                    ChooserContent(url, title, settings, launcher, onClose = ::closeInstant)
                }
            }
        }
    }

    private fun closeInstant() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }
}
