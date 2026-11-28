package com.couchpad.remote.wifi

import android.util.Base64
import org.json.JSONObject
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** A PC running the Couchpad agent. */
data class PcInfo(val id: String, val name: String, val host: String, val port: Int = AgentProtocol.TCP_PORT)

data class MediaInfo(
    val title: String,
    val artist: String,
    val app: String,
    val playing: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    /** Wall-clock ms (PC time) when [positionMs] was measured. */
    val atMs: Long,
    val artKey: String?,
) {
    /** Progress 0..1 right now, moving forward while playing. */
    fun progress(nowMs: Long, clockSkewMs: Long = 0): Float {
        if (durationMs <= 0) return 0f
        val pos = if (playing) positionMs + (nowMs - clockSkewMs - atMs).coerceAtLeast(0) else positionMs
        return (pos.toFloat() / durationMs).coerceIn(0f, 1f)
    }
}

data class PcState(val volume: Int, val muted: Boolean, val media: MediaInfo?)

data class Welcome(val name: String, val id: String, val mac: String?, val screenW: Int, val screenH: Int, val hz: Int, val dryRun: Boolean)

/** Message encoding for the agent link: one JSON object per line. Pure, so it is unit-tested on the JVM. */
object AgentProtocol {
    const val TCP_PORT = 48520
    const val UDP_PORT = TCP_PORT + 1
    const val PROBE = "COUCHPAD?"

    fun hmac(code: String, nonce: String): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(code.toByteArray(Charsets.UTF_8), "HmacSHA256"))
        return mac.doFinal(nonce.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }

    fun auth(code: String, nonce: String, device: String): String =
        JSONObject().put("t", "auth").put("mac", hmac(code, nonce)).put("device", device).toString()

    fun ping(n: Long) = JSONObject().put("t", "ping").put("n", n).toString()
    fun volume(level: Int) = JSONObject().put("t", "volume").put("level", level.coerceIn(0, 100)).toString()
    fun mute(on: Boolean) = JSONObject().put("t", "mute").put("on", on).toString()
    fun media(action: String) = JSONObject().put("t", "media").put("a", action).toString()
    fun power(action: String) = JSONObject().put("t", "power").put("a", action).toString()
    fun text(s: String) = JSONObject().put("t", "text").put("s", s).toString()
    fun hid(id: Int, data: ByteArray, b64: (ByteArray) -> String = ::base64) =
        JSONObject().put("t", "hid").put("id", id).put("d", b64(data)).toString()

    private fun base64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)

    fun parseState(o: JSONObject): PcState {
        val m = o.optJSONObject("media")
        return PcState(
            volume = o.optInt("vol", -1),
            muted = o.optBoolean("muted", false),
            media = m?.let {
                MediaInfo(
                    title = it.optString("title"),
                    artist = it.optString("artist"),
                    app = it.optString("app"),
                    playing = it.optBoolean("playing"),
                    positionMs = it.optLong("pos"),
                    durationMs = it.optLong("dur"),
                    atMs = it.optLong("at"),
                    artKey = if (it.isNull("art")) null else it.optString("art"),
                )
            },
        )
    }

    fun parseWelcome(o: JSONObject): Welcome {
        val s = o.optJSONObject("screen")
        return Welcome(
            name = o.optString("name"),
            id = o.optString("id"),
            mac = if (o.isNull("mac")) null else o.optString("mac"),
            screenW = s?.optInt("w") ?: 0,
            screenH = s?.optInt("h") ?: 0,
            hz = s?.optInt("hz") ?: 0,
            dryRun = o.optBoolean("dry"),
        )
    }

    fun parseDiscovery(text: String, fromHost: String): PcInfo? = runCatching {
        val o = JSONObject(text)
        if (o.optString("t") != "couchpad") return null
        PcInfo(id = o.getString("id"), name = o.getString("name"), host = fromHost, port = o.optInt("port", TCP_PORT))
    }.getOrNull()

    /** Wake-on-LAN magic packet: 6 x 0xFF then the MAC 16 times. */
    fun magicPacket(mac: String): ByteArray? {
        val parts = mac.split(':', '-')
        if (parts.size != 6) return null
        val bytes = runCatching { parts.map { it.toInt(16).toByte() } }.getOrNull() ?: return null
        return ByteArray(6) { 0xFF.toByte() } + ByteArray(16 * 6) { bytes[it % 6] }
    }
}
