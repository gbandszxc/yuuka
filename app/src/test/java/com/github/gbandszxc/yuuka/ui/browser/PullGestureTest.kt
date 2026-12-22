package com.github.gbandszxc.yuuka.ui.browser

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PullGestureTest {
    private fun gesture() = PullGesture(startX = 10f, startY = 100f, slop = 8f, threshold = 56f)

    @Test
    fun holdingPastThresholdAndReversingTracksTheFingerUntilRelease() {
        val pull = gesture()
        assertEquals(0.5f, pull.move(10f, 128f, longPressed = false))
        assertEquals(1f, pull.move(10f, 156f, longPressed = false))
        assertEquals(1.5f, pull.move(10f, 184f, longPressed = true))
        assertEquals(0.25f, pull.move(10f, 114f, longPressed = true))
        assertEquals(0f, pull.move(10f, 91f, longPressed = true))
        assertEquals(1f, pull.move(10f, 156f, longPressed = true))
        assertTrue(pull.release(10f, 156f))
        assertFalse(pull.release(10f, 156f))
    }

    @Test
    fun onlyTheReleasePositionCanCommitADrag() {
        val pull = gesture()
        pull.move(10f, 212f, longPressed = false)
        assertFalse(pull.release(10f, 155f))
        assertNull(pull.move(10f, 220f, longPressed = false))
        assertFalse(gesture().release(10f, 212f))
    }

    @Test
    fun otherGesturesCannotBecomePullsAfterChangingDirection() {
        for (pull in listOf(
            gesture().apply { move(100f, 112f, longPressed = false) },
            gesture().apply { move(10f, 65f, longPressed = false) },
            gesture().apply { move(10f, 170f, longPressed = true) },
        )) {
            assertNull(pull.move(10f, 212f, longPressed = false))
            assertFalse(pull.release(10f, 212f))
        }
    }
}
