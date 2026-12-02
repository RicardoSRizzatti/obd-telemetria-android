package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.core.model.ConnectionProfile
import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.CommandGuard
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.GuardContext
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.GuardDecision
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.ReadOnlyCommandGuard
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.RawLogSink
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.TimeSource

/**
 * Implementação de [ElmSession] sobre um [ObdTransport] (§6.3, §6.6).
 *
 * - Um comando por vez ([Mutex]); nada é enviado antes do `>` do anterior ou do timeout (FR-01-13).
 * - Todo comando passa pelo [CommandGuard]; negado não é transmitido (P1, AC-01-4).
 * - Todo byte enviado e recebido vai para o [RawLogSink] com tempo monotônico (P5).
 * - Timeout: espera [SessionTimeouts.promptGrace]; depois envia `\r` e descarta até o próximo `>` (R6).
 */
class DefaultElmSession(
    private val transport: ObdTransport,
    scope: CoroutineScope,
    private val guard: CommandGuard = ReadOnlyCommandGuard,
    private val guardContext: GuardContext = GuardContext(),
    private val rawLog: RawLogSink = RawLogSink.NONE,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    val timeouts: SessionTimeouts = SessionTimeouts(),
) : ElmSession {
    private sealed interface Frame {
        data class Text(
            val raw: String,
        ) : Frame

        data object LinkDown : Frame
    }

    private val start = timeSource.markNow()
    private val mutex = Mutex()
    private val framer = ElmFramer()
    private val frames = Channel<Frame>(Channel.UNLIMITED)

    @Volatile private var linkDown = transport.state.value !is LinkState.Connected

    private val _state =
        MutableStateFlow(if (linkDown) SessionState.DISCONNECTED else SessionState.LINK_UP)
    override val state: StateFlow<SessionState> = _state.asStateFlow()

    private val _adapterInfo = MutableStateFlow<AdapterInfo?>(null)
    override val adapterInfo: StateFlow<AdapterInfo?> = _adapterInfo.asStateFlow()

    private val _responses =
        MutableSharedFlow<ElmResponse>(extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    override val responses: SharedFlow<ElmResponse> = _responses.asSharedFlow()

    private val jobs: List<Job> =
        listOf(
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                transport.incoming.collect { chunk ->
                    rawLog.record(RawLogEntry.Rx.of(now(), chunk))
                    synchronized(framer) { framer.feed(chunk) }.forEach { frames.trySend(Frame.Text(it)) }
                }
            },
            scope.launch(start = CoroutineStart.UNDISPATCHED) {
                transport.state.collect(::onLinkState)
            },
        )

    /** Milissegundos desde o início da sessão (campo `t` do log bruto). */
    fun now(): Long = start.elapsedNow().inWholeMilliseconds

    override fun reconnecting(active: Boolean) {
        if (linkDown) setState(if (active) SessionState.RECONNECTING else SessionState.DISCONNECTED)
    }

    override fun event(
        name: String,
        detail: String,
    ) = rawLog.record(RawLogEntry.Event(now(), name, detail))

    /** Para de observar o transporte. */
    fun dispose() {
        jobs.forEach { it.cancel() }
    }

    internal fun setState(value: SessionState) {
        if (_state.value != value) {
            _state.value = value
            event("STATE", value.name)
        }
    }

    internal fun setAdapterInfo(info: AdapterInfo) {
        _adapterInfo.value = info
    }

    override suspend fun initialize(profile: ConnectionProfile?): AdapterInfo = InitSequence(this).run(profile)

    override suspend fun execute(
        command: String,
        timeout: Duration,
    ): ElmResponse =
        mutex.withLock {
            val response = executeLocked(command, timeout)
            _responses.tryEmit(response)
            response
        }

    private suspend fun executeLocked(
        command: String,
        timeout: Duration,
    ): ElmResponse {
        val decision = guard.check(command, guardContext)
        val clean = ResponseNormalizer.compact(command).takeIf { decision is GuardDecision.Allow } ?: command.trim()
        if (decision is GuardDecision.Deny) {
            event("BLOCKED", "$clean — ${decision.reason}")
            return ElmResponse(clean, emptyList(), "", ElmStatus.BLOCKED, ZERO, decision)
        }
        // O observador do transporte roda em outra coroutine: sincroniza com o estado atual antes de usar o link.
        onLinkState(transport.state.value)
        if (linkDown) return linkLost(clean, ZERO)
        drainUnsolicited()
        val previous = _state.value
        if (previous == SessionState.READY) _state.value = SessionState.BUSY
        try {
            return exchange(clean, timeout)
        } finally {
            if (_state.value == SessionState.BUSY) _state.value = previous
        }
    }

    private suspend fun exchange(
        command: String,
        timeout: Duration,
    ): ElmResponse {
        val text = command
        if (!send("$text\r")) return linkLost(text, ZERO)
        val sentAt = timeSource.markNow()
        val frame =
            withTimeoutOrNull(timeout) { frames.receive() }
                ?: withTimeoutOrNull(timeouts.promptGrace) { frames.receive() }
                ?: return resync(text, sentAt.elapsedNow())
        val latency = sentAt.elapsedNow()
        return when (frame) {
            Frame.LinkDown -> linkLost(text, latency)
            is Frame.Text -> buildResponse(text, frame.raw, latency)
        }
    }

    private fun buildResponse(
        command: String,
        raw: String,
        latency: Duration,
    ): ElmResponse {
        val lines = ResponseNormalizer.lines(command, raw)
        val status = ElmStatusDetector.detect(command, lines)
        if (status == ElmStatus.STOPPED) event("STOPPED_VIOLATION", command)
        if (status.requiresReinit) {
            event("ADAPTER_RESET", "$command → $status")
            setState(SessionState.RESETTING)
        }
        return ElmResponse(command, lines, raw, status, latency)
    }

    /** §6.6.1: sem `>` após o timeout e a tolerância → envia `\r` e descarta até o próximo `>`. */
    private suspend fun resync(
        command: String,
        latency: Duration,
    ): ElmResponse {
        val partial = synchronized(framer) { framer.pending }
        event("TIMEOUT_RESYNC", command)
        if (!send("\r")) return linkLost(command, latency)
        when (withTimeoutOrNull(timeouts.resync) { frames.receive() }) {
            null -> {
                event("RESYNC_FAILED", command)
                setState(SessionState.ERROR)
            }

            Frame.LinkDown -> {
                return linkLost(command, latency)
            }

            is Frame.Text -> {
                // Ressincronizado: o quadro descartado era a resposta ao `\r`.
            }
        }
        return ElmResponse(command, emptyList(), partial, ElmStatus.TIMEOUT, latency)
    }

    private suspend fun send(text: String): Boolean {
        val bytes = text.toByteArray(Charsets.ISO_8859_1)
        return try {
            val chunk = transport.maxChunkSize.coerceAtLeast(1)
            var offset = 0
            while (offset < bytes.size) {
                val end = minOf(bytes.size, offset + chunk)
                val part = bytes.copyOfRange(offset, end)
                rawLog.record(RawLogEntry.Tx.of(now(), part))
                transport.write(part)
                offset = end
            }
            true
        } catch (e: TransportException) {
            event("LINK_LOST", e.message.orEmpty())
            false
        }
    }

    private fun drainUnsolicited() {
        while (true) {
            when (val frame = frames.tryReceive().getOrNull() ?: return) {
                is Frame.Text -> event("UNSOLICITED", frame.raw)
                Frame.LinkDown -> Unit
            }
        }
    }

    private fun linkLost(
        command: String,
        latency: Duration,
    ) = ElmResponse(command, emptyList(), synchronized(framer) { framer.pending }, ElmStatus.LINK_LOST, latency)

    private fun onLinkState(link: LinkState) {
        when (link) {
            is LinkState.Connected -> {
                if (linkDown) {
                    linkDown = false
                    synchronized(framer) { framer.reset() }
                    setState(SessionState.LINK_UP)
                }
            }

            is LinkState.Failed, LinkState.Closed -> {
                if (!linkDown) {
                    linkDown = true
                    event("LINK_LOST", link.toString())
                    frames.trySend(Frame.LinkDown)
                    setState(SessionState.DISCONNECTED)
                }
            }

            LinkState.Idle, LinkState.Connecting -> {
                // Estados transitórios: nada a fazer até conectar ou cair.
            }
        }
    }
}
