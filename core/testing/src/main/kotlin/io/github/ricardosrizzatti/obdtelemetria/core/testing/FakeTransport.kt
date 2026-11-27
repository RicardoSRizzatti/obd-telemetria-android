package io.github.ricardosrizzatti.obdtelemetria.core.testing

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO

/** Dispositivo simulado atrás do [FakeTransport]: comando (sem `\r`) → texto da resposta ou `null` (silêncio). */
fun interface FakeDevice {
    fun respond(command: String): String?
}

/**
 * Transporte programável para testes (§6.5.5): latência, fragmentação aleatória, lixo, perda de
 * resposta, desconexão após N comandos e `STOPPED` quando um comando chega antes do `>` anterior.
 *
 * As respostas são emitidas em [scope] (use o `backgroundScope` do `runTest` para tempo virtual).
 */
class FakeTransport(
    private val scope: CoroutineScope,
    var device: FakeDevice = ElmScript(),
    var latency: Duration = ZERO,
    /** Tamanho máximo de cada pedaço emitido; 1 = byte a byte. */
    var maxFragment: Int = Int.MAX_VALUE,
    var random: Random = Random(SEED),
    /** Texto injetado antes de cada resposta (ex.: `\u0000`). */
    var garbagePrefix: String = "",
    /** Depois de N comandos completos o link cai. */
    var disconnectAfterCommands: Int? = null,
    /** Comandos cuja resposta "se perde". */
    var dropResponse: (String) -> Boolean = { false },
    /** Simula falha na conexão. */
    var connectFailure: LinkErrorKind? = null,
    override val kind: TransportKind = TransportKind.FAKE,
    override val maxChunkSize: Int = Int.MAX_VALUE,
) : ObdTransport {
    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = BUFFER)
    override val incoming: SharedFlow<ByteArray> = _incoming.asSharedFlow()

    private val inputBuffer = StringBuilder()
    private var pending: Job? = null
    private val _commands = mutableListOf<String>()
    private val _writes = mutableListOf<ByteArray>()

    /** Comandos completos recebidos (sem `\r`), na ordem. */
    val commands: List<String> get() = synchronized(_commands) { _commands.toList() }

    /** Cada chamada a [write], na ordem. */
    val writes: List<ByteArray> get() = synchronized(_writes) { _writes.toList() }

    /** Quantos comandos chegaram enquanto outro ainda estava sendo respondido (violação de FR-01-13). */
    var stoppedCount: Int = 0
        private set

    override suspend fun connect(timeout: Duration) {
        _state.value = LinkState.Connecting
        connectFailure?.let {
            _state.value = LinkState.Failed(LinkError(it, it.name))
            throw TransportException(it, "fake connect failure: $it")
        }
        _state.value = LinkState.Connected("fake")
    }

    override suspend fun write(bytes: ByteArray) {
        if (_state.value !is LinkState.Connected) {
            throw TransportException(LinkErrorKind.IO, "fake link is not connected")
        }
        require(bytes.size <= maxChunkSize) { "chunk ${bytes.size} > maxChunkSize $maxChunkSize" }
        synchronized(_writes) { _writes += bytes.copyOf() }
        inputBuffer.append(String(bytes, Charsets.ISO_8859_1))
        while (true) {
            val end = inputBuffer.indexOf("\r")
            if (end < 0) break
            val command = inputBuffer.substring(0, end)
            inputBuffer.delete(0, end + 1)
            onCommand(command)
        }
    }

    override suspend fun close() {
        pending?.cancel()
        _state.value = LinkState.Closed
    }

    /** Derruba o link como se o adaptador tivesse saído de alcance. */
    fun dropLink() {
        pending?.cancel()
        _state.value = LinkState.Failed(LinkError(LinkErrorKind.IO, "link lost"))
    }

    /** Recoloca o link no ar (para testes de reconexão). */
    fun restoreLink() {
        _state.value = LinkState.Idle
    }

    /** Injeta bytes não solicitados. */
    suspend fun inject(text: String) {
        _incoming.emit(text.toByteArray(Charsets.ISO_8859_1))
    }

    private fun onCommand(command: String) {
        synchronized(_commands) { _commands += command }
        val wasBusy = pending?.isActive == true
        if (wasBusy) {
            pending?.cancel()
            stoppedCount++
        }
        val limit = disconnectAfterCommands
        if (limit != null && _commands.size > limit) {
            dropLink()
            return
        }
        val response = if (dropResponse(command)) null else device.respond(command)
        val prefix = if (wasBusy) "STOPPED\r\r>" else ""
        if (response == null && prefix.isEmpty()) return
        val text = prefix + garbagePrefix + (response ?: "")
        pending =
            scope.launch {
                if (latency > ZERO) delay(latency)
                emitFragmented(text.toByteArray(Charsets.ISO_8859_1))
            }
    }

    private suspend fun emitFragmented(bytes: ByteArray) {
        var index = 0
        while (index < bytes.size) {
            val size = if (maxFragment == Int.MAX_VALUE) bytes.size else random.nextInt(1, maxFragment + 1)
            val end = minOf(bytes.size, index + size)
            _incoming.emit(bytes.copyOfRange(index, end))
            index = end
        }
    }

    private companion object {
        const val SEED = 42
        const val BUFFER = 1024
    }
}
