package com.couchpad.remote.hid

import org.junit.Assert.assertEquals
import org.junit.Test

class RemoteControllerTest {

    private class Recorder(var accept: Boolean = true) : HidSender {
        val log = mutableListOf<Pair<Int, List<Int>>>()
        override fun sendReport(id: Int, data: ByteArray): Boolean {
            log += id to data.map { it.toInt() and 0xFF }
            return accept
        }
    }

    private val rec = Recorder()
    private val ctl = RemoteController(rec, Runnable::run)

    private fun kb(mods: Int, key: Int) = ReportId.KEYBOARD to listOf(mods, 0, key, 0, 0, 0, 0, 0)
    private val kbUp = ReportId.KEYBOARD to List(8) { 0 }

    @Test fun tapKeySendsPressThenRelease() {
        ctl.tapKey(Key.UP)
        assertEquals(listOf(kb(0, Key.UP), kbUp), rec.log)
    }

    @Test fun holdKeyIsDownUntilReleased() {
        ctl.keyDown(Key.RIGHT)
        assertEquals(listOf(kb(0, Key.RIGHT)), rec.log)
        ctl.keyUp()
        assertEquals(listOf(kb(0, Key.RIGHT), kbUp), rec.log)
    }

    @Test fun combosCarryModifiers() {
        ctl.tapKey(Key.LEFT, Mod.ALT)
        ctl.tapKey(Key.D, Mod.GUI)
        ctl.tapModifier(Mod.GUI)
        assertEquals(
            listOf(kb(Mod.ALT, Key.LEFT), kbUp, kb(Mod.GUI, Key.D), kbUp, ReportId.KEYBOARD to listOf(Mod.GUI, 0, 0, 0, 0, 0, 0, 0), kbUp),
            rec.log,
        )
    }

    @Test fun typingReleasesBetweenRepeatedLetters() {
        val skipped = ctl.typeText("Hoo!")
        assertEquals("", skipped)
        assertEquals(
            listOf(kb(Mod.SHIFT, 0x0B), kbUp, kb(0, 0x12), kbUp, kb(0, 0x12), kbUp, kb(Mod.SHIFT, 0x1E), kbUp),
            rec.log,
        )
    }

    @Test fun typingSkipsUntypeableCharacters() {
        assertEquals("é", ctl.typeText("café"))
        assertEquals(6, rec.log.size) // c, a, f -> 3 presses + 3 releases
    }

    @Test fun mediaKeysUseConsumerReport() {
        ctl.tapConsumer(Consumer.VOLUME_UP)
        assertEquals(listOf(ReportId.CONSUMER to listOf(0xE9, 0), ReportId.CONSUMER to listOf(0, 0)), rec.log)
    }

    @Test fun powerUsesSystemReport() {
        ctl.tapSystem(SystemKey.SLEEP)
        assertEquals(listOf(ReportId.SYSTEM to listOf(0x82), ReportId.SYSTEM to listOf(0)), rec.log)
    }

    @Test fun buttonsStayHeldWhileMoving() {
        ctl.buttonDown(MouseButton.LEFT)
        ctl.move(10, -4)
        ctl.buttonUp(MouseButton.LEFT)
        ctl.move(1, 0)
        assertEquals(
            listOf(
                ReportId.MOUSE to listOf(1, 0, 0, 0, 0),
                ReportId.MOUSE to listOf(1, 10, 0xFC, 0, 0), // -4
                ReportId.MOUSE to listOf(0, 0, 0, 0, 0),
                ReportId.MOUSE to listOf(0, 1, 0, 0, 0),
            ),
            rec.log,
        )
    }

    @Test fun bigMovesAreSplitAndZeroMovesSkipped() {
        ctl.move(0, 0)
        ctl.move(300, 0)
        assertEquals(3, rec.log.size)
        assertEquals(300, rec.log.sumOf { it.second[1] })
    }

    @Test fun scrollSendsWheelAndPan() {
        ctl.scroll(-2, 1)
        assertEquals(listOf(ReportId.MOUSE to listOf(0, 0, 0, 0xFE, 1)), rec.log) // wheel -2
    }

    @Test fun failedSendsAreCounted() {
        rec.accept = false
        ctl.tapKey(Key.ENTER)
        assertEquals(2, ctl.failedSends)
        assertEquals(2, ctl.totalSends)
    }

    @Test fun pointerAccumulatorCarriesSubPixelMotion() {
        val acc = PointerAccumulator(speed = 1f)
        var total = 0
        repeat(10) { total += acc.move(0.3f, 0f, density = 1f).first }
        // ten 0.3dp moves (with tiny acceleration) must add up to ~3 counts, not 0
        assert(total in 3..4) { "total=$total" }
    }

    @Test fun pointerAccumulatorAcceleratesFastSwipes() {
        val slow = PointerAccumulator(1f).move(2f, 0f, 1f).first
        val fast = PointerAccumulator(1f).move(40f, 0f, 1f).first
        assert(fast > slow * 20) { "slow=$slow fast=$fast" }
    }

    @Test fun scrollAccumulatorMakesWholeNotches() {
        val acc = PointerAccumulator()
        assertEquals(0 to 0, acc.scroll(10f, 0f))
        assertEquals(1 to 0, acc.scroll(15f, 0f)) // 25dp total -> 1 notch, 3dp carried
        assertEquals(-2 to 1, acc.scroll(-50f, 23f))
    }
}
