package com.maboox.camkey.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

enum class Finger { L_PINKY, L_RING, L_MIDDLE, L_INDEX, THUMB, R_INDEX, R_MIDDLE, R_RING, R_PINKY }

/** A key in keyboard units (1 unit = one key pitch, ~19 mm). Row centres are at y = 0..4. */
data class Key(
    val id: String,
    val label: String,
    val fa: String,
    val usage: Int,
    val cx: Float,
    val cy: Float,
    val w: Float,
    val finger: Finger,
    val modifier: Int = 0,
)

object KeyboardLayout {
    /** Centres of the F and J home keys. */
    val F = Vec2(5.25f, 2f)
    val J = Vec2(8.25f, 2f)

    val keys: List<Key>
    private val byId: Map<String, Key>
    private val faByUsage: Map<Int, Char>

    private class Spec(val id: String, val label: String, val fa: String, val usage: Int, val w: Float, val f: Finger, val mod: Int = 0)

    init {
        val lp = Finger.L_PINKY; val lr = Finger.L_RING; val lm = Finger.L_MIDDLE; val li = Finger.L_INDEX
        val ri = Finger.R_INDEX; val rm = Finger.R_MIDDLE; val rr = Finger.R_RING; val rp = Finger.R_PINKY
        val th = Finger.THUMB
        fun l(c: Char) = 0x04 + (c - 'a')
        val rows = listOf(
            listOf(
                Spec("grave", "`", "‍", 0x35, 1f, lp),
                Spec("1", "1", "۱", 0x1E, 1f, lp), Spec("2", "2", "۲", 0x1F, 1f, lr), Spec("3", "3", "۳", 0x20, 1f, lm),
                Spec("4", "4", "۴", 0x21, 1f, li), Spec("5", "5", "۵", 0x22, 1f, li), Spec("6", "6", "۶", 0x23, 1f, ri),
                Spec("7", "7", "۷", 0x24, 1f, ri), Spec("8", "8", "۸", 0x25, 1f, rm), Spec("9", "9", "۹", 0x26, 1f, rr),
                Spec("0", "0", "۰", 0x27, 1f, rp), Spec("minus", "-", "-", 0x2D, 1f, rp), Spec("equal", "=", "=", 0x2E, 1f, rp),
                Spec("bksp", "⌫", "⌫", Hid.BKSP, 2f, rp),
            ),
            listOf(
                Spec("tab", "Tab", "Tab", Hid.TAB, 1.5f, lp),
                Spec("q", "Q", "ض", l('q'), 1f, lp), Spec("w", "W", "ص", l('w'), 1f, lr), Spec("e", "E", "ث", l('e'), 1f, lm),
                Spec("r", "R", "ق", l('r'), 1f, li), Spec("t", "T", "ف", l('t'), 1f, li), Spec("y", "Y", "غ", l('y'), 1f, ri),
                Spec("u", "U", "ع", l('u'), 1f, ri), Spec("i", "I", "ه", l('i'), 1f, rm), Spec("o", "O", "خ", l('o'), 1f, rr),
                Spec("p", "P", "ح", l('p'), 1f, rp), Spec("lbr", "[", "ج", 0x2F, 1f, rp), Spec("rbr", "]", "چ", 0x30, 1f, rp),
                Spec("bslash", "\\", "\\", 0x31, 1.5f, rp),
            ),
            listOf(
                Spec("caps", "Caps", "Caps", Hid.CAPS, 1.75f, lp),
                Spec("a", "A", "ش", l('a'), 1f, lp), Spec("s", "S", "س", l('s'), 1f, lr), Spec("d", "D", "ی", l('d'), 1f, lm),
                Spec("f", "F", "ب", l('f'), 1f, li), Spec("g", "G", "ل", l('g'), 1f, li), Spec("h", "H", "ا", l('h'), 1f, ri),
                Spec("j", "J", "ت", l('j'), 1f, ri), Spec("k", "K", "ن", l('k'), 1f, rm), Spec("l", "L", "م", l('l'), 1f, rr),
                Spec("semi", ";", "ک", 0x33, 1f, rp), Spec("quote", "'", "گ", 0x34, 1f, rp),
                Spec("enter", "Enter", "Enter", Hid.ENTER, 2.25f, rp),
            ),
            listOf(
                Spec("lshift", "Shift", "Shift", 0xE1, 2.25f, lp, Hid.MOD_SHIFT),
                Spec("z", "Z", "ظ", l('z'), 1f, lp), Spec("x", "X", "ط", l('x'), 1f, lr), Spec("c", "C", "ز", l('c'), 1f, lm),
                Spec("v", "V", "ر", l('v'), 1f, li), Spec("b", "B", "ذ", l('b'), 1f, li), Spec("n", "N", "د", l('n'), 1f, ri),
                Spec("m", "M", "پ", l('m'), 1f, ri), Spec("comma", ",", "و", 0x36, 1f, rm), Spec("dot", ".", ".", 0x37, 1f, rr),
                Spec("slash", "/", "/", 0x38, 1f, rp),
                Spec("rshift", "Shift", "Shift", 0xE5, 2.75f, rp, Hid.MOD_SHIFT),
            ),
            listOf(
                Spec("ctrl", "Ctrl", "Ctrl", 0xE0, 1.5f, lp, Hid.MOD_CTRL),
                Spec("win", "Win", "Win", 0xE3, 1.25f, lp, Hid.MOD_GUI),
                Spec("alt", "Alt", "Alt", 0xE2, 1.25f, lp, Hid.MOD_ALT),
                Spec("space", "Space", "فاصله", Hid.SPACE, 6.25f, th),
                Spec("left", "←", "←", Hid.LEFT, 1f, rp), Spec("down", "↓", "↓", Hid.DOWN, 1f, rp),
                Spec("up", "↑", "↑", Hid.UP, 1f, rp), Spec("right", "→", "→", Hid.RIGHT, 1f, rp),
            ),
        )
        val list = ArrayList<Key>()
        rows.forEachIndexed { y, row ->
            var x = 0f
            for (s in row) {
                list.add(Key(s.id, s.label, s.fa, s.usage, x + s.w / 2f, y.toFloat(), s.w, s.f, s.mod))
                x += s.w
            }
        }
        keys = list
        byId = list.associateBy { it.id }
        faByUsage = list.filter { it.fa.length == 1 && it.modifier == 0 && it.usage != Hid.SPACE }
            .associate { it.usage to it.fa[0] }
    }

    fun byId(id: String): Key? = byId[id]
    fun faChar(usage: Int): Char? = faByUsage[usage]

    /**
     * Finds the key under keyboard point (u, v). When [finger] is given, keys that belong to another
     * finger get a small penalty, which fixes most near-miss taps on key borders.
     */
    fun keyAt(u: Float, v: Float, finger: Finger?, bias: Float = 0.3f, maxDist: Float = 0.6f): Key? {
        if (v < -0.8f || v > 4.8f || u < -0.8f || u > 15.8f) return null
        var best: Key? = null
        var bestScore = Float.MAX_VALUE
        for (k in keys) {
            val dx = abs(u - k.cx) - k.w / 2f
            val dy = abs(v - k.cy) - 0.5f
            var score = hypot(max(dx, 0f), max(dy, 0f))
            if (finger != null && k.finger != finger) score += bias
            if (score < bestScore) { bestScore = score; best = k }
        }
        return if (bestScore <= maxDist) best else null
    }
}
