package com.github.gbandszxc.yuuka.ui.browser

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.compose.ui.graphics.TransformOrigin

internal class WebRefreshContainer(context: Context) : FrameLayout(context) {
    var feedback: PullFeedback? = null
        set(value) {
            if (field === value) return
            reset()
            field = value
        }

    private enum class Phase { WaitingForPage, Following, Rechecking }

    private class Pull(val view: WebView, val gesture: PullGesture, val startTime: Long) {
        val url = view.url
        val scripted = view.settings.javaScriptEnabled
        var phase = Phase.WaitingForPage
        var fraction = 0f
        var elapsed = 0L
        var thresholdTime: Long? = null
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var pull: Pull? = null

    private val windowPosition = IntArray(2)
    var pressOrigin = TransformOrigin.Center
        private set

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            getLocationInWindow(windowPosition)
            pressOrigin = TransformOrigin(
                ((windowPosition[0] + event.x) / rootView.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                ((windowPosition[1] + event.y) / rootView.height.coerceAtLeast(1)).coerceIn(0f, 1f),
            )
        }
        val feedback = feedback ?: return super.dispatchTouchEvent(event)
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            reset()
            val handled = super.dispatchTouchEvent(event)
            val view = getChildAt(0) as? WebView
            if (handled && view != null && view.isShown && !view.canScrollVertically(-1)) {
                val distance = feedback.distance.value * resources.displayMetrics.density
                pull = Pull(view, PullGesture(event.x, event.y, slop, distance), event.eventTime)
            }
            return handled
        }

        val current = pull ?: return super.dispatchTouchEvent(event)
        val gesture = current.gesture
        if (event.pointerCount != 1 || event.flags and MotionEvent.FLAG_CANCELED != 0 || !current.isCurrent() ||
            (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP)
        ) {
            reset()
            return super.dispatchTouchEvent(event)
        }

        if (action == MotionEvent.ACTION_UP) {
            val handled = (gesture.dragging && !current.scripted) || super.dispatchTouchEvent(event)
            if (!gesture.release(event.x, event.y)) {
                reset()
                return handled
            }
            feedback.release()
            checkPage(current, released = true) {
                pull = null
                if (!current.view.canScrollVertically(-1)) current.view.reload()
            }
            return handled
        }

        val wasDragging = gesture.dragging
        val elapsed = event.eventTime - current.startTime
        val longPressed = elapsed >= ViewConfiguration.getLongPressTimeout()
        val fraction = gesture.move(event.x, event.y, longPressed)
        if (gesture.ended) reset()
        if (fraction == null) return super.dispatchTouchEvent(event)

        if (!current.scripted) {
            if (!wasDragging) {
                val cancel = MotionEvent.obtain(event)
                cancel.action = MotionEvent.ACTION_CANCEL
                super.dispatchTouchEvent(cancel)
                cancel.recycle()
            }
            feedback.drag(fraction)
            return true
        }

        super.dispatchTouchEvent(event)
        current.fraction = fraction
        current.elapsed = elapsed
        if (current.phase != Phase.WaitingForPage) {
            feedback.drag(fraction) { current.thresholdTime = elapsed }
        }
        if (!wasDragging || current.phase == Phase.Following) verifyDrag(current, feedback)
        return true
    }

    private fun verifyDrag(current: Pull, feedback: PullFeedback) {
        val first = current.phase == Phase.WaitingForPage
        val elapsed = current.elapsed
        if (!first) current.phase = Phase.Rechecking
        checkPage(current, released = false, elapsed) {
            if (first) feedback.drag(current.fraction) { current.thresholdTime = current.elapsed }
            current.thresholdTime?.let { threshold ->
                if (threshold <= elapsed) {
                    current.thresholdTime = null
                    if (feedback.progress >= 1f) feedback.vibrate()
                }
            }
            current.phase = Phase.Following
            if (current.elapsed > elapsed) verifyDrag(current, feedback)
        }
    }

    private fun Pull.isCurrent() =
        view.parent === this@WebRefreshContainer && view.isShown && view.url == url

    private fun checkPage(
        current: Pull,
        released: Boolean,
        elapsed: Long = 0,
        retries: Int = 5,
        onAllowed: () -> Unit,
    ) {
        if (!current.scripted) {
            onAllowed()
            return
        }
        // WebView may evaluate JavaScript before dispatching this move to the DOM.
        current.view.evaluateJavascript("window.__yuukaCanRefresh?.($released, $elapsed)") { result ->
            if (pull !== current || current.gesture.ended != released) return@evaluateJavascript
            when {
                !current.isCurrent() || result == "false" -> {
                    pull = null
                    feedback?.cancel()
                }
                result == "true" -> onAllowed()
                retries > 0 -> current.view.postOnAnimation {
                    if (pull === current && current.gesture.ended == released) {
                        checkPage(current, released, elapsed, retries - 1, onAllowed)
                    }
                }
                released || current.phase == Phase.WaitingForPage -> reset()
                else -> current.phase = Phase.Following
            }
        }
    }

    private fun reset() {
        pull = null
        feedback?.release()
    }

    override fun onDetachedFromWindow() {
        reset()
        super.onDetachedFromWindow()
    }
}
