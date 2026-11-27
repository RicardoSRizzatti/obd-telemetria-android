package io.github.ricardosrizzatti.obdtelemetria.core.transport

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RawLogJsonlTest {
    @Test
    fun `encodes TX RX and events like Appendix E-1`() {
        assertEquals("""{"t":0,"dir":"TX","data":"ATZ\r"}""", RawLogJsonl.encode(RawLogEntry.Tx(0, "ATZ\r")))
        assertEquals(
            """{"t":812,"dir":"RX","data":"\r\rELM327 v1.5\r\r>"}""",
            RawLogJsonl.encode(RawLogEntry.Rx(812, "\r\rELM327 v1.5\r\r>")),
        )
        assertEquals(
            """{"t":815,"dir":"EV","event":"STATE","detail":"CONFIGURING"}""",
            RawLogJsonl.encode(RawLogEntry.Event(815, "STATE", "CONFIGURING")),
        )
    }

    @Test
    fun `meta line comes first with version 1`() {
        val meta =
            RawLogEntry.Meta(
                app = "0.1.0",
                phone = "Xiaomi Poco M5s",
                android = "13",
                transport = "BLE",
                adapter = "OBDII",
                startedAt = "2026-12-01T10:00:00-03:00",
            )
        val line = RawLogJsonl.encode(meta)
        assertEquals(
            """{"v":1,"type":"meta","app":"0.1.0","phone":"Xiaomi Poco M5s","android":"13","transport":"BLE",""" +
                """"adapter":"OBDII","startedAt":"2026-12-01T10:00:00-03:00"}""",
            line,
        )
        assertEquals(meta, RawLogJsonl.decode(line))
    }

    @Test
    fun `non printable bytes add a hex field and survive a round trip`() {
        val bytes = byteArrayOf(0, 0x34, 0x31, 0x0D, 0x3E, 0xFF.toByte())
        val entry = RawLogEntry.Rx.of(10, bytes)
        val line = RawLogJsonl.encode(entry)
        assertTrue(line.contains(""""hex":"0034310D3EFF""""), line)
        val decoded = assertIs<RawLogEntry.Rx>(RawLogJsonl.decode(line))
        assertTrue(bytes.contentEquals(decoded.bytes()))
    }

    @Test
    fun `printable data with CR and LF has no hex field`() {
        val line = RawLogJsonl.encode(RawLogEntry.Tx(1, "0100\r\n"))
        assertTrue(!line.contains("hex"), line)
    }

    @Test
    fun `invalid lines are ignored and counted`() {
        val text =
            """
            {"v":1,"type":"meta","app":"0.1.0","phone":"p","android":"13","transport":"TCP","adapter":"a","startedAt":"s"}
            {"t":0,"dir":"TX","data":"ATZ\r"}
            not json
            {"t":"x","dir":"TX"}
            {"t":5,"dir":"??","data":"x"}

            {"t":9,"dir":"RX","data":"OK\r\r>"}
            """.trimIndent()
        val result = RawLogJsonl.decodeAll(text.lineSequence())
        assertEquals(3, result.entries.size)
        assertEquals(3, result.invalidLines)
        assertNull(RawLogJsonl.decode(""))
    }
}
