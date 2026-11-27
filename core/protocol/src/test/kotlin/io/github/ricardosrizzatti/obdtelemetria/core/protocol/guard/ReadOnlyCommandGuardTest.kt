package io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** Tabela obrigatória de permitidos e negados (§6.8). */
class ReadOnlyCommandGuardTest {
    private val guard = ReadOnlyCommandGuard
    private val commLab = GuardContext(allowMonitorAll = true)

    private fun allowed(
        command: String,
        context: GuardContext = GuardContext(),
    ) = assertEquals(GuardDecision.Allow, guard.check(command, context), "expected allow: '$command'")

    private fun denied(
        command: String,
        code: DenyCode,
        context: GuardContext = GuardContext(),
    ) {
        val decision = assertIs<GuardDecision.Deny>(guard.check(command, context), "expected deny: '$command'")
        assertEquals(code, decision.code, command)
        kotlin.test.assertTrue(decision.reason.isNotBlank())
    }

    @Test
    fun `adapter configuration commands in the allow list`() {
        listOf(
            "ATZ",
            "ATWS",
            "ATD",
            "ATE0",
            "ATE1",
            "ATL0",
            "ATL1",
            "ATS0",
            "ATS1",
            "ATH0",
            "ATH1",
            "ATSP0",
            "ATSP6",
            "ATSPA",
            "ATSPA6",
            "ATTP3",
            "ATTPA6",
            "ATDP",
            "ATDPN",
            "ATAT0",
            "ATAT1",
            "ATAT2",
            "ATST32",
            "ATSTFF",
            "ATRV",
            "ATI",
            "AT@1",
            "ATCAF0",
            "ATCAF1",
            "ATCRA7E8",
            "ATCRA18DAF110",
            "ATSH7E0",
            "ATSH7DF",
            "ATSHDB33F1",
            "ATSH18DB33F1",
            "ATPC",
            "STI",
            "STDI",
            "STPRS",
            // espaços e minúsculas são normalizados
            "at z",
            "atsh 7e0",
            " ATI ",
        ).forEach { allowed(it) }
    }

    @Test
    fun `ATMA only inside the Comm Lab`() {
        allowed("ATMA", commLab)
        denied("ATMA", DenyCode.MONITOR_NOT_ALLOWED)
    }

    @Test
    fun `adapter commands that change persistent state are denied`() {
        denied("AT@3 ABC", DenyCode.ADAPTER_MEMORY_WRITE)
        denied("AT@3", DenyCode.ADAPTER_MEMORY_WRITE)
        denied("ATPP0ESV8A", DenyCode.PROGRAMMABLE_PARAMETER)
        denied("ATPP0EON", DenyCode.PROGRAMMABLE_PARAMETER)
        denied("ATPPS", DenyCode.PROGRAMMABLE_PARAMETER)
        denied("ATBRD23", DenyCode.BAUD_RATE)
        denied("ATBRT0F", DenyCode.BAUD_RATE)
        denied("STSBR115200", DenyCode.ST_NOT_ALLOWED)
        denied("STFAC", DenyCode.ST_NOT_ALLOWED)
        denied("ATSP", DenyCode.AT_NOT_ALLOWED)
        denied("ATCRA", DenyCode.AT_NOT_ALLOWED)
        denied("ATAR", DenyCode.AT_NOT_ALLOWED)
        denied("ATLP", DenyCode.AT_NOT_ALLOWED)
        denied("ATSHXYZ", DenyCode.AT_NOT_ALLOWED)
    }

    @Test
    fun `read services are allowed`() {
        listOf(
            "0100",
            "010C",
            "010C1",
            "010C0D",
            "010C0D110B0405",
            "010C0D110B04051",
            "020C00",
            "03",
            "0600",
            "07",
            "0900",
            "0902",
            "0A",
            "211310",
            "221310",
            "1902FF",
        ).forEach { allowed(it) }
    }

    @Test
    fun `write, clear, session, security and routine services are denied`() {
        val expected =
            mapOf(
                "04" to DenyCode.CLEAR_DTC,
                "08" to DenyCode.SYSTEM_CONTROL,
                "1003" to DenyCode.SESSION_CONTROL,
                "1101" to DenyCode.ECU_RESET,
                "14FFFFFF" to DenyCode.CLEAR_DTC,
                "2701" to DenyCode.SECURITY_ACCESS,
                "2803" to DenyCode.COMMUNICATION_CONTROL,
                "2EF19041" to DenyCode.WRITE,
                "3B90" to DenyCode.WRITE,
                "3D12" to DenyCode.WRITE,
                "2F123403" to DenyCode.ACTUATOR_CONTROL,
                "3101FF00" to DenyCode.ROUTINE,
                "3400" to DenyCode.DOWNLOAD_UPLOAD,
                "35" to DenyCode.DOWNLOAD_UPLOAD,
                "3601" to DenyCode.DOWNLOAD_UPLOAD,
                "37" to DenyCode.DOWNLOAD_UPLOAD,
                "3E00" to DenyCode.TESTER_PRESENT,
                "8502" to DenyCode.DTC_CONTROL,
                "05" to DenyCode.SERVICE_NOT_ALLOWED,
                "23" to DenyCode.SERVICE_NOT_ALLOWED,
                "AA" to DenyCode.SERVICE_NOT_ALLOWED,
            )
        expected.forEach { (cmd, code) -> denied(cmd, code) }
    }

    @Test
    fun `malformed requests are denied`() {
        denied("", DenyCode.EMPTY)
        denied("   ", DenyCode.EMPTY)
        denied("01 0G", DenyCode.MALFORMED)
        denied("hello", DenyCode.MALFORMED)
        denied("010C0D110B04050F", DenyCode.TOO_LONG)
        denied("0", DenyCode.MALFORMED)
        denied("0100\r0400", DenyCode.MALFORMED)
    }
}
