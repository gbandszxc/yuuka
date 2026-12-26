package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.dp

internal data class TabCardOrigin(
    val tabId: String,
    val bounds: Rect,
    val progress: Float,
    val backdrop: Bitmap?,
)

internal fun Modifier.recordTabContent(layer: GraphicsLayer?, revealChrome: () -> Boolean = { false }): Modifier {
    if (layer == null) return this
    return drawWithContent {
        layer.record { this@drawWithContent.drawContent() }
        if (revealChrome()) drawLayer(layer)
    }
}

@Composable
internal fun ExpandingTabCard(
    origin: TabCardOrigin,
    workspace: Rect,
    destination: Rect,
    layer: GraphicsLayer,
    remaining: () -> Float,
) {
    Spacer(
        Modifier.fillMaxSize().graphicsLayer {
            if (workspace == destination) alpha = (remaining() / 0.10f).coerceIn(0f, 1f)
        }.drawBehind {
            val t = (remaining() / origin.progress.coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            val fraction = t * (1.65f - 0.65f * t) * (t / 0.12f).coerceAtMost(1f)
            if (layer.size.width <= 0 || layer.size.height <= 0 || destination.isEmpty) return@drawBehind
            val bounds = lerp(destination, origin.bounds, fraction).translate(-workspace.topLeft)
            val scale = maxOf(bounds.width / layer.size.width, bounds.height / layer.size.height)
            val left = bounds.center.x - layer.size.width * scale / 2f
            val outline = Path().apply { addRoundRect(RoundRect(bounds, CornerRadius(14.dp.toPx() * fraction))) }
            clipPath(outline) {
                withTransform({
                    translate(left, bounds.top)
                    scale(scale, scale, Offset.Zero)
                }) {
                    drawLayer(layer)
                }
            }
        },
    )
}
