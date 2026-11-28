package com.couchpad.remote.hid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Walks the report descriptor like a HID host does and checks that every
 * report the app sends has exactly the length the PC will expect.
 */
class HidDescriptorTest {

    private data class Parsed(
        val inputBits: Map<Int, Int>,
        val outputBits: Map<Int, Int>,
        val openCollections: Int,
        val topLevelUsages: List<Pair<Int, Int>>,
    )

    private fun parse(bytes: ByteArray): Parsed {
        val input = linkedMapOf<Int, Int>()
        val output = linkedMapOf<Int, Int>()
        val tops = mutableListOf<Pair<Int, Int>>()
        var reportId = 0
        var size = 0
        var count = 0
        var usagePage = 0
        var lastUsage = 0
        var depth = 0
        var i = 0
        while (i < bytes.size) {
            val prefix = bytes[i].toInt() and 0xFF
            val len = when (prefix and 0x03) { 3 -> 4; else -> prefix and 0x03 }
            var value = 0
            for (b in 0 until len) value = value or ((bytes[i + 1 + b].toInt() and 0xFF) shl (8 * b))
            when (prefix and 0xFC) {
                0x84 -> reportId = value
                0x74 -> size = value
                0x94 -> count = value
                0x04 -> usagePage = value
                0x08 -> lastUsage = value
                0x80 -> input[reportId] = (input[reportId] ?: 0) + size * count
                0x90 -> output[reportId] = (output[reportId] ?: 0) + size * count
                0xA0 -> { if (depth == 0) tops += usagePage to lastUsage; depth++ }
                0xC0 -> depth--
            }
            i += 1 + len
        }
        return Parsed(input, output, depth, tops)
    }

    @Test fun collectionsAreBalanced() {
        assertEquals(0, parse(HidDescriptor.BYTES).openCollections)
    }

    @Test fun inputReportLengthsMatchWhatTheAppSends() {
        val p = parse(HidDescriptor.BYTES)
        assertEquals(setOf(1, 2, 3, 4), p.inputBits.keys)
        for ((id, bits) in p.inputBits) {
            assertEquals("bits must be whole bytes for report $id", 0, bits % 8)
            assertEquals("report $id length", ReportId.inputLength(id), bits / 8)
        }
        assertEquals(8, Reports.keyboard(0, Key.UP).size)
        assertEquals(5, Reports.mouse(0, 1, 1).size)
        assertEquals(2, Reports.consumer(Consumer.MUTE).size)
        assertEquals(1, Reports.system(SystemKey.SLEEP).size)
    }

    @Test fun keyboardHasOneByteOfLedOutput() {
        assertEquals(mapOf(1 to 8), parse(HidDescriptor.BYTES).outputBits)
    }

    @Test fun exposesKeyboardMouseConsumerAndSystemCollections() {
        val tops = parse(HidDescriptor.BYTES).topLevelUsages
        assertEquals(listOf(0x01 to 0x06, 0x01 to 0x02, 0x0C to 0x01, 0x01 to 0x80), tops)
    }

    @Test fun descriptorFitsInOneSdpRecord() {
        assertTrue(HidDescriptor.BYTES.size < 512)
    }
}
