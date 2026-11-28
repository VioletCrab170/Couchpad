package com.couchpad.remote.wifi

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentProtocolTest {

    @Test fun hmacMatchesTheAgent() {
        // Same vector as the agent's C# HMACSHA256(key=UTF8(code), msg=UTF8(nonce)).
        // python: hmac.new(b"246810", b"abc", hashlib.sha256).hexdigest()
        assertEquals("85b37dc78e11b037e9a22bef8eb6ffe0e15caed92d8bdbdcb88e0e33f416b9ad", AgentProtocol.hmac("246810", "abc"))
        assertFalse(AgentProtocol.hmac("246810", "abc") == AgentProtocol.hmac("246811", "abc"))
    }

    @Test fun authMessage() {
        val o = JSONObject(AgentProtocol.auth("123456", "n0nce", "Pixel"))
        assertEquals("auth", o.getString("t"))
        assertEquals(AgentProtocol.hmac("123456", "n0nce"), o.getString("mac"))
        assertEquals("Pixel", o.getString("device"))
    }

    @Test fun commandsAreOneLineJson() {
        for (line in listOf(
            AgentProtocol.ping(5), AgentProtocol.volume(150), AgentProtocol.mute(true), AgentProtocol.media("next"),
            AgentProtocol.power("sleep"), AgentProtocol.text("Héllo\nworld"), AgentProtocol.hid(1, byteArrayOf(0, 0, 0x52)) { "AABS" },
        )) assertFalse("must not contain a newline: $line", line.contains('\n'))
        assertEquals(100, JSONObject(AgentProtocol.volume(150)).getInt("level"))
        assertEquals(0, JSONObject(AgentProtocol.volume(-3)).getInt("level"))
        assertEquals("Héllo\nworld", JSONObject(AgentProtocol.text("Héllo\nworld")).getString("s"))
    }

    @Test fun parsesStateWithMedia() {
        val s = AgentProtocol.parseState(JSONObject(
            """{"t":"state","vol":42,"muted":true,"media":{"title":"Song","artist":"Band","app":"Spotify","playing":true,"pos":1000,"dur":4000,"at":5000,"art":"ab12"}}""",
        ))
        assertEquals(42, s.volume)
        assertTrue(s.muted)
        val m = s.media!!
        assertEquals("Song", m.title); assertEquals("Spotify", m.app); assertEquals("ab12", m.artKey)
        assertEquals(0.25f, m.copy(playing = false).progress(nowMs = 9999), 0.001f)
        assertEquals(0.5f, m.progress(nowMs = 6000), 0.001f) // playing: +1 s since "at"
        assertEquals(1f, m.progress(nowMs = 60_000), 0.001f)
    }

    @Test fun parsesStateWithoutMedia() {
        val s = AgentProtocol.parseState(JSONObject("""{"t":"state","vol":-1,"muted":false,"media":null}"""))
        assertEquals(-1, s.volume)
        assertNull(s.media)
        assertNull(AgentProtocol.parseState(JSONObject("""{"t":"state","vol":3,"muted":false,"media":{"title":"x","art":null}}""")).media!!.artKey)
    }

    @Test fun parsesWelcome() {
        val w = AgentProtocol.parseWelcome(JSONObject(
            """{"t":"welcome","name":"DESKTOP-PC","id":"abc","mac":"AA:BB:CC:DD:EE:FF","screen":{"w":2560,"h":1440,"hz":120},"dry":true}""",
        ))
        assertEquals("DESKTOP-PC", w.name); assertEquals(2560, w.screenW); assertEquals(120, w.hz); assertTrue(w.dryRun)
        assertEquals("AA:BB:CC:DD:EE:FF", w.mac)
    }

    @Test fun parsesDiscoveryReplies() {
        val pc = AgentProtocol.parseDiscovery("""{"t":"couchpad","name":"DESKTOP-PC","id":"x1","port":48530,"v":1}""", "192.168.1.5")!!
        assertEquals(PcInfo("x1", "DESKTOP-PC", "192.168.1.5", 48530), pc)
        assertNull(AgentProtocol.parseDiscovery("""{"t":"other"}""", "1.2.3.4"))
        assertNull(AgentProtocol.parseDiscovery("garbage", "1.2.3.4"))
    }

    @Test fun magicPacket() {
        val p = AgentProtocol.magicPacket("01:02:03:0a:0B:ff")!!
        assertEquals(102, p.size)
        assertArrayEquals(ByteArray(6) { 0xFF.toByte() }, p.copyOfRange(0, 6))
        for (i in 0 until 16) assertArrayEquals(byteArrayOf(1, 2, 3, 10, 11, 0xFF.toByte()), p.copyOfRange(6 + i * 6, 12 + i * 6))
        assertNull(AgentProtocol.magicPacket("nope"))
        assertNull(AgentProtocol.magicPacket("01:02:03:04:05:zz"))
    }
}
