package com.maboox.camkey.core

import kotlin.math.hypot

/**
 * Detects key taps per finger from landmark motion. A tap is a quick fingertip movement towards the
 * desk (relative to the finger's own knuckle, so moving the whole hand does not count) followed by
 * a sudden stop. The tap is reported at the lowest point of the stroke.
 */
class TapDetector(var params: Params = Params()) {
    data class Params(
        val vDown: Float = 0.9f,        // hand-sizes per second needed to start a stroke
        val minTravel: Float = 0.05f,   // hand-sizes the tip has to travel
        val yWeight: Float = 1f,        // image-down motion (camera in front of you)
        val zWeight: Float = 0f,        // depth motion (camera above your hands)
        val refractoryMs: Long = 90,
        val maxHandSpeed: Float = 2.5f, // ignore taps while the whole hand is moving fast
        val maxDescentMs: Long = 260,
    )

    /** finger: 0 thumb, 1 index, 2 middle, 3 ring, 4 pinky. x,y in image pixels. */
    data class Tap(val finger: Int, val strength: Float, val x: Float, val y: Float, val t: Long)

    private class St {
        var last = Float.NaN; var lastT = 0L; var vel = 0f
        var down = false; var start = 0f; var startT = 0L; var peak = 0f; var max = 0f
        var bx = 0f; var by = 0f; var lastFire = -100000L
    }

    private val st = Array(5) { St() }

    fun reset() { for (s in st) { s.last = Float.NaN; s.down = false; s.vel = 0f } }

    fun update(lm: FloatArray, t: Long, handSpeed: Float): List<Tap> {
        val p = params
        val hs = hypot(lm[0] - lm[27], lm[1] - lm[28]).coerceAtLeast(1f)
        val out = ArrayList<Tap>(0)
        for (f in 0 until 5) {
            val ti = TIPS[f] * 3
            val bi = BASES[f] * 3
            val rel = (p.yWeight * (lm[ti + 1] - lm[bi + 1]) + p.zWeight * (lm[ti + 2] - lm[bi + 2])) / hs
            val s = st[f]
            if (s.last.isNaN() || t - s.lastT > 200 || t <= s.lastT) {
                s.last = rel; s.lastT = t; s.vel = 0f; s.down = false
                continue
            }
            val dt = (t - s.lastT) / 1000f
            val raw = (rel - s.last) / dt
            s.vel = 0.3f * s.vel + 0.7f * raw
            if (!s.down) {
                if (s.vel > p.vDown && handSpeed < p.maxHandSpeed && t - s.lastFire > p.refractoryMs) {
                    s.down = true; s.start = s.last; s.startT = s.lastT; s.peak = s.vel; s.max = rel
                    s.bx = lm[ti]; s.by = lm[ti + 1]
                }
            } else {
                if (rel > s.max) { s.max = rel; s.bx = lm[ti]; s.by = lm[ti + 1] }
                if (s.vel > s.peak) s.peak = s.vel
                if (raw <= p.vDown * 0.2f) {
                    val travel = s.max - s.start
                    if (travel >= p.minTravel) {
                        out.add(Tap(f, travel * s.peak, s.bx, s.by, t))
                        s.lastFire = t
                    }
                    s.down = false
                } else if (t - s.startT > p.maxDescentMs) {
                    s.down = false
                }
            }
            s.last = rel; s.lastT = t
        }
        return out
    }

    companion object {
        val TIPS = intArrayOf(4, 8, 12, 16, 20)
        val BASES = intArrayOf(2, 5, 9, 13, 17)
    }
}
