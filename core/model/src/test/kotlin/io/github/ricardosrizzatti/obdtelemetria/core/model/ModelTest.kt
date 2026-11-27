package io.github.ricardosrizzatti.obdtelemetria.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VinTest {
    @Test
    fun `valid VIN has 17 chars without I O Q`() {
        assertTrue(Vin.isValid("9BGKS48U0PG123456"))
        assertTrue(Vin.isValid("1D4GP00R55B123456"))
        assertFalse(Vin.isValid("9BGKS48U0PG12345"), "16 chars")
        assertFalse(Vin.isValid("9BGKS48U0PG1234567"), "18 chars")
        assertFalse(Vin.isValid("9BGKS48U0PGI23456"), "contains I")
        assertFalse(Vin.isValid("9BGKS48U0PGO23456"), "contains O")
        assertFalse(Vin.isValid("9bgks48u0pg123456"), "lower case")
    }

    @Test
    fun `mask keeps manufacturer prefix and model year (Appendix E-2)`() {
        assertEquals("9BG******P*******", Vin.mask("9BGKS48U0PG123456"))
    }

    @Test
    fun `mask of a short string masks everything after the prefix`() {
        assertEquals("ABC**", Vin.mask("ABCDE"))
    }
}

class ObdProtocolTest {
    @Test
    fun `ATDPN with A prefix means automatic detection`() {
        val detected = ObdProtocol.fromDpn("A6")
        assertEquals(ObdProtocol.CAN_11_500, detected?.protocol)
        assertEquals(true, detected?.automatic)
        assertEquals("A6", detected?.dpn)
    }

    @Test
    fun `ATDPN without prefix is a fixed protocol`() {
        val detected = ObdProtocol.fromDpn("3")
        assertEquals(ObdProtocol.ISO_9141_2, detected?.protocol)
        assertEquals(false, detected?.automatic)
    }

    @Test
    fun `single A is J1939 and AA is automatic J1939`() {
        assertEquals(ObdProtocol.J1939, ObdProtocol.fromDpn("A")?.protocol)
        assertEquals(true, ObdProtocol.fromDpn("AA")?.automatic)
    }

    @Test
    fun `invalid ATDPN text is null`() {
        assertNull(ObdProtocol.fromDpn(""))
        assertNull(ObdProtocol.fromDpn("Z9"))
        assertNull(ObdProtocol.fromDpn("?"))
    }

    @Test
    fun `bus families`() {
        assertTrue(ObdProtocol.CAN_11_500.isCan)
        assertTrue(ObdProtocol.CAN_11_250.isCan11)
        assertFalse(ObdProtocol.CAN_29_500.isCan11)
        assertTrue(ObdProtocol.KWP_FAST.isKLine)
        assertFalse(ObdProtocol.KWP_FAST.isCan)
    }
}

class PidKeyTest {
    @Test
    fun `standard key uses two hex digits per part`() {
        assertEquals("01.0C", PidKey.standard(0x01, 0x0C).value)
        assertEquals("09.02", PidKey.standard(0x09, 0x02).value)
    }

    @Test
    fun `custom key carries optional header`() {
        assertEquals("22.1310@7E0", PidKey.custom(0x22, 0x1310, "7E0").value)
        assertEquals("22.1310", PidKey.custom(0x22, 0x1310, null).value)
    }

    @Test
    fun `app channel key has APP prefix`() {
        val key = PidKey.app("GPS_SPEED")
        assertEquals("APP.GPS_SPEED", key.value)
        assertTrue(key.isAppChannel)
        assertFalse(PidKey.standard(1, 0x0D).isAppChannel)
    }
}

class StatusTest {
    @Test
    fun `NO DATA and unknown command are not link errors`() {
        assertFalse(ElmStatus.NO_DATA.isError)
        assertFalse(ElmStatus.UNKNOWN_COMMAND.isError)
        assertFalse(ElmStatus.DATA.isError)
        assertTrue(ElmStatus.TIMEOUT.isError)
        assertTrue(ElmStatus.BUS_ERROR.isError)
    }

    @Test
    fun `adapter resets require re-initialization`() {
        assertTrue(ElmStatus.LV_RESET.requiresReinit)
        assertTrue(ElmStatus.ADAPTER_RESET.requiresReinit)
        assertTrue(ElmStatus.ACT_ALERT.requiresReinit)
        assertTrue(ElmStatus.ADAPTER_ERROR.requiresReinit)
        assertFalse(ElmStatus.NO_DATA.requiresReinit)
    }

    @Test
    fun `throughput row fails above 5 percent error and approves up to 5 percent`() {
        val ok = ThroughputRow.measured(Strategy.S1, 4, 9.0, 90, 150, 200, errorRate = 0.05)
        assertEquals(TestStatus.PASSED, ok.status)
        assertTrue(ok.approved)
        val bad = ThroughputRow.measured(Strategy.S4, 4, 20.0, 40, 90, 120, errorRate = 0.051)
        assertEquals(TestStatus.FAILED, bad.status)
        assertFalse(bad.approved)
        val unsupported = ThroughputRow.unavailable(Strategy.S5, 4, TestStatus.NOT_SUPPORTED)
        assertFalse(unsupported.approved)
        assertEquals(0.0, unsupported.pidsPerSecond)
    }
}
