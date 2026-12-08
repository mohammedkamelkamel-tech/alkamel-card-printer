package com.alkamel.cardprinter.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.alkamel.cardprinter.ui.theme.AlkamelTheme
import kotlin.math.roundToInt

internal const val A4_MIN_ZOOM = 1f
internal const val A4_MAX_ZOOM = 5f
internal const val A4_ZOOM_STEP = 0.6f

/**
 * Clamps pan offsets strictly within the zoomed viewport boundaries so the A4 page
 * never drifts off-screen while zooming or panning.
 */
internal fun clampPanOffset(
    offsetX: Float,
    offsetY: Float,
    scale: Float,
    viewportW: Float,
    viewportH: Float
): Pair<Float, Float> {
    if (!scale.isFinite() || scale <= 1f || viewportW <= 0f || viewportH <= 0f) {
        return 0f to 0f
    }
    val maxX = ((viewportW * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val maxY = ((viewportH * (scale - 1f)) / 2f).coerceAtLeast(0f)
    val clampedX = if (offsetX.isFinite()) offsetX.coerceIn(-maxX, maxX) else 0f
    val clampedY = if (offsetY.isFinite()) offsetY.coerceIn(-maxY, maxY) else 0f
    return clampedX to clampedY
}

/**
 * Interactive Zoom & Pan A4 Sheet viewer with:
 * - Pinch-to-Zoom (100%..500%) & smooth 2D pan/drag
 * - Double-tap quick zoom toggle (100% <-> 280%)
 * - Explicit Zoom In / Zoom Out / Reset buttons & live zoom percentage indicator
 */
@Composable
fun ZoomableA4PreviewPane(
    bitmap: Bitmap?,
    isLoading: Boolean,
    contentDescription: String,
    modifier: Modifier = Modifier,
    emptyText: String = "لا توجد معاينة متاحة حالياً."
) {
    val ext = AlkamelTheme.extendedColors
    var scale by remember(bitmap) { mutableFloatStateOf(A4_MIN_ZOOM) }
    var offset by remember(bitmap) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    fun applyZoom(targetScale: Float) {
        val nextScale = targetScale.coerceIn(A4_MIN_ZOOM, A4_MAX_ZOOM)
        val (cx, cy) = clampPanOffset(
            offsetX = offset.x,
            offsetY = offset.y,
            scale = nextScale,
            viewportW = viewportSize.width.toFloat(),
            viewportH = viewportSize.height.toFloat()
        )
        scale = nextScale
        offset = if (nextScale <= 1.01f) Offset.Zero else Offset(cx, cy)
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Zoom Toolbar: Zoom Out / Percentage / Zoom In / Reset + Hint
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FilledTonalIconButton(
                        onClick = { applyZoom(scale - A4_ZOOM_STEP) },
                        enabled = bitmap != null && scale > A4_MIN_ZOOM + 0.01f,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomOut,
                            contentDescription = "تصغير",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "${(scale * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.ExtraBold,
                        color = ext.royalActionBlue,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    FilledTonalIconButton(
                        onClick = { applyZoom(scale + A4_ZOOM_STEP) },
                        enabled = bitmap != null && scale < A4_MAX_ZOOM - 0.01f,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ZoomIn,
                            contentDescription = "تكبير",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Text(
                    text = if (scale > 1.05f) "اسحب للتحريك" else "قرّب بإصبعين أو انقر مرتين",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )

                TextButton(
                    onClick = {
                        scale = A4_MIN_ZOOM
                        offset = Offset.Zero
                    },
                    enabled = scale > 1.01f || offset != Offset.Zero,
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text("إعادة", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Interactive Zoom & Pan Canvas Viewport
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(10.dp))
                .border(1.5.dp, Color(0xFFCBD5E1), RoundedCornerShape(10.dp))
                .background(Color.White)
                .clipToBounds()
                .onSizeChanged { viewportSize = it }
                .pointerInput(bitmap) {
                    if (bitmap == null) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = { tapOffset ->
                            if (scale > 1.25f) {
                                scale = A4_MIN_ZOOM
                                offset = Offset.Zero
                            } else {
                                val targetScale = 2.8f
                                val centerX = size.width / 2f
                                val centerY = size.height / 2f
                                val desiredX = (centerX - tapOffset.x) * (targetScale - 1f)
                                val desiredY = (centerY - tapOffset.y) * (targetScale - 1f)
                                val (cx, cy) = clampPanOffset(
                                    offsetX = desiredX,
                                    offsetY = desiredY,
                                    scale = targetScale,
                                    viewportW = size.width.toFloat(),
                                    viewportH = size.height.toFloat()
                                )
                                scale = targetScale
                                offset = Offset(cx, cy)
                            }
                        }
                    )
                }
                .pointerInput(bitmap) {
                    if (bitmap == null) return@pointerInput
                    detectTransformGestures { _, pan, zoom, _ ->
                        val nextScale = (scale * zoom).coerceIn(A4_MIN_ZOOM, A4_MAX_ZOOM)
                        val proposedX = if (nextScale > 1.01f) offset.x + pan.x else 0f
                        val proposedY = if (nextScale > 1.01f) offset.y + pan.y else 0f
                        val (cx, cy) = clampPanOffset(
                            offsetX = proposedX,
                            offsetY = proposedY,
                            scale = nextScale,
                            viewportW = size.width.toFloat(),
                            viewportH = size.height.toFloat()
                        )
                        scale = nextScale
                        offset = if (nextScale <= 1.01f) Offset.Zero else Offset(cx, cy)
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                isLoading && bitmap == null -> {
                    CircularProgressIndicator(color = ext.royalActionBlue)
                }
                bitmap == null -> {
                    Text(
                        text = emptyText,
                        color = Color(0xFF475569),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                else -> {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }
        }
    }
}
