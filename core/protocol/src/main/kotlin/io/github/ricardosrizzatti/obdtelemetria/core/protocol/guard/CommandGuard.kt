package io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard

/** Contexto da verificação: o Comm Lab libera `ATMA` (§6.8). */
data class GuardContext(
    val allowMonitorAll: Boolean = false,
)

/** Motivo de negação; o app traduz pelo `strings.xml`, o núcleo e a CLI usam [GuardDecision.Deny.reason]. */
enum class DenyCode {
    EMPTY,
    MALFORMED,
    TOO_LONG,
    ADAPTER_MEMORY_WRITE,
    PROGRAMMABLE_PARAMETER,
    BAUD_RATE,
    MONITOR_NOT_ALLOWED,
    AT_NOT_ALLOWED,
    ST_NOT_ALLOWED,
    CLEAR_DTC,
    SYSTEM_CONTROL,
    SESSION_CONTROL,
    ECU_RESET,
    SECURITY_ACCESS,
    COMMUNICATION_CONTROL,
    WRITE,
    ACTUATOR_CONTROL,
    ROUTINE,
    DOWNLOAD_UPLOAD,
    TESTER_PRESENT,
    DTC_CONTROL,
    SERVICE_NOT_ALLOWED,
}

sealed interface GuardDecision {
    data object Allow : GuardDecision

    data class Deny(
        val code: DenyCode,
        val reason: String,
    ) : GuardDecision
}

/** Filtro de comandos somente leitura (constituição P1). Tudo que não está na lista é negado. */
fun interface CommandGuard {
    fun check(
        command: String,
        context: GuardContext,
    ): GuardDecision
}
