package com.example.receiver

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How long the card stays once the navigation app shows up. At first the app is only its splash screen: Waze,
 * already running, takes about 700 ms more to show the map.
 */
private const val STAY_MS = 900L

/** The navigation app chooser, for the place picked. */
private class AppChoice(val place: Destination, val settings: AutoOpenSettings, val launcher: NavigatorLauncher) {
    val card = ChooserCard(settings.startsCompact, arrives = true)
}

/**
 * A shortcut's place chooser (see [PlaceChooserContent]) and what comes after it. The place picked opens
 * as [navigatorSettings] says. Right away: it goes to the bottom of the screen. From the navigation app
 * chooser: it becomes that one, and goes to the bottom once the app is chosen. There it stays until the
 * navigation app shows up, then [onClose] is called; also before, when it's cancelled. [onOpening]: the
 * navigation app was started, but may take a while to show up.
 */
@Composable
fun PlaceChooser(
    title: String,
    pages: List<ShownPage>,
    icons: Map<String, ShortcutIcon>,
    compact: Boolean,
    scrolls: Boolean,
    navigatorSettings: suspend () -> NavigatorSettings,
    onClose: () -> Unit,
    onOpening: () -> Unit = {},
    fadesIn: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val optionLayer = rememberGraphicsLayer()
    val picked = remember(optionLayer) { PickedCard(optionLayer) }
    var appChoice by remember { mutableStateOf<AppChoice?>(null) }

    /** [fadeOut]: of the card at the bottom, once it's there. */
    suspend fun closeOnceOpened(launcher: NavigatorLauncher, fadeOut: suspend () -> Unit) {
        onOpening()
        try {
            launcher.awaitOpened()
            delay(STAY_MS)
            fadeOut()
        } finally {
            // Not together with the card. Also when the chooser is closed before.
            launcher.showWarning()
        }
        onClose()
    }

    fun cancel() {
        // Not with the second tap of a double tap on the place, which isn't there anymore
        if (!picked.isMoving) onClose()
    }

    Box(modifier = Modifier.fillMaxSize()) {
        appChoice?.let { choice ->
            Box(modifier = Modifier.zIndex(if (choice.card.coversOption) 1f else 0f)) {
                ChooserContent(
                    choice.place.url,
                    choice.place.title,
                    choice.settings,
                    choice.launcher,
                    onClose = ::cancel,
                    fadesIn = false,
                    card = choice.card,
                    staysCompact = true,
                    onOpened = {
                        scope.launch {
                            closeOnceOpened(choice.launcher) {
                                choice.card.awaitCollapsed()
                                choice.card.fadeOut()
                            }
                        }
                    }
                )
            }
        }
        // Over the other one, unless that covers the option picked, until it has become it
        if (appChoice?.card?.hasArrived != true) {
            PlaceChooserContent(
                title = title,
                pages = pages,
                icons = icons,
                compact = compact,
                scrolls = scrolls,
                picked = picked,
                onPick = { place ->
                    scope.launch {
                        val navigator = navigatorSettings()
                        val settings = navigator.forUrl(place.url)
                        val launcher = NavigatorLauncher(context, place.url, place.title, scope, navigator = navigator, reportsOpening = true)
                        if (settings.opensAtOnce) {
                            launch { picked.moveToBottom() }
                            launcher.open(settings.preferredApp)
                            closeOnceOpened(launcher) {
                                picked.awaitMoved()
                                picked.fadeOut()
                            }
                        } else {
                            val choice = AppChoice(place, settings, launcher)
                            appChoice = choice
                            picked.become(choice.card)
                        }
                    }
                },
                onClose = ::cancel,
                fadesIn = fadesIn
            )
        }
    }
}
