package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.roundToLong
import kotlin.time.Duration

/**
 * Reproduz um log bruto (Apêndice E.1) como se fosse um adaptador (§6.5.4, FR-01-21, AC-01-6).
 *
 * - [Mode.STRICT]: cada comando precisa ser igual ao próximo gravado; diverge → o link falha.
 * - [Mode.DICTIONARY]: comando → respostas gravadas, em rodízio; sem gravação → `NO DATA` (OBD) ou `?` (AT).
 *
 * [latencyFactor] multiplica a latência original (1.0 = igual à gravação; 0 = instantâneo).
 */
class ReplayTransport(
    entries: List<RawLogEntry>,
    private val scope: CoroutineScope,
    private val mode: Mode = Mode.DICTIONARY,
    private val latencyFactor: Double = 1.0,
) : ObdTransport {
    enum class Mode { STRICT, DICTIONARY }

    /** Um comando gravado e a resposta completa que ele recebeu. */
    data class Exchange(
        val command: String,
        val response: String,
        val latencyMs: Long,
    )

    override val kind: TransportKind = TransportKind.REPLAY
    override val maxChunkSize: Int = Int.MAX_VALUE

    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = BUFFERED_CHUNKS)
    override val incoming: SharedFlow<ByteArray> = _incoming.asSharedFlow()

    private val exchanges = exchanges(entries)
    private val dictionary = exchanges.groupBy { it.command }
    private val rotation = mutableMapOf<String, Int>()
    private var cursor = 0
    private val input = StringBuilder()

    override suspend fun connect(timeout: Duration) {
        cursor = 0
        rotation.clear()
        _state.value = LinkState.Connected("replay ${mode.name.lowercase()} (${exchanges.size} trocas)")
    }

    override suspend fun write(bytes: ByteArray) {
        if (_state.value !is LinkState.Connected) throw TransportException(LinkErrorKind.IO, "replay não conectado")
        input.append(String(bytes, Charsets.ISO_8859_1))
        while (true) {
            val end = input.indexOf("\r")
            if (end < 0) break
            val command = compact(input.substring(0, end))
            input.delete(0, end + 1)
            answer(command)
        }
    }

    override suspend fun close() {
        _state.value = LinkState.Closed
    }

    private fun answer(command: String) {
        val exchange =
            when (mode) {
                Mode.STRICT -> {
                    val expected = exchanges.getOrNull(cursor)
                    if (expected == null || expected.command != command) {
                        val wanted = expected?.command ?: "fim do log"
                        _state.value =
                            LinkState.Failed(LinkError(LinkErrorKind.IO, "replay divergiu: esperado '$wanted', recebido '$command'"))
                        return
                    }
                    cursor++
                    expected
                }

                Mode.DICTIONARY -> {
                    val options = dictionary[command]
                    if (options == null) {
                        Exchange(command, if (command.startsWith("AT") || command.startsWith("ST")) "?\r\r>" else "NO DATA\r\r>", 0)
                    } else {
                        val index = rotation.getOrDefault(command, 0)
                        rotation[command] = index + 1
                        options[index % options.size]
                    }
                }
            }
        scope.launch {
            val wait = (exchange.latencyMs * latencyFactor).roundToLong()
            if (wait > 0) delay(wait)
            _incoming.emit(exchange.response.toByteArray(Charsets.ISO_8859_1))
        }
    }

    companion object {
        private const val BUFFERED_CHUNKS = 256

        private fun compact(command: String) = command.filterNot { it == ' ' || it == '\t' }.uppercase()

        /** Remonta as trocas: TX até `\r` = comando; RX até o `>` = resposta; latência até o último RX. */
        fun exchanges(entries: List<RawLogEntry>): List<Exchange> {
            val result = mutableListOf<Exchange>()
            val pendingTx = StringBuilder()
            var command: String? = null
            var sentAt = 0L
            val response = StringBuilder()
            for (entry in entries) {
                when (entry) {
                    is RawLogEntry.Tx -> {
                        pendingTx.append(entry.data)
                        val end = pendingTx.indexOf("\r")
                        if (end >= 0) {
                            command = compact(pendingTx.substring(0, end))
                            pendingTx.clear()
                            sentAt = entry.t
                            response.clear()
                        }
                    }

                    is RawLogEntry.Rx -> {
                        val current = command ?: continue
                        response.append(entry.data)
                        if (entry.data.contains('>')) {
                            result += Exchange(current, response.toString(), entry.t - sentAt)
                            command = null
                            response.clear()
                        }
                    }

                    else -> {
                        // Metadados e eventos não fazem parte das trocas.
                    }
                }
            }
            return result
        }
    }
}
