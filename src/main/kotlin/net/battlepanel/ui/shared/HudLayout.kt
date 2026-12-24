package net.battlepanel.ui.shared

import kotlin.math.abs

/** Rules for moving any of this mod's boxes. */
object HudLayout {
    /** Nothing can be dragged or resized. */
    var locked = false
    /** Boxes settle a little inside the screen edges, or in the middle, when dropped near them. */
    var snap = false

    const val MARGIN = 4
    private const val REACH = 6

    fun snapped(x: Int, y: Int, width: Int, height: Int, screenWidth: Int, screenHeight: Int): Pair<Int, Int> =
        if (!snap) x to y else edge(x, width, screenWidth, middle = true) to edge(y, height, screenHeight, middle = false)

    private fun edge(at: Int, size: Int, screen: Int, middle: Boolean): Int {
        val far = screen - size - MARGIN
        // Too little room for the two sides to be told apart.
        if (far - MARGIN < REACH * 4) return at
        return when {
            at - MARGIN <= REACH -> MARGIN
            far - at <= REACH -> far
            middle && abs(at - (screen - size) / 2) <= REACH -> (screen - size) / 2
            else -> at
        }
    }
}

/** Opens and closes a box over a moment; 0 is closed and 1 is open. */
class Slide {
    private var at = 0f
    private var last: Long? = null

    fun step(open: Boolean, now: Long, smooth: Boolean): Float {
        val passed = last?.let { now - it }
        last = now
        val target = if (open) 1f else 0f
        // Not seen for a while: it should simply be there.
        at = if (!smooth || passed == null || passed > PAUSE) target
        else if (open) (at + passed.toFloat() / DURATION).coerceAtMost(1f) else (at - passed.toFloat() / DURATION).coerceAtLeast(0f)
        return ease(at)
    }

    companion object {
        private const val DURATION = 150_000_000L
        private const val PAUSE = 400_000_000L

        fun ease(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }

        /** For a box that only opens: how far it is, [passed] nanoseconds after it appeared. */
        fun opening(passed: Long): Float = ease(passed.toFloat() / DURATION)
    }
}
