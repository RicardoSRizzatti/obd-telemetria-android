package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.model.Vin
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ResponseNormalizer
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.HeaderMode
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ObdResponseParser
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.VinParser
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry

/**
 * Encontra os VINs presentes num log bruto (respostas a `0902`), para que a exportação mascarada
 * (FR-01-19) funcione mesmo para sessões antigas, sem guardar o VIN em outro lugar (P7).
 */
object LoggedVins {
    fun find(entries: List<RawLogEntry>): Set<String> {
        val vins = mutableSetOf<String>()
        var command: String? = null
        val response = StringBuilder()
        for (entry in entries) {
            when (entry) {
                is RawLogEntry.Tx -> {
                    command = ResponseNormalizer.compact(entry.data.trimEnd('\r'))
                    response.clear()
                }

                is RawLogEntry.Rx -> {
                    val current = command ?: continue
                    response.append(entry.data)
                    if (entry.data.contains('>')) {
                        if (current.startsWith("0902")) parse(current, response.toString().substringBefore('>'))?.let(vins::add)
                        command = null
                    }
                }

                else -> {
                    // Metadados e eventos não trazem VIN.
                }
            }
        }
        return vins
    }

    private fun parse(
        command: String,
        raw: String,
    ): String? {
        val lines = ResponseNormalizer.lines(command, raw)
        return HeaderMode.entries.firstNotNullOfOrNull { mode ->
            (ObdResponseParser.parse(lines, mode) as? ObdResponseParser.Outcome.Ok)
                ?.messages
                ?.let(VinParser::parse)
                ?.takeIf(Vin::isValid)
        }
    }
}
