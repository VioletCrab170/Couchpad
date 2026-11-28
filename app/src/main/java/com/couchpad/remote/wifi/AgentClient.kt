package com.couchpad.remote.wifi

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException

sealed interface AgentLink {
    data object Idle : AgentLink
    data class Connecting(val pc: PcInfo) : AgentLink
    /** The PC wants its pairing code (first time, or the code changed). */
    data class NeedsCode(val pc: PcInfo, val reason: String?) : AgentLink
    data class Connected(val pc: PcInfo, val info: Welcome, val latencyMs: Int?) : AgentLink
    /** Lost the PC; retrying in the background. */
    data class Offline(val pc: PcInfo, val reason: String) : AgentLink
}

/**
 * Talks to the Couchpad agent on the PC over Wi-Fi: real volume, now
 * playing, power actions, and (optionally) all keyboard/mouse input.
 */
class AgentClient(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val prefs = context.getSharedPreferences("agent", Context.MODE_PRIVATE)

    private val _link = MutableStateFlow<AgentLink>(AgentLink.Idle)
    val link: StateFlow<AgentLink> = _link.asStateFlow()
    private val _state = MutableStateFlow<PcState?>(null)
    val state: StateFlow<PcState?> = _state.asStateFlow()
    private val _art = MutableStateFlow<Pair<String, ByteArray>?>(null)
    val art: StateFlow<Pair<String, ByteArray>?> = _art.asStateFlow()

    /** One live TCP connection. [gen] says which connect() it belongs to. */
    private class Conn(val gen: Long, val sock: Socket, val out: OutputStream)

    private val lock = Any()
    /** Bumped by every connect()/forget(); only the newest generation may touch shared state. */
    @Volatile private var gen = 0L
    @Volatile private var conn: Conn? = null
    /** Every socket opened and not yet closed, so a newer connect() can close stragglers. */
    private val open = mutableSetOf<Pair<Long, Socket>>()
    private var job: Job? = null
    @Volatile private var lastMac: String? = prefs.getString("mac", null)

    val isConnected: Boolean get() = conn?.gen == gen && _link.value is AgentLink.Connected
    val knownMac: String? get() = lastMac

    fun savedPc(): PcInfo? {
        val id = prefs.getString("id", null) ?: return null
        return PcInfo(id, prefs.getString("name", "PC")!!, prefs.getString("host", null) ?: return null, prefs.getInt("port", AgentProtocol.TCP_PORT))
    }

    fun savedCode(id: String): String? = prefs.getString("code_$id", null)

    /**
     * Reconnects to the last PC if we know its code. Safe to call often (app start,
     * service start, every onResume): it does nothing while that PC is already
     * connected or being connected.
     */
    fun resume() {
        val pc = savedPc() ?: return
        val cur = _link.value
        val busyWith = when (cur) {
            is AgentLink.Connected -> cur.pc
            is AgentLink.Connecting -> cur.pc
            is AgentLink.Offline -> cur.pc // its retry loop is already running
            else -> null
        }
        if (busyWith != null && busyWith.id == pc.id && busyWith.host == pc.host && busyWith.port == pc.port && job?.isActive == true) return
        val code = savedCode(pc.id)
        if (code == null) { _link.value = AgentLink.NeedsCode(pc, null); return }
        connect(pc, code)
    }

    fun connect(pc: PcInfo, code: String) {
        val myGen: Long
        synchronized(lock) {
            myGen = ++gen
            job?.cancel()
            closeOlderThan(myGen) // blocked socket reads ignore cancellation; closing the socket ends them
            _link.value = AgentLink.Connecting(pc)
            _state.value = null
            _art.value = null
        }
        prefs.edit().putString("id", pc.id).putString("name", pc.name).putString("host", pc.host).putInt("port", pc.port).apply()
        job = scope.launch {
            var backoff = 1000L
            while (gen == myGen) {
                setIfCurrent(myGen) { _link.value = AgentLink.Connecting(pc) }
                val result = runCatching { session(myGen, pc, code) }
                if (gen != myGen) return@launch // replaced; the newer connection owns the state now
                val denied = result.getOrNull()
                if (denied != null) {
                    prefs.edit().remove("code_${pc.id}").apply()
                    setIfCurrent(myGen) { _link.value = AgentLink.NeedsCode(pc, denied) }
                    return@launch
                }
                val why = result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName } ?: "Connection closed"
                Log.i(TAG, "agent link down: $why")
                setIfCurrent(myGen) { _link.value = AgentLink.Offline(pc, why) }
                delay(backoff)
                backoff = (backoff * 2).coerceAtMost(8000)
                // A PC that moved to a new address answers discovery under the same id.
                if (gen != myGen) return@launch
                discover(800).firstOrNull { it.id == pc.id }?.let { found ->
                    if (found.host != pc.host && gen == myGen) { connect(found, code); return@launch }
                }
            }
        }
    }

    fun forget() {
        synchronized(lock) {
            gen++
            job?.cancel()
            closeOlderThan(gen)
            _link.value = AgentLink.Idle; _state.value = null; _art.value = null
        }
        prefs.edit().clear().apply()
        lastMac = null
    }

    /** Disconnects and stops auto-reconnecting, but keeps pairing codes (re-picking the PC needs no code). */
    fun disconnect() {
        synchronized(lock) {
            gen++
            job?.cancel()
            closeOlderThan(gen)
            _link.value = AgentLink.Idle; _state.value = null; _art.value = null
        }
        prefs.edit().remove("id").remove("host").remove("port").remove("name").apply()
    }

    private inline fun setIfCurrent(myGen: Long, block: () -> Unit) {
        synchronized(lock) { if (gen == myGen) block() }
    }

    /** Must hold [lock]. */
    private fun closeOlderThan(g: Long) {
        val stale = open.filter { it.first < g }
        stale.forEach { runCatching { it.second.close() } }
        open.removeAll(stale.toSet())
        if (conn?.gen?.let { it < g } == true) conn = null
    }

    /** Runs one connection. Returns a reason if the PC rejected the code; throws on network errors. */
    private suspend fun session(myGen: Long, pc: PcInfo, code: String): String? = withContext(Dispatchers.IO) {
        val sock = Socket()
        val entry = myGen to sock
        synchronized(lock) {
            if (gen != myGen) { sock.close(); error("Replaced by a newer connection") }
            open += entry
        }
        try {
            sock.connect(InetSocketAddress(pc.host, pc.port), 3000)
            sock.tcpNoDelay = true
            sock.soTimeout = 15000
            val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
            val o = sock.getOutputStream()
            val hello = JSONObject(reader.readLine() ?: error("PC closed the connection"))
            synchronized(o) { o.write((AgentProtocol.auth(code, hello.getString("nonce"), deviceName()) + "\n").toByteArray()); o.flush() }

            // The reply is "welcome" or "denied". Tolerate anything else arriving first.
            var welcomeMsg: JSONObject? = null
            while (welcomeMsg == null) {
                val m = JSONObject(reader.readLine() ?: error("PC closed the connection"))
                when (m.optString("t")) {
                    "denied" -> return@withContext m.optString("reason", "Wrong pairing code.")
                    "welcome" -> welcomeMsg = m
                }
            }
            val welcome = AgentProtocol.parseWelcome(welcomeMsg)
            val c = Conn(myGen, sock, o)
            synchronized(lock) {
                if (gen != myGen) error("Replaced by a newer connection")
                conn = c
                _link.value = AgentLink.Connected(pc.copy(name = welcome.name), welcome, null)
            }
            prefs.edit().putString("code_${pc.id}", code).putString("name", welcome.name).putString("mac", welcome.mac).apply()
            lastMac = welcome.mac

            val pinger = launch {
                while (isActive && gen == myGen) {
                    if (!write(c, AgentProtocol.ping(SystemClock.elapsedRealtime()))) break
                    delay(2000)
                }
            }
            try {
                while (true) {
                    val line = try { reader.readLine() } catch (e: SocketTimeoutException) { error("PC stopped answering") } ?: break
                    if (gen != myGen) break
                    val m = runCatching { JSONObject(line) }.getOrNull() ?: continue
                    when (m.optString("t")) {
                        "state" -> setIfCurrent(myGen) { _state.value = AgentProtocol.parseState(m) }
                        "art" -> runCatching { m.getString("key") to Base64.decode(m.getString("jpg"), Base64.DEFAULT) }.getOrNull()
                            ?.let { a -> setIfCurrent(myGen) { _art.value = a } }
                        "pong" -> {
                            val ms = (SystemClock.elapsedRealtime() - m.optLong("n")).toInt()
                            setIfCurrent(myGen) {
                                val cur = _link.value
                                if (cur is AgentLink.Connected) _link.value = cur.copy(latencyMs = ms)
                            }
                        }
                    }
                }
            } finally {
                pinger.cancel()
            }
            null
        } finally {
            synchronized(lock) {
                open.remove(entry)
                if (conn === null || conn?.sock === sock) conn = null
            }
            runCatching { sock.close() }
        }
    }

    /** Writes one line on [c]. On failure closes that socket, so its reader ends and the link reconnects. */
    private fun write(c: Conn, line: String): Boolean = try {
        synchronized(c.out) {
            c.out.write((line + "\n").toByteArray(Charsets.UTF_8))
            c.out.flush()
        }
        true
    } catch (e: Exception) {
        Log.w(TAG, "write failed: $e")
        runCatching { c.sock.close() }
        false
    }

    /**
     * One thread does all socket writes, in the order they were asked for. Taps call
     * send() on the UI thread, where Android forbids network I/O (it throws), so
     * writing directly from there used to kill the link on every mute or power tap.
     */
    private val writer = java.util.concurrent.Executors.newSingleThreadExecutor { r -> Thread(r, "agent-write") }

    /**
     * Queues a line for the current PC (from any thread). False if no PC is connected;
     * a write that later fails closes the socket and the link reconnects.
     */
    fun send(line: String): Boolean {
        val c = conn ?: return false
        if (c.gen != gen) return false
        writer.execute { if (conn === c) write(c, line) }
        return true
    }

    fun sendHid(id: Int, data: ByteArray) = send(AgentProtocol.hid(id, data))
    fun sendText(text: String) = send(AgentProtocol.text(text))
    fun setVolume(level: Int) = send(AgentProtocol.volume(level))
    fun setMute(on: Boolean) = send(AgentProtocol.mute(on))
    fun media(action: String) = send(AgentProtocol.media(action))
    fun power(action: String) = send(AgentProtocol.power(action))

    /** Finds agents on this Wi-Fi by broadcasting a probe. */
    suspend fun discover(timeoutMs: Int = 1500): List<PcInfo> = withContext(Dispatchers.IO) {
        val found = linkedMapOf<String, PcInfo>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 250
                val probe = AgentProtocol.PROBE.toByteArray()
                val targets = broadcastAddresses() + InetAddress.getByName("255.255.255.255")
                val until = SystemClock.elapsedRealtime() + timeoutMs
                var nextProbe = 0L
                val buf = ByteArray(2048)
                while (SystemClock.elapsedRealtime() < until) {
                    if (SystemClock.elapsedRealtime() >= nextProbe) {
                        targets.forEach { t -> runCatching { s.send(DatagramPacket(probe, probe.size, t, AgentProtocol.UDP_PORT)) } }
                        nextProbe = SystemClock.elapsedRealtime() + 500
                    }
                    try {
                        val p = DatagramPacket(buf, buf.size)
                        s.receive(p)
                        val host = p.address.hostAddress
                        if (host != null) AgentProtocol.parseDiscovery(String(p.data, 0, p.length), host)?.let { found[it.id] = it }
                    } catch (_: SocketTimeoutException) { }
                }
            }
        }
        found.values.toList()
    }

    /** Sends Wake-on-LAN to the last PC (works best when the PC uses Ethernet). */
    suspend fun wake(): Boolean = withContext(Dispatchers.IO) {
        val packet = lastMac?.let(AgentProtocol::magicPacket) ?: return@withContext false
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                (broadcastAddresses() + InetAddress.getByName("255.255.255.255")).forEach { addr ->
                    repeat(3) { s.send(DatagramPacket(packet, packet.size, addr, 9)) }
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun broadcastAddresses(): List<InetAddress> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }
            .filter { it.address is Inet4Address }
            .mapNotNull { it.broadcast }
    }.getOrDefault(emptyList())

    private fun deviceName(): String = Build.MODEL ?: "phone"

    companion object { private const val TAG = "CouchpadAgent" }
}
