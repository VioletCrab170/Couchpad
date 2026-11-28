package com.couchpad.remote.hid

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportsTest {

    private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

    @Test fun keyboardReportLayout() {
        assertArrayEquals(bytes(0x04, 0, 0x50, 0, 0, 0, 0, 0), Reports.keyboard(Mod.ALT, Key.LEFT))
        assertArrayEquals(ByteArray(8), Reports.KEYBOARD_RELEASE)
    }

    @Test fun consumerIsLittleEndian16Bit() {
        assertArrayEquals(bytes(0xCD, 0x00), Reports.consumer(Consumer.PLAY_PAUSE))
        assertArrayEquals(bytes(0x38, 0x02), Reports.consumer(0x238))
    }

    @Test fun mouseClampsToSignedByte() {
        assertArrayEquals(bytes(1, 127, 0x81, 0, 0), Reports.mouse(MouseButton.LEFT, 500, -500))
        assertArrayEquals(bytes(0, 0, 0, 3, 0xFE), Reports.mouse(0, 0, 0, 3, -2))
    }

    @Test fun splitMoveKeepsTheExactTotal() {
        for ((dx, dy) in listOf(0 to 0, 5 to -3, 127 to 127, 128 to 0, 300 to -1000, -999 to 401)) {
            val parts = Reports.splitMove(dx, dy)
            assertEquals(dx, parts.sumOf { it.first })
            assertEquals(dy, parts.sumOf { it.second })
            parts.forEach { (x, y) -> assert(x in -127..127 && y in -127..127) }
        }
        assertEquals(1, Reports.splitMove(127, -127).size)
        assertEquals(8, Reports.splitMove(1000, 0).size)
    }

    @Test fun usLayoutLettersDigitsAndSymbols() {
        assertEquals(KeyStroke(0, 0x04), UsLayout.strokeFor('a'))
        assertEquals(KeyStroke(Mod.SHIFT, 0x0B), UsLayout.strokeFor('H'))
        assertEquals(KeyStroke(0, 0x27), UsLayout.strokeFor('0'))
        assertEquals(KeyStroke(0, 0x1E), UsLayout.strokeFor('1'))
        assertEquals(KeyStroke(0, 0x26), UsLayout.strokeFor('9'))
        assertEquals(KeyStroke(Mod.SHIFT, 0x1E), UsLayout.strokeFor('!'))
        assertEquals(KeyStroke(Mod.SHIFT, 0x26), UsLayout.strokeFor('('))
        assertEquals(KeyStroke(Mod.SHIFT, 0x27), UsLayout.strokeFor(')'))
        assertEquals(KeyStroke(Mod.SHIFT, 0x38), UsLayout.strokeFor('?'))
        assertEquals(KeyStroke(0, Key.SPACE), UsLayout.strokeFor(' '))
        assertEquals(KeyStroke(0, Key.ENTER), UsLayout.strokeFor('\n'))
        assertNull(UsLayout.strokeFor('é'))
        assertNull(UsLayout.strokeFor("😀"[0]))
    }

    @Test fun everyPrintableAsciiCharIsTypeable() {
        for (c in ' '..'~') assert(UsLayout.strokeFor(c) != null) { "can't type '$c'" }
    }
}
