package io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd

import io.github.ricardosrizzatti.obdtelemetria.core.model.ConnectionProfile
import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.PidClass
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.DefaultElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ResponseNormalizer
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.core.testing.Fixtures
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds

private fun linesOf(id: String): List<String> {
    val f = Fixtures.datasheet(id)
    return ResponseNormalizer.lines(f.command, f.raw.dropLast(1))
}

private fun hex(text: String) = ObdResponseParser.bytes(text.replace(" ", ""))

class ObdResponseParserTest {
    private fun ok(
        lines: List<String>,
        mode: HeaderMode,
    ) = assertIs<ObdResponseParser.Outcome.Ok>(ObdResponseParser.parse(lines, mode)).messages

    @Test
    fun `single frame without header`() {
        assertEquals(listOf(ObdMessage(null, hex("41 0C 1A F8"))), ok(linesOf("010c_no_spaces"), HeaderMode.NONE))
    }

    @Test
    fun `several ECUs without header give one message per line`() {
        val messages = ok(listOf("4100BE3FA813", "410098188011"), HeaderMode.NONE)
        assertEquals(2, messages.size)
        assertTrue(messages.all { it.ecu == null })
    }

    @Test
    fun `CAN 11 bit header with PCI and two ECUs`() {
        val messages = ok(linesOf("0100_two_ecus_headers"), HeaderMode.CAN_11)
        assertEquals(listOf("7E8", "7E9"), messages.map { it.ecu })
        assertEquals(hex("41 00 BE 3F A8 13"), messages[0].bytes)
        assertEquals(listOf(ObdMessage("7E8", hex("41 0C 1A F8"))), ok(linesOf("010c_header_can11"), HeaderMode.CAN_11))
    }

    @Test
    fun `CAN 29 bit header`() {
        val messages = ok(listOf("18DAF11004410C1AF8"), HeaderMode.CAN_29)
        assertEquals(listOf(ObdMessage("18DAF110", hex("41 0C 1A F8"))), messages)
    }

    @Test
    fun `ISO-TP multi frame without header is cut at the declared length`() {
        val messages = ok(linesOf("vin_can_no_headers"), HeaderMode.NONE)
        assertEquals(1, messages.size)
        assertEquals(20, messages[0].bytes.size)
        assertEquals(hex("49 02 01 31 44 34"), messages[0].bytes.take(6))
        val multiPid = ok(linesOf("multi_pid_multi_frame"), HeaderMode.NONE)
        assertEquals(hex("41 0C 1A F8 0D 32 11 40"), multiPid.single().bytes)
    }

    @Test
    fun `ISO-TP multi frame with header is reassembled by PCI`() {
        val messages = ok(linesOf("vin_can_headers"), HeaderMode.CAN_11)
        assertEquals("7E8", messages.single().ecu)
        assertEquals(20, messages.single().bytes.size)
    }

    @Test
    fun `K-Line with header validates the checksum`() {
        assertEquals(listOf(ObdMessage("10", hex("41 0C 1A F8"))), ok(linesOf("010c_kline_header"), HeaderMode.KLINE))
        val bad = ObdResponseParser.parse(listOf("486B10410C1AF823"), HeaderMode.KLINE)
        assertIs<ObdResponseParser.Outcome.Corrupt>(bad)
    }

    @Test
    fun `broken framing is corrupt`() {
        listOf(
            listOf("014", "0:490201314434", "2:42313233343536") to HeaderMode.NONE,
            listOf("014", "0:490201314434") to HeaderMode.NONE,
            listOf("1:47503030523535") to HeaderMode.NONE,
            listOf("410C1AF") to HeaderMode.NONE,
            listOf("7E82147503030523535") to HeaderMode.CAN_11,
            listOf("7E8") to HeaderMode.CAN_11,
            listOf("7E8304410C") to HeaderMode.CAN_11,
            listOf("7E8074100") to HeaderMode.CAN_11,
            listOf("7E81014490201", "7E82347503030523535") to HeaderMode.CAN_11,
            listOf("7E81014490201") to HeaderMode.CAN_11,
            listOf("486B10") to HeaderMode.KLINE,
            listOf("486B10410C1") to HeaderMode.KLINE,
        ).forEach { (lines, mode) ->
            assertIs<ObdResponseParser.Outcome.Corrupt>(ObdResponseParser.parse(lines, mode), lines.toString())
        }
    }

    @Test
    fun `text lines are ignored`() {
        assertEquals(emptyList(), ok(listOf("NO DATA"), HeaderMode.NONE))
    }
}

class PidCatalogTest {
    private fun value(
        pid: Int,
        vararg bytes: Int,
    ) = PidCatalog[pid]!!.decode(bytes.toList())

    @Test
    fun `Appendix C formulas`() {
        assertEquals(1726.0, value(0x0C, 0x1A, 0xF8))
        assertEquals(50.0, value(0x0D, 0x32))
        assertEquals(83.0, value(0x05, 0x7B))
        assertEquals(100.0, value(0x04, 0xFF))
        assertEquals(-100.0, value(0x06, 0x00))
        assertEquals(0.0, value(0x07, 0x80))
        assertEquals(33.0, value(0x0B, 0x21))
        assertEquals(-64.0, value(0x0E, 0x00))
        assertEquals(28.0, value(0x0F, 0x44))
        assertEquals(5.0, value(0x10, 0x01, 0xF4))
        assertEquals(1.0, value(0x1C, 0x01))
        assertEquals(300.0, value(0x1F, 0x01, 0x2C))
        assertEquals(12.6, value(0x42, 0x31, 0x38))
        assertEquals(-40.0, value(0x46, 0x00))
        assertEquals(25.0, value(0x5E, 0x01, 0xF4))
        assertNull(value(0x00, 0xBE, 0x3F, 0xA8, 0x13))
        assertNull(value(0x0C, 0x1A), "short data")
    }

    @Test
    fun `classes and sizes`() {
        assertEquals(PidClass.FAST, PidCatalog[0x0C]?.defaultClass)
        assertEquals(PidClass.SLOW, PidCatalog[0x05]?.defaultClass)
        assertEquals(PidClass.ON_CONNECT, PidCatalog[0x20]?.defaultClass)
        assertEquals(2, PidCatalog[0x10]?.bytes)
        assertNull(PidCatalog[0x99])
    }

    @Test
    fun `supported PID masks`() {
        val supported = SupportedPids.decode(0x00, hex("BE 3F A8 13"))
        assertTrue(listOf(0x04, 0x05, 0x0B, 0x0C, 0x0D, 0x0F, 0x10, 0x11, 0x1C, 0x20).all { it in supported })
        assertTrue(0x02 !in supported)
        assertTrue(SupportedPids.hasNextBlock(hex("BE 3F A8 13")))
        assertEquals(setOf(0x21, 0x24), SupportedPids.decode(0x20, hex("90 00 00 00")))
        assertTrue(!SupportedPids.hasNextBlock(hex("7A 1C 80 00")))
        assertFailsWith<IllegalArgumentException> { SupportedPids.decode(0, listOf(1, 2)) }
    }

    @Test
    fun `VIN from CAN and K-Line responses`() {
        fun parsed(id: String) = assertIs<ObdResponseParser.Outcome.Ok>(ObdResponseParser.parse(linesOf(id), HeaderMode.NONE))
        assertEquals("1D4GP00R55B123456", VinParser.parse(parsed("vin_can_no_headers").messages))
        assertEquals("1D4GP00R55B123456", VinParser.parse(parsed("vin_kline").messages))
        assertNull(VinParser.parse(listOf(ObdMessage(null, hex("41 0C 1A F8")))))
        val calibration = listOf(ObdMessage(null, hex("49 04 01 41 42 43 31 32 33 00 00")))
        assertEquals("ABC123", VinParser.ascii(calibration, 0x04))
    }
}

class ElmObdRequesterTest {
    private val requester =
        ElmObdRequester(
            object : ElmSession {
                override val state get() = error("unused")
                override val adapterInfo get() = error("unused")
                override val responses get() = error("unused")

                override suspend fun initialize(profile: ConnectionProfile?) = error("unused")

                override suspend fun execute(
                    command: String,
                    timeout: Duration,
                ) = error("unused")
            },
        )

    @Test
    fun `request builds the command with optional response digit`() {
        assertEquals("010C", ObdRequest(1, listOf(0x0C)).command)
        assertEquals("010C0D111", ObdRequest(1, listOf(0x0C, 0x0D, 0x11), responseCount = 1).command)
        assertEquals("0902", ObdRequest(9, listOf(2)).command)
        assertFailsWith<IllegalArgumentException> { ObdRequest(1, List(7) { it }) }
    }

    @Test
    fun `multi PID response is split by catalog sizes`() {
        val result = requester.decode(ObdRequest(1, listOf(0x0C, 0x0D, 0x11)), linesOf("multi_pid_multi_frame"), ZERO)
        val values = assertIs<ObdResult.Values>(result).values
        assertEquals(1726.0, values[0x0C]?.value)
        assertEquals(50.0, values[0x0D]?.value)
        assertEquals("rpm", values[0x0C]?.unit)
        assertEquals(hex("40"), values[0x11]?.bytes)
    }

    @Test
    fun `validation rejects wrong service, unexpected PID and short data`() {
        val req = ObdRequest(1, listOf(0x0C))
        assertIs<ObdResult.Corrupt>(requester.decode(req, listOf("420C1AF8"), ZERO))
        assertIs<ObdResult.Corrupt>(requester.decode(req, listOf("410D32"), ZERO))
        assertIs<ObdResult.Corrupt>(requester.decode(req, listOf("410C1A"), ZERO))
        assertIs<ObdResult.Corrupt>(requester.decode(ObdRequest(1, listOf(0x0C, 0x99)), listOf("410C1AF89901"), ZERO))
        assertIs<ObdResult.Corrupt>(requester.decode(ObdRequest(9, listOf(2)), listOf("490401"), ZERO))
        assertIs<ObdResult.Corrupt>(requester.decode(req, listOf("410C1AF", "x"), ZERO))
        assertIs<ObdResult.NoData>(requester.decode(req, listOf("NO DATA"), ZERO))
    }

    @Test
    fun `unknown single PID keeps all remaining bytes`() {
        val result = requester.decode(ObdRequest(1, listOf(0x99)), listOf("41990102"), ZERO)
        val values = assertIs<ObdResult.Values>(result).values
        assertEquals(listOf(1, 2), values[0x99]?.bytes)
        assertNull(values[0x99]?.value)
    }

    @Test
    fun `negative response carries the NRC`() {
        val result = requester.decode(ObdRequest(0x22, listOf(0x13)), linesOf("negative_response"), ZERO)
        assertEquals(0x31, assertIs<ObdResult.Negative>(result).nrc)
    }

    @Test
    fun `end to end through the session`() =
        runTest {
            val fake = FakeTransport(backgroundScope, ElmScript.canCar())
            fake.connect(1.seconds)
            val session = DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
            val obd = ElmObdRequester(session)
            val rpm = assertIs<ObdResult.Values>(obd.request(ObdRequest(1, listOf(0x0C))))
            assertEquals(1726.0, rpm.values[0x0C]?.value)
            assertIs<ObdResult.NoData>(obd.request(ObdRequest(1, listOf(0x52))))
            val vin = assertIs<ObdResult.Messages>(obd.request(ObdRequest(9, listOf(2))))
            assertEquals("1D4GP00R55B123456", VinParser.parse(vin.messages))
            assertEquals(ElmStatus.BLOCKED, assertIs<ObdResult.Failed>(obd.request(ObdRequest(4, emptyList()))).status)
        }
}
