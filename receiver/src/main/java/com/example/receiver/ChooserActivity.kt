package com.example.receiver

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

/**
 * The navigation chooser as an activity, when the "Display over other apps" permission is missing.
 * The notification's "Reopen" button opens it too, because only an activity makes the notification
 * shade close: with the permission it just hands over to [ChooserOverlay] without being drawn.
 * The shortcuts on the Home screen open it (see [HomeShortcuts]).
 */
class ChooserActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val shortcutId = intent.getStringExtra(HomeShortcuts.EXTRA_SHORTCUT_ID)
        val url = intent.getStringExtra("url") ?: ""
        val title = intent.getStringExtra("title") ?: ""

        when {
            shortcutId != null -> openShortcut(shortcutId)
            url.isBlank() -> finish()
            intent.getBooleanExtra(HomeShortcuts.EXTRA_FROM_SHORTCUT, false) -> lifecycleScope.launch {
                // As the shortcuts in the Shortcuts screen with no delay
                open(url, title, appNavigatorSettings().copy(delaySeconds = 0))
            }
            else -> showChooser(url, title, ChooserOptions.from(intent))
        }
    }

    /** A shortcut on the Home screen was tapped. */
    private fun openShortcut(id: String) {
        lifecycleScope.launch {
            val shortcut = ShortcutsRepository(this@ChooserActivity).get(id)
            val destination = shortcut?.destination
            when {
                shortcut?.kind == ShortcutKind.CHOOSER -> showPlaces(shortcut, shortcut.navigatorSettings(appNavigatorSettings()))
                shortcut == null || destination == null -> {
                    Toast.makeText(this@ChooserActivity, R.string.shortcut_not_found, Toast.LENGTH_LONG).show()
                    closeInstant()
                }
                else -> open(destination.url, destination.title, shortcut.navigatorSettings(appNavigatorSettings()))
            }
        }
    }

    /** A shortcut's places to choose from: the one tapped opens as the shortcut says. */
    private suspend fun showPlaces(shortcut: HomeShortcut, navigator: NavigatorSettings) {
        if (ChooserOverlay.canShow(this)) {
            // Over the Home screen, with this activity closed right away: some launchers (HyperOS) blur
            // and hide the Home screen behind an activity opened from it, even a transparent one
            ChooserOverlay.showPlaces(this, shortcut, navigator)
            closeInstant()
            return
        }
        val pages = resolvePages(shortcut.pages, PlaceSources.load(this), shortcut.noDuplicates)
        var picked = false
        enableEdgeToEdge() // Keeps the status bar transparent too
        setContent {
            ReceiverTheme {
                PlaceChooserContent(
                    title = shortcut.label(this),
                    pages = pages,
                    onPick = { place ->
                        // Once, also when tapped twice quickly
                        if (!picked) {
                            picked = true
                            lifecycleScope.launch { open(place.url, place.title, navigator) }
                        }
                    },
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
    private suspend fun open(url: String, title: String, navigator: NavigatorSettings) {
        val settings = navigator.forUrl(url)
        if (settings.delaySeconds == 0 && settings.preferredApp != ReceiverRepository.APP_NONE) {
            NavigatorLauncher(this, url, title, lifecycleScope, navigator = navigator).open(settings.preferredApp)
            closeInstant()
        } else {
            showChooser(url, title, ChooserOptions(navigator = navigator))
        }
    }

    private fun showChooser(url: String, title: String, options: ChooserOptions) {
        if (ChooserOverlay.canShow(this)) {
            ChooserOverlay.show(this, url, title, options)
            closeInstant()
            return
        }

        enableEdgeToEdge() // Keeps the status bar transparent too
        val launcher = NavigatorLauncher(this, url, title, lifecycleScope, options.fromReceived, options.navigator)
        lifecycleScope.launch {
            val settings = NavigatorLauncher.loadSettings(this@ChooserActivity, url, options.navigator)
            if (settings.delaySeconds == 0 && settings.preferredApp != ReceiverRepository.APP_NONE) {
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
