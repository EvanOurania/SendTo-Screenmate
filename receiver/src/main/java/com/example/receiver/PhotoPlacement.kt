package com.example.receiver

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.toRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Where the user put a photo in an icon's square (see [ShortcutIcons.render]), whose side is 1. At first
 * it's in the middle and fills it.
 */
data class PhotoPlacement(
    val photoWidth: Int,
    val photoHeight: Int,
    /** The photo's shorter side. */
    val size: Float = 1f,
    /** The photo's middle, from the square's. */
    val x: Float = 0f,
    val y: Float = 0f,
) {
    val width: Float get() = size * photoWidth / min(photoWidth, photoHeight)
    val height: Float get() = size * photoHeight / min(photoWidth, photoHeight)
    val left: Float get() = 0.5f + x - width / 2
    val top: Float get() = 0.5f + y - height / 2

    /** All of the photo in the part that shows, also when it's round. */
    val minSize: Float get() = VISIBLE_PART * 0.7f * min(photoWidth, photoHeight) / max(photoWidth, photoHeight)

    /**
     * Resized by [zoom], with the point [atX], [atY] (from the square's middle) staying where it is, and
     * moved by [dx], [dy]. The photo can't be taken away from the part that shows: a bigger one always
     * covers it, a smaller one is always inside it.
     */
    fun changed(zoom: Float = 1f, atX: Float = 0f, atY: Float = 0f, dx: Float = 0f, dy: Float = 0f): PhotoPlacement {
        val newSize = (size * zoom).coerceIn(minSize, MAX_SIZE)
        val ratio = newSize / size
        val resized = copy(size = newSize)
        val maxX = abs(resized.width - VISIBLE_PART) / 2
        val maxY = abs(resized.height - VISIBLE_PART) / 2
        return resized.copy(
            x = (atX + (x - atX) * ratio + dx).coerceIn(-maxX, maxX),
            y = (atY + (y - atY) * ratio + dy).coerceIn(-maxY, maxY),
        )
    }

    /** The size from 0 (the smallest) to 1 (the biggest), growing evenly to the eye. */
    val zoomLevel: Float get() = ln(size / minSize) / ln(MAX_SIZE / minSize)

    fun withZoomLevel(level: Float): PhotoPlacement = changed(zoom = minSize * (MAX_SIZE / minSize).pow(level) / size)

    /** Draws [photo], also a smaller copy of it, in an icon's square [side] pixels wide. */
    fun draw(canvas: Canvas, photo: Bitmap, side: Float) = canvas.drawBitmap(
        photo,
        null,
        RectF(left * side, top * side, (left + width) * side, (top + height) * side),
        Paint(Paint.FILTER_BITMAP_FLAG)
    )

    companion object {
        /** Of an adaptive icon's square, the launcher shows the middle 72 dp of 108. */
        const val VISIBLE_PART = 72f / 108f
        const val MAX_SIZE = 5f
    }
}

/**
 * Moves and resizes a photo chosen for an icon, in place of the icon picker: with the fingers, or its
 * size also with a slider. [background]: the icon's color, where the photo doesn't reach.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoPlacementScreen(
    photo: Bitmap,
    initial: PhotoPlacement,
    background: Color,
    onDone: (PhotoPlacement) -> Unit,
    onDismiss: () -> Unit,
) {
    var placement by remember { mutableStateOf(initial) }
    BackHandler(onBack = onDismiss)
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.photo_place)) },
                navigationIcon = {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = {
                    TextButton(onClick = { onDone(placement) }) { Text(stringResource(R.string.done)) }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // As big as it fits, also on a wide screen
            Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .aspectRatio(1f)
                        .clipToBounds()
                        .pointerInput(Unit) {
                            detectTransformGestures { centroid, pan, zoom, _ ->
                                val side = size.width.toFloat()
                                placement = placement.changed(
                                    zoom = zoom,
                                    atX = centroid.x / side - 0.5f,
                                    atY = centroid.y / side - 0.5f,
                                    dx = pan.x / side,
                                    dy = pan.y / side,
                                )
                            }
                        }
                ) {
                    drawRect(background)
                    drawIntoCanvas { placement.draw(it.nativeCanvas, photo, size.width) }
                    drawIconShape()
                }
            }
            Text(
                stringResource(R.string.photo_place_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 560.dp).padding(vertical = 16.dp)
            )
            val sizeLabel = stringResource(R.string.photo_size)
            Text(sizeLabel, style = MaterialTheme.typography.labelLarge)
            Slider(
                value = placement.zoomLevel,
                onValueChange = { placement = placement.withZoomLevel(it) },
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth().semantics { contentDescription = sizeLabel }
            )
        }
    }
}

/** Darkens what doesn't show of the icon's square: a lot outside a rounded square, a little outside the circle in it. */
private fun DrawScope.drawIconShape() {
    val side = size.width * PhotoPlacement.VISIBLE_PART
    val visible = Rect(center - Offset(side / 2, side / 2), Size(side, side))
    val roundedSquare = RoundRect(visible, CornerRadius(side * 0.25f))
    drawPath(
        Path().apply {
            fillType = PathFillType.EvenOdd
            addRect(size.toRect())
            addRoundRect(roundedSquare)
        },
        Color.Black.copy(alpha = 0.65f)
    )
    drawPath(
        Path().apply {
            fillType = PathFillType.EvenOdd
            addRoundRect(roundedSquare)
            addOval(visible)
        },
        Color.Black.copy(alpha = 0.35f)
    )
    drawCircle(Color.White, radius = side / 2, style = Stroke(width = 2.dp.toPx()))
}
