package com.github.gbandszxc.yuuka.ui.browser

import kotlin.math.abs

internal class PullGesture(
    private val startX: Float,
    private val startY: Float,
    private val slop: Float,
    private val threshold: Float,
) {
    private enum class Phase { Pending, Dragging, Ended }

    private var phase = Phase.Pending
    val ended get() = phase == Phase.Ended
    val dragging get() = phase == Phase.Dragging

    fun move(x: Float, y: Float, longPressed: Boolean): Float? {
        if (ended) return null
        val dx = x - startX
        val dy = y - startY
        if (!dragging) {
            if (longPressed) {
                phase = Phase.Ended
                return null
            }
            if (dx * dx + dy * dy <= slop * slop) return null
            if (fraction(dx, dy) == 0f) {
                phase = Phase.Ended
                return null
            }
            phase = Phase.Dragging
        }
        return fraction(dx, dy)
    }

    fun release(x: Float, y: Float): Boolean {
        val commit = dragging && fraction(x - startX, y - startY) >= 1f
        phase = Phase.Ended
        return commit
    }

    private fun fraction(dx: Float, dy: Float) = if (dy > abs(dx) * 1.5f) dy / threshold else 0f
}
