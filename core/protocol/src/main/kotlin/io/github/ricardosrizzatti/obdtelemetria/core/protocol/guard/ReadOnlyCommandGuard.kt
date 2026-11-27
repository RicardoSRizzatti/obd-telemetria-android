package io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard

/**
 * Lista de permissões da §6.8 (ADR 0005). Regras:
 * - qualquer caractere de controle (`\r`, `\n`, `\0`…) nega o comando inteiro, para impedir que um texto
 *   carregue um segundo comando escondido;
 * - espaços são ignorados e letras viram maiúsculas;
 * - pedidos ao veículo: só hexadecimal, número par de dígitos, no máximo 7 bytes, com um dígito final
 *   opcional de quantidade de respostas.
 */
object ReadOnlyCommandGuard : CommandGuard {
    private const val MAX_REQUEST_BYTES = 7
    private const val HEX = "[0-9A-F]"
    private const val PROTOCOL = "A?[0-9A-C]"

    private val ALLOWED_AT: List<Regex> =
        listOf(
            "ATZ",
            "ATWS",
            "ATD",
            "ATE[01]",
            "ATL[01]",
            "ATS[01]",
            "ATH[01]",
            "ATSP$PROTOCOL",
            "ATTP$PROTOCOL",
            "ATDP",
            "ATDPN",
            "ATAT[012]",
            "ATST$HEX{2}",
            "ATRV",
            "ATI",
            "AT@1",
            "ATCAF[01]",
            "ATCRA(?:$HEX{3}|$HEX{8})",
            "ATSH(?:$HEX{3}|$HEX{6}|$HEX{8})",
            "ATPC",
        ).map { Regex("^$it$") }

    private val ALLOWED_ST = setOf("STI", "STDI", "STPRS")

    private val ALLOWED_SERVICES = setOf(0x01, 0x02, 0x03, 0x06, 0x07, 0x09, 0x0A, 0x19, 0x21, 0x22)

    private val DENIED_SERVICES: Map<Int, Pair<DenyCode, String>> =
        buildMap {
            put(0x04, DenyCode.CLEAR_DTC to "apaga códigos de falha (modo 04)")
            put(0x08, DenyCode.SYSTEM_CONTROL to "controle de sistemas do veículo (modo 08)")
            put(0x10, DenyCode.SESSION_CONTROL to "muda a sessão de diagnóstico (serviço 10)")
            put(0x11, DenyCode.ECU_RESET to "reinicia a ECU (serviço 11)")
            put(0x14, DenyCode.CLEAR_DTC to "apaga códigos de falha (serviço 14)")
            put(0x27, DenyCode.SECURITY_ACCESS to "acesso de segurança (serviço 27)")
            put(0x28, DenyCode.COMMUNICATION_CONTROL to "controle de comunicação (serviço 28)")
            listOf(0x2E, 0x3B, 0x3D).forEach { put(it, DenyCode.WRITE to "escrita na ECU (serviço %02X)".format(it)) }
            put(0x2F, DenyCode.ACTUATOR_CONTROL to "aciona atuadores (serviço 2F)")
            put(0x31, DenyCode.ROUTINE to "executa rotinas na ECU (serviço 31)")
            for (service in 0x34..0x37) {
                put(service, DenyCode.DOWNLOAD_UPLOAD to "download/upload de memória (serviço %02X)".format(service))
            }
            put(0x3E, DenyCode.TESTER_PRESENT to "mantém sessão de diagnóstico (serviço 3E)")
            put(0x85, DenyCode.DTC_CONTROL to "controle de gravação de DTC (serviço 85)")
        }

    override fun check(
        command: String,
        context: GuardContext,
    ): GuardDecision {
        if (command.any { it.isISOControl() && it != '\t' }) {
            return deny(DenyCode.MALFORMED, "caracteres de controle não são permitidos")
        }
        val cmd = command.filterNot { it == ' ' || it == '\t' }.uppercase()
        return when {
            cmd.isEmpty() -> deny(DenyCode.EMPTY, "comando vazio")
            cmd.startsWith("AT") -> checkAt(cmd, context)
            cmd.startsWith("ST") -> checkSt(cmd)
            else -> checkRequest(cmd)
        }
    }

    private fun checkAt(
        cmd: String,
        context: GuardContext,
    ): GuardDecision =
        when {
            cmd.startsWith("AT@3") -> {
                deny(DenyCode.ADAPTER_MEMORY_WRITE, "AT@3 grava a memória do adaptador")
            }

            cmd.startsWith("ATPP") -> {
                deny(DenyCode.PROGRAMMABLE_PARAMETER, "ATPP altera parâmetros programáveis")
            }

            cmd.startsWith("ATBRD") || cmd.startsWith("ATBRT") -> {
                deny(DenyCode.BAUD_RATE, "muda a velocidade serial e pode perder o adaptador")
            }

            cmd == "ATMA" -> {
                if (context.allowMonitorAll) {
                    GuardDecision.Allow
                } else {
                    deny(DenyCode.MONITOR_NOT_ALLOWED, "ATMA só é permitido no Comm Lab")
                }
            }

            ALLOWED_AT.any { it.matches(cmd) } -> {
                GuardDecision.Allow
            }

            else -> {
                deny(DenyCode.AT_NOT_ALLOWED, "comando AT fora da lista de permissões")
            }
        }

    private fun checkSt(cmd: String): GuardDecision =
        if (cmd in ALLOWED_ST) {
            GuardDecision.Allow
        } else {
            deny(DenyCode.ST_NOT_ALLOWED, "comando ST fora da lista de permissões")
        }

    private fun checkRequest(cmd: String): GuardDecision {
        if (!cmd.all { it in '0'..'9' || it in 'A'..'F' }) {
            return deny(DenyCode.MALFORMED, "pedido deve ter só dígitos hexadecimais")
        }
        // Dígito final opcional de quantidade de respostas (ex.: 010C1).
        val body = if (cmd.length % 2 == 1) cmd.dropLast(1) else cmd
        if (body.isEmpty()) return deny(DenyCode.MALFORMED, "pedido incompleto")
        if (body.length / 2 > MAX_REQUEST_BYTES) {
            return deny(DenyCode.TOO_LONG, "pedido maior que $MAX_REQUEST_BYTES bytes")
        }
        val service = body.substring(0, 2).toInt(16)
        if (service in ALLOWED_SERVICES) return GuardDecision.Allow
        val (code, reason) =
            DENIED_SERVICES[service]
                ?: (DenyCode.SERVICE_NOT_ALLOWED to "serviço fora da lista de leitura")
        return deny(code, reason)
    }

    private fun deny(
        code: DenyCode,
        reason: String,
    ) = GuardDecision.Deny(code, "Bloqueado (somente leitura): $reason")
}
