package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.core.model.ConnectionProfile
import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.ObdProtocol
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState

/**
 * Sequência de inicialização do Apêndice A. Comandos recusados com `?` são registrados em
 * [AdapterInfo.unsupportedCommands] e a sequência segue.
 */
internal class InitSequence(
    private val session: DefaultElmSession,
) {
    private val timeouts = session.timeouts
    private val unsupported = mutableListOf<String>()

    suspend fun run(profile: ConnectionProfile?): AdapterInfo {
        session.setState(SessionState.RESETTING)
        val banner =
            reset() ?: run {
                session.setState(SessionState.ERROR)
                throw NotElmException("conectou, mas não respondeu como ELM327")
            }

        session.setState(SessionState.CONFIGURING)
        CONFIG_COMMANDS.forEach { configure(it) }
        configure("ATSP${(profile?.protocol ?: ObdProtocol.AUTO).code}")

        val ati = at("ATI")
        val description = at("AT@1")
        val voltage = at("ATRV")?.let(::parseVoltage)
        val sti = session.execute("STI", timeouts.atCommand)
        val isStn = sti.status == ElmStatus.DATA

        session.setState(SessionState.PROTOCOL_SEARCH)
        val first = session.execute("0100", timeouts.protocolSearch)
        val protocol =
            if (first.status == ElmStatus.DATA) {
                at("ATDPN")?.let { ObdProtocol.fromDpn(it) }
            } else {
                null
            }

        val info =
            AdapterInfo(
                elmVersion = ati ?: banner.takeIf { it.isNotBlank() },
                description = description,
                isStn = isStn,
                stnInfo = sti.lines.firstOrNull().takeIf { isStn },
                voltage = voltage,
                unsupportedCommands = unsupported.toList(),
                protocol = protocol,
            )
        session.setAdapterInfo(info)
        session.setState(SessionState.READY)
        return info
    }

    /** `ATZ`; se não houver resposta, `ATWS`. Devolve o banner ou `null` se nada respondeu. */
    private suspend fun reset(): String? {
        for (command in listOf("ATZ", "ATWS")) {
            val response = session.execute(command, timeouts.reset)
            if (response.status != ElmStatus.TIMEOUT && response.status != ElmStatus.LINK_LOST) {
                return response.lines.firstOrNull { it.contains("ELM") } ?: response.lines.firstOrNull().orEmpty()
            }
        }
        return null
    }

    private suspend fun configure(command: String) {
        val response = session.execute(command, timeouts.atCommand)
        if (response.status == ElmStatus.UNKNOWN_COMMAND) unsupported += command
    }

    private suspend fun at(command: String): String? {
        val response = session.execute(command, timeouts.atCommand)
        return when (response.status) {
            ElmStatus.DATA, ElmStatus.OK -> {
                response.lines.firstOrNull()
            }

            ElmStatus.UNKNOWN_COMMAND -> {
                unsupported += command
                null
            }

            else -> {
                null
            }
        }
    }

    private companion object {
        val CONFIG_COMMANDS = listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1")

        fun parseVoltage(text: String): Double? = text.trim().removeSuffix("V").trim().toDoubleOrNull()
    }
}
