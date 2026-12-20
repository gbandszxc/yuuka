package com.github.gbandszxc.yuuka.ui

import androidx.activity.BackEventCompat
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.ui.theme.YuukaMotionSpec
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

enum class RouteTransitionStyle {
    Menu,
    Settings,
}

data class RouteStackEntry(
    val id: Long,
    val route: AppRoute,
    val transitionStyle: RouteTransitionStyle,
)

sealed interface RouteTransition {
    val lower: RouteStackEntry?
    val upper: RouteStackEntry
    val style: RouteTransitionStyle

    data class Pushing(
        override val lower: RouteStackEntry?,
        override val upper: RouteStackEntry,
        override val style: RouteTransitionStyle,
    ) : RouteTransition

    data class Popping(
        override val lower: RouteStackEntry?,
        override val upper: RouteStackEntry,
        override val style: RouteTransitionStyle,
    ) : RouteTransition

    data class PredictiveBack(
        override val lower: RouteStackEntry?,
        override val upper: RouteStackEntry,
        override val style: RouteTransitionStyle,
    ) : RouteTransition
}

enum class RouteLayerRole {
    Settled,
    Lower,
    Upper,
}

data class RouteLayer(
    val role: RouteLayerRole,
    val entry: RouteStackEntry,
    val style: RouteTransitionStyle,
    val isInteractiveTop: Boolean,
)

@Stable
class RouteNavigator(
    private val scope: CoroutineScope,
    private val saveableStateHolder: SaveableStateHolder,
    private val motionProvider: () -> YuukaMotionSpec,
) {
    private var nextId = 1L
    private var transitionJob: Job? = null

    var stack by mutableStateOf(
        listOf(RouteStackEntry(id = 0L, route = AppRoute.Browser, transitionStyle = RouteTransitionStyle.Menu)),
    )
        private set

    var activeTransition by mutableStateOf<RouteTransition?>(null)
        private set

    val transitionProgress = Animatable(0f)

    private var pendingInitialProgress by mutableStateOf<Float?>(null)

    val currentProgress: Float
        get() = (pendingInitialProgress ?: transitionProgress.value).coerceIn(0f, 1f)

    val currentRoute: AppRoute
        get() = stack.last().route

    val canPop: Boolean
        get() = stack.size > 1

    fun visibleLayers(): List<RouteLayer> {
        val transition = activeTransition
        if (transition != null) {
            return buildList {
                transition.lower?.let { lower ->
                    add(RouteLayer(RouteLayerRole.Lower, lower, transition.style, isInteractiveTop = false))
                }
                add(RouteLayer(RouteLayerRole.Upper, transition.upper, transition.style, isInteractiveTop = false))
            }
        }
        val top = stack.last()
        return if (top.route == AppRoute.Browser) {
            emptyList()
        } else {
            listOf(RouteLayer(RouteLayerRole.Settled, top, top.transitionStyle, isInteractiveTop = true))
        }
    }

    fun push(route: AppRoute, style: RouteTransitionStyle = RouteTransitionStyle.Menu) {
        if (route == AppRoute.Browser) {
            resetToBrowser()
            return
        }
        val current = stack.last()
        if (current.route == route && activeTransition !is RouteTransition.Popping) return
        cancelTransitionAndCleanupPopped()
        val prev = stack.last()
        val entry = RouteStackEntry(id = nextId++, route = route, transitionStyle = style)
        stack = stack + entry
        val motion = motionProvider()
        if (!motion.systemAnimationsEnabled) {
            pendingInitialProgress = null
            activeTransition = null
            return
        }
        pendingInitialProgress = 1f
        activeTransition = RouteTransition.Pushing(
            lower = prev.takeIf { it.route != AppRoute.Browser },
            upper = entry,
            style = style,
        )
        transitionJob = scope.launch {
            try {
                transitionProgress.snapTo(1f)
                pendingInitialProgress = null
                transitionProgress.animateTo(0f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
            } finally {
                if (activeTransition?.upper?.id == entry.id) {
                    pendingInitialProgress = null
                    activeTransition = null
                }
            }
        }
    }

    fun pop(animate: Boolean = true) {
        if (stack.size <= 1) return
        cancelTransitionAndCleanupPopped()
        if (stack.size <= 1) return
        val popped = stack.last()
        val target = stack[stack.lastIndex - 1]
        stack = stack.dropLast(1)
        val motion = motionProvider()
        if (!animate || !motion.systemAnimationsEnabled) {
            pendingInitialProgress = null
            activeTransition = null
            saveableStateHolder.removeState(popped.id)
            return
        }
        pendingInitialProgress = 0f
        activeTransition = RouteTransition.Popping(
            lower = target.takeIf { it.route != AppRoute.Browser },
            upper = popped,
            style = popped.transitionStyle,
        )
        transitionJob = scope.launch {
            try {
                transitionProgress.snapTo(0f)
                pendingInitialProgress = null
                transitionProgress.animateTo(1f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
            } finally {
                if (activeTransition?.upper?.id == popped.id) {
                    pendingInitialProgress = null
                    activeTransition = null
                }
                saveableStateHolder.removeState(popped.id)
            }
        }
    }

    fun popIfTop(entryId: Long) {
        if (stack.lastOrNull()?.id == entryId && activeTransition !is RouteTransition.Popping) {
            pop(animate = true)
        }
    }

    fun resetToBrowser(animate: Boolean = true) {
        cancelTransitionAndCleanupPopped()
        val nonBrowser = stack.drop(1)
        if (nonBrowser.isEmpty()) {
            pendingInitialProgress = null
            activeTransition = null
            return
        }
        val oldTop = nonBrowser.last()
        nonBrowser.dropLast(1).forEach { saveableStateHolder.removeState(it.id) }
        stack = listOf(stack.first())
        val motion = motionProvider()
        if (!animate || !motion.systemAnimationsEnabled) {
            pendingInitialProgress = null
            activeTransition = null
            saveableStateHolder.removeState(oldTop.id)
            return
        }
        pendingInitialProgress = 0f
        activeTransition = RouteTransition.Popping(
            lower = null,
            upper = oldTop,
            style = RouteTransitionStyle.Menu,
        )
        transitionJob = scope.launch {
            try {
                transitionProgress.snapTo(0f)
                pendingInitialProgress = null
                transitionProgress.animateTo(1f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
            } finally {
                if (activeTransition?.upper?.id == oldTop.id) {
                    pendingInitialProgress = null
                    activeTransition = null
                }
                saveableStateHolder.removeState(oldTop.id)
            }
        }
    }

    fun openSingleTopFromBrowser(route: AppRoute, style: RouteTransitionStyle = RouteTransitionStyle.Menu) {
        cancelTransitionAndCleanupPopped()
        stack.drop(1).forEach { saveableStateHolder.removeState(it.id) }
        val entry = RouteStackEntry(id = nextId++, route = route, transitionStyle = style)
        stack = listOf(stack.first(), entry)
        val motion = motionProvider()
        if (!motion.systemAnimationsEnabled) {
            pendingInitialProgress = null
            activeTransition = null
            return
        }
        pendingInitialProgress = 1f
        activeTransition = RouteTransition.Pushing(lower = null, upper = entry, style = style)
        transitionJob = scope.launch {
            try {
                transitionProgress.snapTo(1f)
                pendingInitialProgress = null
                transitionProgress.animateTo(0f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
            } finally {
                if (activeTransition?.upper?.id == entry.id) {
                    pendingInitialProgress = null
                    activeTransition = null
                }
            }
        }
    }

    fun collapseSettingsDetailsForTablet(): SettingsCategory? {
        val details = stack.mapNotNull { entry ->
            (entry.route as? AppRoute.SettingsDetail)?.let { entry to it.category }
        }
        if (details.isEmpty()) return null
        cancelTransitionAndCleanupPopped()
        pendingInitialProgress = null
        activeTransition = null
        details.forEach { (entry, _) -> saveableStateHolder.removeState(entry.id) }
        stack = stack.filterNot { it.route is AppRoute.SettingsDetail }
        return details.last().second
    }

    suspend fun handlePredictiveBack(progressFlow: Flow<BackEventCompat>) {
        val top = stack.lastOrNull() ?: return
        if (top.route == AppRoute.Browser) return
        val beneath = stack.getOrNull(stack.lastIndex - 1)
        var gestured = false
        try {
            progressFlow.collect { event ->
                val clamped = event.progress.coerceIn(0f, 1f)
                if (!gestured) {
                    gestured = true
                    cancelTransitionAndCleanupPopped()
                    pendingInitialProgress = clamped
                    activeTransition = RouteTransition.PredictiveBack(
                        lower = beneath?.takeIf { it.route != AppRoute.Browser },
                        upper = top,
                        style = top.transitionStyle,
                    )
                }
                transitionProgress.snapTo(clamped)
                pendingInitialProgress = null
            }
            if (!gestured) {
                pop(animate = true)
                return
            }
            if (stack.lastOrNull()?.id == top.id) {
                stack = stack.dropLast(1)
            }
            val motion = motionProvider()
            if (!motion.systemAnimationsEnabled || transitionProgress.value >= 0.99f) {
                if (activeTransition?.upper?.id == top.id) {
                    pendingInitialProgress = null
                    activeTransition = null
                }
                saveableStateHolder.removeState(top.id)
                return
            }
            pendingInitialProgress = null
            activeTransition = RouteTransition.Popping(
                lower = beneath?.takeIf { it.route != AppRoute.Browser },
                upper = top,
                style = top.transitionStyle,
            )
            transitionJob = scope.launch {
                try {
                    transitionProgress.animateTo(1f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
                } finally {
                    if (activeTransition?.upper?.id == top.id) {
                        pendingInitialProgress = null
                        activeTransition = null
                    }
                    saveableStateHolder.removeState(top.id)
                }
            }
        } catch (ce: CancellationException) {
            if (gestured && activeTransition?.upper?.id == top.id) {
                val motion = motionProvider()
                pendingInitialProgress = null
                if (!motion.systemAnimationsEnabled || transitionProgress.value <= 0.005f) {
                    activeTransition = null
                } else {
                    transitionJob = scope.launch {
                        try {
                            transitionProgress.animateTo(0f, motion.pageSlideSpring(visibilityThreshold = 0.002f))
                        } finally {
                            if (activeTransition?.upper?.id == top.id) {
                                pendingInitialProgress = null
                                activeTransition = null
                            }
                        }
                    }
                }
            }
            throw ce
        }
    }

    private fun cancelTransitionAndCleanupPopped() {
        val current = activeTransition
        transitionJob?.cancel()
        transitionJob = null
        if (current is RouteTransition.Popping) {
            saveableStateHolder.removeState(current.upper.id)
        }
    }
}

@Composable
fun rememberRouteNavigator(
    saveableStateHolder: SaveableStateHolder,
    motionProvider: () -> YuukaMotionSpec,
): RouteNavigator {
    val scope = rememberCoroutineScope()
    val currentMotionProvider by rememberUpdatedState(motionProvider)
    return remember(saveableStateHolder) {
        RouteNavigator(scope, saveableStateHolder) { currentMotionProvider() }
    }
}

internal data class RouteLayerTransform(
    val translationXFraction: Float = 0f,
    val scale: Float = 1f,
    val alpha: Float = 1f,
    val lowerScrimAlpha: Float = 0f,
    val elevateUpper: Boolean = false,
)

internal fun computeRouteLayerTransform(
    role: RouteLayerRole,
    style: RouteTransitionStyle,
    progress: Float,
): RouteLayerTransform {
    val p = progress.coerceIn(0f, 1f)
    return when {
        role == RouteLayerRole.Settled -> RouteLayerTransform()
        style == RouteTransitionStyle.Settings && role == RouteLayerRole.Upper -> RouteLayerTransform(
            translationXFraction = p,
            elevateUpper = p > 0f && p < 1f,
        )
        style == RouteTransitionStyle.Settings && role == RouteLayerRole.Lower -> RouteLayerTransform(
            translationXFraction = -0.24f * (1f - p),
            lowerScrimAlpha = 0.14f * (1f - p),
        )
        style == RouteTransitionStyle.Menu && role == RouteLayerRole.Upper -> RouteLayerTransform(
            translationXFraction = 0.72f * p,
            scale = 1f - 0.06f * p,
            alpha = (1f - p * p).coerceIn(0f, 1f),
        )
        else -> RouteLayerTransform()
    }
}

@Composable
fun RouteLayerHost(
    navigator: RouteNavigator,
    saveableStateHolder: SaveableStateHolder,
    modifier: Modifier = Modifier,
    content: @Composable (entry: RouteStackEntry, isInteractiveTop: Boolean) -> Unit,
) {
    val layers = navigator.visibleLayers()
    if (layers.isEmpty()) return
    Box(modifier = modifier.fillMaxSize()) {
        layers.forEach { layer ->
            key(layer.entry.id) {
                val layerModifier = if (layer.role == RouteLayerRole.Settled) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val transform = computeRouteLayerTransform(layer.role, layer.style, navigator.currentProgress)
                            translationX = size.width * transform.translationXFraction
                            scaleX = transform.scale
                            scaleY = transform.scale
                            alpha = transform.alpha
                            shadowElevation = if (transform.elevateUpper) 18.dp.toPx() else 0f
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                        .drawWithContent {
                            drawContent()
                            val scrimAlpha = computeRouteLayerTransform(
                                layer.role, layer.style, navigator.currentProgress,
                            ).lowerScrimAlpha
                            if (scrimAlpha > 0f) {
                                drawRect(Color.Black.copy(alpha = scrimAlpha))
                            }
                        }
                }
                Box(modifier = layerModifier) {
                    saveableStateHolder.SaveableStateProvider(layer.entry.id) {
                        content(layer.entry, layer.isInteractiveTop)
                    }
                }
            }
        }
    }
}
