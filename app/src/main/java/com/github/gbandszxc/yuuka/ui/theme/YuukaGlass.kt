package com.github.gbandszxc.yuuka.ui.theme

import android.graphics.RuntimeShader
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSimple
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.DropShadowPainter
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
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

private const val OUTER_SHADOW_AGSL = """
uniform float2 uCenter;
uniform float2 uHalfSize;
uniform float uRadius;
uniform float uElevation;
uniform float4 uColor;

half4 main(float2 coord) {
    float2 q = abs(coord - uCenter) - uHalfSize + uRadius;
    float distanceToEdge = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - uRadius;
    float opacity = 1.0 - smoothstep(-1.25, 1.5, distanceToEdge / uElevation);
    float alpha = uColor.a * opacity;
    return half4(uColor.rgb * alpha, alpha);
}
"""

private const val MODAL_BLUR_STEPS = 12
private const val SHADOW_OFFSET = 0.6f
private const val SHADOW_SPREAD = 1.5f

private val Dp.shadowOutset get() = this * (SHADOW_SPREAD + SHADOW_OFFSET)

internal fun Modifier.yuukaGlassLayer(
    elevation: Dp,
    transform: GraphicsLayerScope.(Size) -> Unit,
): Modifier {
    if (elevation <= 0.dp) return graphicsLayer { transform(size) }
    val outset = elevation.shadowOutset
    return layout { measurable, constraints ->
        val pad = outset.roundToPx()
        val layer = measurable.measure(constraints.offset(2 * pad, 2 * pad))
        val width = layer.width - 2 * pad
        val height = layer.height - 2 * pad
        val contentSize = Size(width.toFloat(), height.toFloat())
        layout(width, height) {
            layer.placeWithLayer(-pad, -pad) {
                transform(contentSize)
                if (transformOrigin != TransformOrigin.Center && pad > 0) {
                    transformOrigin = TransformOrigin(
                        (pad + width * transformOrigin.pivotFractionX) / layer.width,
                        (pad + height * transformOrigin.pivotFractionY) / layer.height,
                    )
                }
            }
        }
    }.padding(outset)
}

@Composable
internal fun Modifier.yuukaGlassShadow(shape: Shape, elevation: Dp): Modifier {
    if (elevation <= 0.dp) return this
    val color = LocalYuukaColors.current.shadow
    val shader = remember { runCatching { RuntimeShader(OUTER_SHADOW_AGSL) }.getOrNull() }
    return drawWithCache {
        if (size.minDimension <= 0f) return@drawWithCache onDrawBehind {}
        val outline = shape.createOutline(size, layoutDirection, this)
        val offset = elevation * SHADOW_OFFSET
        val stroke = Stroke(width = elevation.shadowOutset.toPx())
        val ring = outline.insetSimple(-stroke.width / 2f)
        if (shader == null || ring == null) {
            val path = outline.toPath()
            val painter = DropShadowPainter(shape, Shadow(elevation, color, offset = DpOffset(0.dp, offset)))
            return@drawWithCache onDrawBehind {
                clipPath(path, ClipOp.Difference) { with(painter) { draw(size) } }
            }
        }
        val bounds = outline.bounds
        val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 0f
        shader.setFloatUniform("uCenter", bounds.center.x, bounds.center.y + offset.toPx())
        shader.setFloatUniform("uHalfSize", bounds.width / 2f, bounds.height / 2f)
        shader.setFloatUniform("uRadius", radius)
        shader.setFloatUniform("uElevation", elevation.toPx())
        shader.setFloatUniform("uColor", color.red, color.green, color.blue, color.alpha)
        val brush = ShaderBrush(shader)
        onDrawBehind {
            drawOutline(ring, brush, style = stroke)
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
    return this
        .yuukaGlassShadow(shape, shadowElevation)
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
            val rim = if (rimPx > 0f) outline.insetSimple(rimPx * 0.5f) else null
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

private fun Outline.insetSimple(inset: Float): Outline? {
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
