package com.couchpad.remote

import android.app.Application
import com.couchpad.remote.bt.HidPeripheral
import com.couchpad.remote.hid.RemoteController
import com.couchpad.remote.wifi.AgentClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

class App : Application() {
    lateinit var peripheral: HidPeripheral
        private set
    lateinit var agent: AgentClient
        private set
    lateinit var router: InputRouter
        private set
    lateinit var controller: RemoteController
        private set

    private val _hue = MutableStateFlow(190f)
    /** Seed hue for the colour scheme (the design's teal is 190). */
    val hue: StateFlow<Float> = _hue.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        com.couchpad.remote.ui.theme.Fonts.init(assets)
        val prefs = getSharedPreferences("couchpad", MODE_PRIVATE)
        _hue.value = prefs.getFloat("hue", 190f)
        peripheral = HidPeripheral(this)
        agent = AgentClient(this)
        router = InputRouter(this, peripheral, agent)
        controller = RemoteController(
            sender = router,
            executor = Executors.newSingleThreadExecutor { r -> Thread(r, "hid-send").apply { priority = Thread.MAX_PRIORITY } },
            typingPaceMs = 6,
        )
        peripheral.onDisconnected = { controller.releaseAll() }
        agent.resume()
    }

    fun setHue(h: Float) {
        _hue.value = h
        getSharedPreferences("couchpad", MODE_PRIVATE).edit().putFloat("hue", h).apply()
    }
}
