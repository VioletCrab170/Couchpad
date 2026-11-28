package com.couchpad.remote

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.couchpad.remote.wifi.PcInfo
import org.junit.After
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Presses every control (no PC needed) and checks nothing crashes, including rapid
 * presses and long holds of the mouse buttons, which used to crash on a negative
 * corner size. Saves screenshots to the app's files dir for review.
 *
 * Safe to run while paired: all input is suppressed and the Wi-Fi link to the PC is
 * dropped first, then restored, so nothing reaches a real computer.
 */
@RunWith(AndroidJUnit4::class)
class UiSmokeTest {
    init { com.couchpad.remote.ui.AmbientMotion.enabled = false }

    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val app: App get() = ApplicationProvider.getApplicationContext()
    private var previous: Pair<PcInfo, String>? = null

    @Before fun isolate() {
        app.router.suppressed = true
        previous = app.agent.savedPc()?.let { pc -> app.agent.savedCode(pc.id)?.let { pc to it } }
        app.agent.disconnect()
        compose.activityRule.scenario.onActivity { it.window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        compose.waitForIdle()
    }

    @After fun restore() {
        app.router.suppressed = false
        previous?.let { (pc, code) -> app.agent.connect(pc, code) }
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(700)
        val bmp: Bitmap? = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull(bmp)
        val dir = File(app.getExternalFilesDir(null), "shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tap(tag: String) { compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }

    private fun hold(tag: String, ms: Long) {
        compose.onNodeWithTag(tag).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(ms)
        compose.onNodeWithTag(tag).performTouchInput { up() }
        compose.waitForIdle()
    }

    @Test fun a_everyControlWithoutCrashing() {
        shot("1-remote")
        for (t in listOf("dpad_up", "dpad_right", "dpad_down", "dpad_left", "dpad_ok", "btn_back", "btn_home", "btn_menu",
            "btn_prev", "btn_play", "btn_play", "btn_next", "btn_vol_down", "btn_vol_up", "btn_mute", "btn_mute")) tap(t)
        hold("dpad_ok", 400)
        hold("dpad_up", 700)
        hold("btn_back", 800)   // long press -> Escape
        hold("btn_vol_up", 900) // repeats

        tap("tab_trackpad")
        shot("2-trackpad")
        // The old crash: springy corners overshooting below zero on release.
        repeat(12) { tap("btn_left_click"); tap("btn_right_click") }
        repeat(4) { hold("btn_left_click", 50); hold("btn_right_click", 1200) }
        val pad = compose.onNodeWithTag("trackpad")
        pad.performTouchInput { swipeRight(startX = left + width * 0.1f, endX = left + width * 0.6f, durationMillis = 300) }
        pad.performTouchInput { swipeLeft(startX = left + width * 0.6f, endX = left + width * 0.1f, durationMillis = 300) }
        pad.performTouchInput { down(Offset(width * 0.4f, height * 0.5f)); up() }
        compose.waitForIdle()
        tap("tab_remote")
        shot("1b-remote-after")
    }

    @Test fun b_powerSheet() { tap("btn_power"); shot("3-power") }

    @Test fun c_yourPcSheet() { tap("host_chip"); Thread.sleep(1800); shot("4-your-pc") }

    @Test fun d_typeDialog() { tap("btn_keyboard"); shot("5-type") }
}
