package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.testing.Fixtures
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class VinMaskingTest {
    private val vin = "1D4GP00R55B123456"

    @Test
    fun `masks the VIN inside CAN multi frame responses without headers`() {
        val raw = Fixtures.datasheet("vin_can_no_headers").raw
        val masked = VinMasking.maskText(raw, listOf(vin))
        assertEquals(
            "014 \r0: 49 02 01 31 44 34 \r1: 2A 2A 2A 2A 2A 2A 35 \r2: 2A 2A 2A 2A 2A 2A 2A \r\r>",
            masked,
        )
    }

    @Test
    fun `masks the VIN with CAN headers and PCI bytes`() {
        val raw = Fixtures.datasheet("vin_can_headers").raw
        val masked = VinMasking.maskText(raw, listOf(vin))
        assertEquals(
            "7E8 10 14 49 02 01 31 44 34 \r7E8 21 2A 2A 2A 2A 2A 2A 35 \r7E8 22 2A 2A 2A 2A 2A 2A 2A \r\r>",
            masked,
        )
    }

    @Test
    fun `masks the VIN in K-Line messages`() {
        val raw = Fixtures.datasheet("vin_kline").raw
        val masked = VinMasking.maskText(raw, listOf(vin))
        assertEquals(
            "49 02 01 00 00 00 31 \r49 02 02 44 34 2A 2A \r49 02 03 2A 2A 2A 2A \r" +
                "49 02 04 35 2A 2A 2A \r49 02 05 2A 2A 2A 2A \r\r>",
            masked,
        )
    }

    @Test
    fun `masks responses without spaces and plain ASCII text`() {
        val raw = "014\r0:490201314434\r1:47503030523535\r2:42313233343536\r\r>"
        assertEquals(
            "014\r0:490201314434\r1:2A2A2A2A2A2A35\r2:2A2A2A2A2A2A2A\r\r>",
            VinMasking.maskText(raw, listOf(vin)),
        )
        assertEquals("VIN 1D4******5*******", VinMasking.maskText("VIN $vin", listOf(vin)))
    }

    @Test
    fun `regression - masks frame index followed by unspaced hex (ELM327-emulator, N1)`() {
        val fixture = Fixtures.emulator("emu_vin_can_mixed_spacing")
        val emulatorVin = "MAT403096BNL00000"
        val entries = listOf(RawLogEntry.Tx(0, "0902\r"), RawLogEntry.Rx(5, fixture.raw))
        assertEquals(setOf(emulatorVin), LoggedVins.find(entries))
        assertEquals(
            "014\r0: 4902014D4154\r1: 2A2A2A2A2A2A42\r2: 2A2A2A2A2A2A2A\r\r>",
            VinMasking.maskText(fixture.raw, listOf(emulatorVin)),
        )
    }

    @Test
    fun `other responses are untouched`() {
        val raw = Fixtures.datasheet("0100_two_ecus_headers").raw
        assertEquals(raw, VinMasking.maskText(raw, listOf(vin)))
        assertEquals(raw, VinMasking.maskText(raw, emptyList()))
    }

    @Test
    fun `masks every RX entry of a JSONL log`() {
        val lines =
            listOf(
                RawLogJsonl.encode(RawLogEntry.Tx(0, "0902\r")),
                RawLogJsonl.encode(RawLogEntry.Rx(10, Fixtures.datasheet("vin_can_no_headers").raw)),
                RawLogJsonl.encode(RawLogEntry.Event(11, "NOTE", "vin $vin")),
                "not json $vin",
            )
        val masked = VinMasking.maskJsonl(lines.asSequence(), listOf(vin)).toList()
        assertEquals(4, masked.size)
        masked.forEach { assertFalse(it.contains(vin), it) }
        val rx = assertIs<RawLogEntry.Rx>(RawLogJsonl.decode(masked[1]))
        assertTrue(rx.data.contains("2A 2A 2A"))
    }
}

class JsonlRawLogWriterTest {
    private val meta =
        RawLogEntry.Meta(
            app = "0.1.0",
            phone = "test",
            android = "13",
            transport = "TCP",
            adapter = "emu",
            startedAt = "2026-11-27T10:00:00-03:00",
        )

    @Test
    fun `writes meta first and one JSON line per entry`() {
        val file = File(createTempDirectory().toFile(), "raw.jsonl")
        JsonlRawLogWriter(file, meta).use { writer ->
            writer.record(RawLogEntry.Tx(0, "ATZ\r"))
            writer.record(RawLogEntry.Rx(812, "\r\rELM327 v1.5\r\r>"))
        }
        val lines = file.readLines()
        assertEquals(3, lines.size)
        assertEquals(meta, RawLogJsonl.decode(lines[0]))
        assertEquals(RawLogEntry.Tx(0, "ATZ\r"), RawLogJsonl.decode(lines[1]))
    }

    @Test
    fun `stops at the size limit with a LOG_LIMIT event (FR-01-18)`() {
        val file = File(createTempDirectory().toFile(), "raw.jsonl")
        var limitHit = 0
        val writer = JsonlRawLogWriter(file, meta, maxBytes = 1_000, onLimit = { limitHit++ })
        repeat(100) { writer.record(RawLogEntry.Rx(it.toLong(), "41 0C 1A F8 \r\r>")) }
        writer.close()
        assertTrue(writer.isLimited)
        assertEquals(1, limitHit)
        assertTrue(file.length() <= 1_000, "size ${file.length()}")
        val last = RawLogJsonl.decode(file.readLines().last())
        assertEquals("LOG_LIMIT", assertIs<RawLogEntry.Event>(last).event)
        writer.record(RawLogEntry.Tx(999, "ATI\r"))
        assertEquals("LOG_LIMIT", (RawLogJsonl.decode(file.readLines().last()) as RawLogEntry.Event).event)
    }
}
