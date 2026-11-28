package com.couchpad.remote.hid

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.hypot
import kotlin.math.min

/** Anything that can deliver a HID input report to the connected PC. */
fun interface HidSender {
    fun sendReport(id: Int, data: ByteArray): Boolean

    /** True when the link can type text directly (any language), not just US key presses. */
    fun canSendText(): Boolean = false
    fun sendText(text: String): Boolean = false
}

/**
 * Turns remote actions into HID reports. All sends go through [executor]
 * (one background thread in the app) so the UI never blocks on Bluetooth
 * and reports always leave in the order they were requested.
 */
class RemoteController(
    private val sender: HidSender,
    private val executor: Executor,
    private val typingPaceMs: Long = 0,
) {
    private val failures = AtomicInteger(0)
    private val sent = AtomicInteger(0)

    /** Reports the PC refused or that had no connection to go to. */
    val failedSends: Int get() = failures.get()
    val totalSends: Int get() = sent.get()

    @Volatile private var mouseButtons = 0

    private fun send(id: Int, data: ByteArray) {
        sent.incrementAndGet()
        if (!sender.sendReport(id, data)) failures.incrementAndGet()
    }

    private fun post(block: () -> Unit) = executor.execute(block)

    // ---- keyboard ----

    fun keyDown(key: Int, mods: Int = 0) = post { send(ReportId.KEYBOARD, Reports.keyboard(mods, key)) }
    fun keyUp() = post { send(ReportId.KEYBOARD, Reports.KEYBOARD_RELEASE) }

    fun tapKey(key: Int, mods: Int = 0) = post {
        send(ReportId.KEYBOARD, Reports.keyboard(mods, key))
        send(ReportId.KEYBOARD, Reports.KEYBOARD_RELEASE)
    }

    /** Presses a modifier on its own, e.g. the Windows key to open Start. */
    fun tapModifier(mods: Int) = post {
        send(ReportId.KEYBOARD, Reports.keyboard(mods))
        send(ReportId.KEYBOARD, Reports.KEYBOARD_RELEASE)
    }

    /**
     * Types [text] using a US keyboard layout.
     * @return the characters that were skipped because a keyboard can't type them.
     */
    fun typeText(text: String): String {
        if (sender.canSendText()) {
            post {
                sent.incrementAndGet()
                if (!sender.sendText(text)) failures.incrementAndGet()
            }
            return ""
        }
        val skipped = StringBuilder()
        val strokes = text.mapNotNull { c -> UsLayout.strokeFor(c).also { if (it == null) skipped.append(c) } }
        post {
            for (s in strokes) {
                send(ReportId.KEYBOARD, Reports.keyboard(s.mods, s.key))
                pace()
                send(ReportId.KEYBOARD, Reports.KEYBOARD_RELEASE)
                pace()
            }
        }
        return skipped.toString()
    }

    private fun pace() {
        if (typingPaceMs > 0) Thread.sleep(typingPaceMs)
    }

    // ---- media + power ----

    fun consumerDown(usage: Int) = post { send(ReportId.CONSUMER, Reports.consumer(usage)) }
    fun consumerUp() = post { send(ReportId.CONSUMER, Reports.consumer(0)) }
    fun tapConsumer(usage: Int) = post {
        send(ReportId.CONSUMER, Reports.consumer(usage))
        send(ReportId.CONSUMER, Reports.consumer(0))
    }

    fun tapSystem(usage: Int) = post {
        send(ReportId.SYSTEM, Reports.system(usage))
        send(ReportId.SYSTEM, Reports.system(0))
    }

    // ---- mouse ----

    fun move(dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        post {
            for ((x, y) in Reports.splitMove(dx, dy)) send(ReportId.MOUSE, Reports.mouse(mouseButtons, x, y))
        }
    }

    fun scroll(wheel: Int, pan: Int = 0) {
        if (wheel == 0 && pan == 0) return
        post { send(ReportId.MOUSE, Reports.mouse(mouseButtons, 0, 0, wheel, pan)) }
    }

    fun buttonDown(button: Int) = post {
        mouseButtons = mouseButtons or button
        send(ReportId.MOUSE, Reports.mouse(mouseButtons, 0, 0))
    }

    fun buttonUp(button: Int) = post {
        mouseButtons = mouseButtons and button.inv()
        send(ReportId.MOUSE, Reports.mouse(mouseButtons, 0, 0))
    }

    fun click(button: Int) {
        buttonDown(button)
        buttonUp(button)
    }

    /** Releases every key and button, e.g. when the connection drops mid-press. */
    fun releaseAll() = post {
        mouseButtons = 0
        send(ReportId.KEYBOARD, Reports.KEYBOARD_RELEASE)
        send(ReportId.CONSUMER, Reports.consumer(0))
        send(ReportId.MOUSE, Reports.mouse(0, 0, 0))
    }
}

/**
 * Converts finger movement on the phone (pixels) into mouse counts, with
 * pointer acceleration and sub-pixel carry so slow drags still move.
 */
class PointerAccumulator(var speed: Float = 1.6f) {
    private var rx = 0f
    private var ry = 0f
    private var rWheel = 0f
    private var rPan = 0f

    fun move(dxPx: Float, dyPx: Float, density: Float): Pair<Int, Int> {
        val dxDp = dxPx / density
        val dyDp = dyPx / density
        val accel = 1f + min(hypot(dxDp, dyDp) / 12f, 1.6f)
        val fx = dxDp * speed * accel + rx
        val fy = dyDp * speed * accel + ry
        val ix = fx.toInt()
        val iy = fy.toInt()
        rx = fx - ix; ry = fy - iy
        return ix to iy
    }

    /** One wheel notch per [stepDp] of travel. Returns (wheel, pan). */
    fun scroll(wheelDp: Float, panDp: Float, stepDp: Float = 22f): Pair<Int, Int> {
        val fw = wheelDp / stepDp + rWheel
        val fp = panDp / stepDp + rPan
        val iw = fw.toInt()
        val ip = fp.toInt()
        rWheel = fw - iw; rPan = fp - ip
        return iw to ip
    }

    fun reset() {
        rx = 0f; ry = 0f; rWheel = 0f; rPan = 0f
    }
}
