package com.github.gbandszxc.yuuka.ui.browser

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout

internal class WebRefreshContainer(context: Context) : FrameLayout(context) {
    private val activePage: WebView?
        get() {
            for (index in 0 until childCount) {
                val slot = getChildAt(index) as FrameLayout
                if (slot.visibility == VISIBLE) return slot.getChildAt(0) as? WebView
            }
            return null
        }

    fun showPage(page: WebView?) {
        if (activePage === page && page != null) return
        reset()
        // Detaching a WebView tears down Chromium's drawing context. Keep resident pages attached.
        for (index in childCount - 1 downTo 0) {
            val slot = getChildAt(index) as FrameLayout
            when {
                slot.childCount == 0 -> removeViewAt(index)
                slot.getChildAt(0) === page -> slot.visibility = VISIBLE
                else -> slot.visibility = INVISIBLE
            }
        }
        visibility = if (page == null) INVISIBLE else VISIBLE
        if (page == null || page.parent?.parent === this) return
        (page.parent as? ViewGroup)?.removeView(page)
        val slot = FrameLayout(context)
        slot.addView(page, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        addView(slot, LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
    }

    fun releasePages() {
        reset()
        for (index in 0 until childCount) (getChildAt(index) as FrameLayout).removeAllViews()
        removeAllViews()
    }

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

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        val feedback = feedback ?: return super.dispatchTouchEvent(event)
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            reset()
            val handled = super.dispatchTouchEvent(event)
            val view = activePage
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
        view === activePage && view.isShown && view.url == url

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
