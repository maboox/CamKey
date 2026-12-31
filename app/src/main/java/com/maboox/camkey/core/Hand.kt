package com.maboox.camkey.core

import kotlin.math.hypot

/** 21 hand landmarks in image pixels: x, y, z (z scaled like x). */
class Hand(val lm: FloatArray, val labelRight: Boolean = false, val score: Float = 1f) {
    fun p(i: Int) = Vec2(lm[3 * i], lm[3 * i + 1])
    fun z(i: Int) = lm[3 * i + 2]
    /** Wrist to middle-finger knuckle, in pixels. Used to normalise everything. */
    val size: Float = hypot(lm[0] - lm[27], lm[1] - lm[28]).coerceAtLeast(1f)

    companion object {
        val BONES = arrayOf(
            0 to 1, 1 to 2, 2 to 3, 3 to 4, 0 to 5, 5 to 6, 6 to 7, 7 to 8,
            5 to 9, 9 to 10, 10 to 11, 11 to 12, 9 to 13, 13 to 14, 14 to 15, 15 to 16,
            13 to 17, 0 to 17, 17 to 18, 18 to 19, 19 to 20
        )
        val TIPS = intArrayOf(4, 8, 12, 16, 20)
    }
}

object Gestures {
    private val TIP = intArrayOf(8, 12, 16, 20)
    private val PIP = intArrayOf(6, 10, 14, 18)

    /** finger 1=index .. 4=pinky */
    fun extended(h: Hand, finger: Int): Boolean {
        val w = h.p(0)
        return w.dist(h.p(TIP[finger - 1])) > w.dist(h.p(PIP[finger - 1])) * 1.15f
    }

    fun thumbExtended(h: Hand): Boolean =
        h.p(4).dist(h.p(17)) > h.p(3).dist(h.p(17)) * 1.1f && h.p(4).dist(h.p(5)) > h.size * 0.45f

    fun isFist(h: Hand) = (1..4).none { extended(h, it) }

    /** Raised open palm with spread fingers (used to switch mode). */
    fun isOpenPalm(h: Hand): Boolean =
        (1..4).all { extended(h, it) } && thumbExtended(h) &&
            h.p(8).dist(h.p(20)) > h.size * 0.9f &&
            h.p(0).dist(h.p(12)) > h.size * 1.6f
}
