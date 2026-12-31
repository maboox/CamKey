package com.maboox.camkey.core

/** USB HID keyboard usage codes (same codes are used by Bluetooth and the PC receiver). */
object Hid {
    const val MOD_CTRL = 0x01
    const val MOD_SHIFT = 0x02
    const val MOD_ALT = 0x04
    const val MOD_GUI = 0x08

    const val ENTER = 0x28
    const val ESC = 0x29
    const val BKSP = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C
    const val CAPS = 0x39
    const val INSERT = 0x49
    const val HOME = 0x4A
    const val PGUP = 0x4B
    const val DELETE = 0x4C
    const val END = 0x4D
    const val PGDN = 0x4E
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52
    const val F1 = 0x3A

    private val table: Map<Int, Pair<Char, Char>> = buildMap {
        for (i in 0 until 26) put(0x04 + i, ('a' + i) to ('A' + i))
        val n = "1234567890"; val s = "!@#$%^&*()"
        for (i in 0 until 10) put(0x1E + i, n[i] to s[i])
        put(SPACE, ' ' to ' ')
        put(0x2D, '-' to '_'); put(0x2E, '=' to '+'); put(0x2F, '[' to '{'); put(0x30, ']' to '}')
        put(0x31, '\\' to '|'); put(0x33, ';' to ':'); put(0x34, '\'' to '"'); put(0x35, '`' to '~')
        put(0x36, ',' to '<'); put(0x37, '.' to '>'); put(0x38, '/' to '?')
    }

    private val reverse: Map<Char, Pair<Int, Boolean>> = buildMap {
        table.forEach { (u, p) ->
            if (!containsKey(p.first)) put(p.first, u to false)
            if (!containsKey(p.second)) put(p.second, u to true)
        }
        put('\n', ENTER to false)
        put('\t', TAB to false)
    }

    fun toChar(usage: Int, shift: Boolean): Char? = table[usage]?.let { if (shift) it.second else it.first }
    fun forChar(c: Char): Pair<Int, Boolean>? = reverse[c]
}
