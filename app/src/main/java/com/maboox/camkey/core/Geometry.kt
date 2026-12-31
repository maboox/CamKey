package com.maboox.camkey.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

data class Vec2(val x: Float, val y: Float) {
    operator fun plus(o: Vec2) = Vec2(x + o.x, y + o.y)
    operator fun minus(o: Vec2) = Vec2(x - o.x, y - o.y)
    operator fun times(s: Float) = Vec2(x * s, y * s)
    fun dot(o: Vec2) = x * o.x + y * o.y
    fun len() = sqrt(x * x + y * y)
    fun dist(o: Vec2) = hypot(x - o.x, y - o.y)
    fun norm(): Vec2 {
        val l = len()
        return if (l < 1e-6f) Vec2(0f, 0f) else Vec2(x / l, y / l)
    }
}

/** 3x3 projective transform, row-major. */
class Homography(val m: DoubleArray) {
    init { require(m.size == 9) }

    fun map(x: Double, y: Double): Vec2 {
        val w = m[6] * x + m[7] * y + m[8]
        return Vec2(((m[0] * x + m[1] * y + m[2]) / w).toFloat(), ((m[3] * x + m[4] * y + m[5]) / w).toFloat())
    }

    fun map(p: Vec2) = map(p.x.toDouble(), p.y.toDouble())

    fun inverse(): Homography {
        val a = m
        val c00 = a[4] * a[8] - a[5] * a[7]
        val c01 = -(a[3] * a[8] - a[5] * a[6])
        val c02 = a[3] * a[7] - a[4] * a[6]
        val c10 = -(a[1] * a[8] - a[2] * a[7])
        val c11 = a[0] * a[8] - a[2] * a[6]
        val c12 = -(a[0] * a[7] - a[1] * a[6])
        val c20 = a[1] * a[5] - a[2] * a[4]
        val c21 = -(a[0] * a[5] - a[2] * a[3])
        val c22 = a[0] * a[4] - a[1] * a[3]
        val det = a[0] * c00 + a[1] * c01 + a[2] * c02
        val adjT = doubleArrayOf(c00, c10, c20, c01, c11, c21, c02, c12, c22)
        return Homography(DoubleArray(9) { adjT[it] / det })
    }

    fun blend(o: Homography, w: Double): Homography {
        val a = DoubleArray(9) { m[it] / m[8] }
        val b = DoubleArray(9) { o.m[it] / o.m[8] }
        return Homography(DoubleArray(9) { a[it] * (1 - w) + b[it] * w })
    }

    fun serialize() = m.joinToString(",")

    companion object {
        fun deserialize(s: String): Homography? {
            val v = s.split(",").mapNotNull { it.trim().toDoubleOrNull() }
            return if (v.size == 9) Homography(v.toDoubleArray()) else null
        }

        /** Maps keyboard (u,v) -> image: p = t + u*U + v*V */
        fun affine(ux: Float, uy: Float, vx: Float, vy: Float, tx: Float, ty: Float) =
            Homography(doubleArrayOf(ux.toDouble(), vx.toDouble(), tx.toDouble(), uy.toDouble(), vy.toDouble(), ty.toDouble(), 0.0, 0.0, 1.0))

        /** Solves the homography that maps 4 src points onto 4 dst points. */
        fun fromPoints(src: List<Vec2>, dst: List<Vec2>): Homography? {
            if (src.size != 4 || dst.size != 4) return null
            val a = Array(8) { DoubleArray(9) }
            for (i in 0 until 4) {
                val x = src[i].x.toDouble(); val y = src[i].y.toDouble()
                val u = dst[i].x.toDouble(); val v = dst[i].y.toDouble()
                a[2 * i] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u * x, -u * y, u)
                a[2 * i + 1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v * x, -v * y, v)
            }
            for (col in 0 until 8) {
                var piv = col
                for (r in col + 1 until 8) if (abs(a[r][col]) > abs(a[piv][col])) piv = r
                if (abs(a[piv][col]) < 1e-12) return null
                val tmp = a[col]; a[col] = a[piv]; a[piv] = tmp
                for (r in 0 until 8) {
                    if (r == col) continue
                    val f = a[r][col] / a[col][col]
                    if (f == 0.0) continue
                    for (c in col until 9) a[r][c] -= f * a[col][c]
                }
            }
            return Homography(DoubleArray(9) { if (it < 8) a[it][8] / a[it][it] else 1.0 })
        }
    }
}

/** One Euro filter: low jitter when still, low lag when moving fast. */
class OneEuroFilter(var minCutoff: Float = 1.2f, var beta: Float = 0.02f, var dCutoff: Float = 1.0f) {
    private var xPrev = Float.NaN
    private var dxPrev = 0f
    private var tPrev = 0L

    private fun alpha(cutoff: Float, dt: Float): Float {
        val tau = 1f / (2f * Math.PI.toFloat() * cutoff)
        return 1f / (1f + tau / dt)
    }

    fun filter(x: Float, tMs: Long): Float {
        if (xPrev.isNaN()) { xPrev = x; tPrev = tMs; dxPrev = 0f; return x }
        val dt = (tMs - tPrev).coerceAtLeast(1L) / 1000f
        val dx = (x - xPrev) / dt
        val aD = alpha(dCutoff, dt)
        val dxHat = aD * dx + (1 - aD) * dxPrev
        val cutoff = minCutoff + beta * abs(dxHat)
        val a = alpha(cutoff, dt)
        val xHat = a * x + (1 - a) * xPrev
        xPrev = xHat; dxPrev = dxHat; tPrev = tMs
        return xHat
    }

    fun reset() { xPrev = Float.NaN; dxPrev = 0f }
}
