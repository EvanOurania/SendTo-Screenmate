package com.example.receiver

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.flow.first

private const val EXPAND_MS = 450
private const val FADE_IN_MS = 200
private const val FADE_OUT_MS = 250

/** Between the compact form and the card above it. */
private val ABOVE_COMPACT_GAP = 12.dp

/** It makes the choosers' cards stand out from what's behind them, e.g. a map. */
val CARD_SHADOW = 12.dp

/** The place's name on a card: its center, its font size and its width, in pixels. */
data class NamePlacement(val center: Offset, val fontSize: Float, val width: Float) {
    val left: Float get() = center.x - width / 2
}

/** The place chooser's card, with the place picked in it: in the coordinates of the window. [place]: that place's option. */
class CardWithPlace(val bounds: Rect, val place: Rect, val name: NamePlacement)

/** One of the two forms of the [ChooserCard]: where it is when nothing moves. */
@Stable
class ChooserForm(isNeeded: Boolean, private val alignment: Alignment) {
    /** Only then it's composed: until the user expands the compact one, the other isn't. */
    var isNeeded by mutableStateOf(isNeeded)

    var size by mutableStateOf(IntSize.Zero)
    var coordinates: LayoutCoordinates? = null

    /** In the form. */
    private var nameInForm by mutableStateOf<NamePlacement?>(null)

    /** In the form. */
    private var placeInForm by mutableStateOf<Rect?>(null)

    /** In the form. The compact one doesn't have it. */
    private var appsInForm by mutableStateOf<Rect?>(null)

    /** The card with the place's name: all of the compact form. */
    fun onPlacePlaced(place: LayoutCoordinates) {
        placeInForm = boundsInForm(place) ?: return
    }

    /** The card with the apps. */
    fun onAppsPlaced(apps: LayoutCoordinates) {
        appsInForm = boundsInForm(apps) ?: return
    }

    private fun boundsInForm(part: LayoutCoordinates): Rect? =
        coordinates?.takeIf { it.isAttached }?.localBoundingBoxOf(part, clipBounds = false)

    fun onNamePlaced(name: LayoutCoordinates, fontSize: Float) {
        val form = coordinates?.takeIf { it.isAttached } ?: return
        nameInForm = NamePlacement(form.localBoundingBoxOf(name, clipBounds = false).center, fontSize, name.size.width.toFloat())
    }

    private fun bounds(area: IntSize): Rect = Rect(alignment.align(size, area, LayoutDirection.Ltr).toOffset(), size.toSize())

    fun name(area: IntSize): NamePlacement? = nameInForm?.let { it.copy(center = it.center + bounds(area).topLeft) }

    fun place(area: IntSize): Rect? = placeInForm?.translate(bounds(area).topLeft)

    fun apps(area: IntSize): Rect? = appsInForm?.translate(bounds(area).topLeft)

    suspend fun awaitPlaced() {
        snapshotFlow { nameInForm != null && placeInForm != null }.first { it }
    }
}

/**
 * The navigation app chooser's cards (see [ChooserContent]): the one with the place, and the one with the apps.
 * It has two forms: [compact], at the bottom of the screen, which is only the place's card, and [full], in the
 * middle, with the place's card above the apps' one. When one becomes the other, the place's card and its name
 * go from where they are in the first to where they are in the second, and the apps' card comes out from behind
 * it. In the same way, the option picked in a shortcut's place chooser becomes the place's card. The rest of
 * that card becomes the apps' one, or, if this one is compact, disappears where it is. Then this one arrives,
 * and is invisible until [arriveFrom].
 *
 * Each card is drawn by a layer that is cut to it. Everything moves by changing layers only, so that nothing is
 * measured or composed again meanwhile.
 */
@Stable
class ChooserCard(startsCompact: Boolean, arrives: Boolean = false) {
    /** The compact form is shown over the card it comes from: it covers the option picked, then leaves with its name. */
    val coversOption = arrives && startsCompact

    val compact = ChooserForm(isNeeded = startsCompact, Alignment.BottomCenter)
    val full = ChooserForm(isNeeded = !startsCompact, Alignment.Center)

    /** From 0, the compact form, to 1, the full one. */
    private val expansion = Animatable(if (startsCompact) 0f else 1f)

    /** From 0, the card it comes from, to 1, its own form. How much of the time has passed: see [arrived]. */
    private val arrival = Animatable(if (arrives) 0f else 1f)
    private var origin by mutableStateOf<CardWithPlace?>(null)

    /** Before leaving. The option has the same color and the name in the same place: only the name's weight and the icon change. */
    private val optionCover = Animatable(if (coversOption) 0f else 1f)

    /** How much of the way is done, from the card it comes from. */
    val arrived: Float get() = CARD_EASING.transform(arrival.value)

    private val opacity = Animatable(1f)

    private var area by mutableStateOf(IntSize.Zero)
    private var areaPosition = Offset.Zero

    val hasArrived: Boolean get() = arrival.value == 1f

    /** Not before it takes the place of the card it comes from. */
    private val isShown: Boolean get() = origin != null || hasArrived

    /** The full form, also on its way to it or back. */
    val isExpanded by derivedStateOf { expansion.value > 0f }

    /** The place's card now, in the [area]. */
    private val placeCard: Rect?
        get() {
            val form = lerp(compact.place(area), full.place(area), expansion.value) ?: return null
            return origin?.let { lerp(it.place, form, arrived) } ?: form
        }

    /** The apps' card now, in the [area]. */
    private val appsCard: Rect?
        get() {
            val form = lerp(compact.place(area), full.apps(area), expansion.value) ?: return null
            return origin?.let { lerp(it.bounds, form, arrived) } ?: form
        }

    /** The place's name now, in the [area]. */
    private val name: NamePlacement?
        get() {
            val form = lerp(compact.name(area), full.name(area), expansion.value)
            return origin?.let { lerp(it.name, form, arrived) } ?: form
        }

    /**
     * What's in the compact form besides the name, which is there from the start. Before, it's almost invisible, but
     * drawn: the first time takes a while, which would be seen once the card moves.
     */
    private val arrivedOpacity: Float get() = progressWithin(arrived, 0.4f, 0.8f).coerceAtLeast(0.01f)

    /**
     * The apps show up after the other card's places, not together with them. Before, they're all there, covered by
     * that card: drawing them for the first time takes a while, which would be seen once the cards move.
     */
    private val arrivedAppsOpacity: Float get() = if (arrival.value == 0f) 1f else progressWithin(arrival.value, 0.4f, 0.7f)

    /** The card above the compact form shows up in the same way. Before, it's almost invisible: see [arrivedOpacity]. */
    private val arrivedAboveOpacity: Float get() = progressWithin(arrival.value, 0.4f, 0.7f).coerceAtLeast(0.01f)

    /** What's left of the card this one comes from. */
    private val originOpacity: Float
        get() = 1f - if (coversOption) progressWithin(arrival.value, 0f, 0.4f) else progressWithin(arrival.value, 0.35f, 0.65f)

    /** The option picked isn't in the card this one comes from anymore. */
    val hasTakenOption: Boolean get() = coversOption && arrival.value > 0f

    /** The compact form is a single button, with the corners of the others' options. */
    private val formCorner: Dp get() = lerp(PLACE_OPTION_CORNER, CHOOSER_CARD_CORNER, expansion.value)

    private val appsCorner: Dp get() = lerp(CHOOSER_CARD_CORNER, formCorner, arrived)
    private val placeCorner: Dp get() = lerp(PLACE_OPTION_CORNER, formCorner, arrived)

    /** The compact form is over the full one's place card, which is in the same place: it disappears, and that one is left. */
    private val compactOpacity: Float get() = 1f - progressWithin(expansion.value, 0f, 0.35f)

    suspend fun fadeIn() {
        opacity.snapTo(0f)
        opacity.animateTo(1f, tween(FADE_IN_MS))
    }

    suspend fun fadeOut() {
        opacity.animateTo(0f, tween(FADE_OUT_MS))
    }

    /** Waits until this card is measured, and can be reached by the one it comes from. */
    suspend fun awaitPlaced() = (if (compact.isNeeded) compact else full).awaitPlaced()

    /** Takes the place of the [card] of the place chooser, and goes from there to its own form. Without it, it just shows up. */
    suspend fun arriveFrom(card: CardWithPlace?, durationMs: Int, delayMs: Int) {
        if (card == null) {
            optionCover.snapTo(1f)
            return arrival.snapTo(1f)
        }
        origin = CardWithPlace(
            card.bounds.translate(-areaPosition),
            card.place.translate(-areaPosition),
            card.name.copy(center = card.name.center - areaPosition, fontSize = fontSizeAsWide(card.name))
        )
        if (coversOption) optionCover.animateTo(1f, tween(delayMs, easing = LinearEasing))
        arrival.animateTo(1f, tween(durationMs, if (coversOption) 0 else delayMs, LinearEasing))
    }

    /**
     * The font size that the [name] would have if it were bold as this card's: sized by it, the two are always
     * as wide, and look like one while this one takes the other's place. Not if they're split into lines in
     * different ways.
     */
    private fun fontSizeAsWide(name: NamePlacement): Float {
        val here = (if (compact.isNeeded) compact else full).name(area) ?: return name.fontSize
        val fontSize = here.fontSize * name.width / here.width
        return if (fontSize / name.fontSize in 0.85f..1.15f) fontSize else name.fontSize
    }

    suspend fun awaitArrived() {
        snapshotFlow { hasArrived }.first { it }
    }

    suspend fun expand() {
        full.isNeeded = true
        full.awaitPlaced()
        expansion.animateTo(1f, tween(EXPAND_MS, easing = CARD_EASING))
    }

    suspend fun collapse() {
        compact.isNeeded = true
        compact.awaitPlaced()
        expansion.animateTo(0f, tween(EXPAND_MS, easing = CARD_EASING))
    }

    suspend fun awaitCollapsed() {
        snapshotFlow { expansion.value }.first { it == 0f }
    }

    /** On what contains the two forms, all the room there is for the cards. */
    fun Modifier.cardsArea(): Modifier = this
        .onSizeChanged { area = it }
        .onPlaced { areaPosition = it.positionInRoot() }

    /** Cuts what's in the layer, which is at [position] in the [area], to a [card] that has a [color] and casts a shadow. */
    private fun Modifier.cutTo(card: () -> Rect?, corner: () -> Dp, position: () -> Offset, opacity: () -> Float, color: Color): Modifier {
        fun cardInLayer(): Rect? = card()?.translate(-position())
        return this
            .graphicsLayer {
                val part = cardInLayer()
                // Not on a layer around both cards: each shadow is cast by a layer that fades in, so that it fades in too
                alpha = if (part != null && isShown) this@ChooserCard.opacity.value * opacity() else 0f
                shadowElevation = CARD_SHADOW.toPx()
                shape = PartOfCard(part ?: Rect.Zero, corner())
                clip = true
            }
            .drawBehind { cardInLayer()?.let { drawRect(color, it.topLeft, it.size) } }
    }

    /** For what fills the area, with the compact form in it: its card. */
    fun Modifier.compactCard(color: Color): Modifier =
        cutTo({ placeCard }, { placeCorner }, { Offset.Zero }, { compactOpacity * optionCover.value }, color)

    /**
     * For another card with a [color], at the bottom of the area: it's right above the compact form, goes up and down
     * with it, and is seen as long as it is.
     */
    fun Modifier.aboveCompactCard(color: Color, opacity: () -> Float): Modifier = this
        .graphicsLayer {
            val below = placeCard
            alpha = if (below != null && isShown) this@ChooserCard.opacity.value * compactOpacity * arrivedAboveOpacity * opacity() else 0f
            if (below != null) translationY = below.top - ABOVE_COMPACT_GAP.toPx() - area.height
            shadowElevation = CARD_SHADOW.toPx()
            shape = RoundedCornerShape(PLACE_OPTION_CORNER)
            clip = true
        }
        .background(color)

    /** It goes up and down with the place's name. */
    fun Modifier.compactForm(): Modifier = this
        .onSizeChanged { compact.size = it }
        .graphicsLayer { translationY = distance(compact).y }
        .onPlaced {
            compact.coordinates = it
            compact.onPlacePlaced(it)
        }

    /** What's under the name in the compact form: while it arrives, it stays aligned with it. */
    fun Modifier.underName(): Modifier = graphicsLayer {
        alpha = arrivedOpacity
        if (!hasArrived) translationX = (name?.left ?: 0f) - (compact.name(area)?.left ?: 0f)
    }

    /** What's at the end of the compact form: while it arrives, it stays at the card's edge. */
    fun Modifier.atEnd(): Modifier = graphicsLayer {
        alpha = arrivedOpacity
        if (!hasArrived) translationX = (placeCard?.right ?: 0f) - (compact.place(area)?.right ?: 0f)
    }

    /** On what contains the full form's two cards. */
    fun Modifier.fullForm(): Modifier = this
        .onSizeChanged { full.size = it }
        .onPlaced { full.coordinates = it }

    /** In the full form. */
    fun Modifier.placeCard(color: Color): Modifier = this
        .onPlaced { full.onPlacePlaced(it) }
        .cutTo({ placeCard }, { placeCorner }, { full.place(area)?.topLeft ?: Offset.Zero }, { if (isExpanded) 1f else 0f }, color)

    /** In the full form. */
    fun Modifier.appsCard(color: Color): Modifier = this
        .onPlaced { full.onAppsPlaced(it) }
        .cutTo({ appsCard }, { appsCorner }, { full.apps(area)?.topLeft ?: Offset.Zero }, { if (isExpanded) 1f else 0f }, color)

    /** What's in the apps' card: it goes up and down with its top. */
    fun Modifier.apps(): Modifier = graphicsLayer {
        alpha = progressWithin(expansion.value, 0.25f, 0.7f) * arrivedAppsOpacity
        translationY = (appsCard?.top ?: 0f) - (full.apps(area)?.top ?: 0f)
    }

    /** On the place's name in [form]. In the compact one it goes up and down with the rest, and sideways by itself. */
    fun Modifier.nameIn(form: ChooserForm, fontSize: TextUnit, density: Density): Modifier {
        val fontSizePx = with(density) { fontSize.toPx() }
        return this
            .onPlaced { form.onNamePlaced(it, fontSizePx) }
            .graphicsLayer {
                val distance = distance(form)
                translationX = distance.x
                if (form === full) translationY = distance.y
                val zoom = name?.let { it.fontSize / fontSizePx } ?: 1f
                scaleX = zoom
                scaleY = zoom
            }
    }

    /** How far the name is from its place in [form]. */
    private fun distance(form: ChooserForm): Offset {
        val now = name ?: return Offset.Zero
        val still = form.name(area) ?: return Offset.Zero
        return now.center - still.center
    }

    /**
     * On the layer of the card this one comes from. If this one [coversOption], it disappears where it is. Otherwise
     * it's drawn over this one: it's cut like the apps' card, its place's name goes where this one's is going, and it
     * disappears on the way. The card's color and shadow are this one's. Once the place's card is out of it, what's
     * seen of that is this one's.
     */
    fun GraphicsLayerScope.placeOrigin() {
        val origin = origin ?: return
        if (coversOption) {
            alpha *= originOpacity
            return
        }
        val name = name ?: return
        val card = appsCard ?: return
        val zoom = originZoom(origin, name)
        val nameInCard = origin.name.center - origin.bounds.topLeft
        transformOrigin = TransformOrigin(nameInCard.x / size.width, nameInCard.y / size.height)
        scaleX = zoom
        scaleY = zoom
        translationX = name.center.x - origin.name.center.x
        translationY = name.center.y - origin.name.center.y
        alpha *= originOpacity
        shadowElevation = 0f
        shape = PartOfCard(inOrigin(card, origin, name), appsCorner / zoom)
        clip = true
    }

    /** The place's card, on the layer of the card this one comes from. Null if it's drawn over that one. */
    fun placeInOrigin(density: Density): RoundRect? {
        if (coversOption) return null
        val origin = origin ?: return null
        val name = name ?: return null
        val place = placeCard ?: return null
        val corner = with(density) { placeCorner.toPx() } / originZoom(origin, name)
        return RoundRect(inOrigin(place, origin, name), CornerRadius(corner))
    }

    private fun originZoom(origin: CardWithPlace, name: NamePlacement): Float = name.fontSize / origin.name.fontSize

    /** From the [area] to the layer of the [origin], placed by [placeOrigin] with the [name] where it is now. */
    private fun inOrigin(rect: Rect, origin: CardWithPlace, name: NamePlacement): Rect {
        val zoom = originZoom(origin, name)
        val fromName = rect.translate(-name.center)
        return Rect(fromName.left / zoom, fromName.top / zoom, fromName.right / zoom, fromName.bottom / zoom)
            .translate(origin.name.center - origin.bounds.topLeft)
    }
}

/** On a chooser's card: a tap on it that isn't for one of its buttons does nothing, instead of closing the chooser as those around it. */
fun Modifier.keepTaps(): Modifier = pointerInput(Unit) { detectTapGestures {} }

/** A rounded rectangle inside a layer, instead of all of it. */
class PartOfCard(private val part: Rect, private val corner: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(part, CornerRadius(with(density) { corner.toPx() })))
}

/** Null if one of the two isn't known yet, unless it's the other that counts. */
private fun lerp(start: NamePlacement?, stop: NamePlacement?, fraction: Float): NamePlacement? = when {
    fraction == 0f -> start
    fraction == 1f -> stop
    start == null || stop == null -> null
    else -> NamePlacement(
        lerp(start.center, stop.center, fraction),
        lerp(start.fontSize, stop.fontSize, fraction),
        lerp(start.width, stop.width, fraction)
    )
}

private fun lerp(start: Rect?, stop: Rect?, fraction: Float): Rect? = when {
    fraction == 0f -> start
    fraction == 1f -> stop
    start == null || stop == null -> null
    else -> androidx.compose.ui.geometry.lerp(start, stop, fraction)
}

/** How much of the part between [start] and [end] is done, when all of it is at [progress]. */
fun progressWithin(progress: Float, start: Float, end: Float): Float = ((progress - start) / (end - start)).coerceIn(0f, 1f)
