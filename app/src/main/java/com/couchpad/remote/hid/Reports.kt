package com.couchpad.remote.hid

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max

/** Keyboard modifier bits (byte 0 of the keyboard report). */
object Mod {
    const val CTRL = 0x01
    const val SHIFT = 0x02
    const val ALT = 0x04
    const val GUI = 0x08 // Windows key
}

/** USB HID keyboard usages (page 0x07). */
object Key {
    const val A = 0x04
    const val D = 0x07
    const val L = 0x0F
    const val ENTER = 0x28
    const val ESC = 0x29
    const val BACKSPACE = 0x2A
    const val TAB = 0x2B
    const val SPACE = 0x2C
    const val RIGHT = 0x4F
    const val LEFT = 0x50
    const val DOWN = 0x51
    const val UP = 0x52
    const val APPLICATION = 0x65 // context-menu key
}

/** Consumer page (0x0C) usages. */
object Consumer {
    const val PLAY_PAUSE = 0xCD
    const val NEXT = 0xB5
    const val PREVIOUS = 0xB6
    const val MUTE = 0xE2
    const val VOLUME_UP = 0xE9
    const val VOLUME_DOWN = 0xEA
}

/** Generic Desktop system-control usages. */
object SystemKey {
    const val POWER_DOWN = 0x81
    const val SLEEP = 0x82
    const val WAKE = 0x83
}

/** Mouse button bits. */
object MouseButton {
    const val LEFT = 0x01
    const val RIGHT = 0x02
    const val MIDDLE = 0x04
}

object Reports {
    fun keyboard(mods: Int, vararg keys: Int): ByteArray {
        require(keys.size <= 6) { "At most 6 keys per report" }
        val b = ByteArray(8)
        b[0] = mods.toByte()
        keys.forEachIndexed { i, k -> b[2 + i] = k.toByte() }
        return b
    }

    val KEYBOARD_RELEASE: ByteArray get() = ByteArray(8)

    fun mouse(buttons: Int, dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0): ByteArray =
        byteArrayOf(buttons.toByte(), clamp(dx), clamp(dy), clamp(wheel), clamp(pan))

    fun consumer(usage: Int): ByteArray =
        byteArrayOf((usage and 0xFF).toByte(), ((usage shr 8) and 0xFF).toByte())

    fun system(usage: Int): ByteArray = byteArrayOf(usage.toByte())

    private fun clamp(v: Int): Byte = v.coerceIn(-127, 127).toByte()

    /**
     * Splits a relative move into steps that each fit in a signed byte,
     * spreading the remainder so the total is exact.
     */
    fun splitMove(dx: Int, dy: Int): List<Pair<Int, Int>> {
        val steps = max(1, ceil(max(abs(dx), abs(dy)) / 127.0).toInt())
        if (steps == 1) return listOf(dx to dy)
        val out = ArrayList<Pair<Int, Int>>(steps)
        var sentX = 0
        var sentY = 0
        for (i in 1..steps) {
            val tx = dx * i / steps
            val ty = dy * i / steps
            out += (tx - sentX) to (ty - sentY)
            sentX = tx; sentY = ty
        }
        return out
    }
}

/** A key plus the modifiers needed to type one character on a US layout. */
data class KeyStroke(val mods: Int, val key: Int)

object UsLayout {
    private const val SHIFTED_DIGITS = ")!@#$%^&*("
    private val plain = mapOf(
        ' ' to Key.SPACE, '\n' to Key.ENTER, '\t' to Key.TAB,
        '-' to 0x2D, '=' to 0x2E, '[' to 0x2F, ']' to 0x30, '\\' to 0x31,
        ';' to 0x33, '\'' to 0x34, '`' to 0x35, ',' to 0x36, '.' to 0x37, '/' to 0x38,
    )
    private val shifted = mapOf(
        '_' to 0x2D, '+' to 0x2E, '{' to 0x2F, '}' to 0x30, '|' to 0x31,
        ':' to 0x33, '"' to 0x34, '~' to 0x35, '<' to 0x36, '>' to 0x37, '?' to 0x38,
    )

    /** Returns null for characters a US keyboard can't type (emoji, accents...). */
    fun strokeFor(c: Char): KeyStroke? = when (c) {
        in 'a'..'z' -> KeyStroke(0, Key.A + (c - 'a'))
        in 'A'..'Z' -> KeyStroke(Mod.SHIFT, Key.A + (c - 'A'))
        '0' -> KeyStroke(0, 0x27)
        in '1'..'9' -> KeyStroke(0, 0x1E + (c - '1'))
        else -> {
            val d = SHIFTED_DIGITS.indexOf(c)
            when {
                d == 0 -> KeyStroke(Mod.SHIFT, 0x27)
                d > 0 -> KeyStroke(Mod.SHIFT, 0x1E + d - 1)
                c in plain -> KeyStroke(0, plain.getValue(c))
                c in shifted -> KeyStroke(Mod.SHIFT, shifted.getValue(c))
                else -> null
            }
        }
    }
}
