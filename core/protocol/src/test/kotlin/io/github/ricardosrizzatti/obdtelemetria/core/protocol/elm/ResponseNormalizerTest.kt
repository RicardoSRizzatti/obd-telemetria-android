package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.testing.Fixtures
import kotlin.test.Test
import kotlin.test.assertEquals

class ResponseNormalizerTest {
    private fun lines(id: String): List<String> {
        val f = Fixtures.datasheet(id)
        return ResponseNormalizer.lines(f.command, f.raw.dropLast(1))
    }

    @Test
    fun `echo line is removed`() {
        assertEquals(listOf("OK"), lines("ate0_ok_echo"))
        assertEquals(listOf("ELM327 V1.5"), lines("atz_echo_on"))
    }

    @Test
    fun `AT text responses keep their inner spaces (research R5)`() {
        assertEquals(listOf("AUTO, ISO 15765-4 (CAN 11/500)"), lines("atdp_text"))
    }

    @Test
    fun `OBD hex lines lose spaces and searching lines are dropped`() {
        assertEquals(listOf("4100BE1FB810"), lines("0100_spaces"))
        assertEquals(listOf("4100BE3FA813"), lines("0100_searching"))
        assertEquals(listOf("4100BE3EB811"), lines("0100_bus_init"))
        assertEquals(listOf("410D00"), lines("garbage_nul"))
    }

    @Test
    fun `multi frame lines keep frame index`() {
        assertEquals(
            listOf("014", "0:490201314434", "1:47503030523535", "2:42313233343536"),
            lines("vin_can_no_headers"),
        )
    }

    @Test
    fun `lower case and line feeds are normalized`() {
        assertEquals(listOf("410C1AF8"), ResponseNormalizer.lines("010c", "010c\r\n41 0c 1a f8\r\n\r\n"))
    }
}

class ElmStatusDetectorTest {
    private fun status(id: String): ElmStatus {
        val f = Fixtures.datasheet(id)
        return ElmStatusDetector.detect(f.command, ResponseNormalizer.lines(f.command, f.raw.dropLast(1)))
    }

    @Test
    fun `datasheet fixtures map to Appendix B statuses`() {
        val expected =
            mapOf(
                "atz_echo_on" to ElmStatus.DATA,
                "atz_no_echo" to ElmStatus.DATA,
                "ate0_ok_echo" to ElmStatus.OK,
                "ats0_rejected" to ElmStatus.UNKNOWN_COMMAND,
                "atdp_text" to ElmStatus.DATA,
                "0100_spaces" to ElmStatus.DATA,
                "0100_searching" to ElmStatus.DATA,
                "0100_unable" to ElmStatus.UNABLE_TO_CONNECT,
                "0100_bus_init" to ElmStatus.DATA,
                "0100_two_ecus_headers" to ElmStatus.DATA,
                "vin_can_no_headers" to ElmStatus.DATA,
                "no_data" to ElmStatus.NO_DATA,
                "negative_response" to ElmStatus.NEGATIVE_RESPONSE,
                "garbage_nul" to ElmStatus.DATA,
                "stopped" to ElmStatus.STOPPED,
                "lv_reset" to ElmStatus.LV_RESET,
                "unexpected_reset" to ElmStatus.ADAPTER_RESET,
                "can_error" to ElmStatus.CAN_ERROR,
                "buffer_full" to ElmStatus.BUFFER_FULL,
                "err94" to ElmStatus.ADAPTER_ERROR,
            )
        expected.forEach { (id, status) -> assertEquals(status, status(id), id) }
    }

    @Test
    fun `other special messages`() {
        fun detect(vararg lines: String) = ElmStatusDetector.detect("0100", lines.toList())
        assertEquals(ElmStatus.BUS_ERROR, detect("BUS INIT: ...ERROR"))
        assertEquals(ElmStatus.BUS_ERROR, detect("BUS ERROR"))
        assertEquals(ElmStatus.BUS_BUSY, detect("BUS BUSY"))
        assertEquals(ElmStatus.FB_ERROR, detect("FB ERROR"))
        assertEquals(ElmStatus.DATA_ERROR, detect("DATA ERROR"))
        assertEquals(ElmStatus.DATA_ERROR, detect("4100BE3FA813<DATA ERROR"))
        assertEquals(ElmStatus.RX_ERROR, detect("<RX ERROR"))
        assertEquals(ElmStatus.ACT_ALERT, detect("ACT ALERT"))
        assertEquals(ElmStatus.NO_DATA, detect())
        assertEquals(ElmStatus.OK, ElmStatusDetector.detect("ATPC", emptyList()))
        assertEquals(ElmStatus.DATA, ElmStatusDetector.detect("ATI", listOf("ELM327 V1.5")))
    }
}
