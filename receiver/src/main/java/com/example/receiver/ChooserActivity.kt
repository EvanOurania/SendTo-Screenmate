package com.example.receiver

import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.example.receiver.ui.theme.ReceiverTheme
import kotlinx.coroutines.launch

/**
 * The navigation chooser as an activity, when the "Display over other apps" permission is missing.
 * The notification's "Reopen" button opens it too, because only an activity makes the notification
 * shade close: with the permission it just hands over to [ChooserOverlay] without being drawn.
 */
class ChooserActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val url = intent.getStringExtra("url") ?: ""
        val title = intent.getStringExtra("title") ?: ""

        if (url.isBlank()) {
            finish()
            return
        }

        if (intent.getBooleanExtra(HomeShortcuts.EXTRA_FROM_SHORTCUT, false)) {
            openFromShortcut(url, title)
        } else {
            showChooser(url, title)
        }
    }

    /**
     * A shortcut on the Home screen was tapped: the app set to open by itself navigates right away,
     * without the countdown. With "ask every time" the chooser is shown.
     */
    private fun openFromShortcut(url: String, title: String) {
        lifecycleScope.launch {
            val app = NavigatorLauncher.loadSettings(this@ChooserActivity, url).preferredApp
            if (app == ReceiverRepository.APP_NONE) {
                showChooser(url, title)
            } else {
                NavigatorLauncher(this@ChooserActivity, url, title, lifecycleScope).open(app)
                closeInstant()
            }
        }
    }

    private fun showChooser(url: String, title: String) {
        if (ChooserOverlay.canShow(this)) {
            ChooserOverlay.show(this, url, title)
            closeInstant()
            return
        }

        enableEdgeToEdge() // Keeps the status bar transparent too
        val launcher = NavigatorLauncher(this, url, title, lifecycleScope)
        lifecycleScope.launch {
            val settings = NavigatorLauncher.loadSettings(this@ChooserActivity, url)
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
