package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.os.SystemClock
import android.view.PixelCopy
import android.view.View
import android.view.ViewTreeObserver
import android.webkit.WebView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toAndroidRect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import androidx.compose.ui.unit.toIntSize
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.roundToInt

private class PageViewport {
    var tabId: String? = null
    var home = true
    var bounds = Rect.Zero
    var motion: BrowserPageMotion? = null
}

internal enum class PageChange(val duration: Int) { Home(300), Web(280), Slide(240), Select(220) }

internal class BrowserPageMotion(
    val change: PageChange,
    val fromHome: Boolean,
    val toHome: Boolean,
    val direction: Int,
    var preview: Bitmap?,
    initialProgress: Float,
    initialFrame: ImageBitmap?,
    private val cardSettled: (() -> Boolean)?,
) {
    val progress = Animatable(initialProgress)
    val reveal = Animatable(if (toHome) 1f else 0f)
    val ready = CompletableDeferred<Unit>()
    val captured = CompletableDeferred<Unit>()
    var outgoing by mutableStateOf(initialFrame)
    var finished by mutableStateOf(false)

    val needsCapture get() = !fromHome && change != PageChange.Select

    val drawWebPage: Boolean get() = when {
        preview == null -> true
        cardSettled != null -> cardSettled()
        else -> progress.value >= 0.96f
    }

    val depth get() = when (change) {
        PageChange.Home -> 1f - progress.value
        PageChange.Web -> progress.value
        else -> 0f
    }
}

@Composable
internal fun rememberBrowserPageMotion(
    state: BrowserWorkspaceState,
    viewport: Rect,
    cardOrigin: TabCardOrigin?,
    cardSettled: () -> Boolean,
    switcherOpen: () -> Boolean,
): BrowserPageMotion? {
    val motion = LocalYuukaMotion.current
    val root = LocalView.current
    val tab = state.activeTab
    val previous = remember(state.activeAccount.id, state.isCompactWidth) { PageViewport() }
    val transition = remember(previous, tab?.id, tab?.isHome, motion.systemAnimationsEnabled) {
        val oldId = previous.tabId
        if (oldId == null || tab == null || !motion.systemAnimationsEnabled || !state.isRouteInteractive) {
            return@remember null
        }
        val oldIndex = state.tabs.indexOfFirst { it.id == oldId }
        val newIndex = state.tabs.indexOfFirst { it.id == tab.id }
        val change = when {
            oldId == tab.id && previous.home == tab.isHome -> return@remember null
            oldId == tab.id -> if (tab.isHome) PageChange.Home else PageChange.Web
            cardOrigin != null || switcherOpen() || oldIndex < 0 || state.tabs[oldIndex].isIncognito != tab.isIncognito ->
                PageChange.Select
            previous.home && tab.isHome -> return@remember null
            else -> PageChange.Slide
        }
        val interrupted = previous.motion?.takeUnless { it.finished }
        if (change == PageChange.Home && interrupted?.change == PageChange.Web && interrupted.depth == 0f) {
            return@remember null
        }
        val reversing = interrupted?.takeIf {
            change == PageChange.Web && it.change == PageChange.Home && it.outgoing != null
        }
        BrowserPageMotion(
            change = change,
            fromHome = previous.home,
            toHome = tab.isHome,
            direction = if (newIndex > oldIndex) 1 else -1,
            preview = if (!tab.isHome && change != PageChange.Web) state.transitionFrameProvider(tab.id) else null,
            initialProgress = if (cardOrigin != null) 1f else reversing?.depth ?: 0f,
            initialFrame = reversing?.outgoing,
            cardSettled = if (cardOrigin != null) cardSettled else null,
        )
    }
    SideEffect {
        previous.tabId = tab?.id
        previous.home = tab?.isHome != false
        previous.bounds = viewport
        previous.motion = transition
    }
    if (transition == null || transition.finished) return null

    DisposableEffect(transition) {
        val capture = if (transition.needsCapture) {
            captureDeparture(root, previous.bounds, transition)
        } else null
        if (capture == null) transition.captured.complete(Unit)
        onDispose { capture?.invoke() }
    }
    val webView = state.activeWebView
    LaunchedEffect(transition, webView) {
        if (transition.toHome || webView == null) return@LaunchedEffect
        webView.awaitVisibleFrame(root)
        if (transition.preview != null) {
            snapshotFlow { transition.drawWebPage }.first { it }
            withFrameNanos { }
        }
        transition.ready.complete(Unit)
    }
    LaunchedEffect(transition) {
        transition.captured.await()
        if (transition.needsCapture && transition.outgoing == null) {
            transition.progress.snapTo(1f)
        }
        if (transition.change == PageChange.Web) transition.ready.await()
        if (transition.change == PageChange.Slide && !transition.toHome) {
            withTimeoutOrNull(if (transition.preview == null) 180 else 80) { transition.ready.await() }
        }
        val duration = (transition.change.duration * (1f - transition.progress.value)).roundToInt()
        coroutineScope {
            if (transition.ready.isCompleted) {
                transition.reveal.snapTo(1f)
            } else if (!transition.toHome) {
                launch {
                    transition.ready.await()
                    transition.reveal.animateTo(1f, motion.effectsTween(140))
                }
            }
            if (duration > 0) {
                transition.progress.animateTo(
                    1f,
                    tween(motion.effectsDuration(duration), easing = CubicBezierEasing(0.28f, 0f, 0.52f, 1f)),
                )
            }
            transition.outgoing = null
        }
        transition.preview = null
        transition.finished = true
    }
    return transition
}

private fun captureDeparture(root: View, bounds: Rect, transition: BrowserPageMotion): (() -> Unit)? {
    if (bounds.isEmpty || !root.isAttachedToWindow) return null
    val scale = minOf(1f, 1600f / maxOf(bounds.width, bounds.height))
    val bitmap = Bitmap.createBitmap(
        (bounds.width * scale).roundToInt().coerceAtLeast(1),
        (bounds.height * scale).roundToInt().coerceAtLeast(1),
        Bitmap.Config.ARGB_8888,
    )
    val observer = root.viewTreeObserver
    var pending = true
    var deadline = 0L
    lateinit var guard: ViewTreeObserver.OnPreDrawListener
    fun release() {
        pending = false
        transition.captured.complete(Unit)
        if (observer.isAlive) observer.removeOnPreDrawListener(guard)
    }
    // PixelCopy reads the last submitted window buffer. Keep it until the copy completes.
    guard = ViewTreeObserver.OnPreDrawListener {
        if (deadline == 0L) deadline = SystemClock.uptimeMillis() + 80
        if (SystemClock.uptimeMillis() >= deadline) release()
        !pending
    }
    try {
        val request = PixelCopy.Request.Builder.ofWindow(root)
            .setSourceRect(bounds.roundToIntRect().toAndroidRect())
            .setDestinationBitmap(bitmap)
            .build()
        observer.addOnPreDrawListener(guard)
        PixelCopy.request(request, root.context.mainExecutor) { result ->
            if (pending && result.status == PixelCopy.SUCCESS && transition.progress.value < 1f) {
                transition.outgoing = bitmap.asImageBitmap()
            }
            release()
        }
    } catch (_: IllegalArgumentException) {
        release()
    }
    return ::release
}

internal fun Modifier.pageFrame(motion: BrowserPageMotion): Modifier = drawBehind {
    motion.outgoing?.let { drawImage(it, dstSize = size.toIntSize()) }
}

private suspend fun WebView.awaitVisibleFrame(root: View) {
    if (!isShown || width == 0) {
        suspendCancellableCoroutine { continuation ->
            val observer = root.viewTreeObserver
            val listener = object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (isShown && width > 0) {
                        observer.removeOnPreDrawListener(this)
                        continuation.resume(Unit)
                    }
                    return true
                }
            }
            observer.addOnPreDrawListener(listener)
            continuation.invokeOnCancellation {
                if (observer.isAlive) observer.removeOnPreDrawListener(listener)
            }
        }
    }
    withTimeoutOrNull(500) {
        suspendCancellableCoroutine { continuation ->
            postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                override fun onComplete(requestId: Long) {
                    continuation.resume(Unit)
                }
            })
        }
    }
}

internal fun Modifier.pageTransform(motion: BrowserPageMotion?, entering: Boolean, home: Boolean): Modifier =
    graphicsLayer {
        if (motion == null) return@graphicsLayer
        val p = motion.progress.value
        when (motion.change) {
            PageChange.Home, PageChange.Web -> if (!home) {
                val visible = if (entering) p else 1f - p
                scaleX = 0.92f + 0.08f * visible
                scaleY = scaleX
                alpha = visible
                shape = RoundedCornerShape(24.dp * (1f - visible))
                clip = true
            }
            PageChange.Slide -> {
                val middle = 4f * p * (1f - p)
                val gap = 12.dp.toPx() * middle
                scaleX = 1f - 0.03f * middle
                scaleY = scaleX
                translationX = motion.direction * (size.width * scaleX + gap) * (if (entering) 1f - p else -p)
                shape = RoundedCornerShape(18.dp * middle)
                clip = true
            }
            PageChange.Select -> {
                scaleX = 0.97f + 0.03f * p
                scaleY = scaleX
            }
        }
    }

@Composable
internal fun PagePreview(bitmap: Bitmap?, modifier: Modifier) {
    Box(modifier.yuukaCanvasBackdrop(), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            YuukaLogo(Modifier.size(56.dp))
        }
    }
}
