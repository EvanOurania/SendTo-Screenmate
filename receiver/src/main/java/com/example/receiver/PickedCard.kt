package com.example.receiver

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The card's corners, also those of the card that is left around the place picked. */
val CHOOSER_CARD_CORNER = 28.dp
val PLACE_OPTION_CORNER = 16.dp

/** Around the place picked: with it, the corners of the option and of the card have the same center. */
private val PICKED_MARGIN = CHOOSER_CARD_CORNER - PLACE_OPTION_CORNER

private const val HIGHLIGHT_MS = 150
/** The place is seen highlighted where it was, before it moves. */
private const val MOVE_DELAY_MS = 100
private const val MOVE_MS = 650
private const val FADE_OUT_MS = 250

/** How much of the move it takes for the rest of the card to disappear. */
private const val REST_FADED_AT = 0.4f

/** Quick at first and slow at the end. */
private val MOVE_EASING = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/** An option of the place chooser: where it is, once drawn. */
class PlaceOptionPosition {
    var coordinates: LayoutCoordinates? = null
    val bringIntoView = BringIntoViewRequester()
}

/**
 * The place chooser's card once a place is picked: that place is highlighted, the card shrinks around it
 * and goes to the bottom of the screen. It's always the same card, cut and moved when it's drawn, so that
 * nothing is measured or composed again while it moves.
 */
@Stable
class PickedCard {
    /** The option picked: from then on, it's the only one. */
    var option by mutableStateOf<PlaceOptionPosition?>(null)

    /** The card around the option, when nothing else is left of it: in the coordinates of the whole card. */
    private var target by mutableStateOf<Rect?>(null)

    private val highlight = Animatable(0f)
    private val move = Animatable(0f)
    private val opacity = Animatable(1f)

    /** On its way to the bottom. */
    val isMoving: Boolean get() = option != null && move.value < 1f

    /** The opacity of what covers the rest of the card. */
    private val cover by derivedStateOf { (move.value / REST_FADED_AT).coerceAtMost(1f) }

    /** From 0 to 1. */
    val highlightProgress: Float get() = highlight.value

    /** What's left of the card at the bottom of the screen; 0 before that's known. */
    fun height(density: Density): Dp = with(density) { (target?.height ?: 0f).toDp() }

    /** Highlights the [option] picked in [card], and goes to the bottom with it. */
    suspend fun moveToBottom(card: LayoutCoordinates?, density: Density) = coroutineScope {
        val option = option ?: return@coroutineScope
        launch { highlight.animateTo(1f, tween(HIGHLIGHT_MS)) }
        // In a list that scrolls it may be cut
        option.bringIntoView.bringIntoView()
        val coordinates = option.coordinates
        if (card != null && coordinates != null && card.isAttached && coordinates.isAttached) {
            target = card.localBoundingBoxOf(coordinates, clipBounds = false).inflate(with(density) { PICKED_MARGIN.toPx() })
        }
        move.animateTo(1f, tween(MOVE_MS, delayMillis = MOVE_DELAY_MS, easing = MOVE_EASING))
    }

    /** Waits until the card has gone [part] of its way, from 0 to 1. */
    suspend fun awaitMoved(part: Float) {
        snapshotFlow { move.value }.first { it >= part }
    }

    suspend fun fadeOut() {
        opacity.animateTo(0f, tween(FADE_OUT_MS))
    }

    /** Cuts and moves the layer of the whole card, which is in the middle of a space [availableHeight] pixels high. */
    fun GraphicsLayerScope.place(availableHeight: Int) {
        alpha *= opacity.value
        val target = target ?: return
        shape = PartOfCard(lerp(size.toRect(), target, move.value))
        clip = true
        translationX = (size.width / 2 - target.center.x) * move.value
        translationY = ((availableHeight + size.height) / 2 - target.bottom) * move.value
    }

    /** On the whole card's content: the card's [background] covers it all but the option picked. */
    fun Modifier.coverRest(background: Color): Modifier = drawWithCache {
        val picked = target?.deflate(PICKED_MARGIN.toPx())
        val optionPath = Path()
        if (picked != null) optionPath.addRoundRect(RoundRect(picked, CornerRadius(PLACE_OPTION_CORNER.toPx())))
        onDrawWithContent {
            drawContent()
            if (picked != null) {
                clipPath(optionPath, ClipOp.Difference) {
                    drawRect(background, alpha = cover)
                }
            }
        }
    }
}

/** A rounded rectangle inside the card, instead of all of it. */
private class PartOfCard(private val part: Rect) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(part, CornerRadius(with(density) { CHOOSER_CARD_CORNER.toPx() })))
}
