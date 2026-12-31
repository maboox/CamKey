package com.maboox.camkey.core

import kotlin.math.hypot
import kotlin.math.min

/**
 * Hand-as-mouse:
 *  - move the hand (palm centre) to move the cursor, relative like a trackpad
 *  - make a fist to "lift" the mouse and reposition without moving the cursor
 *  - thumb+index pinch = left button (hold to drag), thumb+middle pinch = right click
 *  - index+middle out (ring+pinky folded) and move up/down = scroll
 */
class MouseController(private val s: Settings) {
    var left = false; private set
    var right = false; private set
    var scrolling = false; private set
    var anchor: Vec2? = null; private set

    private val fx = OneEuroFilter(1.2f, 0.02f)
    private val fy = OneEuroFilter(1.2f, 0.02f)
    private var last: Vec2? = null
    private var lastT = 0L
    private var accX = 0f
    private var accY = 0f
    private var accW = 0f
    private var freezeUntil = 0L

    fun buttons() = (if (left) 1 else 0) or (if (right) 2 else 0)

    fun release(emit: (Int, Int, Int, Int) -> Unit) {
        if (left || right) { left = false; right = false; emit(0, 0, 0, 0) }
        last = null; fx.reset(); fy.reset(); scrolling = false; anchor = null
    }

    fun update(h: Hand, t: Long, u: Vec2, v: Vec2, emit: (Int, Int, Int, Int) -> Unit) {
        val size = h.size
        var changed = false
        val pl = h.p(4).dist(h.p(8)) / size
        val pr = h.p(4).dist(h.p(12)) / size
        if (!left && !right && pl < 0.28f) { left = true; changed = true; freezeUntil = t + 140 }
        else if (left && pl > 0.40f) { left = false; changed = true }
        if (!left && !right && pr < 0.28f && pl > 0.40f) { right = true; changed = true; freezeUntil = t + 140 }
        else if (right && pr > 0.40f) { right = false; changed = true }

        val fist = Gestures.isFist(h)
        scrolling = !left && !right && Gestures.extended(h, 1) && Gestures.extended(h, 2) &&
            !Gestures.extended(h, 3) && !Gestures.extended(h, 4)

        val raw = (h.p(0) + h.p(5) + h.p(17)) * (1f / 3f)
        val a = Vec2(fx.filter(raw.x, t), fy.filter(raw.y, t))
        anchor = a
        val prev = last
        val dtMs = t - lastT
        last = a; lastT = t

        var dx = 0; var dy = 0; var wh = 0
        if (prev != null && !fist && dtMs in 1..200 && t >= freezeUntil) {
            val d = a - prev
            var nu = d.dot(u) / size
            var nv = d.dot(v) / size
            if (s.invertX) nu = -nu
            if (s.invertY) nv = -nv
            if (scrolling) {
                accW += -nv * 15f * s.scrollSpeed
                wh = accW.toInt().coerceIn(-127, 127); accW -= wh
            } else {
                val speed = hypot(nu, nv) / (dtMs / 1000f)
                val gain = 700f * s.mouseSpeed * (1f + s.mouseAccel * min(speed, 5f))
                accX += nu * gain; accY += nv * gain
                dx = accX.toInt().coerceIn(-127, 127); accX -= dx
                dy = accY.toInt().coerceIn(-127, 127); accY -= dy
            }
        }
        if (dx != 0 || dy != 0 || wh != 0 || changed) emit(dx, dy, buttons(), wh)
    }
}
