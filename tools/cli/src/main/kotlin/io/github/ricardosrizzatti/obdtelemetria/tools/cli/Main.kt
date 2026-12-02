package io.github.ricardosrizzatti.obdtelemetria.tools.cli

import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryConfig
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryEvent
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryInteraction
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.CommLabRunner
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.MarkdownReport
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.ReportContext
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.DefaultElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.NotElmException
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.GuardContext
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.JsonlRawLogWriter
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TcpTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.PrintStream
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import kotlin.system.exitProcess
import kotlin.time.Duration.Companion.seconds

fun main(argv: Array<String>) {
    val args =
        try {
            Args.parse(argv.toList())
        } catch (e: Args.Invalid) {
            System.err.println(e.message)
            System.err.println(Args.USAGE)
            exitProcess(CommLabCli.EXIT_USAGE)
        }
    if (args.help) {
        println(Args.USAGE)
        return
    }
    exitProcess(runBlocking { CommLabCli(args).run() })
}

/** CLI de bancada: conecta por TCP e roda a inicialização ou a bateria completa (FR-01-20, AC-01-1). */
class CommLabCli(
    private val args: Args,
    private val out: PrintStream = System.out,
    private val version: String = System.getProperty("obd.version", "dev"),
) {
    suspend fun run(): Int {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val transport = TcpTransport(args.host, args.port, scope)
        try {
            transport.connect(CONNECT_TIMEOUT)
        } catch (e: TransportException) {
            out.println("Falha ao conectar em ${args.host}:${args.port} (${e.error.kind}): ${e.message}")
            scope.cancel()
            return EXIT_CONNECTION
        }
        val dir = File(args.outDir).apply { mkdirs() }
        val stamp = OffsetDateTime.now().format(FILE_STAMP)
        val rawFile = File(dir, "${stamp}_raw.jsonl")
        val writer =
            JsonlRawLogWriter(
                rawFile,
                RawLogEntry.Meta(
                    app = version,
                    phone = phone().let { "${it.manufacturer} ${it.model}" },
                    android = "n/a",
                    transport = TransportKind.TCP.name,
                    adapter = "${args.host}:${args.port}",
                    startedAt = now(),
                ),
                onLimit = { out.println("Aviso: log bruto atingiu 50 MB; a gravação parou.") },
            )
        val session =
            DefaultElmSession(transport, scope, guardContext = GuardContext(allowMonitorAll = true), rawLog = writer)
        try {
            return if (args.battery) battery(session, transport, rawFile, dir, stamp) else initializeOnly(session)
        } finally {
            session.dispose()
            transport.close()
            writer.close()
            scope.cancel()
            out.println("Log bruto: ${rawFile.path}")
        }
    }

    private suspend fun initializeOnly(session: DefaultElmSession): Int =
        try {
            val info = session.initialize()
            out.println("Adaptador: ${info.elmVersion} | ${info.description}")
            out.println("Tensão: ${info.voltage ?: "—"} V | STN: ${if (info.isStn) "sim" else "não"}")
            out.println("Protocolo: ${info.protocol?.let { "${it.dpn} — ${it.protocol.displayName}" } ?: "não encontrado"}")
            out.println("Comandos recusados: ${info.unsupportedCommands.joinToString(", ").ifEmpty { "nenhum" }}")
            EXIT_OK
        } catch (e: NotElmException) {
            out.println("Falha: ${e.message}")
            EXIT_CONNECTION
        }

    private suspend fun battery(
        session: DefaultElmSession,
        transport: TcpTransport,
        rawFile: File,
        dir: File,
        stamp: String,
    ): Int {
        val base = BatteryConfig(preset = args.preset)
        val config =
            base.copy(
                t07PerCombination = args.t07PerCombination ?: base.t07PerCombination,
                t08Duration = args.t08Duration ?: base.t08Duration,
                tests = args.tests,
            )
        val context =
            ReportContext(
                appVersion = version,
                appBuild = 0,
                phone = phone(),
                transport = TransportKind.TCP,
                adapterName = "TCP",
                adapterAddress = "${args.host}:${args.port}",
                rawLogFile = rawFile.name,
                now = ::now,
            )
        val runner =
            CommLabRunner(
                session = session,
                config = config,
                interaction = BatteryInteraction.NonInteractive(args.confirmStationary),
                reconnect = {
                    transport.connect(CONNECT_TIMEOUT)
                    true
                },
                context = context,
            )
        out.println("Bateria (${config.preset}: T07 ${config.t07PerCombination} por combinação, T08 ${config.t08Duration})")
        var finished: BatteryEvent.Finished? = null
        runner.run().collect { event ->
            print(event)
            if (event is BatteryEvent.Finished) finished = event
        }
        val report = finished?.report ?: return EXIT_CONNECTION
        val json = File(dir, "${stamp}_report.json").apply { writeText(report.toJson()) }
        val md = File(dir, "${stamp}_report.md").apply { writeText(MarkdownReport.render(report)) }
        out.println("Relatório: ${json.path}")
        out.println("Relatório: ${md.path}")
        return EXIT_OK
    }

    private fun print(event: BatteryEvent) {
        when (event) {
            BatteryEvent.Started -> {
                out.println("Bateria iniciada")
            }

            is BatteryEvent.StartBlocked -> {
                out.println("Bateria bloqueada: ${event.reason}")
            }

            is BatteryEvent.TestStarted -> {
                out.println("▶ ${event.id} ${MarkdownReport.testName(event.id.name)}")
            }

            is BatteryEvent.TestFinished -> {
                event.result.let {
                    out.println("  ${MarkdownReport.status(it.status)} em ${it.durationMs} ms — ${it.notes}")
                }
            }

            is BatteryEvent.ThroughputMeasured -> {
                event.row.let {
                    out.println(
                        "  ${it.strategy} × ${it.pids} PIDs: ${it.pidsPerSecond} PIDs/s, p50 ${it.latencyP50Ms} ms, " +
                            "erro ${"%.1f".format(java.util.Locale.ROOT, it.errorRate * PERCENT)}% → ${MarkdownReport.status(it.status)}",
                    )
                }
            }

            is BatteryEvent.Paused -> {
                out.println("  Pausada: ${event.speedKmh} km/h")
            }

            BatteryEvent.Resumed -> {
                out.println("  Retomada")
            }

            BatteryEvent.LinkLost -> {
                out.println("  Desconectado")
            }

            is BatteryEvent.Reconnected -> {
                out.println("  Reconectado em ${event.afterMs} ms")
            }

            is BatteryEvent.Finished -> {
                out.println("Bateria concluída")
            }
        }
    }

    private fun phone() =
        PhoneSection(
            manufacturer = "notebook",
            model = "${System.getProperty("os.name")} ${System.getProperty("os.version")}",
            android = "n/a",
            sdk = 0,
        )

    private fun now(): String = OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString()

    companion object {
        const val EXIT_OK = 0
        const val EXIT_USAGE = 1
        const val EXIT_CONNECTION = 2
        private const val PERCENT = 100.0
        private val CONNECT_TIMEOUT = 10.seconds
        private val FILE_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss")
    }
}
