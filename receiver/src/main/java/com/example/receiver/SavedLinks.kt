package com.example.receiver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxState
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

// Shared by the history and the favorites

/**
 * Opens a link from the history or the favorites: a location in the chooser (with its title, which
 * tells dropped pins), a web link with its default app. Anything else, or a link no app opens, is copied.
 */
fun openSavedLink(context: Context, url: String, title: String) {
    when {
        MapsUtils.isLocationLink(url) -> ChooserOverlay.open(context, url, title)
        url.startsWith("http") -> {
            val intent = Intent(Intent.ACTION_VIEW, url.toUri()).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                copyText(context, url)
            }
        }
        else -> copyText(context, url)
    }
}

/** What to call a link (or a text) that has no title. */
@StringRes
fun untitledLabel(url: String): Int = when {
    MapsUtils.isLocationLink(url) -> R.string.untitled_place
    url.startsWith("http") -> R.string.untitled_web_page
    else -> R.string.untitled_text
}

/** The address on a card, between its name and its link. Nothing when there's none, or it isn't known yet. */
@Composable
fun SavedLinkAddress(address: String?) {
    if (address.isNullOrBlank()) return
    Text(
        text = address,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 4.dp)
    )
}

fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val clip = ClipData.newPlainText("received text", text)
    clipboard.setPrimaryClip(clip)
    Toast.makeText(context, R.string.text_copied_toast, Toast.LENGTH_SHORT).show()
}

/**
 * Long-pressing a favorite or a history entry: renaming it, editing its address or link and changing its
 * icon (the favorites: [onRename], [onEdit] and [onChangeIcon]) and, for a place, adding a shortcut that
 * navigates to it to the Home screen, with [icon] if the favorite has its own. Put it in the same Box as
 * the card.
 */
@Composable
fun SavedLinkMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    url: String,
    title: String,
    icon: ShortcutIcon? = null,
    onRename: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onChangeIcon: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        if (onRename != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.rename)) },
                onClick = {
                    onDismiss()
                    onRename()
                },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) }
            )
        }
        if (onEdit != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.edit_address)) },
                onClick = {
                    onDismiss()
                    onEdit()
                },
                leadingIcon = { Icon(Icons.Default.Place, contentDescription = null) }
            )
        }
        if (onChangeIcon != null) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.change_icon)) },
                onClick = {
                    onDismiss()
                    onChangeIcon()
                },
                leadingIcon = { Icon(painterResource(R.drawable.ic_palette), contentDescription = null) }
            )
        }
        if (MapsUtils.isLocationLink(url)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.add_to_home_screen)) },
                onClick = {
                    onDismiss()
                    scope.launch { HomeShortcuts.addForPlace(context, url, title, icon) }
                },
                leadingIcon = { Icon(Icons.Default.Home, contentDescription = null) }
            )
        }
    }
}

/**
 * The cards' color: half-transparent surfaceVariant over the screen's background, but opaque, so that
 * the background behind a card shows only as the card is swiped away.
 */
@Composable
fun savedLinkCardColor(): Color =
    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f).compositeOver(MaterialTheme.colorScheme.background)

// Swipe actions as in Gmail (2026): measured on a screen recording of it

// Between the pill and the edges of the card's place, and between the pill and the swiped card
private val PILL_INSET = 3.dp
// Past it the phone vibrates, the icon moves, and letting go does the action. Gmail's is 56 dp: farther,
// so that a short swipe doesn't delete
private val SWIPE_THRESHOLD = 96.dp
// Gmail's colors in the dark theme, and the light ones of the same palettes
private val DELETE_PILL_DARK = Color(0xFFF2B8B5)
private val DELETE_ICON_DARK = Color(0xFF601410)
private val DELETE_PILL_LIGHT = Color(0xFFF9DEDC)
private val DELETE_ICON_LIGHT = Color(0xFF410E0B)
private val FAVORITE_PILL_DARK = Color(0xFF6DD58C)
private val FAVORITE_ICON_DARK = Color(0xFF0E3815)
private val FAVORITE_PILL_LIGHT = Color(0xFFC4EED0)
private val FAVORITE_ICON_LIGHT = Color(0xFF0E3815)
// For pinning: the same tones of Google's blue
private val PIN_PILL_DARK = Color(0xFFA8C7FA)
private val PIN_ICON_DARK = Color(0xFF062E6F)
private val PIN_PILL_LIGHT = Color(0xFFD3E3FD)
private val PIN_ICON_LIGHT = Color(0xFF041E49)

/** What a swipe does that keeps the card in the list, unlike deleting it: the card springs back. */
enum class SwipeAction { ADD_TO_FAVORITES, PIN, UNPIN }

/**
 * A card with Gmail's swipe actions. Behind the card, a pill with the action's icon fills the place it
 * uncovers; past the threshold the phone vibrates and the icon moves (the bin's lid lifts). Swiped to the
 * right and let go past the threshold, the card is deleted: it slides out, the row collapses with the
 * pill getting thinner and the cards below sticking to it, then [onDelete] runs. Swiped to the left (only
 * with an [action]) and let go past the threshold, [onAction] runs and the card springs back, like Gmail's
 * actions that keep the message in the list. [isRestored]: put back with Undo, the card opens from the
 * top, pushing the cards below down.
 */
@Composable
fun SwipeableCard(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    action: SwipeAction? = null,
    onAction: () -> Unit = {},
    isRestored: Boolean = false,
    content: @Composable () -> Unit,
) {
    val currentOnDelete by rememberUpdatedState(onDelete)
    val currentOnAction by rememberUpdatedState(if (action != null) onAction else null)
    val density = LocalDensity.current
    val thresholdPx = with(density) { SWIPE_THRESHOLD.toPx() }
    val positionalThreshold: (Float) -> Float = remember(thresholdPx) { { thresholdPx } }
    // Only remembered, not saved: a list gives an item put back (with Undo) the state it saved, swiped
    // away, and SwipeToDismissBox calls onDismiss for an item it shows swiped away
    val dismissState = remember {
        // confirmValueChange (deprecated, without a replacement) turns down the swipe to the left, so
        // that the card springs back from where it was let go, instead of flying off and coming back.
        // The action itself runs when the finger is lifted (below): Material may confirm a value more
        // than once, and not only on release.
        // The density only converts the speed past which a flick deletes, wherever the card is let go
        // (125 dp/s): infinite, so that only where it's let go counts, as for the swipe to the left.
        // Otherwise a short flick deletes, and the bin moves only as the card flies off
        @Suppress("DEPRECATION")
        SwipeToDismissBoxState(
            initialValue = SwipeToDismissBoxValue.Settled,
            density = Density(Float.POSITIVE_INFINITY),
            confirmValueChange = { it != SwipeToDismissBoxValue.EndToStart },
            positionalThreshold = positionalThreshold
        )
    }
    // Once deleted, the row collapses: 0 = full height, 1 = none (about as fast as Gmail's)
    val collapse = remember { Animatable(0f) }
    var isDeleted by remember { mutableStateOf(false) }
    // The same callback every time: SwipeToDismissBox calls it again whenever it changes while the
    // card is swiped away
    val onDismiss: (SwipeToDismissBoxValue) -> Unit = remember { { isDeleted = true } }
    LaunchedEffect(isDeleted) {
        if (isDeleted) {
            collapse.animateTo(1f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
            currentOnDelete()
        }
    }
    // How much of it shows while it opens after Undo: 0 = nothing, 1 = all
    val reveal = remember { Animatable(if (isRestored) 0f else 1f) }
    LaunchedEffect(Unit) {
        if (reveal.value < 1f) reveal.animateTo(1f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
    }
    // Plain, not state: written while measuring
    val fullHeight = remember { IntArray(1) }
    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier
            // Watches, without taking them, the touches that SwipeToDismissBox handles, to know where the
            // card is when the finger is lifted
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    do {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.any { it.pressed })
                    val offset = runCatching { dismissState.requireOffset() }.getOrDefault(0f)
                    if (offset <= -thresholdPx) currentOnAction?.invoke()
                }
            }
            .clipToBounds()
            .layout { measurable, constraints ->
                if (collapse.value > 0f) {
                    // Squeezed rather than cut, so that the pill keeps its rounded ends
                    val height = (fullHeight[0] * (1 - collapse.value)).roundToInt().coerceAtLeast(0)
                    val placeable = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
                    layout(placeable.width, height) { placeable.place(0, 0) }
                } else {
                    val placeable = measurable.measure(constraints)
                    fullHeight[0] = placeable.height
                    // Cut at the bottom while it opens
                    val height = (placeable.height * reveal.value).roundToInt()
                    layout(placeable.width, height) { placeable.place(0, 0) }
                }
            },
        enableDismissFromEndToStart = action != null,
        onDismiss = onDismiss,
        backgroundContent = { SwipeBackground(dismissState, action, collapse = { collapse.value }) }
    ) {
        content()
    }
}

@Composable
private fun SwipeBackground(state: SwipeToDismissBoxState, action: SwipeAction?, collapse: () -> Float) {
    val direction = state.dismissDirection
    // From the offset: state.targetValue switched only halfway across in this mode
    val thresholdPx = with(LocalDensity.current) { SWIPE_THRESHOLD.toPx() }
    val isPastThreshold by remember(state, thresholdPx) {
        derivedStateOf {
            state.dismissDirection != SwipeToDismissBoxValue.Settled && abs(state.requireOffset()) >= thresholdPx
        }
    }
    // 0 to 1 and back when the threshold is crossed: the bin's lid lifts, the star or the pin pops
    val iconMove = remember { Animatable(0f) }
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(isPastThreshold) {
        if (isPastThreshold) {
            haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
            iconMove.animateTo(1f, tween(durationMillis = 120))
            iconMove.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
        } else {
            iconMove.animateTo(0f)
        }
    }
    // The action as it was when the swipe started: pinning turns it into unpinning while the card springs back
    val shownAction = remember(direction == SwipeToDismissBoxValue.Settled) { action }
    if (direction == SwipeToDismissBoxValue.Settled) return

    val isDark = isSystemInDarkTheme()
    val isDelete = direction == SwipeToDismissBoxValue.StartToEnd
    val (pillColor, iconColor) = when {
        isDelete -> if (isDark) DELETE_PILL_DARK to DELETE_ICON_DARK else DELETE_PILL_LIGHT to DELETE_ICON_LIGHT
        shownAction == SwipeAction.ADD_TO_FAVORITES ->
            if (isDark) FAVORITE_PILL_DARK to FAVORITE_ICON_DARK else FAVORITE_PILL_LIGHT to FAVORITE_ICON_LIGHT
        else -> if (isDark) PIN_PILL_DARK to PIN_ICON_DARK else PIN_PILL_LIGHT to PIN_ICON_LIGHT
    }
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                // As wide as the place the card uncovers, minus the gaps: read while measuring, so that
                // following the finger doesn't recompose
                .layout { measurable, constraints ->
                    val inset = PILL_INSET.roundToPx()
                    val uncovered = abs(state.requireOffset()).roundToInt()
                    val width = (uncovered - 2 * inset).coerceAtLeast(0)
                    val height = (constraints.maxHeight - 2 * inset).coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        placeable.place(if (isDelete) inset else constraints.maxWidth - inset - width, inset)
                    }
                }
                .clip(RoundedCornerShape(percent = 50))
                .background(pillColor),
            contentAlignment = Alignment.Center
        ) {
            // Its full size even when the pill is narrower: the pill cuts it
            Box(
                modifier = Modifier
                    .wrapContentSize(unbounded = true)
                    // It fades as the row collapses
                    .graphicsLayer { alpha = (1 - collapse() * 3).coerceIn(0f, 1f) }
            ) {
                val pop = Modifier.graphicsLayer {
                    val scale = 1 + 0.35f * iconMove.value
                    scaleX = scale
                    scaleY = scale
                    rotationZ = -18f * iconMove.value
                }
                when {
                    isDelete -> TrashIcon(stringResource(R.string.delete_history_item), iconColor, lidOpen = { iconMove.value })
                    shownAction == SwipeAction.ADD_TO_FAVORITES ->
                        Icon(Icons.Default.Star, stringResource(R.string.add_to_favorites), pop, tint = iconColor)
                    shownAction == SwipeAction.PIN ->
                        Icon(painterResource(R.drawable.ic_push_pin), stringResource(R.string.pin), pop, tint = iconColor)
                    shownAction == SwipeAction.UNPIN ->
                        Icon(painterResource(R.drawable.ic_push_pin_outline), stringResource(R.string.unpin), pop, tint = iconColor)
                }
            }
        }
    }
}

/** A bin whose lid lifts and tilts, hinged on its left end, as [lidOpen] goes from 0 to 1. */
@Composable
private fun TrashIcon(description: String, tint: Color, lidOpen: () -> Float) {
    Box(modifier = Modifier.size(24.dp)) {
        Icon(TrashBody, contentDescription = description, tint = tint)
        Icon(
            TrashLid,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(pivotFractionX = 4f / 24f, pivotFractionY = 6f / 24f)
                rotationZ = -25f * lidOpen()
                translationY = -1.5.dp.toPx() * lidOpen()
            }
        )
    }
}

// The Material Symbols "delete" icon (Apache License 2.0), split into its body and its lid
private val TrashBody: ImageVector by lazy {
    trashPart("TrashBody", "M7,21q-0.825,0 -1.4125,-0.5875T5,19V6h14v13q0,0.825 -0.5875,1.4125T17,21H7ZM17,6H7v13h10V6ZM9,17h2V8H9v9ZM13,17h2V8h-2v9Z")
}
private val TrashLid: ImageVector by lazy { trashPart("TrashLid", "M4,6V4h5V3h6v1h5v2H4Z") }

private fun trashPart(name: String, pathData: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(pathData), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black))
        .build()
