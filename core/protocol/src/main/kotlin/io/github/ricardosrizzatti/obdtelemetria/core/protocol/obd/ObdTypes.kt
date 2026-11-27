package io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import kotlin.time.Duration

/** Como as linhas de resposta trazem o endereço da ECU (`ATH0`/`ATH1` e família do protocolo). */
enum class HeaderMode { NONE, CAN_11, CAN_29, KLINE }

/** Mensagem OBD já remontada (sem header, sem PCI, sem checksum), a partir do byte de serviço. */
data class ObdMessage(
    /** Header/endereço da ECU que respondeu (ex.: `7E8`), quando os headers estão ligados. */
    val ecu: String?,
    val bytes: List<Int>,
)

/** Pedido OBD (data-model.md `ObdRequest`). */
data class ObdRequest(
    val service: Int,
    val pids: List<Int>,
    /** Dígito de quantidade de respostas (`010C1`); `null` = sem dígito. */
    val responseCount: Int? = null,
) {
    init {
        require(pids.size <= MAX_PIDS) { "at most $MAX_PIDS PIDs per request" }
        require(responseCount == null || responseCount in 1..0xF) { "response count must be 1..F" }
    }

    /** Texto do comando, ex.: `010C0D1`. */
    val command: String
        get() =
            "%02X".format(service) + pids.joinToString("") { "%02X".format(it) } +
                (responseCount?.let { "%X".format(it) } ?: "")

    companion object {
        /** Até 6 PIDs do modo 01 por pedido no CAN (§6.7). */
        const val MAX_PIDS = 6
    }
}

/** Valor de um PID: bytes crus e valor calculado pela fórmula do catálogo (se houver). */
data class PidValue(
    val pid: Int,
    val bytes: List<Int>,
    val value: Double?,
    val unit: String,
)

/** Resultado de um pedido (§6.4, §6.6.2). */
sealed interface ObdResult {
    val latency: Duration

    /** Modo 01: valores por PID (várias ECUs: a primeira que respondeu cada PID). */
    data class Values(
        val values: Map<Int, PidValue>,
        val messages: List<ObdMessage>,
        override val latency: Duration,
    ) : ObdResult

    /** Outros serviços: mensagens remontadas e validadas. */
    data class Messages(
        val messages: List<ObdMessage>,
        override val latency: Duration,
    ) : ObdResult

    data class NoData(
        override val latency: Duration,
    ) : ObdResult

    /** Resposta negativa `7F <serviço> <NRC>`. */
    data class Negative(
        val nrc: Int,
        override val latency: Duration,
    ) : ObdResult

    /** Resposta que não passou na validação (conta como erro nas métricas). */
    data class Corrupt(
        val reason: String,
        override val latency: Duration,
    ) : ObdResult

    /** Erro do adaptador ou do link (`TIMEOUT`, `BUS ERROR`, `LINK_LOST`, `?`…). */
    data class Failed(
        val status: ElmStatus,
        override val latency: Duration,
    ) : ObdResult
}

/** Abstrai o ELM327 hoje e o protocolo binário do Hardware 1 amanhã (§6.4). */
fun interface ObdRequester {
    suspend fun request(request: ObdRequest): ObdResult
}
