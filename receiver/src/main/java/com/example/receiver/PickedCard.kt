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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import kotlinx.coroutines.flow.first

val CHOOSER_CARD_CORNER = 28.dp
val PLACE_OPTION_CORNER = 16.dp

private const val HIGHLIGHT_MS = 150
/** The place is seen highlighted where it was, before it moves. */
private const val MOVE_DELAY_MS = 100
private const val MOVE_MS = 650
private const val FADE_OUT_MS = 250

/** How much of the move it takes for the card's other places to disappear. */
private const val REST_FADED_AT = 0.4f

/** How the choosers' cards move: quick at first and slow at the end. */
val CARD_EASING = CubicBezierEasing(0.3f, 0f, 0.1f, 1f)

/** An option of the place chooser: where it is, once drawn. [nameFontSize]: in pixels. */
class PlaceOptionPosition(val nameFontSize: Float) {
    var coordinates: LayoutCoordinates? = null
    /** The place's name in it. */
    var name: LayoutCoordinates? = null
    val bringIntoView = BringIntoViewRequester()
}

/**
 * The place chooser's card once a place is picked. That place is highlighted, then either its option goes to the
 * bottom of the screen, while the card disappears where it is ([moveToBottom]), or they become the navigation app
 * chooser ([become]). Everything moves when it's drawn, so that nothing is measured or composed again meanwhile.
 * [optionLayer]: for the option, to draw it out of the card.
 */
@Stable
class PickedCard(private val optionLayer: GraphicsLayer) {
    /** The option picked: from then on, it's the only one. */
    var option by mutableStateOf<PlaceOptionPosition?>(null)

    /** The whole card, where it was before moving. */
    var card: LayoutCoordinates? = null

    /** What it becomes, if it does. */
    private var chooser by mutableStateOf<ChooserCard?>(null)

    /** Where the option picked is in the card. */
    private var target by mutableStateOf<Rect?>(null)

    private val highlight = Animatable(0f)
    private val move = Animatable(0f)
    private val opacity = Animatable(1f)

    /** From 0 to 1. */
    private val moved: Float get() = chooser?.arrived ?: move.value

    /** On its way, or about to be. */
    val isMoving: Boolean get() = option != null && moved < 1f

    /** How much the other places have disappeared: from 0 to 1. */
    private val cover by derivedStateOf { (moved / REST_FADED_AT).coerceAtMost(1f) }

    /** The option picked is drawn over the card, on its way to the bottom, and not in it anymore. */
    private val isOptionOut by derivedStateOf { chooser?.hasTakenOption ?: (move.value > 0f) }

    /** From 0 to 1. */
    val highlightProgress: Float get() = highlight.value

    /** The opacity of the picked option's icon, which the chooser doesn't have: gone before the option's edge reaches it. */
    val iconOpacity: Float get() = 1f - progressWithin(chooser?.arrived ?: 0f, 0f, 0.35f)

    /** Shows which [option] was picked. */
    suspend fun showPicked() {
        highlight.animateTo(1f, tween(HIGHLIGHT_MS))
    }

    /** The option picked goes to the bottom of the screen. */
    suspend fun moveToBottom() {
        findTarget()
        move.animateTo(1f, tween(MOVE_MS, delayMillis = MOVE_DELAY_MS, easing = CARD_EASING))
    }

    /** Becomes the navigation app [chooser], shown under this card: the place's name goes to its place there. */
    suspend fun become(chooser: ChooserCard) {
        findTarget()
        chooser.awaitPlaced()
        this.chooser = chooser
        chooser.arriveFrom(cardWithPlace(), MOVE_MS, MOVE_DELAY_MS)
    }

    private suspend fun findTarget() {
        val option = option ?: return
        // In a list that scrolls it may be cut
        option.bringIntoView.bringIntoView()
        val card = card ?: return
        val coordinates = option.coordinates ?: return
        if (card.isAttached && coordinates.isAttached) {
            target = card.localBoundingBoxOf(coordinates, clipBounds = false)
        }
    }

    /** The whole card, with the place picked. */
    private fun cardWithPlace(): CardWithPlace? {
        val option = option ?: return null
        val card = card?.takeIf { it.isAttached } ?: return null
        val name = option.name?.takeIf { it.isAttached } ?: return null
        val place = target ?: return null
        val position = card.positionInRoot()
        return CardWithPlace(
            bounds = Rect(position, card.size.toSize()),
            place = place.translate(position),
            name = NamePlacement(position + card.localBoundingBoxOf(name, clipBounds = false).center, option.nameFontSize, name.size.width.toFloat())
        )
    }

    /** Waits until the option is at the bottom. */
    suspend fun awaitMoved() {
        snapshotFlow { move.value }.first { it == 1f }
    }

    suspend fun fadeOut() {
        opacity.animateTo(0f, tween(FADE_OUT_MS))
    }

    /** On the layer of the whole card. */
    fun GraphicsLayerScope.placeCard() {
        val chooser = chooser
        if (chooser != null) with(chooser) { placeOrigin() } else alpha *= 1f - cover
    }

    /** On the [option]: once it's out of the card, it's not drawn there. */
    fun Modifier.leaveCard(option: PlaceOptionPosition): Modifier = drawWithContent {
        if (option !== this@PickedCard.option) return@drawWithContent drawContent()
        optionLayer.record { this@drawWithContent.drawContent() }
        if (!isOptionOut) drawLayer(optionLayer)
    }

    /**
     * Around the layer of the whole card, which is in the middle of a space [availableHeight] pixels high: the option
     * picked, on its way to the bottom of it. Not if it becomes the chooser, which draws it.
     */
    fun Modifier.drawOption(availableHeight: Int): Modifier = drawWithContent {
        drawContent()
        val option = target
        if (option == null || chooser != null || !isOptionOut) return@drawWithContent
        optionLayer.alpha = opacity.value
        // The card casts it no more
        optionLayer.shadowElevation = CARD_SHADOW.toPx() * cover
        optionLayer.setRoundRectOutline(cornerRadius = PLACE_OPTION_CORNER.toPx())
        translate(
            option.left + (size.width / 2 - option.center.x) * move.value,
            option.top + ((availableHeight + size.height) / 2 - option.bottom) * move.value
        ) { drawLayer(optionLayer) }
    }

    /**
     * On the whole card's content, when it becomes the chooser's: the card's [background] covers it all but the
     * option picked, that has its [optionColor] and takes the shape of the place in the chooser.
     */
    fun Modifier.coverRest(background: Color, optionColor: Color): Modifier = drawWithCache {
        val picked = target
        fun optionPath(growth: Float = 0f) = Path().apply {
            if (picked != null) addRoundRect(RoundRect(picked.inflate(growth), CornerRadius(PLACE_OPTION_CORNER.toPx() + growth)))
        }
        val optionPath = optionPath()
        // One pixel over the option's edge, or a thin line would be seen there
        val widerOptionPath = optionPath(1f)
        val narrowerOptionPath = optionPath(-1f)
        val placePath = Path()
        onDrawWithContent {
            drawContent()
            val place = chooser?.takeIf { moved > 0f }?.placeInOrigin(this) ?: return@onDrawWithContent
            clipPath(optionPath, ClipOp.Difference) { drawRect(background, alpha = cover) }
            placePath.rewind()
            placePath.addRoundRect(place)
            clipPath(placePath, ClipOp.Difference) { drawPath(widerOptionPath, background) }
            clipPath(narrowerOptionPath, ClipOp.Difference) { drawPath(placePath, optionColor) }
        }
    }
}
