package com.couchpad.remote

import android.content.Context
import com.couchpad.remote.bt.HidPeripheral
import com.couchpad.remote.hid.HidSender
import com.couchpad.remote.wifi.AgentClient
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class InputPath(val label: String) { Auto("Auto"), WiFi("Wi-Fi"), Bluetooth("Bluetooth") }
enum class Route { WiFi, Bluetooth, None }

/**
 * Sends each keyboard/mouse report over whichever link is chosen. Auto uses
 * the PC agent when it's connected (it can type any language and never
 * depends on Windows' saved Bluetooth layout), otherwise Bluetooth.
 */
class InputRouter(context: Context, private val bt: HidPeripheral, private val agent: AgentClient) : HidSender {
    private val prefs = context.getSharedPreferences("couchpad", Context.MODE_PRIVATE)
    private val _path = MutableStateFlow(runCatching { InputPath.valueOf(prefs.getString("input_path", "Auto")!!) }.getOrDefault(InputPath.Auto))
    val path: StateFlow<InputPath> = _path.asStateFlow()

    fun setPath(p: InputPath) {
        _path.value = p
        prefs.edit().putString("input_path", p.name).apply()
    }

    /**
     * When true, input goes nowhere (reports count as sent). UI smoke tests use this so
     * tapping every button never reaches a real PC.
     */
    @Volatile var suppressed = false

    fun route(): Route = if (suppressed) Route.None else when (_path.value) {
        InputPath.WiFi -> if (agent.isConnected) Route.WiFi else Route.None
        InputPath.Bluetooth -> if (bt.isConnected) Route.Bluetooth else Route.None
        InputPath.Auto -> when {
            agent.isConnected -> Route.WiFi
            bt.isConnected -> Route.Bluetooth
            else -> Route.None
        }
    }

    override fun sendReport(id: Int, data: ByteArray): Boolean = if (suppressed) true else when (route()) {
        Route.WiFi -> agent.sendHid(id, data)
        Route.Bluetooth -> bt.sendReport(id, data)
        Route.None -> false
    }

    override fun canSendText(): Boolean = route() == Route.WiFi
    override fun sendText(text: String): Boolean = agent.sendText(text)
}
