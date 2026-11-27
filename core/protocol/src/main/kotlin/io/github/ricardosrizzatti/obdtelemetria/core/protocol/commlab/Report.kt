package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestResult
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Relatório do Comm Lab (Apêndice E.2; contracts/file-formats.md). Nunca contém o VIN completo. */
@Serializable
data class CommLabReport(
    val schema: Int = SCHEMA,
    val createdAt: String,
    val app: AppSection,
    val phone: PhoneSection,
    val preset: BatteryPreset,
    val adapter: AdapterSection,
    val vehicle: VehicleSection,
    val tests: List<TestResult>,
    val throughput: List<ThroughputRow>,
    val rawLogFile: String?,
) {
    fun toJson(): String = JSON.encodeToString(serializer(), this)

    companion object {
        const val SCHEMA = 1
        private val JSON =
            Json {
                prettyPrint = true
                encodeDefaults = true
                ignoreUnknownKeys = true
            }

        fun fromJson(text: String): CommLabReport = JSON.decodeFromString(serializer(), text)
    }
}

@Serializable
data class AppSection(
    val version: String,
    val build: Int,
)

@Serializable
data class PhoneSection(
    val manufacturer: String,
    val model: String,
    val android: String,
    val sdk: Int,
)

@Serializable
data class BleSection(
    val service: String,
    val write: String,
    val notify: String,
    val writeType: String,
    val mtu: Int,
)

@Serializable
data class AdapterSection(
    val transport: String,
    val name: String,
    val address: String,
    val dual: Boolean,
    val ble: BleSection?,
    val elmVersion: String?,
    val isStn: Boolean,
    val voltage: Double?,
    val unsupportedCommands: List<String>,
)

@Serializable
data class VehicleSection(
    val vinMasked: String?,
    val protocol: String?,
    val protocolName: String?,
    val ecus: List<String>,
    val supportedPids01: List<String>,
    val supportedPids09: List<String>,
)

/** O que o app (ou a CLI) sabe sobre o ambiente e o adaptador, fora do protocolo. */
data class ReportContext(
    val appVersion: String,
    val appBuild: Int,
    val phone: PhoneSection,
    val transport: TransportKind,
    val adapterName: String,
    val adapterAddress: String,
    val dual: Boolean = false,
    val ble: BleSection? = null,
    val rawLogFile: String? = null,
    /** Data e hora ISO-8601 com fuso, ex.: `2026-12-01T10:12:00-03:00`. */
    val now: () -> String,
)

/** Markdown em pt-BR gerado a partir do JSON (FR-01-17). */
object MarkdownReport {
    private const val PERCENT = 100.0

    private val STATUS_PT =
        mapOf(
            TestStatus.PASSED to "PASSOU",
            TestStatus.FAILED to "FALHOU",
            TestStatus.NOT_SUPPORTED to "NÃO SUPORTADO",
            TestStatus.SKIPPED to "PULADO",
            TestStatus.INTERRUPTED to "INTERROMPIDO",
        )

    private val TEST_NAMES =
        mapOf(
            "T01" to "Inicialização",
            "T02" to "Identificação do adaptador",
            "T03" to "Protocolo",
            "T04" to "ECUs",
            "T05" to "PIDs suportados",
            "T06" to "VIN e calibração",
            "T07" to "Taxa",
            "T08" to "Estabilidade",
            "T09" to "Reconexão (guiado)",
        )

    fun status(status: TestStatus): String = STATUS_PT.getValue(status)

    fun testName(id: String): String = TEST_NAMES[id] ?: id

    fun render(report: CommLabReport): String =
        buildString {
            appendLine("# Relatório do Comm Lab")
            appendLine()
            appendLine("| Campo | Valor |")
            appendLine("|---|---|")
            row("Data", report.createdAt)
            row("App", "${report.app.version} (build ${report.app.build})")
            row(
                "Celular",
                "${report.phone.manufacturer} ${report.phone.model} — Android ${report.phone.android} (SDK ${report.phone.sdk})",
            )
            row("Predefinição", report.preset.name)
            row("Log bruto", report.rawLogFile ?: "—")
            appendLine()
            appendLine("## Adaptador")
            appendLine()
            appendLine("| Campo | Valor |")
            appendLine("|---|---|")
            val a = report.adapter
            row("Transporte", a.transport + if (a.dual) " (dual)" else "")
            row("Nome / endereço", "${a.name} / ${a.address}")
            a.ble?.let {
                row(
                    "BLE",
                    "serviço ${it.service}, escrita ${it.write}, notificação ${it.notify}, ${it.writeType}, MTU ${it.mtu}",
                )
            }
            row("Versão", a.elmVersion ?: "—")
            row("STN", if (a.isStn) "sim" else "não")
            row("Tensão", a.voltage?.let { "%.1f V".format(java.util.Locale.ROOT, it) } ?: "—")
            row("Comandos recusados", a.unsupportedCommands.joinToString(", ").ifEmpty { "nenhum" })
            appendLine()
            appendLine("## Veículo")
            appendLine()
            appendLine("| Campo | Valor |")
            appendLine("|---|---|")
            val v = report.vehicle
            row("VIN (mascarado)", v.vinMasked ?: "—")
            row("Protocolo", listOfNotNull(v.protocol, v.protocolName).joinToString(" — ").ifEmpty { "—" })
            row("ECUs", v.ecus.joinToString(", ").ifEmpty { "—" })
            row("PIDs modo 01", v.supportedPids01.joinToString(" ").ifEmpty { "—" })
            row("PIDs modo 09", v.supportedPids09.joinToString(" ").ifEmpty { "—" })
            appendLine()
            appendLine("## Testes")
            appendLine()
            appendLine("| ID | Teste | Resultado | Duração | Observações |")
            appendLine("|---|---|---|---|---|")
            report.tests.forEach {
                appendLine(
                    "| ${it.id} | ${testName(
                        it.id.name,
                    )} | ${status(it.status)} | ${it.durationMs} ms | ${escape(it.notes)} |",
                )
            }
            appendLine()
            appendLine("## Taxa (T07)")
            appendLine()
            if (report.throughput.isEmpty()) {
                appendLine("Sem medições.")
            } else {
                appendLine(
                    "| Estratégia | PIDs | PIDs/s | p50 (ms) | p95 (ms) | máx. (ms) | Erro | Resultado | Aprovada |",
                )
                appendLine("|---|---|---|---|---|---|---|---|---|")
                report.throughput.forEach {
                    appendLine(
                        "| ${it.strategy} | ${it.pids} | ${fmt(
                            it.pidsPerSecond,
                        )} | ${it.latencyP50Ms} | ${it.latencyP95Ms} | " +
                            "${it.latencyMaxMs} | ${fmt(it.errorRate * PERCENT)}% | ${status(it.status)} | " +
                            "${if (it.approved) "sim" else "não"} |",
                    )
                }
            }
        }

    private fun StringBuilder.row(
        name: String,
        value: String,
    ) = appendLine("| $name | ${escape(value)} |")

    private fun escape(text: String) = text.replace("|", "\\|").replace("\n", " ")

    private fun fmt(x: Double) = "%.2f".format(java.util.Locale.ROOT, x)
}
