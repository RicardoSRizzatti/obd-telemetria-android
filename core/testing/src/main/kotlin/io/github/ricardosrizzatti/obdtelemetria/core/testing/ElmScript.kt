package io.github.ricardosrizzatti.obdtelemetria.core.testing

/**
 * Simulador de ELM327 para testes, baseado no comportamento descrito no datasheet (ELM327DS):
 * eco ligado após reset, `\r\r>` no fim de cada resposta, `SEARCHING...` no primeiro pedido após
 * `ATSP0`, espaços e headers controlados por `ATS`/`ATH`, `?` para comandos desconhecidos.
 *
 * Respostas OBD são registradas no formato canônico com espaços e sem header (ex.: `41 0C 1A F8`);
 * uma lista gira a cada pedido. Respostas com header podem ser registradas à parte para `ATH1`.
 */
class ElmScript(
    var version: String = "ELM327 v1.5",
    var description: String = "OBDII to RS232 Interpreter",
    var voltage: String = "12.6V",
    /** Protocolo devolvido por `ATDPN` depois da busca. */
    var protocolNumber: String = "A6",
    var protocolDescription: String = "AUTO, ISO 15765-4 (CAN 11/500)",
    /** Resposta de `STI`/`STDI`; `null` = não é STN (`?`). */
    var stnId: String? = null,
    /** Comandos AT/ST que este adaptador recusa com `?` (ex.: `ATS0` em clones antigos). */
    val rejectedCommands: MutableSet<String> = mutableSetOf(),
    /** Comandos OBD que respondem `?` (ex.: dígito de respostas não aceito). */
    var acceptsResponseCountDigit: Boolean = true,
    /** Header usado para gerar respostas com `ATH1` quando não há registro explícito. */
    var defaultHeader: String = "7E8",
    /** Se `false`, o primeiro pedido responde `UNABLE TO CONNECT` (ignição desligada). */
    var vehicleConnected: Boolean = true,
) : FakeDevice {
    private val obd = mutableMapOf<String, MutableList<String>>()
    private val obdWithHeaders = mutableMapOf<String, MutableList<String>>()
    private val rotation = mutableMapOf<String, Int>()

    var echo = true
        private set
    var spaces = true
        private set
    var headers = false
        private set
    private var searched = false
    private var lastCommand = ""

    /** Registra uma ou mais respostas (girando) para um pedido OBD, ex.: `on("010C", "41 0C 1A F8")`. */
    fun on(
        request: String,
        vararg responses: String,
    ): ElmScript = apply { obd[normalize(request)] = responses.toMutableList() }

    /** Registra a resposta completa (várias linhas, separadas por `\n`) para `ATH1`. */
    fun onWithHeaders(
        request: String,
        vararg responses: String,
    ): ElmScript = apply { obdWithHeaders[normalize(request)] = responses.toMutableList() }

    /** Resposta calculada a cada pedido (ex.: velocidade controlada pelo teste). */
    fun onDynamic(
        request: String,
        provider: () -> String,
    ): ElmScript = apply { dynamic[normalize(request)] = provider }

    private val dynamic = mutableMapOf<String, () -> String>()

    override fun respond(command: String): String {
        val raw = command.trim()
        val norm = normalize(raw)
        if (norm.isEmpty()) return if (lastCommand.isEmpty()) PROMPT else respond(lastCommand)
        lastCommand = raw
        val echoPart = if (echo) "$raw\r" else ""
        val body = bodyFor(norm)
        return echoPart + body + PROMPT
    }

    @Suppress("CyclomaticComplexMethod")
    private fun bodyFor(cmd: String): String =
        when {
            cmd in rejectedCommands -> {
                line("?")
            }

            cmd == "ATZ" || cmd == "ATWS" -> {
                reset()
                "\r$version\r"
            }

            cmd == "ATD" -> {
                echo = true
                headers = false
                spaces = true
                searched = false
                line("OK")
            }

            cmd == "ATI" -> {
                line(version)
            }

            cmd == "AT@1" -> {
                line(description)
            }

            cmd == "ATRV" -> {
                line(voltage)
            }

            cmd == "ATDP" -> {
                line(protocolDescription)
            }

            cmd == "ATDPN" -> {
                line(protocolNumber)
            }

            cmd == "STI" || cmd == "STDI" -> {
                line(stnId ?: "?")
            }

            cmd.startsWith("ATE") -> {
                setFlag(cmd) { echo = it }
            }

            cmd.startsWith("ATS") && cmd.length == 4 && cmd[3] in "01" -> {
                setFlag(cmd) { spaces = it }
            }

            cmd.startsWith("ATH") && cmd.length == 4 -> {
                setFlag(cmd) { headers = it }
            }

            cmd.startsWith("ATSP") -> {
                searched = false
                line("OK")
            }

            KNOWN_OK_PREFIXES.any { cmd.startsWith(it) } -> {
                line("OK")
            }

            cmd.startsWith("AT") || cmd.startsWith("ST") -> {
                line("?")
            }

            else -> {
                obdResponse(cmd)
            }
        }

    private fun obdResponse(cmd: String): String {
        val hasCountDigit = cmd.length % 2 == 1
        if (hasCountDigit && !acceptsResponseCountDigit) return line("?")
        val key = if (hasCountDigit) cmd.dropLast(1) else cmd
        val searchPrefix =
            if (!searched) {
                searched = true
                "SEARCHING...\r"
            } else {
                ""
            }
        if (!vehicleConnected) {
            searched = false
            return searchPrefix + line("UNABLE TO CONNECT")
        }
        val lines =
            if (headers && obdWithHeaders.containsKey(key)) {
                next(obdWithHeaders, "H:$key", key)?.split('\n')
            } else {
                (singleResponse(key) ?: composeMultiPid(key))?.split('\n')?.map { if (headers) withHeader(it) else it }
            }
        if (lines == null) return searchPrefix + line("NO DATA")
        return searchPrefix + lines.joinToString("") { line(format(it)) }
    }

    private fun singleResponse(key: String): String? = dynamic[key]?.invoke() ?: next(obd, "N:$key", key)

    /**
     * Pedido multi-PID do modo 01 (`010C0D11`) montado a partir das respostas individuais; acima de 7
     * bytes usa o formato ISO-TP do `ATCAF1` sem header (`008` / `0: …` / `1: …`, com preenchimento).
     */
    private fun composeMultiPid(key: String): String? {
        if (!key.startsWith("01") || key.length <= 4 || key.length % 2 == 1) return null
        val payload = mutableListOf("41")
        for (pid in key.drop(2).chunked(2)) {
            val single = singleResponse("01$pid") ?: return null
            payload += single.trim().split(' ').filter { it.isNotEmpty() }.drop(1)
        }
        if (payload.size <= SINGLE_FRAME_BYTES) return payload.joinToString(" ")
        val frames = mutableListOf("%03X".format(payload.size))
        frames += "0: " + payload.take(FIRST_FRAME_BYTES).joinToString(" ")
        payload.drop(FIRST_FRAME_BYTES).chunked(SINGLE_FRAME_BYTES).forEachIndexed { i, chunk ->
            val padded = chunk + List(SINGLE_FRAME_BYTES - chunk.size) { "00" }
            frames += "${(i + 1) % 16}: " + padded.joinToString(" ")
        }
        return frames.joinToString("\n")
    }

    private fun next(
        map: Map<String, MutableList<String>>,
        rotationKey: String,
        key: String,
    ): String? {
        val list = map[key] ?: return null
        val index = rotation.getOrDefault(rotationKey, 0)
        rotation[rotationKey] = index + 1
        return list[index % list.size]
    }

    private fun withHeader(data: String): String {
        val bytes = data.trim().split(' ').filter { it.isNotEmpty() }
        return "$defaultHeader %02X %s".format(bytes.size, bytes.joinToString(" "))
    }

    private fun format(text: String): String = if (spaces) text.trim() + " " else text.replace(" ", "")

    private fun setFlag(
        cmd: String,
        set: (Boolean) -> Unit,
    ): String =
        when (cmd.last()) {
            '0' -> {
                set(false)
                line("OK")
            }

            '1' -> {
                set(true)
                line("OK")
            }

            else -> {
                line("?")
            }
        }

    private fun reset() {
        echo = true
        spaces = true
        headers = false
        searched = false
    }

    private fun line(text: String) = "$text\r"

    companion object {
        const val PROMPT = "\r>"
        private const val SINGLE_FRAME_BYTES = 7
        private const val FIRST_FRAME_BYTES = 6
        private val KNOWN_OK_PREFIXES =
            listOf("ATL", "ATAT", "ATST", "ATCAF", "ATCRA", "ATSH", "ATTP", "ATPC", "ATMA", "STPRS")

        fun normalize(command: String): String = command.uppercase().filterNot { it.isWhitespace() }

        /**
         * Cenário próximo do `car` do ELM327-emulator: CAN 11 bits 500 kbps, uma ECU (7E8), PIDs
         * `0C 0D 05 11 0B 0F 04 10` suportados, VIN multi-quadro e veículo parado.
         */
        fun canCar(): ElmScript =
            ElmScript()
                .on("0100", "41 00 BE 3F A8 13")
                .on("0120", "41 20 90 05 B0 15")
                .on("0140", "41 40 7A 1C 80 00")
                .on("0900", "49 00 40 00 00 00")
                .on("010C", "41 0C 1A F8")
                .on("010D", "41 0D 00")
                .on("0105", "41 05 7B")
                .on("0111", "41 11 26")
                .on("010B", "41 0B 21")
                .on("010F", "41 0F 44")
                .on("0104", "41 04 3F")
                .on("0110", "41 10 01 F4")
                .on("0902", "014\n0: 49 02 01 31 44 34\n1: 47 50 30 30 52 35 35\n2: 42 31 32 33 34 35 36")
    }
}
