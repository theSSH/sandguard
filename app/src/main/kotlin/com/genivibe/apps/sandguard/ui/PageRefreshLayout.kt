package com.genivibe.apps.sandguard.ui

import android.content.Context
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import kotlin.math.abs

/**
 * Pull-to-refresh that behaves the way a browser's does.
 *
 * The stock layout starts pulling as soon as a finger moves down past the touch
 * slop, whatever else the finger is doing. On a page that scrolls sideways - a
 * carousel, a wide table, an org chart - a horizontal drag that wanders a few
 * pixels down brings the spinner with it, which is what made this feel touchy.
 *
 * Chrome asks for two things before it pulls, and so does this:
 *   - the gesture has to be **going down**, not sideways. Once a drag has shown
 *     itself to be horizontal it is left alone for the rest of the gesture, even
 *     if it later curves downwards.
 *   - the pull has to be **deliberate**: a longer travel than the bare touch
 *     slop before the spinner appears, and a longer one still before it fires.
 */
class PageRefreshLayout(context: Context) : SwipeRefreshLayout(context) {

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val density = context.resources.displayMetrics.density

    private var startX = 0f
    private var startY = 0f
    /** True once this gesture has been judged horizontal - it stays judged. */
    private var sideways = false

    init {
        // The stock 64dp trigger is easy to reach by accident on a page that is
        // already at the top. Chrome asks for a longer pull.
        setDistanceToTriggerSync((TRIGGER_DP * density).toInt())
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.x
                startY = event.y
                sideways = false
            }

            MotionEvent.ACTION_MOVE -> {
                if (sideways) return false
                val dx = abs(event.x - startX)
                val dy = event.y - startY
                // Sideways, or upwards: not ours. Judged once, for the whole gesture.
                if (dx > slop && dx > abs(dy)) {
                    sideways = true
                    return false
                }
                // Down, but not far enough down to mean it yet.
                if (dy < slop * START_SLOP_FACTOR) return false
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    private companion object {
        /** How far a pull travels before it refreshes. */
        const val TRIGGER_DP = 96f

        /** How much further than the plain touch slop a pull must go to begin. */
        const val START_SLOP_FACTOR = 2
    }
}
