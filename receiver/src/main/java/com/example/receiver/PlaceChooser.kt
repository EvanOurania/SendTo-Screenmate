package com.example.receiver

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * How long the card stays once the navigation app shows up. At first the app is only its splash screen: Waze,
 * already running, takes about 700 ms more to show the map.
 */
private const val STAY_MS = 900L

/** How far the picked card has gone when the navigation app chooser takes its place in the middle. */
private const val CENTER_FREE_AT = 0.6f

private val CHOOSER_SPACING = 16.dp

/** The navigation app chooser, for the place picked. */
private class AppChoice(val place: Destination, val settings: AutoOpenSettings, val launcher: NavigatorLauncher)

/**
 * A shortcut's place chooser (see [PlaceChooserContent]) and what comes after it. The place picked opens
 * as [navigatorSettings] says: right away, or from the navigation app chooser. Its card stays at the
 * bottom of the screen until the navigation app is there, then [onClose] is called; also before, when
 * it's cancelled. [onOpening]: the navigation app was started, but may take a while to show up.
 */
@Composable
fun PlaceChooser(
    title: String,
    pages: List<ShownPage>,
    icons: Map<String, ShortcutIcon>,
    navigatorSettings: suspend () -> NavigatorSettings,
    onClose: () -> Unit,
    onOpening: () -> Unit = {},
    fadesIn: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val picked = remember { PickedCard() }
    var appChoice by remember { mutableStateOf<AppChoice?>(null) }
    var isAppChosen by remember { mutableStateOf(false) }

    suspend fun closeOnceOpened(launcher: NavigatorLauncher) {
        onOpening()
        try {
            launcher.awaitOpened()
            delay(STAY_MS)
            picked.awaitMoved(1f)
            picked.fadeOut()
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
        PlaceChooserContent(
            title = title,
            pages = pages,
            icons = icons,
            picked = picked,
            onPick = { place ->
                scope.launch {
                    val navigator = navigatorSettings()
                    val settings = navigator.forUrl(place.url)
                    val launcher = NavigatorLauncher(context, place.url, place.title, scope, navigator = navigator, reportsOpening = true)
                    if (settings.opensAtOnce) {
                        launcher.open(settings.preferredApp)
                        closeOnceOpened(launcher)
                    } else {
                        picked.awaitMoved(CENTER_FREE_AT)
                        appChoice = AppChoice(place, settings, launcher)
                    }
                }
            },
            onClose = ::cancel,
            fadesIn = fadesIn
        )
        appChoice?.let { choice ->
            // It fades in by itself
            AnimatedVisibility(visible = !isAppChosen, enter = EnterTransition.None, exit = fadeOut(tween(200))) {
                ChooserContent(
                    choice.place.url,
                    choice.place.title,
                    choice.settings,
                    choice.launcher,
                    onClose = ::cancel,
                    bottomSpace = picked.height(density) + CHOOSER_SPACING,
                    onOpened = {
                        isAppChosen = true
                        scope.launch { closeOnceOpened(choice.launcher) }
                    }
                )
            }
        }
    }
}
