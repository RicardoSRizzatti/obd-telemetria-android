package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import java.io.Closeable
import java.io.File

/**
 * Grava o log bruto em JSONL (Apêndice E.1) com limite por sessão (FR-01-18). Ao atingir o limite,
 * grava um evento `LOG_LIMIT`, chama [onLimit] uma vez e ignora o resto. Cada linha é descarregada no
 * disco na hora, para que um relatório parcial possa ser exportado a qualquer momento (AC-01-5).
 */
class JsonlRawLogWriter(
    val file: File,
    meta: RawLogEntry.Meta,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val onLimit: () -> Unit = {},
) : RawLogSink,
    Closeable {
    private val writer = file.bufferedWriter(Charsets.UTF_8)
    private var written = 0L
    private var closed = false

    @Volatile var isLimited: Boolean = false
        private set

    init {
        writeLine(RawLogJsonl.encode(meta))
    }

    @Synchronized
    override fun record(entry: RawLogEntry) {
        if (closed || isLimited) return
        val line = RawLogJsonl.encode(entry)
        val limitLine = RawLogJsonl.encode(RawLogEntry.Event(timeOf(entry), "LOG_LIMIT", "$maxBytes bytes"))
        if (written + size(line) + size(limitLine) > maxBytes) {
            writeLine(limitLine)
            isLimited = true
            onLimit()
            return
        }
        writeLine(line)
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        writer.close()
    }

    private fun writeLine(line: String) {
        writer.write(line)
        writer.write("\n")
        writer.flush()
        written += size(line)
    }

    private fun size(line: String) = line.toByteArray(Charsets.UTF_8).size + 1L

    private fun timeOf(entry: RawLogEntry) = (entry as? RawLogEntry.Timed)?.t ?: 0L

    companion object {
        /** 50 MB por sessão (FR-01-18). */
        const val DEFAULT_MAX_BYTES = 50L * 1024 * 1024
    }
}
