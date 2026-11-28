package com.couchpad.remote

import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.couchpad.remote.bt.LinkState
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Drives the real UI on a phone that is paired with a PC. Every press goes
 * through Bluetooth to the PC, where e2e/harness.ps1 records what Windows
 * receives; e2e/run-e2e.ps1 then checks that recording.
 *
 * This test only fails on the phone side (not connected, or a report the
 * Bluetooth stack refused). The PC-side check is the verdict.
 */
@RunWith(AndroidJUnit4::class)
class CouchpadE2ETest {

    // Before the rule launches the activity: endless animations never let Compose go idle.
    init { com.couchpad.remote.ui.AmbientMotion.enabled = false }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val app: App get() = ApplicationProvider.getApplicationContext()

    @Before fun waitForPc() {
        compose.activityRule.scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        val deadline = SystemClock.uptimeMillis() + 60_000
        while (app.peripheral.state.value !is LinkState.Connected) {
            if (SystemClock.uptimeMillis() > deadline) {
                fail("Phone never connected to a PC (state=${app.peripheral.state.value}). Pair the phone with the PC first.")
            }
            Thread.sleep(250)
        }
        Log.i(TAG, "connected: ${app.peripheral.state.value}")
        Thread.sleep(2500) // let Windows finish loading the keyboard/mouse drivers
    }

    private fun step(name: String) = Log.i(TAG, "step: $name")

    private fun tap(tag: String, gap: Long = 350) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
        Thread.sleep(gap)
    }

    @Test fun everyControlReachesThePc() {
        val failedBefore = app.controller.failedSends

        step("dpad")
        listOf("dpad_up", "dpad_down", "dpad_left", "dpad_right", "dpad_ok").forEach { tap(it) }

        step("nav")
        tap("btn_back")  // Alt+Left
        tap("btn_menu")  // context-menu key

        step("media")
        tap("btn_play"); tap("btn_play"); tap("btn_next"); tap("btn_prev")

        step("volume")
        tap("btn_vol_up", gap = 700); tap("btn_vol_down", gap = 700)
        tap("btn_mute", gap = 700); tap("btn_mute", gap = 700)

        step("typing") // the path voice input uses once speech becomes text
        app.controller.typeText("Hi 42!")
        Thread.sleep(1500)

        step("trackpad")
        tap("tab_trackpad", gap = 900)
        val pad = compose.onNodeWithTag("trackpad")
        pad.performTouchInput { swipeRight(startX = left + width * 0.1f, endX = left + width * 0.6f, durationMillis = 400) }
        Thread.sleep(400)
        pad.performTouchInput { swipeLeft(startX = left + width * 0.6f, endX = left + width * 0.1f, durationMillis = 400) }
        Thread.sleep(400)
        pad.performTouchInput { down(Offset(width * 0.4f, height * 0.5f)); up() } // tap = left click
        Thread.sleep(500)
        pad.performTouchInput { // two-finger tap = right click
            down(0, Offset(width * 0.3f, height * 0.5f)); down(1, Offset(width * 0.5f, height * 0.5f))
            up(0); up(1)
        }
        Thread.sleep(500)
        pad.performTouchInput { // two fingers move up = scroll down
            down(0, Offset(width * 0.3f, height * 0.7f)); down(1, Offset(width * 0.5f, height * 0.7f))
            repeat(12) { moveBy(0, Offset(0f, -30f), 0); moveBy(1, Offset(0f, -30f)) }
            up(0); up(1)
        }
        Thread.sleep(500)
        pad.performTouchInput { // two fingers move down = scroll up
            down(0, Offset(width * 0.3f, height * 0.3f)); down(1, Offset(width * 0.5f, height * 0.3f))
            repeat(12) { moveBy(0, Offset(0f, 30f), 0); moveBy(1, Offset(0f, 30f)) }
            up(0); up(1)
        }
        Thread.sleep(500)
        tap("btn_left_click", gap = 500)
        tap("btn_right_click", gap = 500)

        step("home") // Win+D twice: show desktop, then bring windows back
        tap("tab_remote", gap = 900)
        tap("btn_home", gap = 1500)
        tap("btn_home", gap = 1500)

        // Long press is a separate gesture path; check it fires too (Esc).
        compose.onNodeWithTag("btn_back").performTouchInput { longClick() }
        Thread.sleep(800)

        step("done")
        assertEquals("reports the Bluetooth stack refused", failedBefore, app.controller.failedSends)
        Log.i(TAG, "sent ${app.controller.totalSends} reports")
    }

    companion object {
        private const val TAG = "CouchpadE2E"

        init {
            // Runs before the activity launches: endless animations keep Compose busy forever.
            com.couchpad.remote.ui.AmbientMotion.enabled = false
        }
    }
}
