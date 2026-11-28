package com.couchpad.remote.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothClass
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.couchpad.remote.hid.HidDescriptor
import com.couchpad.remote.hid.HidSender
import com.couchpad.remote.hid.ReportId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Executors

/** A PC (or any Bluetooth host) the phone has paired with. */
data class Host(val name: String, val address: String, val isComputer: Boolean)

sealed interface LinkState {
    data object NeedsPermission : LinkState
    data object BluetoothOff : LinkState
    data object Starting : LinkState
    /** Registered as a keyboard/mouse; waiting for a PC. */
    data object Ready : LinkState
    data class Connecting(val host: Host) : LinkState
    data class Connected(val host: Host) : LinkState
    data class Failed(val reason: String) : LinkState
}

/**
 * Makes the phone a Bluetooth keyboard + mouse + media remote using
 * Android's HID Device profile, and remembers the last PC so it can
 * reconnect on its own.
 */
@SuppressLint("MissingPermission") // every entry point checks hasPermission() first
class HidPeripheral(private val context: Context) : HidSender {

    private val _state = MutableStateFlow<LinkState>(LinkState.Starting)
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val adapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
    private val prefs = context.getSharedPreferences("couchpad", Context.MODE_PRIVATE)
    private val callbackExecutor = Executors.newSingleThreadExecutor()

    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    @Volatile private var registered = false
    private var proxyRequested = false
    private var receiverRegistered = false

    /** Called whenever the PC connection drops, so held keys can be released. */
    var onDisconnected: (() -> Unit)? = null

    fun hasPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED

    fun start() {
        if (!hasPermission()) { _state.value = LinkState.NeedsPermission; return }
        val a = adapter ?: run { _state.value = LinkState.Failed("This phone has no Bluetooth."); return }
        watchBluetoothPower()
        if (!a.isEnabled) { _state.value = LinkState.BluetoothOff; return }
        val h = hid
        when {
            h != null && !registered -> register(h)
            h == null && !proxyRequested -> {
                proxyRequested = true
                _state.value = LinkState.Starting
                if (!a.getProfileProxy(context, proxyListener, BluetoothProfile.HID_DEVICE)) {
                    proxyRequested = false
                    _state.value = LinkState.Failed("This phone doesn't support acting as a Bluetooth keyboard.")
                }
            }
        }
    }

    fun stop() {
        val h = hid ?: return
        host?.let { h.disconnect(it) }
        if (registered) h.unregisterApp()
        adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, h)
        hid = null; host = null; registered = false; proxyRequested = false
        _state.value = LinkState.Starting
    }

    private val proxyListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            val h = proxy as BluetoothHidDevice
            hid = h
            register(h)
        }

        override fun onServiceDisconnected(profile: Int) {
            hid = null; host = null; registered = false; proxyRequested = false
            _state.value = LinkState.Starting
        }
    }

    private fun register(h: BluetoothHidDevice) {
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Couchpad",
            "Phone remote, trackpad and keyboard for your PC",
            "Couchpad",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidDescriptor.BYTES,
        )
        // Low-latency outgoing channel so the trackpad feels direct.
        val qos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT, 800, 9, 0, 11250,
            BluetoothHidDeviceAppQosSettings.MAX,
        )
        if (!h.registerApp(sdp, null, qos, callbackExecutor, hidCallback)) {
            _state.value = LinkState.Failed("Another app is using Bluetooth keyboard mode. Close it and try again.")
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            Log.i(TAG, "registered=$registered plugged=${pluggedDevice?.address}")
            this@HidPeripheral.registered = registered
            if (!registered) {
                host = null
                _state.value = LinkState.Starting
                return
            }
            if (host == null) _state.value = LinkState.Ready
            val target = pluggedDevice?.address ?: lastHostAddress()
            if (target != null && host == null) connect(target)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            Log.i(TAG, "connection ${device.address} -> $state")
            when (state) {
                BluetoothProfile.STATE_CONNECTING -> _state.value = LinkState.Connecting(device.toHost())
                BluetoothProfile.STATE_CONNECTED -> {
                    host = device
                    prefs.edit().putString(KEY_LAST_HOST, device.address).apply()
                    _state.value = LinkState.Connected(device.toHost())
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (host == null || host?.address == device.address) {
                        host = null
                        onDisconnected?.invoke()
                        _state.value = if (registered) LinkState.Ready else LinkState.Starting
                    }
                }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            val len = ReportId.inputLength(id.toInt())
            val h = hid ?: return
            if (len == 0) h.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
            else h.replyReport(device, type, id, ByteArray(len))
        }

        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            hid?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
        }
    }

    override fun sendReport(id: Int, data: ByteArray): Boolean {
        val h = hid ?: return false
        val d = host ?: return false
        return h.sendReport(d, id, data)
    }

    val isConnected: Boolean get() = host != null

    fun connect(address: String): Boolean {
        val h = hid ?: return false
        val a = adapter ?: return false
        if (!BluetoothAdapter.checkBluetoothAddress(address)) return false
        val device = a.getRemoteDevice(address)
        _state.value = LinkState.Connecting(device.toHost())
        val ok = h.connect(device)
        if (!ok && host == null) _state.value = LinkState.Ready
        return ok
    }

    fun disconnect() {
        val h = hid ?: return
        host?.let { h.disconnect(it) }
        prefs.edit().remove(KEY_LAST_HOST).apply()
    }

    fun pairedHosts(): List<Host> {
        if (!hasPermission()) return emptyList()
        val bonded = adapter?.bondedDevices.orEmpty()
        return bonded.map { it.toHost() }
            .sortedWith(compareByDescending<Host> { it.isComputer }.thenBy { it.name.lowercase() })
    }

    fun lastHostAddress(): String? = prefs.getString(KEY_LAST_HOST, null)

    private fun BluetoothDevice.toHost(): Host = Host(
        name = name ?: address,
        address = address,
        isComputer = bluetoothClass?.majorDeviceClass == BluetoothClass.Device.Major.COMPUTER,
    )

    private fun watchBluetoothPower() {
        if (receiverRegistered) return
        receiverRegistered = true
        ContextCompat.registerReceiver(
            context,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, i: Intent) {
                    when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                        BluetoothAdapter.STATE_ON -> start()
                        BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> {
                            hid = null; host = null; registered = false; proxyRequested = false
                            _state.value = LinkState.BluetoothOff
                        }
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    companion object {
        private const val TAG = "Couchpad"
        private const val KEY_LAST_HOST = "last_host"
    }
}
