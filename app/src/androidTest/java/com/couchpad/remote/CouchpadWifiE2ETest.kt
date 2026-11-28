package com.couchpad.remote

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.couchpad.remote.wifi.AgentLink
import com.couchpad.remote.wifi.PcInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phone UI -> Wi-Fi -> Couchpad agent -> Windows. Run by e2e/run-e2e.ps1 -Mode wifi,
 * which starts a test agent (dry-run: power actions are logged, not done) and
 * checks what Windows received. Instrumentation args: pcHost, pcPort, pcCode.
 */
@RunWith(AndroidJUnit4::class)
class CouchpadWifiE2ETest {

    // Before the rule launches the activity: endless animations never let Compose go idle.
    // (Not in a companion object: Kotlin only runs that on first use, which `const val TAG` never triggers.)
    init { com.couchpad.remote.ui.AmbientMotion.enabled = false }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app: App get() = ApplicationProvider.getApplicationContext()
    private val args = InstrumentationRegistry.getArguments()
    private var previous: Pair<PcInfo, String?>? = null
    private var previousPath = InputPath.Auto

    @Before fun connect() {
        // Keep the screen on for the run: HyperOS freezes apps once the phone locks.
        compose.activityRule.scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        previous = app.agent.savedPc()?.let { it to app.agent.savedCode(it.id) }
        previousPath = app.router.path.value
        val host = args.getString("pcHost") ?: error("pass -e pcHost <PC address>")
        val pc = PcInfo(TEST_ID, "E2E", host, args.getString("pcPort")!!.toInt())
        app.agent.connect(pc, args.getString("pcCode")!!)
        app.router.setPath(InputPath.WiFi)
        val deadline = SystemClock.uptimeMillis() + 20_000
        while ((app.agent.link.value as? AgentLink.Connected)?.pc?.port != pc.port) {
            if (SystemClock.uptimeMillis() > deadline) fail("Phone never reached the PC agent (state=${app.agent.link.value}).")
            Thread.sleep(200)
        }
        while (app.agent.state.value == null && SystemClock.uptimeMillis() < deadline) Thread.sleep(100)
        Thread.sleep(2500) // first ping, so the header shows latency
        Log.i(TAG, "connected: ${app.agent.link.value}")
    }

    @After fun restore() {
        app.router.setPath(previousPath)
        val prev = previous
        // Reconnect the user's own PC; never "restore" a test agent left over from an aborted run.
        if (prev != null && prev.first.id != TEST_ID && prev.second != null) app.agent.connect(prev.first, prev.second!!)
        else app.agent.disconnect()
    }

    private fun tap(tag: String, gap: Long = 350) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
        Thread.sleep(gap)
    }

    private fun step(s: String) = Log.i(TAG, "step: $s")

    @Test fun everyControlReachesThePcOverWifi() {
        val failedBefore = app.controller.failedSends

        step("header shows the agent link with latency")
        compose.onNodeWithTag("link_status").assertTextContains(" ms", substring = true)

        step("now playing card mirrors the PC")
        val media = app.agent.state.value?.media
        if (media != null) compose.onNodeWithTag("np_title").assertTextContains(media.title)
        else compose.onNodeWithTag("np_title").assertTextContains("Nothing playing")

        step("dpad")
        listOf("dpad_up", "dpad_down", "dpad_left", "dpad_right", "dpad_ok").forEach { tap(it) }
        step("nav")
        tap("btn_back"); tap("btn_menu")
        step("media")
        tap("btn_play"); tap("btn_play"); tap("btn_next"); tap("btn_prev")
        step("volume keys")
        tap("btn_vol_up", 700); tap("btn_vol_down", 700)

        step("mute via the agent, and the UI shows it")
        val startVol = app.agent.state.value!!.volume
        val startMuted = app.agent.state.value!!.muted
        tap("btn_mute", 300)
        waitFor { app.agent.state.value?.muted == !startMuted }
        compose.waitForIdle()
        if (!startMuted) compose.onNodeWithTag("vol_label").assertTextContains("Muted")
        else compose.onNodeWithTag("vol_label").assertTextContains(startVol.toString())
        tap("btn_mute", 300)
        waitFor { app.agent.state.value?.muted == startMuted }

        step("exact volume: tap a quarter of the way along the bar")
        compose.onNodeWithTag("vol_track").performTouchInput { down(Offset(width * 0.25f, height * 0.5f)); up() }
        waitFor { app.agent.state.value?.volume in 23..27 }
        compose.onNodeWithTag("vol_label").assertTextContains(app.agent.state.value!!.volume.toString())
        app.agent.setVolume(startVol)
        waitFor { app.agent.state.value?.volume == startVol }

        step("typing (what voice input does), including non-English text")
        app.controller.typeText("Héllo 42!")
        Thread.sleep(1200)

        step("trackpad")
        tap("tab_trackpad", 900)
        val res = app.agent.link.value.let { (it as AgentLink.Connected).info }
        compose.onNodeWithTag("pad_chip").assertTextContains("${res.screenW}×${res.screenH}", substring = true)
        val pad = compose.onNodeWithTag("trackpad")
        pad.performTouchInput { swipeRight(startX = left + width * 0.1f, endX = left + width * 0.6f, durationMillis = 400) }
        Thread.sleep(400)
        pad.performTouchInput { swipeLeft(startX = left + width * 0.6f, endX = left + width * 0.1f, durationMillis = 400) }
        Thread.sleep(400)
        pad.performTouchInput { down(Offset(width * 0.4f, height * 0.5f)); up() }
        Thread.sleep(500)
        pad.performTouchInput {
            down(0, Offset(width * 0.3f, height * 0.5f)); down(1, Offset(width * 0.5f, height * 0.5f)); up(0); up(1)
        }
        Thread.sleep(500)
        pad.performTouchInput {
            down(0, Offset(width * 0.3f, height * 0.7f)); down(1, Offset(width * 0.5f, height * 0.7f))
            repeat(12) { moveBy(0, Offset(0f, -30f), 0); moveBy(1, Offset(0f, -30f)) }
            up(0); up(1)
        }
        Thread.sleep(500)
        pad.performTouchInput {
            down(0, Offset(width * 0.3f, height * 0.3f)); down(1, Offset(width * 0.5f, height * 0.3f))
            repeat(12) { moveBy(0, Offset(0f, 30f), 0); moveBy(1, Offset(0f, 30f)) }
            up(0); up(1)
        }
        Thread.sleep(500)
        tap("btn_left_click", 500)
        tap("btn_right_click", 500)
        tap("tab_remote", 900)

        step("power sheet: every action reaches the PC (test agent only logs them)")
        for (opt in listOf("opt_lock", "opt_sleep", "opt_restart")) {
            tap("btn_power", 900)
            tap(opt, 1200)
        }
        tap("btn_power", 900)
        // Hold to confirm: press, let the 0.9 s fill run on the test clock, release.
        compose.onNodeWithTag("btn_shutdown").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(1300)
        compose.onNodeWithTag("btn_shutdown").performTouchInput { up() }
        compose.waitForIdle()
        Thread.sleep(1500)

        step("home")
        tap("btn_home", 1500)
        tap("btn_home", 1500)
        compose.onNodeWithTag("btn_back").performTouchInput { longClick() }
        Thread.sleep(800)

        step("done")
        assertEquals("reports that couldn't be sent", failedBefore, app.controller.failedSends)
        assertTrue(app.agent.isConnected)
    }

    private fun waitFor(timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (!cond()) {
            if (SystemClock.uptimeMillis() > end) fail("timed out waiting")
            Thread.sleep(100)
        }
    }

    companion object {
        private const val TAG = "CouchpadE2E"
        private const val TEST_ID = "e2e-agent"
    }
}
