package com.github.gbandszxc.yuuka.ui.browser

import android.view.View
import android.webkit.WebView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toComposeRect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.gbandszxc.yuuka.browser.WebImageOrigin
import com.github.gbandszxc.yuuka.browser.WebImagePreview
import com.github.gbandszxc.yuuka.browser.measurePressedImage
import com.github.gbandszxc.yuuka.ui.components.GlassSnapshot
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets

private data class PreviewBounds(val visible: Rect, val content: Rect)

@Composable
internal fun ImagePreviewLayout(
    visible: Boolean,
    view: WebView?,
    origin: WebImageOrigin?,
    preview: WebImagePreview?,
    progress: () -> Float,
    menu: @Composable () -> Unit,
) {
    val result = key(preview) { preview?.result?.collectAsStateWithLifecycle()?.value }
    var exitBounds by remember { mutableStateOf<PreviewBounds?>(null) }
    val source = if (visible && view != null) {
        var measured by remember(view, origin) { mutableStateOf(origin) }
        DisposableEffect(view, origin) {
            val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                view.measurePressedImage { updated ->
                    if (updated != null) measured = updated
                }
            }
            view.addOnLayoutChangeListener(listener)
            onDispose { view.removeOnLayoutChangeListener(listener) }
        }
        val bounds = measured?.let {
            val clip = it.boundsInWindow.toComposeRect()
            PreviewBounds(clip, if (result?.isSuccess == true) it.fullBoundsInWindow.toComposeRect() else clip)
        }
        SideEffect { exitBounds = bounds }
        bounds
    } else exitBounds
    BoxWithConstraints(Modifier.fillMaxSize().yuukaSystemBarCutoutInsets().padding(YuukaSpacing.lg)) {
        val side = maxWidth >= 600.dp && maxWidth > maxHeight
        val menuSize = if (side) Modifier.width((maxWidth * 0.38f).coerceIn(288.dp, 380.dp))
            else Modifier.heightIn(max = maxHeight * 0.56f)
        val panel: @Composable () -> Unit = {
            Box(menuSize.slideFromEdge(side, progress)) { menu() }
        }
        val image: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.fillMaxSize().zIndex(1f), contentAlignment = Alignment.Center) {
                GlassSnapshot(visible, Modifier.expandFromImage(source, progress)) {
                    if (preview != null) ImagePreview(preview, origin, result)
                }
            }
        }
        if (side) {
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                image(Modifier.weight(1f))
                panel()
            }
        } else {
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                image(Modifier.weight(1f))
                panel()
            }
        }
    }
}

@Composable
private fun Modifier.slideFromEdge(side: Boolean, progress: () -> Float): Modifier {
    val window = LocalWindowInfo.current.containerSize
    var position by remember { mutableStateOf(Offset.Zero) }
    return onPlaced { position = it.positionInWindow() }.graphicsLayer {
        val remaining = 1f - progress().coerceIn(0f, 1f)
        translationX = if (side) (window.width - position.x) * remaining else 0f
        translationY = if (side) 0f else (window.height - position.y) * remaining
    }
}

@Composable
private fun Modifier.expandFromImage(source: PreviewBounds?, progress: () -> Float): Modifier {
    var position by remember { mutableStateOf(Offset.Zero) }
    return onPlaced { position = it.positionInWindow() }.drawWithCache {
        val target = Rect(Offset.Zero, size)
        val startClip = source?.visible?.translate(-position) ?: target
        val startContent = source?.content?.translate(-position) ?: target
        val path = Path()
        val radius = 20.dp.toPx()
        onDrawWithContent {
            if (target.isEmpty) return@onDrawWithContent
            val fraction = progress().coerceIn(0f, 1f)
            val frame = lerp(startClip, target, fraction)
            val content = lerp(startContent, target, fraction)
            val scale = maxOf(content.width / size.width, content.height / size.height)
            val offset = content.center - center
            path.reset()
            path.addRoundRect(RoundRect(frame, CornerRadius(minOf(radius, frame.minDimension / 8f))))
            clipPath(path) {
                withTransform({
                    translate(offset.x, offset.y)
                    scale(scale, scale, center)
                }) { this@onDrawWithContent.drawContent() }
            }
        }
    }
}
