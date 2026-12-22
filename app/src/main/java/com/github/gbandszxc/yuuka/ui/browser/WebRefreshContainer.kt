package com.github.gbandszxc.yuuka.ui.browser

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.webkit.WebView
import android.widget.FrameLayout
import kotlin.math.abs

internal class WebRefreshContainer(context: Context) : FrameLayout(context) {
    var feedback: PullFeedback? = null
        set(value) {
            if (field === value) return
            reset()
            field = value
        }

    private enum class Phase { Tracking, Checking, Following, Released }

    private class Pull(val view: WebView, event: MotionEvent, val threshold: Float) {
        val url = view.url
        val x = event.x
        val y = event.y
        var phase = Phase.Tracking
        var fraction = 0f
    }

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var pull: Pull? = null

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val handled = super.dispatchTouchEvent(event)
        val feedback = feedback ?: return handled
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            reset()
            val view = getChildAt(0) as? WebView
            if (handled && view != null && view.atTop()) {
                pull = Pull(view, event, feedback.distance.value * resources.displayMetrics.density)
            }
            return handled
        }

        val current = pull ?: return handled
        if (event.pointerCount != 1 || !current.isCurrent() ||
            (action != MotionEvent.ACTION_MOVE && action != MotionEvent.ACTION_UP)
        ) {
            reset()
            return handled
        }

        val dy = event.y - current.y
        val dx = abs(event.x - current.x)
        val downward = dy > dx * 1.5f
        if (current.phase == Phase.Tracking && !downward && maxOf(abs(dy), dx) > slop) {
            reset()
            return handled
        }
        val previous = current.fraction
        current.fraction = if (downward) dy / current.threshold else 0f
        if (action == MotionEvent.ACTION_UP) {
            if (current.fraction >= 1f) {
                current.phase = Phase.Released
                checkPage(current)
            } else reset()
        } else if ((current.phase == Phase.Tracking && dy > slop) ||
            (current.phase == Phase.Following && previous < 1f && current.fraction >= 1f)
        ) {
            current.phase = Phase.Checking
            checkPage(current)
        } else if (current.phase == Phase.Following) {
            feedback.drag(current.fraction)
        }
        return handled
    }

    private fun WebView.atTop() = isShown && !canScrollVertically(-1)

    private fun Pull.isCurrent(): Boolean =
        view.parent === this@WebRefreshContainer && view.atTop() && view.url == url

    private fun checkPage(current: Pull, retries: Int = 5) {
        val phase = current.phase
        val released = phase == Phase.Released
        val view = current.view
        if (!view.settings.javaScriptEnabled) {
            allow(current)
            return
        }
        // WebView can process evaluateJavascript before the corresponding DOM touch event.
        view.evaluateJavascript("window.__yuukaCanRefresh?.($released)") { result ->
            if (pull !== current || current.phase != phase) return@evaluateJavascript
            when {
                !current.isCurrent() || result == "false" -> reset()
                result == "true" -> allow(current)
                retries > 0 -> view.postOnAnimation {
                    if (pull === current && current.phase == phase) checkPage(current, retries - 1)
                }
                released -> reset()
                else -> current.phase = Phase.Tracking
            }
        }
    }

    private fun allow(current: Pull) {
        feedback?.drag(current.fraction)
        if (current.phase == Phase.Released) {
            reset()
            current.view.reload()
        } else {
            current.phase = Phase.Following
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
