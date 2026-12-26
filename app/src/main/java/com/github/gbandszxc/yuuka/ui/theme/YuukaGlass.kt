package com.github.gbandszxc.yuuka.ui.theme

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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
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

private const val MODAL_BLUR_STEPS = 12

@Composable
internal fun Modifier.yuukaCircleShadow(elevation: Dp): Modifier {
    if (elevation <= 0.dp) return this
    val color = LocalYuukaColors.current.shadow
    return drawWithCache {
        val radius = size.minDimension / 2f
        if (radius <= 0f) return@drawWithCache onDrawBehind {}

        val elevationPx = elevation.toPx()
        val offset = (elevationPx * 0.6f).coerceAtMost(radius)
        val spread = elevationPx * 1.5f
        val outerRadius = radius + spread
        val shadow = Brush.radialGradient(
            (radius - offset) / outerRadius to color,
            radius / outerRadius to color.copy(alpha = color.alpha * 0.55f),
            (radius + spread / 2f) / outerRadius to color.copy(alpha = color.alpha * 0.15f),
            1f to color.copy(alpha = 0f),
            center = Offset(size.width / 2f, size.height / 2f + offset),
            radius = outerRadius,
        )
        val ring = Stroke(width = spread + offset)
        onDrawBehind {
            drawCircle(shadow, radius = radius + ring.width / 2f, style = ring)
        }
    }
}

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
    val hardwareShadowColor = colors.shadow.copy(alpha = if (colors.isDark) 1f else 0.76f)
    val shadowModifier = if (shadowElevation > 0.dp) {
        Modifier.graphicsLayer {
            this.shadowElevation = shadowElevation.toPx()
            this.shape = shape
            this.clip = false
            ambientShadowColor = hardwareShadowColor
            spotShadowColor = hardwareShadowColor
        }
    } else {
        Modifier
    }
    return this
        .then(shadowModifier)
        .drawWithCache {
            if (size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}

            val outline = shape.createOutline(size, layoutDirection, this)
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
            val sheenBrush = shader?.let {
                it.setFloatUniform("uSize", size.width, size.height)
                it.setFloatUniform("uIntensity", if (colors.isDark) 0.14f else 0.24f)
                it.setFloatUniform("uDark", if (colors.isDark) 1f else 0f)
                ShaderBrush(it)
            }

            val rimPx = rimWidth.toPx()
            val rim = if (rimPx > 0f) outline.insetRim(rimPx * 0.5f) else null
            val rimClip = if (rimPx > 0f && rim == null) outline.toPath() else null
            val stroke = if (rimPx > 0f) Stroke(if (rimClip == null) rimPx else 2f * rimPx) else null
            onDrawWithContent {
                if (tint.alpha > 0f) {
                    drawOutline(outline, tint)
                    drawOutline(outline, volumetricBrush)
                }
                if (sheenBrush != null) drawOutline(outline, sheenBrush)
                drawContent()
                if (stroke != null && rim != null) {
                    drawOutline(rim, fresnelRim, style = stroke)
                } else if (stroke != null && rimClip != null) {
                    clipPath(rimClip) { drawPath(rimClip, fresnelRim, style = stroke) }
                }
            }
        }
}

private fun Outline.insetRim(inset: Float): Outline? {
    if (bounds.minDimension <= inset * 2f) return null
    val rect = bounds.deflate(inset)
    return when (this) {
        is Outline.Rectangle -> Outline.Rectangle(rect)
        is Outline.Rounded -> {
            if (!roundRect.isSimple) return null
            val radius = (roundRect.topLeftCornerRadius.x - inset).coerceAtLeast(0f)
            Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
        }
        is Outline.Generic -> null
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

@Composable
fun Modifier.yuukaModalBackdropBlur(progress: () -> Float): Modifier {
    val maxRadiusPx = with(LocalDensity.current) { 18.dp.toPx() }
    val effects = remember(maxRadiusPx) {
        Array(MODAL_BLUR_STEPS + 1) { step ->
            val radius = maxRadiusPx * step / MODAL_BLUR_STEPS
            if (step == 0) null else BlurEffect(radius, radius, TileMode.Clamp)
        }
    }
    return graphicsLayer {
        val step = (progress().coerceIn(0f, 1f) * MODAL_BLUR_STEPS).roundToInt()
        renderEffect = effects[step]
    }.graphicsLayer {
        compositingStrategy = if (progress() > 0f) {
            CompositingStrategy.Offscreen
        } else CompositingStrategy.Auto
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
