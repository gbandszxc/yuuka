package com.github.gbandszxc.yuuka.ui.theme

import android.graphics.BlurMaskFilter
import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private const val OPTICAL_SHEEN_AGSL = """
uniform float2 uSize;
uniform float uIntensity;
uniform float uDark;

half4 main(float2 coord) {
    float2 uv = coord / max(uSize, float2(1.0));
    float diag = (uv.x * 0.42 + uv.y * 0.58);
    float band = smoothstep(0.0, 0.24, 1.0 - diag) * 0.65;
    float edgeGlow = pow(1.0 - uv.y, 3.0) * 0.45;
    float rim = (band + edgeGlow) * uIntensity;
    half3 tint = mix(half3(1.0, 1.0, 1.0), half3(0.76, 0.88, 1.0), uDark * 0.55);
    return half4(tint * rim, rim);
}
"""

@Composable
fun Modifier.yuukaLiquidGlass(
    shape: Shape,
    tint: Color = LocalYuukaColors.current.glassTint,
    rimWidth: Dp = 0.85.dp,
    shadowElevation: Dp = 12.dp,
    opticalSheen: Boolean = false,
): Modifier {
    val colors = LocalYuukaColors.current
    val shader = remember(opticalSheen) {
        if (opticalSheen) runCatching { RuntimeShader(OPTICAL_SHEEN_AGSL) }.getOrNull() else null
    }
    return this.drawWithCache {
        if (size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}

        val outlinePath = shape.createOutline(size, layoutDirection, this).toPath()
        val volumetricBrush = Brush.verticalGradient(
            0f to colors.volumetricTop,
            0.48f to Color.Transparent,
            1f to colors.volumetricBottom,
        )
        val fresnelRim = Brush.linearGradient(
            0f to colors.rimTopLeft,
            0.45f to colors.rimMid,
            1f to colors.rimBottomRight,
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        val rimStroke = if (rimWidth > 0.dp) Stroke(width = 2f * rimWidth.toPx()) else null
        val shadowPaint = if (shadowElevation > 0.dp) {
            createOuterBlurPaint(colors.shadow, blurRadiusPx = shadowElevation.toPx())
        } else {
            null
        }
        val shadowOffsetY = (shadowElevation.toPx() * 0.35f).coerceAtLeast(1f)
        val sheenBrush = shader?.let {
            it.setFloatUniform("uSize", size.width, size.height)
            it.setFloatUniform("uIntensity", if (colors.isDark) 0.14f else 0.24f)
            it.setFloatUniform("uDark", if (colors.isDark) 1f else 0f)
            ShaderBrush(it)
        }

        onDrawWithContent {
            if (shadowPaint != null) {
                drawOuterShadow(outlinePath, shadowPaint, offsetY = shadowOffsetY)
            }
            if (tint.alpha > 0f) {
                drawPath(outlinePath, color = tint)
                drawPath(outlinePath, brush = volumetricBrush)
            }
            if (sheenBrush != null) {
                drawPath(outlinePath, brush = sheenBrush)
            }
            drawContent()
            if (rimStroke != null) {
                clipPath(outlinePath) {
                    drawPath(outlinePath, brush = fresnelRim, style = rimStroke)
                }
            }
        }
    }
}

@Composable
fun Modifier.yuukaCanvasBackdrop(): Modifier {
    val colors = LocalYuukaColors.current
    return this.drawWithCache {
        val span = maxOf(size.width, size.height)
        if (span <= 0f) return@drawWithCache onDrawBehind {}
        val primaryGlow = Brush.radialGradient(
            colors = listOf(colors.backdropGlowPrimary, Color.Transparent),
            center = Offset(size.width * 0.16f, -size.height * 0.06f),
            radius = span * 0.78f,
        )
        val secondaryGlow = Brush.radialGradient(
            colors = listOf(colors.backdropGlowSecondary, Color.Transparent),
            center = Offset(size.width * 0.9f, size.height * 1.04f),
            radius = span * 0.72f,
        )
        onDrawBehind {
            drawRect(colors.canvas)
            drawRect(primaryGlow)
            drawRect(secondaryGlow)
        }
    }
}

fun Modifier.yuukaModalBackdropBlur(progress: () -> Float): Modifier =
    this.graphicsLayer {
        val p = progress().coerceIn(0f, 1f)
        val quantized = (p * 12f).roundToInt() / 12f
        val radiusPx = 18.dp.toPx() * quantized
        renderEffect = if (radiusPx > 0.5f) {
            BlurEffect(radiusPx, radiusPx, TileMode.Clamp)
        } else {
            null
        }
    }

@Composable
fun Modifier.yuukaTopSystemInsets(): Modifier =
    windowInsetsPadding(
        WindowInsets.statusBars
            .union(WindowInsets.displayCutout)
            .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
    )

@Composable
fun Modifier.yuukaBottomSystemInsets(): Modifier =
    windowInsetsPadding(
        WindowInsets.navigationBars.union(
            WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal),
        ),
    )

@Composable
fun Modifier.yuukaBrowserInsets(topOnly: Boolean = false): Modifier {
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Vertical))
    return windowInsetsPadding(if (topOnly) bars.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal) else bars)
}

@Composable
fun Modifier.yuukaSystemBarCutoutInsets(): Modifier =
    windowInsetsPadding(WindowInsets.systemBars.union(WindowInsets.displayCutout))

private fun Outline.toPath(): Path = when (this) {
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Generic -> path
}

private fun createOuterBlurPaint(color: Color, blurRadiusPx: Float): AndroidPaint =
    AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
        this.color = color.toArgb()
        if (blurRadiusPx > 0.5f) {
            maskFilter = BlurMaskFilter(blurRadiusPx, BlurMaskFilter.Blur.NORMAL)
        }
    }

private fun DrawScope.drawOuterShadow(
    outlinePath: Path,
    paint: AndroidPaint,
    offsetY: Float,
) {
    clipPath(outlinePath, clipOp = ClipOp.Difference) {
        drawIntoCanvas { canvas ->
            canvas.nativeCanvas.save()
            canvas.nativeCanvas.translate(0f, offsetY)
            canvas.nativeCanvas.drawPath(outlinePath.asAndroidPath(), paint)
            canvas.nativeCanvas.restore()
        }
    }
}
