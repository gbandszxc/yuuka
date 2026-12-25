package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.WebImageOrigin
import com.github.gbandszxc.yuuka.browser.WebImagePreview
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlin.math.roundToInt

private fun Modifier.consumePreviewTaps() = pointerInput(Unit) { detectTapGestures(onTap = {}) }

@Composable
internal fun ImagePreview(preview: WebImagePreview, origin: WebImageOrigin?) {
    val colors = LocalYuukaColors.current
    val result by key(preview) { preview.result.collectAsStateWithLifecycle() }
    val drawable = result?.getOrNull()
    when {
        drawable != null -> PreviewDrawable(drawable)
        origin?.thumbnail != null -> Image(
            bitmap = origin.thumbnail.asImageBitmap(),
            contentDescription = stringResource(R.string.image_clip_label),
            contentScale = ContentScale.Fit,
            modifier = Modifier.aspectRatio(origin.aspectRatio).wrapContentSize()
                .aspectRatio(origin.thumbnail.width.toFloat() / origin.thumbnail.height)
                .clip(YuukaShapes.card).consumePreviewTaps(),
        )
        result == null -> CircularProgressIndicator(Modifier.size(32.dp), color = colors.accent, strokeWidth = 3.dp)
        else -> Row(
            Modifier.clip(YuukaShapes.pill).background(colors.glassStrong)
                .clickable(role = Role.Button, onClick = preview::retry).padding(YuukaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Text(stringResource(R.string.ctx_preview_failed), style = YuukaType.label, color = colors.textPrimary)
            Text(stringResource(R.string.common_retry), style = YuukaType.label, color = colors.accent)
        }
    }
}

@Composable
private fun PreviewDrawable(drawable: Drawable) {
    if (drawable is AnimatedImageDrawable) {
        LifecycleResumeEffect(drawable) {
            drawable.start()
            onPauseOrDispose { drawable.stop() }
        }
    }
    Canvas(
        Modifier.aspectRatio(drawable.intrinsicWidth.toFloat() / drawable.intrinsicHeight)
            .consumePreviewTaps(),
        contentDescription = stringResource(R.string.image_clip_label),
    ) {
        drawable.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        drawIntoCanvas { drawable.draw(it.nativeCanvas) }
    }
}
