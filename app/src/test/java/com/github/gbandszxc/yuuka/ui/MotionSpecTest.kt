package com.github.gbandszxc.yuuka.ui

import androidx.compose.animation.core.SnapSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.ui.components.computeAnchoredSheetTransform
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Test

class MotionSpecTest {
    @Test
    fun anchoredSheetTransformIsSymmetricAndStaysOpaqueThroughCollapseMidpoint() {
        val collapsed = computeAnchoredSheetTransform(progress = 0f, collapsedScale = 0.62f)
        val midpoint = computeAnchoredSheetTransform(progress = 0.5f, collapsedScale = 0.62f)
        val expanded = computeAnchoredSheetTransform(progress = 1f, collapsedScale = 0.62f)
        val overshoot = computeAnchoredSheetTransform(progress = 1.02f, collapsedScale = 0.62f)

        assertEquals(0.62f, collapsed.scale, 0.0001f)
        assertEquals(0f, collapsed.alpha, 0.0001f)
        assertEquals(0f, collapsed.scrimAlphaFactor, 0.0001f)
        assertEquals(1f, collapsed.offsetFactor, 0.0001f)

        assertEquals(1f, midpoint.alpha, 0.0001f)
        assertEquals(0.81f, midpoint.scale, 0.0001f)
        assertEquals(0.5f, midpoint.scrimAlphaFactor, 0.0001f)
        assertEquals(0.5f, midpoint.offsetFactor, 0.0001f)

        assertEquals(1f, expanded.scale, 0.0001f)
        assertEquals(1f, expanded.alpha, 0.0001f)
        assertEquals(1f, expanded.scrimAlphaFactor, 0.0001f)
        assertEquals(0f, expanded.offsetFactor, 0.0001f)

        assertEquals(1f, overshoot.alpha, 0.0001f)
        assertEquals(1f, overshoot.scrimAlphaFactor, 0.0001f)

        val samples = (0..20).map { computeAnchoredSheetTransform(it / 20f, collapsedScale = 0.62f) }
        for (index in 1..samples.lastIndex) {
            assertTrue(samples[index].scale >= samples[index - 1].scale)
            assertTrue(samples[index].alpha >= samples[index - 1].alpha)
            assertTrue(samples[index].scrimAlphaFactor >= samples[index - 1].scrimAlphaFactor)
            assertTrue(samples[index].offsetFactor <= samples[index - 1].offsetFactor)
        }
    }

    @Test
    fun routeLayerTransformEnforcesSettingsPushPopAndMenuInverseContract() {
        val settingsUpperStart = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Settings, 0f)
        val settingsUpperMid = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Settings, 0.5f)
        val settingsUpperEnd = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Settings, 1f)
        assertEquals(0f, settingsUpperStart.translationXFraction, 0.0001f)
        assertFalse(settingsUpperStart.elevateUpper)
        assertEquals(0.5f, settingsUpperMid.translationXFraction, 0.0001f)
        assertEquals(1f, settingsUpperMid.alpha, 0.0001f)
        assertTrue(settingsUpperMid.elevateUpper)
        assertEquals(1f, settingsUpperEnd.translationXFraction, 0.0001f)
        assertFalse(settingsUpperEnd.elevateUpper)

        val settingsLowerStart = computeRouteLayerTransform(RouteLayerRole.Lower, RouteTransitionStyle.Settings, 0f)
        val settingsLowerEnd = computeRouteLayerTransform(RouteLayerRole.Lower, RouteTransitionStyle.Settings, 1f)
        assertEquals(-0.24f, settingsLowerStart.translationXFraction, 0.0001f)
        assertEquals(0.14f, settingsLowerStart.lowerScrimAlpha, 0.0001f)
        assertEquals(0f, settingsLowerEnd.translationXFraction, 0.0001f)
        assertEquals(0f, settingsLowerEnd.lowerScrimAlpha, 0.0001f)

        val menuUpperStart = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Menu, 0f)
        val menuUpperMid = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Menu, 0.5f)
        val menuUpperEnd = computeRouteLayerTransform(RouteLayerRole.Upper, RouteTransitionStyle.Menu, 1f)
        assertEquals(0f, menuUpperStart.translationXFraction, 0.0001f)
        assertEquals(1f, menuUpperStart.scale, 0.0001f)
        assertEquals(1f, menuUpperStart.alpha, 0.0001f)
        assertEquals(0.36f, menuUpperMid.translationXFraction, 0.0001f)
        assertEquals(0.97f, menuUpperMid.scale, 0.0001f)
        assertEquals(0.75f, menuUpperMid.alpha, 0.0001f)
        assertEquals(0.72f, menuUpperEnd.translationXFraction, 0.0001f)
        assertEquals(0.94f, menuUpperEnd.scale, 0.0001f)
        assertEquals(0f, menuUpperEnd.alpha, 0.0001f)
    }

    @Test
    fun motionSpecHonorsDisabledSystemAnimationsAndNonBouncyPageCollapseSprings() {
        val disabled = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = false)
        assertIs<SnapSpec<Float>>(disabled.pageSlideSpring<Float>())
        assertIs<SnapSpec<Float>>(disabled.sheetExpandSpring())
        assertIs<SnapSpec<Float>>(disabled.sheetCollapseSpring())

        val snappy = YuukaMotionSpec(MotionSpeedPreset.Snappy, systemAnimationsEnabled = true)
        val balanced = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true)
        val gentle = YuukaMotionSpec(MotionSpeedPreset.Gentle, systemAnimationsEnabled = true)

        val pageSpring = assertIs<SpringSpec<Float>>(balanced.pageSlideSpring<Float>())
        val collapseSpring = assertIs<SpringSpec<Float>>(balanced.sheetCollapseSpring())
        assertEquals(Spring.DampingRatioNoBouncy, pageSpring.dampingRatio, 0.0001f)
        assertEquals(Spring.DampingRatioNoBouncy, collapseSpring.dampingRatio, 0.0001f)

        val snappyStiffness = assertIs<SpringSpec<Float>>(snappy.pageSlideSpring<Float>()).stiffness
        val balancedStiffness = pageSpring.stiffness
        val gentleStiffness = assertIs<SpringSpec<Float>>(gentle.pageSlideSpring<Float>()).stiffness
        assertTrue(snappyStiffness > balancedStiffness)
        assertTrue(balancedStiffness > gentleStiffness)
    }
}
