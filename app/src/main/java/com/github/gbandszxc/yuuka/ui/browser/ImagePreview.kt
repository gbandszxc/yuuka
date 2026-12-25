package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.imagePreviewBytes
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaSystemBarCutoutInsets
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ImagePreviewLayout(view: WebView, source: String, open: () -> Unit, menu: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().yuukaSystemBarCutoutInsets().padding(YuukaSpacing.lg)) {
        if (maxWidth >= 600.dp && maxWidth > maxHeight) {
            val menuWidth = (maxWidth * 0.38f).coerceIn(288.dp, 380.dp)
            Row(
                Modifier.fillMaxSize(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ImagePreview(view, source, open, Modifier.weight(1f))
                Box(Modifier.width(menuWidth)) { menu() }
            }
        } else {
            val maxMenuHeight = maxHeight * 0.56f
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(YuukaSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ImagePreview(view, source, open, Modifier.weight(1f))
                Box(Modifier.heightIn(max = maxMenuHeight)) { menu() }
            }
        }
    }
}

@Composable
private fun ImagePreview(view: WebView, source: String, open: () -> Unit, modifier: Modifier) {
    val colors = LocalYuukaColors.current
    val window = LocalWindowInfo.current.containerSize
    val maxEdge = maxOf(window.width, window.height).coerceIn(720, 2560)
    var attempt by remember(view, source) { mutableIntStateOf(0) }
    val result by key(view, source, attempt) {
        produceState<Result<Drawable>?>(null, maxEdge) {
            value = try {
                val bytes = view.imagePreviewBytes(source)
                Result.success(withContext(Dispatchers.Default) { decodePreview(bytes, maxEdge) })
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Result.failure(error)
            }
        }
    }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val drawable = result?.getOrNull()
        when {
            drawable != null -> PreviewDrawable(drawable, open)
            result == null -> CircularProgressIndicator(Modifier.size(32.dp), color = colors.accent, strokeWidth = 3.dp)
            else -> Row(
                Modifier.clip(YuukaShapes.pill).background(colors.glassStrong)
                    .clickable(role = Role.Button) { attempt++ }.padding(horizontal = YuukaSpacing.lg, vertical = YuukaSpacing.lg),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
            ) {
                Text(stringResource(R.string.ctx_preview_failed), style = YuukaType.label, color = colors.textPrimary)
                Text(stringResource(R.string.common_retry), style = YuukaType.label, color = colors.accent)
            }
        }
    }
}

private fun decodePreview(bytes: ByteArray, maxEdge: Int): Drawable =
    ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(bytes))) { decoder, info, _ ->
        val width = info.size.width
        val height = info.size.height
        val scale = maxEdge.toFloat() / maxOf(width, height)
        if (scale < 1f) {
            decoder.setTargetSize((width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1))
        }
    }

@Composable
private fun PreviewDrawable(drawable: Drawable, open: () -> Unit) {
    if (drawable is AnimatedImageDrawable) {
        LifecycleResumeEffect(drawable) {
            drawable.start()
            onPauseOrDispose { drawable.stop() }
        }
    }
    val label = stringResource(R.string.ctx_view_image)
    Canvas(
        Modifier.aspectRatio(drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight)
            .clip(YuukaShapes.card)
            .clickable(role = Role.Button, onClickLabel = label, onClick = open),
        contentDescription = stringResource(R.string.image_clip_label),
    ) {
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }
}
