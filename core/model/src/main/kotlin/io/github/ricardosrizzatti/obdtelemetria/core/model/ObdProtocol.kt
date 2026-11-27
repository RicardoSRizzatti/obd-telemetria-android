package io.github.ricardosrizzatti.obdtelemetria.core.model

/** Protocolos do ELM327 (Apêndice A, números de `ATSPn`/`ATDPN`). */
enum class ObdProtocol(
    val code: Char,
    val displayName: String,
) {
    AUTO('0', "Automático"),
    J1850_PWM('1', "SAE J1850 PWM"),
    J1850_VPW('2', "SAE J1850 VPW"),
    ISO_9141_2('3', "ISO 9141-2"),
    KWP_5BAUD('4', "ISO 14230-4 KWP (init 5 baud)"),
    KWP_FAST('5', "ISO 14230-4 KWP (init rápido)"),
    CAN_11_500('6', "ISO 15765-4 CAN 11 bits 500 kbps"),
    CAN_29_500('7', "ISO 15765-4 CAN 29 bits 500 kbps"),
    CAN_11_250('8', "ISO 15765-4 CAN 11 bits 250 kbps"),
    CAN_29_250('9', "ISO 15765-4 CAN 29 bits 250 kbps"),
    J1939('A', "SAE J1939"),
    ;

    val isCan: Boolean get() = this == CAN_11_500 || this == CAN_29_500 || this == CAN_11_250 || this == CAN_29_250

    val isCan11: Boolean get() = this == CAN_11_500 || this == CAN_11_250

    val isKLine: Boolean get() = this == ISO_9141_2 || this == KWP_5BAUD || this == KWP_FAST

    companion object {
        fun fromCode(code: Char): ObdProtocol? = entries.firstOrNull { it.code == code.uppercaseChar() }

        /** Interpreta a resposta de `ATDPN`: `A6` = CAN 11/500 detectado automaticamente; `6` = fixo. */
        fun fromDpn(text: String): DetectedProtocol? {
            val clean = text.trim().uppercase()
            return when (clean.length) {
                1 -> fromCode(clean[0])?.let { DetectedProtocol(it, automatic = false) }
                2 -> if (clean[0] == 'A') fromCode(clean[1])?.let { DetectedProtocol(it, automatic = true) } else null
                else -> null
            }
        }
    }
}

data class DetectedProtocol(
    val protocol: ObdProtocol,
    val automatic: Boolean,
) {
    /** Forma do `ATDPN` (ex.: `A6`). */
    val dpn: String get() = if (automatic) "A${protocol.code}" else protocol.code.toString()
}
