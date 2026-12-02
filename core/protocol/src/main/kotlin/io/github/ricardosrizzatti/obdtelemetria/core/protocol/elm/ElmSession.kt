package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.core.model.ConnectionProfile
import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.GuardDecision
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Resposta de um comando (§6.4). */
data class ElmResponse(
    val command: String,
    /** Linhas sem eco, sem prompt, normalizadas (research.md R5). */
    val lines: List<String>,
    /** Texto bruto antes do `>`. */
    val raw: String,
    val status: ElmStatus,
    /** Do fim da escrita até o `>`. */
    val latency: Duration,
    /** Preenchido quando o `CommandGuard` negou o comando (nada foi transmitido). */
    val denied: GuardDecision.Deny? = null,
)

/** Timeouts padrão (§6.6.1, Apêndice A). */
data class SessionTimeouts(
    val atCommand: Duration = 1.seconds,
    val reset: Duration = 2500.milliseconds,
    val protocolSearch: Duration = 15.seconds,
    val obdRequest: Duration = 1.seconds,
    /** Espera extra pelo `>` depois do timeout. */
    val promptGrace: Duration = 500.milliseconds,
    /** Limite para descartar tudo até o próximo `>` depois de enviar `\r`. */
    val resync: Duration = 1.seconds,
)

/** Sessão com o ELM327: um comando por vez, timeouts, inicialização e log bruto (§6.3). */
interface ElmSession {
    val state: StateFlow<SessionState>
    val adapterInfo: StateFlow<AdapterInfo?>

    /** Toda resposta (inclusive bloqueios e timeouts), para observadores como o terminal e o P6. */
    val responses: SharedFlow<ElmResponse>

    /** Sequência do Apêndice A. Lança [NotElmException] se o adaptador não responder como ELM327. */
    suspend fun initialize(profile: ConnectionProfile? = null): AdapterInfo

    /** Nunca lança por timeout ou queda de link: devolve `TIMEOUT`/`LINK_LOST`. Negado → `BLOCKED`. */
    suspend fun execute(
        command: String,
        timeout: Duration = 1.seconds,
    ): ElmResponse

    /** Sinaliza a tentativa de reconexão (DISCONNECTED → RECONNECTING; [active] = false volta a DISCONNECTED). */
    fun reconnecting(active: Boolean = true) {
        // Implementações sem máquina de estados ignoram.
    }

    /** Registra um evento (`EV`) no log bruto, ex.: início e fim de teste. */
    fun event(
        name: String,
        detail: String = "",
    ) {
        // Implementações sem log bruto ignoram.
    }
}

/** "Conectou, mas não respondeu como ELM327" (FR-01-09). */
class NotElmException(
    message: String,
) : Exception(message)
