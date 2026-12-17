package com.github.gbandszxc.yuuka.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke

@Composable
fun YuukaLogo(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val unit = minOf(w, h)

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x4038BDF8), Color(0x162563EB), Color.Transparent),
                center = Offset(cx, cy),
                radius = unit * 0.52f,
            ),
            radius = unit * 0.52f,
            center = Offset(cx, cy),
        )

        val outerRadius = unit * 0.38f
        val outerStroke = Stroke(width = unit * 0.055f, cap = StrokeCap.Round)
        val outerBrush = Brush.linearGradient(
            colors = listOf(Color(0xFF7DD3FC), Color(0xFF38BDF8), Color(0xFF2563EB)),
            start = Offset(cx - outerRadius, cy - outerRadius),
            end = Offset(cx + outerRadius, cy + outerRadius),
        )
        drawArc(
            brush = outerBrush,
            startAngle = -72f,
            sweepAngle = 148f,
            useCenter = false,
            style = outerStroke,
            topLeft = Offset(cx - outerRadius, cy - outerRadius),
            size = androidx.compose.ui.geometry.Size(outerRadius * 2f, outerRadius * 2f),
        )
        drawArc(
            brush = outerBrush,
            startAngle = 98f,
            sweepAngle = 166f,
            useCenter = false,
            style = outerStroke,
            topLeft = Offset(cx - outerRadius, cy - outerRadius),
            size = androidx.compose.ui.geometry.Size(outerRadius * 2f, outerRadius * 2f),
        )

        drawCircle(
            color = Color(0xFFD6EEFF),
            radius = unit * 0.27f,
            center = Offset(cx, cy),
            style = Stroke(width = unit * 0.024f),
        )

        val prismHalfW = unit * 0.125f
        val prismHalfH = unit * 0.22f
        val prismPath = Path().apply {
            moveTo(cx, cy - prismHalfH)
            lineTo(cx + prismHalfW, cy)
            lineTo(cx, cy + prismHalfH)
            lineTo(cx - prismHalfW, cy)
            close()
        }
        drawPath(
            path = prismPath,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFF0F9FF), Color(0xFF7DD3FC), Color(0xFF2563EB)),
                start = Offset(cx - prismHalfW, cy - prismHalfH),
                end = Offset(cx + prismHalfW, cy + prismHalfH),
            ),
        )

        val innerPrismPath = Path().apply {
            moveTo(cx, cy - prismHalfH * 0.62f)
            lineTo(cx + prismHalfW * 0.56f, cy)
            lineTo(cx, cy + prismHalfH * 0.62f)
            lineTo(cx - prismHalfW * 0.56f, cy)
            close()
        }
        drawPath(innerPrismPath, color = Color(0x520F172A))

        drawCircle(
            color = Color(0xFFF0F9FF),
            radius = unit * 0.044f,
            center = Offset(cx, cy),
        )

        val nodeSize = unit * 0.042f
        fun drawDiamond(dx: Float, dy: Float, color: Color) {
            val d = Path().apply {
                moveTo(dx, dy - nodeSize)
                lineTo(dx + nodeSize, dy)
                lineTo(dx, dy + nodeSize)
                lineTo(dx - nodeSize, dy)
                close()
            }
            drawPath(d, color = color)
        }
        drawDiamond(cx + unit * 0.28f, cy - unit * 0.28f, Color(0xFFE0F2FE))
        drawDiamond(cx - unit * 0.28f, cy + unit * 0.28f, Color(0xFF7DD3FC))
    }
}
