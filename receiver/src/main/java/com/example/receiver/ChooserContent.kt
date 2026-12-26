package com.example.receiver

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val COMPACT_MAX_WIDTH = 496.dp

/**
 * The navigation app chooser: a card over a transparent background, drawn in a single window (no
 * separate dialog window). Tapping outside the card closes it. Shown by [ChooserOverlay] and
 * [ChooserActivity], and by [PlaceChooser], whose card becomes this [card]. [fadesIn]: false if its
 * window does already. [onOpened]: instead of [onClose], once the location was opened or copied; with
 * [staysCompact], meanwhile the card has become the compact one and says what is opening.
 *
 * With a countdown it's compact at first, if set so (see [AutoOpenSettings.startsCompact]): tapping it
 * stops the countdown and expands it.
 */
@Composable
fun ChooserContent(
    url: String,
    title: String,
    settings: AutoOpenSettings,
    launcher: NavigatorLauncher,
    onClose: () -> Unit,
    fadesIn: Boolean = true,
    card: ChooserCard = remember { ChooserCard(settings.startsCompact) },
    staysCompact: Boolean = false,
    onOpened: () -> Unit = onClose,
) {
    val preferredApp = settings.preferredApp
    var timeLeft by remember { mutableIntStateOf(settings.delaySeconds) }
    var isAutoOpenEnabled by remember { mutableStateOf(settings.hasCountdown) }
    /** The one chosen, or whose countdown has ended. */
    var openingApp by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    // The card fades in when the chooser opens
    if (fadesIn) LaunchedEffect(Unit) { card.fadeIn() }

    suspend fun open(app: String) {
        openingApp = app
        launcher.open(app)
        onOpened()
    }

    // Not inside an `if (timeLeft > 0)`: when the countdown reached 0 that condition would remove
    // this effect and cancel the auto-open while it's still running (e.g. expanding a link for Waze)
    LaunchedEffect(Unit) {
        card.awaitArrived()
        while (isAutoOpenEnabled && timeLeft > 0) {
            delay(1000)
            timeLeft--
        }
        if (isAutoOpenEnabled) {
            if (staysCompact) scope.launch { card.collapse() }
            open(preferredApp)
        }
    }

    fun choose(app: String) {
        // Only the first one: the card is still there while the app opens
        if (openingApp != null) return
        isAutoOpenEnabled = false
        if (staysCompact) scope.launch { card.collapse() }
        scope.launch { open(app) }
    }

    fun expand() {
        // E.g. the second tap of a double tap on the place it comes from
        if (!card.hasArrived) return
        isAutoOpenEnabled = false
        scope.launch { card.expand() }
    }

    val name = title.ifBlank { stringResource(untitledLabel(url)) }

    // What Waze may not do as the link says. It can't take a route with stops before its destination: it goes to
    // one of them (see the settings). Known once a short link is expanded.
    val isGenericPin = remember { MapsUtils.isDroppedPinTitle(title) && MapsUtils.isGoogleMapsLink(url) }
    val hasStopsBeforeDestination by produceState(false) { value = launcher.hasStopsBeforeDestination() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            )
            .safeDrawingPadding()
            .padding(24.dp),
    ) {
        // The same colors as the history: its background here, its items' color for the buttons
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onBackground) {
            Box(modifier = with(card) { Modifier.fillMaxSize().cardsArea() }) {
                if (card.full.isNeeded) {
                    FullChooser(
                        name = name,
                        isGenericPin = isGenericPin,
                        hasStopsBeforeDestination = hasStopsBeforeDestination,
                        settings = settings,
                        launcher = launcher,
                        card = card,
                        timeLeft = timeLeft.takeIf { isAutoOpenEnabled && it > 0 },
                        onChoose = ::choose,
                        onCancel = {
                            isAutoOpenEnabled = false
                            onClose()
                        },
                        modifier = Modifier.align(Alignment.Center)
                    )
                }
                if (card.compact.isNeeded) {
                    val app = openingApp ?: preferredApp
                    CompactWarnings(
                        warnings = if (app == ReceiverRepository.APP_WAZE) {
                            listOfNotNull(
                                R.string.pin_warning_msg.takeIf { isGenericPin },
                                (if (settings.wazeRouteFirstStop) R.string.waze_goes_to_first_stop else R.string.waze_goes_to_destination)
                                    .takeIf { hasStopsBeforeDestination }
                            )
                        } else {
                            emptyList()
                        },
                        card = card,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                    CompactChooser(
                        name = name,
                        message = compactMessage(app, timeLeft.takeIf { openingApp == null }),
                        card = card,
                        onExpand = ::expand.takeIf { isAutoOpenEnabled && openingApp == null }
                    )
                }
            }
        }
    }
}

/**
 * What the compact chooser says of [app]: that it opens in [timeLeft] seconds, or, without them, that it's
 * opening. The app and the seconds have a color of their own.
 */
@Composable
private fun compactMessage(app: String, timeLeft: Int?): AnnotatedString {
    val context = LocalContext.current
    val label = when (app) {
        ReceiverRepository.APP_MAPS -> stringResource(R.string.app_maps)
        ReceiverRepository.APP_WAZE -> stringResource(R.string.app_waze)
        else -> remember(app) { NavigatorLauncher.loadApp(context, app)?.label }
    }
    val seconds = timeLeft?.let { pluralStringResource(R.plurals.seconds, it, it) }
    return when {
        app == ReceiverRepository.APP_COPY ->
            if (seconds == null) AnnotatedString(stringResource(R.string.text_copied_toast)) else highlightedString(R.string.auto_copying_msg, seconds)
        // Without a label it's not installed anymore: Android picks another one
        seconds == null -> if (label == null) AnnotatedString("") else highlightedString(R.string.opening_with_msg, label)
        label == null -> highlightedString(R.string.auto_opening_msg, seconds)
        else -> highlightedString(R.string.auto_opening_with_msg, label, seconds)
    }
}

/** The string [id] with its [values], which have another color. */
@Composable
private fun highlightedString(@StringRes id: Int, vararg values: String): AnnotatedString {
    val style = SpanStyle(color = MaterialTheme.colorScheme.tertiary)
    // Characters that no text has mark where the values go
    val firstMark = '\uE000'
    val text = stringResource(id, *Array(values.size) { (firstMark + it).toString() })
    return buildAnnotatedString {
        for (char in text) {
            val value = values.getOrNull(char - firstMark)
            if (value != null) withStyle(style) { append(value) } else append(char)
        }
    }
}

/**
 * The [card]'s compact form: the place's [name] and a [message], all of it a button that expands it.
 * Without [onExpand], nothing can be tapped.
 */
@Composable
private fun CompactChooser(name: String, message: AnnotatedString, card: ChooserCard, onExpand: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = with(card) { Modifier.fillMaxSize().compactCard(colors.primaryContainer).keepTaps() },
        contentAlignment = Alignment.BottomCenter
    ) {
        CompositionLocalProvider(LocalContentColor provides colors.onPrimaryContainer) {
            Row(
                modifier = with(card) { Modifier.widthIn(max = COMPACT_MAX_WIDTH).compactForm().fillMaxWidth() }
                    .clickable(enabled = onExpand != null, role = Role.Button) { onExpand?.invoke() }
                    .padding(start = 24.dp, top = 12.dp, end = 16.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    CardName(name, MaterialTheme.typography.titleLarge, card, card.compact)
                    Text(text = message, style = MaterialTheme.typography.bodyMedium, modifier = with(card) { Modifier.underName().padding(top = 2.dp) })
                }
                Spacer(modifier = Modifier.width(16.dp))
                Box(modifier = with(card) { Modifier.atEnd() }) { ExpandArrow(isVisible = onExpand != null) }
            }
        }
    }
}

/**
 * A card above the [card]'s compact form, with the [warnings] that the full one shows among the apps. Only those
 * about the app that is about to open. One that comes later (a short link must be expanded) fades in.
 */
@Composable
private fun CompactWarnings(warnings: List<Int>, card: ChooserCard, modifier: Modifier = Modifier) {
    val opacity by animateFloatAsState(if (warnings.isEmpty()) 0f else 1f)
    if (warnings.isEmpty()) return
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = with(card) { modifier.widthIn(max = COMPACT_MAX_WIDTH).aboveCompactCard(colors.errorContainer) { opacity } }
            .fillMaxWidth()
            // Not once it's gone: it would still be there for the taps that close the chooser
            .then(if (card.isExpanded) Modifier else Modifier.keepTaps())
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        for (warning in warnings) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = "⚠️", style = MaterialTheme.typography.titleLarge, modifier = Modifier.clearAndSetSemantics {})
                Spacer(modifier = Modifier.width(16.dp))
                Text(text = stringResource(warning), style = MaterialTheme.typography.bodyMedium, color = colors.onErrorContainer)
            }
        }
    }
}

/** It says that the card opens upwards, by moving that way now and then. Its room stays when it's gone. */
@Composable
private fun ExpandArrow(isVisible: Boolean) {
    val opacity by animateFloatAsState(if (isVisible) 1f else 0f)
    val lift = if (isVisible) animatedLift() else null
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(44.dp)
            .graphicsLayer { alpha = opacity }
            .background(LocalContentColor.current.copy(alpha = 0.12f), CircleShape)
    ) {
        Icon(
            Icons.Default.KeyboardArrowUp,
            contentDescription = stringResource(R.string.compact_chooser_expand),
            modifier = Modifier.size(32.dp).graphicsLayer { translationY = -4.dp.toPx() * (lift?.value ?: 0f) }
        )
    }
}

/** Up to 1 and back to 0, again and again with a pause. */
@Composable
private fun animatedLift(): State<Float> = rememberInfiniteTransition().animateFloat(
    initialValue = 0f,
    targetValue = 0f,
    animationSpec = infiniteRepeatable(
        keyframes {
            durationMillis = 1600
            0f at 0 using FastOutSlowInEasing
            1f at 350 using FastOutSlowInEasing
            0f at 700
        }
    )
)

/** The place's name in a [form] of the [card]. */
@Composable
private fun CardName(name: String, style: TextStyle, card: ChooserCard, form: ChooserForm, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    Text(
        text = name,
        style = style,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
        textAlign = if (form === card.full) TextAlign.Center else TextAlign.Start,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = with(card) { modifier.nameIn(form, style.fontSize, density) }
    )
}

/** The [card]'s full form: a card with the place's [name], and below it one with the apps to open it with. [timeLeft]: null without a countdown. */
@Composable
private fun FullChooser(
    name: String,
    isGenericPin: Boolean,
    hasStopsBeforeDestination: Boolean,
    settings: AutoOpenSettings,
    launcher: NavigatorLauncher,
    card: ChooserCard,
    timeLeft: Int?,
    onChoose: (String) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val preferredApp = settings.preferredApp
    // Room for the countdown only if there is one, kept until the chooser closes so that nothing moves
    val hasCountdown = remember { timeLeft != null }

    // The apps chosen in the settings, all known before the chooser shows up so that no button
    // moves under the finger. The one that opens by itself comes first, and is always shown.
    val context = LocalContext.current
    val shownApps = settings.chooserApps + preferredApp
    val otherApps = remember {
        shownApps.mapNotNull { NavigatorLauncher.loadApp(context, it) }
            .sortedBy { it.label.lowercase() }
            .associateBy { it.packageName }
    }
    val apps = remember {
        buildList {
            if (ReceiverRepository.APP_MAPS in shownApps && launcher.isInstalled(NavigatorLauncher.MAPS_PACKAGE)) {
                add(ReceiverRepository.APP_MAPS)
            }
            if (ReceiverRepository.APP_WAZE in shownApps && launcher.isInstalled(NavigatorLauncher.WAZE_PACKAGE)) {
                add(ReceiverRepository.APP_WAZE)
            }
            addAll(otherApps.keys)
            // Copy is at the bottom, below a line, unless it's the default
            if (preferredApp == ReceiverRepository.APP_COPY) add(ReceiverRepository.APP_COPY)
        }.sortedByDescending { it == preferredApp }
    }

    @Composable
    fun CopyOption() = ChooserOption(
        icon = painterResource(id = R.drawable.ic_content_copy),
        label = stringResource(R.string.btn_copy),
        isPreferred = preferredApp == ReceiverRepository.APP_COPY,
        onClick = { onChoose(ReceiverRepository.APP_COPY) }
    )

    val colors = MaterialTheme.colorScheme
    Column(
        // Also between the two cards a tap does nothing
        modifier = with(card) { modifier.widthIn(max = 400.dp).fullForm().fillMaxWidth() }
            .then(if (card.isExpanded) Modifier.keepTaps() else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            // Over the apps' card, which comes out from behind it
            modifier = with(card) { Modifier.zIndex(1f).placeCard(colors.primaryContainer).fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp) },
            contentAlignment = Alignment.Center
        ) {
            CardName(name, MaterialTheme.typography.headlineSmall, card, card.full)
        }

        Spacer(modifier = Modifier.height(16.dp))

        Column(
            modifier = with(card) { Modifier.weight(1f, fill = false).appsCard(colors.background).apps().padding(start = 24.dp, top = 20.dp, end = 24.dp, bottom = 24.dp) },
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.chooser_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp)
            )

            if (hasCountdown) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (timeLeft != null) {
                        Text(
                            text = stringResource(
                                if (preferredApp == ReceiverRepository.APP_COPY) R.string.auto_copying_msg else R.string.auto_opening_msg,
                                pluralStringResource(R.plurals.seconds, timeLeft, timeLeft)
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (ReceiverRepository.APP_WAZE in apps && isGenericPin) {
                    Text(
                        text = stringResource(R.string.pin_warning_msg),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(bottom = 12.dp)
                    )
                }

                for (app in apps) {
                    when (app) {
                        ReceiverRepository.APP_MAPS -> ChooserOption(
                            icon = painterResource(id = R.drawable.ic_map),
                            label = stringResource(R.string.app_maps),
                            isPreferred = app == preferredApp,
                            onClick = { onChoose(app) }
                        )
                        ReceiverRepository.APP_WAZE -> ChooserOption(
                            icon = painterResource(id = R.drawable.ic_waze),
                            label = stringResource(R.string.app_waze),
                            isPreferred = app == preferredApp,
                            onClick = { onChoose(app) },
                            subtitle = if (hasStopsBeforeDestination) {
                                stringResource(if (settings.wazeRouteFirstStop) R.string.waze_to_first_stop else R.string.waze_to_destination)
                            } else {
                                null
                            }
                        )
                        ReceiverRepository.APP_COPY -> CopyOption()
                        else -> OtherAppOption(
                            otherApps.getValue(app),
                            isPreferred = app == preferredApp,
                            onClick = { onChoose(app) }
                        )
                    }
                }

                if (ReceiverRepository.APP_COPY in shownApps && preferredApp != ReceiverRepository.APP_COPY) {
                    HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                    CopyOption()
                }
            }

            TextButton(onClick = onCancel, modifier = Modifier.align(Alignment.End)) {
                Text(stringResource(R.string.btn_cancel))
            }
        }
    }
}

@Composable
private fun OtherAppOption(app: OtherApp, isPreferred: Boolean, onClick: () -> Unit) {
    val icon = remember(app) { BitmapPainter(app.icon.asImageBitmap()) }
    ChooserOption(icon = icon, label = app.label, isPreferred = isPreferred, onClick = onClick, tintIcon = false)
}

@Composable
private fun ChooserOption(
    icon: Painter,
    label: String,
    isPreferred: Boolean,
    onClick: () -> Unit,
    tintIcon: Boolean = true, // Not for app icons, which have their own colors
    subtitle: String? = null,
) {
    Button(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(80.dp).padding(vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (isPreferred) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            contentColor = if (isPreferred) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
        ),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
                tint = if (tintIcon) LocalContentColor.current else Color.Unspecified,
            )
            Spacer(modifier = Modifier.width(20.dp))
            Column {
                // An app's name may be long
                Text(text = label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                // It may show up later (see hasStopsBeforeDestination): it fits in the button's fixed
                // height, so nothing but the label moves, and it fades in
                AnimatedVisibility(visible = subtitle != null, enter = fadeIn() + expandVertically()) {
                    Text(text = subtitle.orEmpty(), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
