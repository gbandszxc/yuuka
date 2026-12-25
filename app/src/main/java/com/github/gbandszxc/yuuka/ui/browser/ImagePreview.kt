package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import android.webkit.WebView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.WebImageOrigin
import com.github.gbandszxc.yuuka.browser.imagePreviewBytes
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.nio.ByteBuffer
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun ImagePreview(view: WebView, source: String, origin: WebImageOrigin?, open: () -> Unit) {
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
    val drawable = result?.getOrNull()
    when {
        drawable != null -> PreviewDrawable(drawable, open)
        origin?.thumbnail != null -> Image(
            bitmap = origin.thumbnail.asImageBitmap(),
            contentDescription = stringResource(R.string.image_clip_label),
            contentScale = ContentScale.Fit,
            modifier = Modifier.aspectRatio(origin.aspectRatio).wrapContentSize()
                .aspectRatio(origin.thumbnail.width.toFloat() / origin.thumbnail.height)
                .clip(YuukaShapes.card).clickable(role = Role.Button, onClick = open),
        )
        result == null -> CircularProgressIndicator(Modifier.size(32.dp), color = colors.accent, strokeWidth = 3.dp)
        else -> Row(
            Modifier.clip(YuukaShapes.pill).background(colors.glassStrong)
                .clickable(role = Role.Button) { attempt++ }.padding(YuukaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Text(stringResource(R.string.ctx_preview_failed), style = YuukaType.label, color = colors.textPrimary)
            Text(stringResource(R.string.common_retry), style = YuukaType.label, color = colors.accent)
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
            .clickable(role = Role.Button, onClickLabel = label, onClick = open),
        contentDescription = stringResource(R.string.image_clip_label),
    ) {
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }
}
