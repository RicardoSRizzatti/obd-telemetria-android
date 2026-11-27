package io.github.ricardosrizzatti.obdtelemetria.core.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DataTypesTest {
    @Test
    fun `link states carry their details`() {
        val states: List<LinkState> =
            listOf(
                LinkState.Idle,
                LinkState.Connecting,
                LinkState.Connected("tcp 10.0.2.2:35000"),
                LinkState.Failed(LinkError(LinkErrorKind.REFUSED, "connection refused")),
                LinkState.Closed,
            )
        assertEquals("tcp 10.0.2.2:35000", (states[2] as LinkState.Connected).details)
        val failed = assertIs<LinkState.Failed>(states[3])
        assertEquals(LinkErrorKind.REFUSED, failed.error.kind)
        assertEquals("connection refused", failed.error.message)
        assertEquals(8, LinkErrorKind.entries.size)
        assertEquals(5, TransportKind.entries.size)
    }

    @Test
    fun `adapter info defaults describe an unknown adapter`() {
        val info = AdapterInfo()
        assertNull(info.elmVersion)
        assertNull(info.description)
        assertNull(info.stnInfo)
        assertNull(info.voltage)
        assertNull(info.protocol)
        assertEquals(false, info.isStn)
        assertTrue(info.unsupportedCommands.isEmpty())
        val known =
            info.copy(
                elmVersion = "ELM327 v1.5",
                voltage = 12.6,
                protocol = DetectedProtocol(ObdProtocol.CAN_11_500, automatic = false),
            )
        assertEquals("6", known.protocol?.dpn)
        assertEquals(ObdProtocol.AUTO, ConnectionProfile().protocol)
    }

    @Test
    fun `protocol lookup by code is case insensitive`() {
        assertEquals(ObdProtocol.J1939, ObdProtocol.fromCode('a'))
        assertNull(ObdProtocol.fromCode('B'))
        assertEquals("ISO 15765-4 CAN 11 bits 500 kbps", ObdProtocol.CAN_11_500.displayName)
    }

    @Test
    fun `test results and pid keys`() {
        val result = TestResult(TestId.T01, TestStatus.PASSED, durationMs = 3200)
        assertEquals("", result.notes)
        assertEquals("01.0C", PidKey.standard(1, 0x0C).toString())
        assertEquals(9, TestId.entries.size)
        assertEquals(5, Strategy.entries.size)
        assertEquals(4, PidClass.entries.size)
        assertEquals(9, SessionState.entries.size)
    }
}
