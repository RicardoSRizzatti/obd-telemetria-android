package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry

/** Destino do log bruto (constituição P5). Implementações devem ser seguras entre threads. */
fun interface RawLogSink {
    fun record(entry: RawLogEntry)

    companion object {
        val NONE: RawLogSink = RawLogSink { }

        /** Encaminha cada entrada para todos os destinos. */
        fun tee(vararg sinks: RawLogSink): RawLogSink = RawLogSink { entry -> sinks.forEach { it.record(entry) } }
    }
}

/** Log em memória (testes e telas). */
class MemoryRawLog : RawLogSink {
    private val list = mutableListOf<RawLogEntry>()

    val entries: List<RawLogEntry> get() = synchronized(list) { list.toList() }

    override fun record(entry: RawLogEntry) {
        synchronized(list) { list += entry }
    }
}
