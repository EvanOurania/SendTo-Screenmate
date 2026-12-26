package com.example.receiver

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.floor
import kotlin.math.roundToInt

// The width of a page side by side with others, on a wide screen
private val PAGE_WIDTH = 360.dp
private val PAGE_SPACING = 16.dp
private val CARD_PADDING = 24.dp

/**
 * A shortcut's place chooser (see [PlacePage]): a card like the navigation app chooser, with a page at
 * a time and a swipe to the next one. Side by side, as many as fit, on wide screens. Shown by
 * [PlaceChooser]. [icons]: the places' own (see [PlaceSources.icons]). [fadesIn]: false if its window
 * does already. [picked]: the card once a place is tapped, which [onPick] then moves; without it, it stays as it is.
 */
@Composable
fun PlaceChooserContent(
    title: String,
    pages: List<ShownPage>,
    icons: Map<String, ShortcutIcon>,
    onPick: (Destination) -> Unit,
    onClose: () -> Unit,
    fadesIn: Boolean = true,
    picked: PickedCard? = null,
) {
    val scope = rememberCoroutineScope()
    val pick = { place: Destination, option: PlaceOptionPosition ->
        when {
            picked == null -> onPick(place)
            // Only the first one
            picked.option == null -> {
                picked.option = option
                scope.launch { picked.showPicked() }
                onPick(place)
            }
        }
    }

    // The card fades in when the chooser opens
    val cardAlpha = remember { Animatable(if (fadesIn) 0f else 1f) }
    if (fadesIn) LaunchedEffect(Unit) { cardAlpha.animateTo(1f, tween(durationMillis = 200)) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            )
            .safeDrawingPadding()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        val perScreen = ((maxWidth - CARD_PADDING * 2 + PAGE_SPACING) / (PAGE_WIDTH + PAGE_SPACING)).toInt()
            .coerceIn(1, pages.size.coerceAtLeast(1))
        val cardMaxWidth = if (perScreen == 1) 400.dp else (PAGE_WIDTH + PAGE_SPACING) * perScreen - PAGE_SPACING + CARD_PADDING * 2
        val pagerState = rememberPagerState { pages.size }
        // Each page's height, as measured: the card follows it while swiping
        val pageHeights = remember { mutableStateMapOf<Int, Int>() }
        val hasIndicator = pages.size > perScreen
        val hasTitles = pages.any { it.title.isNotBlank() }
        val titlesAsTabs = hasIndicator && hasTitles

        val cardShape = RoundedCornerShape(CHOOSER_CARD_CORNER)
        val cardColor = MaterialTheme.colorScheme.background
        val availableHeight = constraints.maxHeight
        Surface(
            shape = cardShape,
            color = cardColor,
            modifier = Modifier
                .widthIn(max = cardMaxWidth)
                .onPlaced { picked?.card = it }
                .then(picked?.run { Modifier.drawOption(availableHeight) } ?: Modifier)
                .graphicsLayer {
                    alpha = cardAlpha.value
                    shadowElevation = CARD_SHADOW.toPx()
                    shape = cardShape
                    picked?.run { placeCard() }
                }
                .keepTaps(),
        ) {
            Column(
                modifier = Modifier
                    .then(picked?.run { Modifier.coverRest(cardColor, optionColor = MaterialTheme.colorScheme.primaryContainer) } ?: Modifier)
                    .padding(vertical = CARD_PADDING)
                    .fillMaxWidth()
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = CARD_PADDING).padding(bottom = 8.dp)
                )
                when {
                    titlesAsTabs -> PageTabs(pages, pagerState)
                    hasIndicator -> PageDots(pages.size, perScreen, pagerState)
                }
                HorizontalPager(
                    state = pagerState,
                    pageSize = PagesPerScreen(perScreen),
                    pageSpacing = PAGE_SPACING,
                    verticalAlignment = Alignment.Top,
                    userScrollEnabled = picked?.option == null,
                    // Outside the pager, so that the next page doesn't show cut in the margin
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(top = 8.dp, start = CARD_PADDING, end = CARD_PADDING)
                        .clipToBounds()
                        .layout { measurable, constraints ->
                            // As tall as the pages shown, going from one height to the next as they're swiped,
                            // instead of resizing once the swipe ends
                            val placeable = measurable.measure(constraints)
                            val height = shownHeight(pagerState, pageHeights, perScreen) ?: placeable.height
                            layout(placeable.width, height.coerceIn(constraints.minHeight, placeable.height)) {
                                placeable.place(0, 0)
                            }
                        }
                ) { index ->
                    // Above each page when they aren't tabs; all of them, so that side by side they line up
                    val heading = when {
                        titlesAsTabs || !hasTitles -> null
                        else -> pages[index].title.ifBlank { stringResource(R.string.page_number, index + 1) }
                    }
                    PageContent(
                        pages[index],
                        heading,
                        icons = icons,
                        picked = picked,
                        onPick = pick,
                        modifier = Modifier.onSizeChanged { pageHeights[index] = it.height }
                    )
                }
                TextButton(onClick = onClose, modifier = Modifier.align(Alignment.End).padding(end = 16.dp, top = 8.dp)) {
                    Text(stringResource(R.string.btn_cancel))
                }
            }
        }
    }
}

/**
 * The height of the pages shown, between that of the current ones and that of the next ones as far
 * as the swipe has gone. Null until they're measured.
 */
private fun shownHeight(state: PagerState, heights: Map<Int, Int>, perScreen: Int): Int? {
    val count = state.pageCount
    if (count == 0) return null
    val position = state.currentPage + state.currentPageOffsetFraction
    val first = floor(position).toInt().coerceIn(0, count - 1)
    val fraction = (position - first).coerceIn(0f, 1f)
    fun heightFrom(start: Int): Int? =
        (start until minOf(start + perScreen, count)).maxOfOrNull { heights[it] ?: return null }
    val from = heightFrom(first) ?: return null
    val to = heightFrom((first + 1).coerceAtMost((count - perScreen).coerceAtLeast(0))) ?: from
    return (from + (to - from) * fraction).roundToInt()
}

/** [count] pages side by side, filling the width. */
private class PagesPerScreen(private val count: Int) : PageSize {
    override fun Density.calculateMainAxisPageSize(availableSpace: Int, pageSpacing: Int): Int =
        (availableSpace - (count - 1) * pageSpacing) / count
}

@Composable
private fun PageTabs(pages: List<ShownPage>, pagerState: PagerState) {
    val scope = rememberCoroutineScope()
    PrimaryScrollableTabRow(
        selectedTabIndex = pagerState.currentPage,
        containerColor = Color.Transparent,
        edgePadding = CARD_PADDING,
    ) {
        pages.forEachIndexed { index, page ->
            Tab(
                selected = index == pagerState.currentPage,
                onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                text = { Text(page.title.ifBlank { stringResource(R.string.page_number, index + 1) }, maxLines = 1) }
            )
        }
    }
}

/** The pages shown (more than one side by side) are the highlighted dots. */
@Composable
private fun PageDots(count: Int, perScreen: Int, pagerState: PagerState) {
    val shown = pagerState.currentPage until pagerState.currentPage + perScreen
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        repeat(count) { index ->
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(
                        if (index in shown) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
                    )
            )
        }
    }
}

@Composable
private fun PageContent(
    page: ShownPage,
    heading: String?,
    icons: Map<String, ShortcutIcon>,
    picked: PickedCard?,
    onPick: (Destination, PlaceOptionPosition) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(modifier = modifier.fillMaxWidth(), userScrollEnabled = picked?.option == null) {
        if (heading != null) {
            item { GroupTitle(heading, MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 4.dp)) }
        }
        if (page.isEmpty) {
            item {
                Text(
                    stringResource(R.string.no_places),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp)
                )
            }
        }
        page.sections.filter { it.places.isNotEmpty() }.forEachIndexed { index, section ->
            // A line between sections
            if (index > 0) {
                item { HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp), color = MaterialTheme.colorScheme.outlineVariant) }
            }
            if (section.title.isNotBlank()) {
                item { GroupTitle(section.title, MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = if (index > 0) 0.dp else 4.dp)) }
            }
            items(section.places) { place -> PlaceOption(place, icons[place.url], section, picked, onPick) }
        }
    }
}

@Composable
private fun GroupTitle(text: String, style: TextStyle, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = style,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(bottom = 4.dp, start = 4.dp)
    )
}

/**
 * Like the navigation app chooser's buttons. [icon]: the place's own; without one, it has that of its
 * [section]. The one [picked] has the color of the default navigation app.
 */
@Composable
private fun PlaceOption(
    place: Destination,
    icon: ShortcutIcon?,
    section: ShownSection,
    picked: PickedCard?,
    onPick: (Destination, PlaceOptionPosition) -> Unit,
) {
    val nameStyle = MaterialTheme.typography.titleMedium
    val nameFontSize = with(LocalDensity.current) { nameStyle.fontSize.toPx() }
    val position = remember(nameFontSize) { PlaceOptionPosition(nameFontSize) }
    val highlight = if (picked?.option === position) picked.highlightProgress else 0f
    val colors = MaterialTheme.colorScheme
    // Once picked, the color says it: the ripple, still fading out, would be seen on a card of the same color
    CompositionLocalProvider(LocalRippleConfiguration provides LocalRippleConfiguration.current.takeIf { picked?.option !== position }) {
        Button(
            onClick = { onPick(place, position) },
            modifier = Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(position.bringIntoView)
                .heightIn(min = 64.dp)
                .padding(vertical = 4.dp)
                .onPlaced { position.coordinates = it }
                .then(picked?.run { Modifier.leaveCard(position) } ?: Modifier),
            colors = ButtonDefaults.buttonColors(
                containerColor = lerp(colors.surfaceVariant.copy(alpha = 0.5f), colors.primaryContainer, highlight),
                contentColor = lerp(colors.onSurface, colors.onPrimaryContainer, highlight),
            ),
            shape = RoundedCornerShape(PLACE_OPTION_CORNER)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.graphicsLayer { if (picked?.option === position) alpha = picked.iconOpacity }) {
                    PlaceIcon(icon, fallback = sourceIcon(section.source), fallbackColor = section.iconColor, fallbackSize = 28.dp)
                }
                Spacer(modifier = Modifier.width(16.dp))
                Text(
                    text = place.title.ifBlank { stringResource(untitledLabel(place.url)) },
                    style = nameStyle,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.onPlaced { position.name = it }
                )
            }
        }
    }
}
