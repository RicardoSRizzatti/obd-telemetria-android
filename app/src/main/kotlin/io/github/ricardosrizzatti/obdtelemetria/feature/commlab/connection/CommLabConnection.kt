package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection

import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BleSection
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.CommLabReport
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.MarkdownReport
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.ReportContext
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.DefaultElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ElmResponse
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.SpeedWatcher
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.GuardContext
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.JsonlRawLogWriter
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.RawLogSink
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BleUuids
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BleTransport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.time.Duration.Companion.seconds

/** Estado da conexão para a barra de estado e as telas (FR-01-23). */
data class ConnectionUiState(
    val target: ConnectionTarget? = null,
    val link: LinkState = LinkState.Idle,
    val session: SessionState = SessionState.DISCONNECTED,
    val adapter: AdapterInfo? = null,
    val lastLatencyMs: Long? = null,
    val commands: Int = 0,
    val errors: Int = 0,
    val speedKmh: Int? = null,
    /** P6: acima de 5 km/h, terminal e bateria ficam bloqueados. */
    val locked: Boolean = false,
    val sessionDir: String? = null,
    val logLimited: Boolean = false,
    val busy: Boolean = false,
    val lastError: LinkError? = null,
) {
    val connected: Boolean get() = link is LinkState.Connected
}

/**
 * Dono do transporte e da sessão do Comm Lab (T021). Cada conexão abre uma pasta de sessão com o log
 * bruto (FR-01-18, ligado por padrão) e publica o tráfego para o terminal.
 */
class CommLabConnection(
    private val env: CommLabEnvironment,
    private val factory: TransportFactory,
) {
    /** Escopo de vida do app: a sessão e a bateria sobrevivem à navegação entre telas. */
    val scope = CoroutineScope(SupervisorJob() + env.ioDispatcher)

    private val _state = MutableStateFlow(ConnectionUiState())
    val state: StateFlow<ConnectionUiState> = _state.asStateFlow()

    private val _traffic =
        MutableSharedFlow<RawLogEntry>(replay = TRAFFIC_REPLAY, extraBufferCapacity = 64, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** TX/RX/EV da sessão atual, com o tempo monotônico do log bruto (FR-01-11). */
    val traffic: SharedFlow<RawLogEntry> = _traffic.asSharedFlow()

    var transport: ObdTransport? = null
        private set
    var session: DefaultElmSession? = null
        private set
    var speedWatcher: SpeedWatcher? = null
        private set
    var sessionDir: File? = null
        private set

    private var writer: JsonlRawLogWriter? = null
    private var watchers: List<Job> = emptyList()

    /** BLE atual (para o inspetor GATT), se houver. */
    val bleTransport: BleTransport? get() = transport as? BleTransport

    suspend fun connect(target: ConnectionTarget): Result<Unit> =
        withContext(env.ioDispatcher) {
            disconnect()
            _state.value = ConnectionUiState(target = target, busy = true, link = LinkState.Connecting)
            val created = runCatching { factory.create(target, scope) }
            val t =
                created.getOrElse {
                    _state.update { s -> s.copy(busy = false, link = LinkState.Idle, lastError = LinkError(io(), it.message ?: "")) }
                    return@withContext Result.failure(it)
                }
            val dir = File(env.baseDir, "${LocalDateTime.now().format(STAMP)}_${target.kind.name.lowercase()}").apply { mkdirs() }
            val log =
                JsonlRawLogWriter(
                    File(dir, RAW_LOG),
                    RawLogEntry.Meta(
                        app = env.appVersion,
                        phone = "${env.phone.manufacturer} ${env.phone.model}",
                        android = env.phone.android,
                        transport = target.kind.name,
                        adapter = target.address,
                        startedAt = env.now(),
                    ),
                    onLimit = { _state.update { it.copy(logLimited = true) } },
                )
            val s =
                DefaultElmSession(
                    transport = t,
                    scope = scope,
                    guardContext = GuardContext(allowMonitorAll = true),
                    rawLog = RawLogSink.tee(log, RawLogSink { _traffic.tryEmit(it) }),
                )
            val speed = SpeedWatcher(s.responses, scope)
            transport = t
            session = s
            writer = log
            speedWatcher = speed
            sessionDir = dir
            _state.update { it.copy(sessionDir = dir.name) }
            watchers = watch(t, s, speed)
            try {
                t.connect(CONNECT_TIMEOUT)
                _state.update { it.copy(busy = false, lastError = null) }
                Result.success(Unit)
            } catch (e: TransportException) {
                _state.update { it.copy(busy = false, lastError = e.error) }
                Result.failure(e)
            }
        }

    private fun watch(
        t: ObdTransport,
        s: DefaultElmSession,
        speed: SpeedWatcher,
    ): List<Job> =
        listOf(
            scope.launch { t.state.collect { link -> _state.update { it.copy(link = link) } } },
            scope.launch { s.state.collect { session -> _state.update { it.copy(session = session) } } },
            scope.launch { s.adapterInfo.collect { info -> _state.update { it.copy(adapter = info ?: it.adapter) } } },
            scope.launch { s.responses.collect(::onResponse) },
            scope.launch { speed.speedKmh.collect { kmh -> _state.update { it.copy(speedKmh = kmh) } } },
            scope.launch { speed.locked.collect { locked -> _state.update { it.copy(locked = locked) } } },
        )

    private fun onResponse(response: ElmResponse) {
        _state.update {
            it.copy(
                commands = it.commands + 1,
                errors = it.errors + if (response.status.isError) 1 else 0,
                lastLatencyMs = response.latency.inWholeMilliseconds.takeIf { response.denied == null } ?: it.lastLatencyMs,
            )
        }
    }

    suspend fun initialize(): Result<AdapterInfo> {
        val s = session ?: return Result.failure(IllegalStateException("sem sessão"))
        return withContext(env.ioDispatcher) { runCatching { s.initialize() } }
    }

    /** Terminal: a sessão serializa os comandos (FR-01-13) e aplica o CommandGuard (FR-01-12). */
    suspend fun execute(command: String): ElmResponse? = session?.execute(command, TERMINAL_TIMEOUT)

    /** FR-01-24: reconecta o mesmo transporte (usado uma vez pela bateria). */
    suspend fun reconnect(): Boolean =
        withContext(env.ioDispatcher) {
            runCatching {
                transport?.connect(CONNECT_TIMEOUT)
                transport != null
            }.getOrDefault(false)
        }

    suspend fun disconnect() {
        watchers.forEach { it.cancel() }
        watchers = emptyList()
        session?.dispose()
        runCatching { transport?.close() }
        writer?.close()
        session = null
        transport = null
        writer = null
        speedWatcher = null
        _state.update { it.copy(link = LinkState.Closed, session = SessionState.DISCONNECTED, busy = false, locked = false) }
    }

    fun reportContext(): ReportContext {
        val target = _state.value.target
        val ble = bleTransport
        val pair = ble?.pair?.value
        return ReportContext(
            appVersion = env.appVersion,
            appBuild = env.appBuild,
            phone = env.phone,
            transport = target?.kind ?: io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind.FAKE,
            adapterName =
                when (target) {
                    is ConnectionTarget.Ble -> target.name ?: target.address
                    is ConnectionTarget.Classic -> target.name ?: target.address
                    else -> target?.label ?: "—"
                },
            adapterAddress = target?.address ?: "—",
            ble =
                pair?.let {
                    BleSection(
                        service = BleUuids.display(it.serviceUuid),
                        write = BleUuids.display(it.writeUuid),
                        notify = BleUuids.display(it.notifyUuid),
                        writeType = it.writeType.name,
                        mtu = ble.mtu.value ?: DEFAULT_MTU,
                    )
                },
            rawLogFile = RAW_LOG,
            now = env.now,
        )
    }

    /** Salva o relatório (JSON + Markdown) na pasta da sessão (FR-01-17). */
    suspend fun saveReport(report: CommLabReport): File? =
        withContext(env.ioDispatcher) {
            val dir = sessionDir ?: return@withContext null
            File(dir, REPORT_JSON).writeText(report.toJson())
            File(dir, REPORT_MD).writeText(MarkdownReport.render(report))
            dir
        }

    private fun io() = io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind.IO

    companion object {
        const val RAW_LOG = "raw.jsonl"
        const val REPORT_JSON = "report.json"
        const val REPORT_MD = "report.md"
        private const val TRAFFIC_REPLAY = 500
        private const val DEFAULT_MTU = 23
        private val CONNECT_TIMEOUT = 10.seconds
        private val TERMINAL_TIMEOUT = 2.seconds
        private val STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
    }
}
