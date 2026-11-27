package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus

/**
 * Normalização da resposta (§6.6.1, research.md R5): remove `\0`, quebras de linha, eco, linhas vazias,
 * `SEARCHING...` e `BUS INIT: ...OK`; converte para maiúsculas. Espaços saem só das linhas de dados
 * hexadecimais de pedidos OBD; respostas de texto a comandos AT mantêm os espaços internos.
 */
object ResponseNormalizer {
    private val HEX_LINE = Regex("^[0-9A-F: ]+$")

    fun lines(
        command: String,
        raw: String,
    ): List<String> {
        val compactCommand = compact(command)
        val isObdRequest = isObdRequest(compactCommand)
        var echoRemoved = false
        return raw
            .replace("\u0000", "")
            .split('\r', '\n')
            .map { it.trim().uppercase() }
            .filter { it.isNotEmpty() }
            .filterNot { line ->
                val isEcho = !echoRemoved && compactCommand.isNotEmpty() && compact(line) == compactCommand
                if (isEcho) echoRemoved = true
                isEcho
            }.filterNot { it.startsWith("SEARCHING") || isBusInitOk(it) }
            .map { if (isObdRequest && HEX_LINE.matches(it)) it.replace(" ", "") else it }
    }

    /** Comando sem espaços, em maiúsculas. */
    fun compact(command: String): String = command.filterNot { it == ' ' || it == '\t' }.uppercase()

    /** Pedido OBD (só hexadecimal), em oposição a comandos `AT`/`ST`. */
    fun isObdRequest(compactCommand: String): Boolean =
        compactCommand.isNotEmpty() && compactCommand.all { it in '0'..'9' || it in 'A'..'F' }

    private fun isBusInitOk(line: String) = line.startsWith("BUS INIT") && line.endsWith("OK")
}

/** Classifica a resposta normalizada segundo o Apêndice B. */
object ElmStatusDetector {
    private val ADAPTER_ERROR = Regex("^ERR[0-9A-F]{2}$")

    /** Comandos cuja resposta normal contém o banner `ELM327 v…`. */
    private val BANNER_COMMANDS = setOf("ATZ", "ATWS", "ATI")

    private val SPECIAL: List<Pair<(String) -> Boolean, ElmStatus>> =
        listOf(
            { l: String -> l == "?" } to ElmStatus.UNKNOWN_COMMAND,
            { l: String -> l.contains("STOPPED") } to ElmStatus.STOPPED,
            { l: String -> l.contains("LV RESET") } to ElmStatus.LV_RESET,
            { l: String -> l.contains("ACT ALERT") } to ElmStatus.ACT_ALERT,
            { l: String -> ADAPTER_ERROR.matches(l) } to ElmStatus.ADAPTER_ERROR,
            { l: String -> l.contains("UNABLE TO CONNECT") } to ElmStatus.UNABLE_TO_CONNECT,
            { l: String -> l.contains("CAN ERROR") } to ElmStatus.CAN_ERROR,
            { l: String -> l.contains("BUS ERROR") || (l.startsWith("BUS INIT") && l.contains("ERROR")) } to
                ElmStatus.BUS_ERROR,
            { l: String -> l.contains("BUS BUSY") } to ElmStatus.BUS_BUSY,
            { l: String -> l.contains("FB ERROR") } to ElmStatus.FB_ERROR,
            { l: String -> l.contains("RX ERROR") } to ElmStatus.RX_ERROR,
            { l: String -> l.contains("DATA ERROR") } to ElmStatus.DATA_ERROR,
            { l: String -> l.contains("BUFFER FULL") } to ElmStatus.BUFFER_FULL,
        )

    fun detect(
        command: String,
        lines: List<String>,
    ): ElmStatus {
        val compactCommand = ResponseNormalizer.compact(command)
        val isObd = ResponseNormalizer.isObdRequest(compactCommand)
        if (lines.isEmpty()) return if (isObd) ElmStatus.NO_DATA else ElmStatus.OK
        for ((matches, status) in SPECIAL) {
            if (lines.any(matches)) return status
        }
        if (compactCommand !in BANNER_COMMANDS && lines.any { it.startsWith("ELM327") }) return ElmStatus.ADAPTER_RESET
        val dataLines = lines.filterNot { it == "NO DATA" }
        return when {
            dataLines.isEmpty() -> ElmStatus.NO_DATA
            lines.size == 1 && lines[0] == "OK" -> ElmStatus.OK
            isObd && dataLines.all { it.startsWith("7F") } -> ElmStatus.NEGATIVE_RESPONSE
            else -> ElmStatus.DATA
        }
    }
}
