package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.LoggedVins
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.VinMasking
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabEnvironment
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

/** Uma sessão gravada do Comm Lab (pasta com log bruto e, se houver, relatório). */
data class SessionRecord(
    val name: String,
    val dir: File,
    val sizeBytes: Long,
    val lastModified: Long,
    val hasReport: Boolean,
) {
    val rawLog: File get() = File(dir, CommLabConnection.RAW_LOG)
    val reportJson: File get() = File(dir, CommLabConnection.REPORT_JSON)
    val reportMd: File get() = File(dir, CommLabConnection.REPORT_MD)
}

/** Sessões em `filesDir/commlab/` (FR-01-17, FR-01-18). Todo acesso a disco fora da main thread (NFR-03). */
class ReportStore(
    private val env: CommLabEnvironment,
) {
    suspend fun list(): List<SessionRecord> =
        withContext(env.ioDispatcher) {
            env.baseDir
                .listFiles()
                .orEmpty()
                .filter { it.isDirectory && File(it, CommLabConnection.RAW_LOG).exists() }
                .map { dir ->
                    SessionRecord(
                        name = dir.name,
                        dir = dir,
                        sizeBytes = dir.listFiles().orEmpty().sumOf { it.length() },
                        lastModified = dir.lastModified(),
                        hasReport = File(dir, CommLabConnection.REPORT_MD).exists(),
                    )
                }.sortedByDescending { it.name }
        }

    suspend fun get(name: String): SessionRecord? = list().firstOrNull { it.name == name }

    suspend fun readMarkdown(record: SessionRecord): String? =
        withContext(env.ioDispatcher) { record.reportMd.takeIf { it.exists() }?.readText() }

    suspend fun delete(record: SessionRecord) {
        withContext(env.ioDispatcher) { record.dir.deleteRecursively() }
    }

    /** Importa um log JSONL aberto pelo seletor do sistema para uma pasta própria (replay, FR-01-21). */
    suspend fun import(
        name: String,
        input: InputStream,
    ): SessionRecord =
        withContext(env.ioDispatcher) {
            val dir = File(env.baseDir, "importado_${System.currentTimeMillis()}").apply { mkdirs() }
            input.use { stream -> File(dir, CommLabConnection.RAW_LOG).outputStream().use { stream.copyTo(it) } }
            File(dir, "origem.txt").writeText(name)
            SessionRecord(dir.name, dir, dir.listFiles().orEmpty().sumOf { it.length() }, dir.lastModified(), hasReport = false)
        }
}

/**
 * Exportação pelo compartilhamento do Android (FR-01-19). As cópias vão para `cacheDir/export`; com
 * "mascarar VIN" (padrão), todo VIN encontrado no log é trocado pela máscara também dentro dos RX (E.1).
 */
class Exporter(
    private val context: Context,
    private val env: CommLabEnvironment,
) {
    suspend fun prepare(
        record: SessionRecord,
        maskVin: Boolean,
    ): List<File> =
        withContext(env.ioDispatcher) {
            val target =
                File(env.exportDir, record.name).apply {
                    deleteRecursively()
                    mkdirs()
                }
            val vins =
                if (maskVin) {
                    record.rawLog.useLines { LoggedVins.find(RawLogJsonl.decodeAll(it).entries) }
                } else {
                    emptySet()
                }
            val prefix = record.name
            val files = mutableListOf<File>()
            File(target, "${prefix}_raw.jsonl").also { out ->
                out.bufferedWriter().use { writer ->
                    record.rawLog.useLines { lines ->
                        val processed = if (maskVin) VinMasking.maskJsonl(lines, vins) else lines
                        processed.forEach {
                            writer.write(it)
                            writer.write("\n")
                        }
                    }
                }
                files += out
            }
            listOf(record.reportJson to "report.json", record.reportMd to "report.md").forEach { (source, suffix) ->
                if (source.exists()) {
                    val text = source.readText().let { if (maskVin) VinMasking.maskText(it, vins) else it }
                    files += File(target, "${prefix}_$suffix").apply { writeText(text) }
                }
            }
            files
        }

    fun shareIntent(
        files: List<File>,
        title: String,
    ): Intent {
        val authority = "${context.packageName}.files"
        val uris = ArrayList(files.map { FileProvider.getUriForFile(context, authority, it) })
        val send =
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = "*/*"
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        return Intent.createChooser(send, title)
    }
}
