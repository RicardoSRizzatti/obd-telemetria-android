package io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ElmSession
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * [ObdRequester] sobre o ELM327: monta o comando, executa na sessão e valida a resposta (§6.6.2):
 * serviço = pedido + 0x40, PID ecoado igual ao pedido e tamanho coerente com o catálogo.
 */
class ElmObdRequester(
    private val session: ElmSession,
    var headerMode: HeaderMode = HeaderMode.NONE,
    var timeout: Duration = 1.seconds,
) : ObdRequester {
    override suspend fun request(request: ObdRequest): ObdResult {
        val response = session.execute(request.command, timeout)
        val latency = response.latency
        return when (response.status) {
            ElmStatus.DATA, ElmStatus.NEGATIVE_RESPONSE -> decode(request, response.lines, latency)
            ElmStatus.NO_DATA -> ObdResult.NoData(latency)
            else -> ObdResult.Failed(response.status, latency)
        }
    }

    fun decode(
        request: ObdRequest,
        lines: List<String>,
        latency: Duration,
    ): ObdResult {
        val messages =
            when (val outcome = ObdResponseParser.parse(lines, headerMode)) {
                is ObdResponseParser.Outcome.Corrupt -> return ObdResult.Corrupt(outcome.reason, latency)
                is ObdResponseParser.Outcome.Ok -> outcome.messages
            }
        if (messages.isEmpty()) return ObdResult.NoData(latency)
        messages.firstOrNull { it.bytes.firstOrNull() == NEGATIVE && it.bytes.size >= NEGATIVE_SIZE }?.let {
            return ObdResult.Negative(it.bytes[2], latency)
        }
        val expected = request.service + POSITIVE_OFFSET
        if (messages.any { it.bytes.firstOrNull() != expected }) {
            return ObdResult.Corrupt("serviço da resposta diferente de %02X".format(expected), latency)
        }
        return if (request.service == MODE_01) {
            decodeMode01(request, messages, latency)
        } else {
            val pid = request.pids.firstOrNull()
            if (pid != null && messages.any { it.bytes.getOrNull(1) != pid }) {
                return ObdResult.Corrupt("PID ecoado diferente do pedido", latency)
            }
            ObdResult.Messages(messages, latency)
        }
    }

    private fun decodeMode01(
        request: ObdRequest,
        messages: List<ObdMessage>,
        latency: Duration,
    ): ObdResult {
        val values = linkedMapOf<Int, PidValue>()
        for (message in messages) {
            val b = message.bytes
            var i = 1
            while (i < b.size) {
                val pid = b[i]
                if (pid !in request.pids) return ObdResult.Corrupt("PID %02X não pedido".format(pid), latency)
                val definition = PidCatalog[pid]
                val size =
                    when {
                        definition != null -> definition.bytes
                        request.pids.size == 1 -> b.size - i - 1
                        else -> return ObdResult.Corrupt("PID %02X desconhecido no meio".format(pid), latency)
                    }
                if (i + 1 + size > b.size) return ObdResult.Corrupt("dados curtos para o PID %02X".format(pid), latency)
                val data = b.subList(i + 1, i + 1 + size)
                values.putIfAbsent(pid, PidValue(pid, data, definition?.decode(data), definition?.unit.orEmpty()))
                i += 1 + size
            }
        }
        return ObdResult.Values(values, messages, latency)
    }

    private companion object {
        const val MODE_01 = 0x01
        const val POSITIVE_OFFSET = 0x40
        const val NEGATIVE = 0x7F
        const val NEGATIVE_SIZE = 3
    }
}
