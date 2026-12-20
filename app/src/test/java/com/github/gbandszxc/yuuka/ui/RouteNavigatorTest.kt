package com.github.gbandszxc.yuuka.ui

import androidx.activity.BackEventCompat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.saveable.SaveableStateHolder
import com.github.gbandszxc.yuuka.data.repository.MotionSpeedPreset
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import kotlin.coroutines.CoroutineContext
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Test

private class ManualDispatcher : CoroutineDispatcher() {
    private val queue = ArrayDeque<Runnable>()

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        queue.addLast(block)
    }

    fun drain() {
        while (queue.isNotEmpty()) {
            queue.removeFirst().run()
        }
    }
}

private class ManualFrameClock : MonotonicFrameClock {
    private var frameTimeNanos = 0L
    private val waiters = mutableListOf<(Long) -> Unit>()

    override suspend fun <R> withFrameNanos(onFrame: (frameTimeNanos: Long) -> R): R =
        suspendCancellableCoroutine { continuation ->
            val callback: (Long) -> Unit = { nanos ->
                if (continuation.isActive) {
                    continuation.resumeWith(runCatching { onFrame(nanos) })
                }
            }
            waiters += callback
            continuation.invokeOnCancellation {
                waiters.remove(callback)
            }
        }

    fun stepFrame(dispatcher: ManualDispatcher, stepMillis: Long = 16L) {
        frameTimeNanos += stepMillis * 1_000_000L
        val pending = waiters.toList()
        waiters.clear()
        pending.forEach { it(frameTimeNanos) }
        dispatcher.drain()
    }

    fun advanceUntilIdle(dispatcher: ManualDispatcher, maxFrames: Int = 300) {
        dispatcher.drain()
        var frames = 0
        while (waiters.isNotEmpty() && frames < maxFrames) {
            stepFrame(dispatcher)
            frames++
        }
        assertTrue(frames < maxFrames, "Animation did not settle within $maxFrames frames")
    }
}

private class FakeSaveableStateHolder : SaveableStateHolder {
    val removedKeys = mutableListOf<Any>()

    @Composable
    override fun SaveableStateProvider(key: Any, content: @Composable () -> Unit) {
        content()
    }

    override fun removeState(key: Any) {
        removedKeys += key
    }
}

class RouteNavigatorTest {
    private fun withNavigator(
        block: (
            navigator: RouteNavigator,
            holder: FakeSaveableStateHolder,
            dispatcher: ManualDispatcher,
            clock: ManualFrameClock,
            scope: CoroutineScope,
        ) -> Unit,
    ) {
        val dispatcher = ManualDispatcher()
        val clock = ManualFrameClock()
        val scope = CoroutineScope(SupervisorJob() + dispatcher + clock)
        val holder = FakeSaveableStateHolder()
        val motion = YuukaMotionSpec(MotionSpeedPreset.Balanced, systemAnimationsEnabled = true)
        val navigator = RouteNavigator(scope, holder) { motion }
        try {
            block(navigator, holder, dispatcher, clock, scope)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun settingsHierarchyReturnsToLevelTwoAndPreservesRootMenuStyle() = withNavigator { nav, holder, dispatcher, clock, _ ->
        nav.push(AppRoute.Settings, RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        nav.push(AppRoute.SettingsDetail(SettingsCategory.Extensions), RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)
        nav.push(AppRoute.Userscripts, RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)

        val scriptsId = nav.stack.last().id
        val extensionsId = nav.stack[nav.stack.lastIndex - 1].id
        val settingsId = nav.stack[1].id

        nav.pop()
        val poppingScripts = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(RouteTransitionStyle.Settings, poppingScripts.style)
        assertEquals(AppRoute.SettingsDetail(SettingsCategory.Extensions), poppingScripts.lower?.route)
        assertEquals(AppRoute.Userscripts, poppingScripts.upper.route)
        clock.advanceUntilIdle(dispatcher)

        assertEquals(AppRoute.SettingsDetail(SettingsCategory.Extensions), nav.currentRoute)
        assertEquals(listOf<Any>(scriptsId), holder.removedKeys)
        assertNull(nav.activeTransition)

        nav.pop()
        val poppingExtensions = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(RouteTransitionStyle.Settings, poppingExtensions.style)
        assertEquals(AppRoute.Settings, poppingExtensions.lower?.route)
        clock.advanceUntilIdle(dispatcher)

        assertEquals(AppRoute.Settings, nav.currentRoute)
        assertEquals(listOf<Any>(scriptsId, extensionsId), holder.removedKeys)

        nav.pop()
        val poppingSettings = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(RouteTransitionStyle.Menu, poppingSettings.style)
        assertNull(poppingSettings.lower)
        clock.advanceUntilIdle(dispatcher)

        assertEquals(AppRoute.Browser, nav.currentRoute)
        assertEquals(listOf<Any>(scriptsId, extensionsId, settingsId), holder.removedKeys)
    }

    @Test
    fun sharedRouteFromToolsMenuReturnsDirectlyToBrowserWithMenuStyle() = withNavigator { nav, _, dispatcher, clock, _ ->
        nav.push(AppRoute.Bookmarks(), RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        nav.pop()
        val bookmarkPop = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(RouteTransitionStyle.Menu, bookmarkPop.style)
        assertNull(bookmarkPop.lower)
        clock.advanceUntilIdle(dispatcher)
        assertEquals(AppRoute.Browser, nav.currentRoute)

        nav.push(AppRoute.Userscripts, RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        nav.pop()
        val scriptPop = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(RouteTransitionStyle.Menu, scriptPop.style)
        assertNull(scriptPop.lower)
        clock.advanceUntilIdle(dispatcher)
        assertEquals(AppRoute.Browser, nav.currentRoute)
    }

    @Test
    fun predictiveBackPreservesSlotIdentityOnPreviewCancelAndCommit() = withNavigator { nav, holder, dispatcher, clock, scope ->
        nav.push(AppRoute.Settings, RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        nav.push(AppRoute.SettingsDetail(SettingsCategory.Library), RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)
        nav.push(AppRoute.Bookmarks(), RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)

        val bookmarksId = nav.stack.last().id
        val cancelFlow = MutableSharedFlow<BackEventCompat>(extraBufferCapacity = 4)
        val cancelJob = scope.launch { nav.handlePredictiveBack(cancelFlow) }
        dispatcher.drain()
        cancelFlow.tryEmit(BackEventCompat(0f, 0f, 0.45f, BackEventCompat.EDGE_LEFT))
        dispatcher.drain()

        val previewLayers = nav.visibleLayers()
        assertEquals(2, previewLayers.size)
        assertEquals(RouteLayerRole.Lower, previewLayers[0].role)
        assertEquals(AppRoute.SettingsDetail(SettingsCategory.Library), previewLayers[0].entry.route)
        assertEquals(RouteLayerRole.Upper, previewLayers[1].role)
        assertEquals(bookmarksId, previewLayers[1].entry.id)
        assertEquals(0.45f, nav.currentProgress, 0.001f)

        cancelJob.cancel()
        dispatcher.drain()
        clock.stepFrame(dispatcher)
        clock.stepFrame(dispatcher)
        assertTrue(nav.currentProgress > 0f && nav.currentProgress < 0.45f)
        clock.advanceUntilIdle(dispatcher)

        assertNull(nav.activeTransition)
        assertEquals(AppRoute.Bookmarks(), nav.currentRoute)
        assertEquals(bookmarksId, nav.stack.last().id)
        assertTrue(holder.removedKeys.isEmpty())

        val completeFlow = kotlinx.coroutines.flow.flowOf(
            BackEventCompat(0f, 0f, 0.45f, BackEventCompat.EDGE_LEFT),
        )
        scope.launch { nav.handlePredictiveBack(completeFlow) }
        dispatcher.drain()
        val popping = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(bookmarksId, popping.upper.id)
        assertEquals(AppRoute.SettingsDetail(SettingsCategory.Library), popping.lower?.route)
        clock.stepFrame(dispatcher)
        clock.stepFrame(dispatcher)
        assertTrue(nav.currentProgress > 0.45f && nav.currentProgress < 1f)
        clock.advanceUntilIdle(dispatcher)

        assertEquals(AppRoute.SettingsDetail(SettingsCategory.Library), nav.currentRoute)
        assertEquals(listOf<Any>(bookmarksId), holder.removedKeys)
    }

    @Test
    fun zeroEventSystemBackRunsAnimatedPop() = withNavigator { nav, holder, dispatcher, clock, scope ->
        nav.push(AppRoute.History, RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        val historyId = nav.stack.last().id

        scope.launch { nav.handlePredictiveBack(emptyFlow()) }
        dispatcher.drain()

        val popping = assertIs<RouteTransition.Popping>(nav.activeTransition)
        assertEquals(historyId, popping.upper.id)
        assertEquals(0f, nav.currentProgress, 0.001f)
        clock.advanceUntilIdle(dispatcher)
        assertEquals(AppRoute.Browser, nav.currentRoute)
        assertEquals(listOf<Any>(historyId), holder.removedKeys)
    }

    @Test
    fun pushAndPopLockInitialProgressAndPopIfTopRejectsStaleIds() = withNavigator { nav, _, dispatcher, clock, _ ->
        nav.push(AppRoute.Settings, RouteTransitionStyle.Menu)
        assertEquals(1f, nav.currentProgress, 0.001f)
        clock.advanceUntilIdle(dispatcher)

        val settingsId = nav.stack.last().id
        nav.push(AppRoute.HelpFaq, RouteTransitionStyle.Settings)
        assertEquals(1f, nav.currentProgress, 0.001f)
        clock.advanceUntilIdle(dispatcher)

        nav.popIfTop(settingsId)
        assertEquals(AppRoute.HelpFaq, nav.currentRoute)
        assertNull(nav.activeTransition)

        nav.pop()
        assertEquals(0f, nav.currentProgress, 0.001f)
        clock.advanceUntilIdle(dispatcher)
        assertEquals(AppRoute.Settings, nav.currentRoute)
    }

    @Test
    fun collapseSettingsDetailsForTabletReturnsDeepestCategoryAndKeepsSubpage() = withNavigator { nav, holder, dispatcher, clock, _ ->
        nav.push(AppRoute.Settings, RouteTransitionStyle.Menu)
        clock.advanceUntilIdle(dispatcher)
        nav.push(AppRoute.SettingsDetail(SettingsCategory.Extensions), RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)
        val detailId = nav.stack.last().id
        nav.push(AppRoute.Userscripts, RouteTransitionStyle.Settings)
        clock.advanceUntilIdle(dispatcher)

        val collapsed = nav.collapseSettingsDetailsForTablet()
        assertEquals(SettingsCategory.Extensions, collapsed)
        assertEquals(
            listOf(AppRoute.Browser, AppRoute.Settings, AppRoute.Userscripts),
            nav.stack.map { it.route },
        )
        assertEquals(listOf<Any>(detailId), holder.removedKeys)
        assertNull(nav.activeTransition)
    }
}
