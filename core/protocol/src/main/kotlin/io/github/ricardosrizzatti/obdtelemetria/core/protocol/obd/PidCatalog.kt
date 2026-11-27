package io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd

import io.github.ricardosrizzatti.obdtelemetria.core.model.PidClass

/** Definição de um PID do modo 01 (Apêndice C). */
data class PidDefinition(
    val pid: Int,
    val name: String,
    /** Tamanho dos dados; usado para dividir respostas multi-PID. */
    val bytes: Int,
    val unit: String,
    val min: Double?,
    val max: Double?,
    val defaultClass: PidClass,
    /** Fórmula sobre os bytes A, B…; `null` para máscaras e campos de bits. */
    val formula: ((List<Int>) -> Double)?,
) {
    fun decode(data: List<Int>): Double? = formula?.takeIf { data.size >= bytes }?.invoke(data)
}

/**
 * Catálogo inicial do Apêndice C. Nada aqui foi inventado: PID, tamanho, fórmula, unidade, faixa e
 * classe vêm da tabela da especificação técnica.
 */
object PidCatalog {
    private fun a(d: List<Int>) = d[0].toDouble()

    private fun ab(d: List<Int>) = (256 * d[0] + d[1]).toDouble()

    private fun pct(d: List<Int>) = d[0] * 100.0 / 255.0

    private fun temp(d: List<Int>) = d[0] - 40.0

    private fun trim(d: List<Int>) = (d[0] - 128) * 100.0 / 128.0

    /** Blocos de PIDs suportados: `00`, `20`, `40`… (máscara de 4 bytes). */
    val SUPPORTED_BLOCKS = listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0)

    private val definitions: List<PidDefinition> =
        SUPPORTED_BLOCKS.map {
            PidDefinition(it, "PIDs suportados (próximos 32)", 4, "", null, null, PidClass.ON_CONNECT, null)
        } +
            listOf(
                PidDefinition(0x01, "Status desde a limpeza de DTCs", 4, "", null, null, PidClass.SLOW, null),
                PidDefinition(0x04, "Carga calculada do motor", 1, "%", 0.0, 100.0, PidClass.MEDIUM, ::pct),
                PidDefinition(
                    0x05,
                    "Temperatura do líquido de arrefecimento",
                    1,
                    "°C",
                    -40.0,
                    215.0,
                    PidClass.SLOW,
                    ::temp,
                ),
                PidDefinition(
                    0x06,
                    "Ajuste de combustível de curto prazo, banco 1",
                    1,
                    "%",
                    -100.0,
                    99.2,
                    PidClass.MEDIUM,
                    ::trim,
                ),
                PidDefinition(
                    0x07,
                    "Ajuste de combustível de longo prazo, banco 1",
                    1,
                    "%",
                    -100.0,
                    99.2,
                    PidClass.SLOW,
                    ::trim,
                ),
                PidDefinition(0x0B, "Pressão absoluta do coletor (MAP)", 1, "kPa", 0.0, 255.0, PidClass.FAST, ::a),
                PidDefinition(0x0C, "Rotação do motor", 2, "rpm", 0.0, 16383.75, PidClass.FAST) { ab(it) / 4.0 },
                PidDefinition(0x0D, "Velocidade do veículo", 1, "km/h", 0.0, 255.0, PidClass.FAST, ::a),
                PidDefinition(0x0E, "Avanço de ignição", 1, "° antes do PMS", -64.0, 63.5, PidClass.MEDIUM) {
                    it[0] /
                        2.0 -
                        64.0
                },
                PidDefinition(0x0F, "Temperatura do ar de admissão", 1, "°C", -40.0, 215.0, PidClass.SLOW, ::temp),
                PidDefinition(0x10, "Fluxo de ar (MAF)", 2, "g/s", 0.0, 655.35, PidClass.FAST) { ab(it) / 100.0 },
                PidDefinition(0x11, "Posição da borboleta", 1, "%", 0.0, 100.0, PidClass.FAST, ::pct),
                PidDefinition(0x1C, "Norma OBD do veículo", 1, "", null, null, PidClass.ON_CONNECT, ::a),
                PidDefinition(0x1F, "Tempo desde a partida", 2, "s", 0.0, 65535.0, PidClass.SLOW, ::ab),
                PidDefinition(
                    0x21,
                    "Distância percorrida com a MIL acesa",
                    2,
                    "km",
                    0.0,
                    65535.0,
                    PidClass.ON_CONNECT,
                    ::ab,
                ),
                PidDefinition(0x2F, "Nível de combustível", 1, "%", 0.0, 100.0, PidClass.SLOW, ::pct),
                PidDefinition(0x33, "Pressão barométrica", 1, "kPa", 0.0, 255.0, PidClass.SLOW, ::a),
                PidDefinition(0x42, "Tensão do módulo de controle", 2, "V", 0.0, 65.535, PidClass.SLOW) {
                    ab(it) /
                        1000.0
                },
                PidDefinition(0x46, "Temperatura ambiente", 1, "°C", -40.0, 215.0, PidClass.SLOW, ::temp),
                PidDefinition(0x49, "Posição do pedal do acelerador D", 1, "%", 0.0, 100.0, PidClass.FAST, ::pct),
                PidDefinition(0x51, "Tipo de combustível", 1, "", null, null, PidClass.ON_CONNECT, ::a),
                PidDefinition(0x52, "Percentual de etanol no combustível", 1, "%", 0.0, 100.0, PidClass.SLOW, ::pct),
                PidDefinition(0x5C, "Temperatura do óleo do motor", 1, "°C", -40.0, 210.0, PidClass.SLOW, ::temp),
                PidDefinition(0x5E, "Consumo de combustível do motor", 2, "L/h", 0.0, 3276.75, PidClass.MEDIUM) {
                    ab(it) /
                        20.0
                },
            )

    val mode01: Map<Int, PidDefinition> = definitions.associateBy { it.pid }

    operator fun get(pid: Int): PidDefinition? = mode01[pid]

    /** Ordem de escolha dos N PIDs do T07 (FR-01-15). */
    val THROUGHPUT_ORDER = listOf(0x0C, 0x0D, 0x05, 0x11, 0x0B, 0x0F, 0x04, 0x10)
}

/** Máscara de PIDs suportados (Apêndice C): bit 7 de A = base+1 … bit 0 de D = próximo bloco. */
object SupportedPids {
    private const val MASK_BYTES = 4
    private const val BITS = 32

    fun decode(
        base: Int,
        mask: List<Int>,
    ): Set<Int> {
        require(mask.size >= MASK_BYTES) { "mask needs 4 bytes" }
        val bits =
            (mask[0].toLong() shl 24) or (mask[1].toLong() shl 16) or (mask[2].toLong() shl 8) or mask[3].toLong()
        return (1..BITS).filter { n -> (bits shr (BITS - n)) and 1L == 1L }.map { base + it }.toSet()
    }

    /** O último bit indica se o próximo bloco (base + 0x20) existe. */
    fun hasNextBlock(mask: List<Int>): Boolean = mask.size >= MASK_BYTES && (mask[3] and 1) == 1
}

/** VIN e textos ASCII do modo 09 (Apêndice C). */
object VinParser {
    private const val VIN_PID = 0x02
    private const val SERVICE_09_RESPONSE = 0x49
    private const val HEADER_BYTES = 3 // 49 PID N

    /** VIN de 17 caracteres a partir das mensagens `49 02` (CAN: uma mensagem; K-Line: várias). */
    fun parse(messages: List<ObdMessage>): String? = ascii(messages, VIN_PID)?.takeLast(17)

    /** Texto ASCII de um PID do modo 09 (VIN `02`, calibração `04`, nome da ECU `0A`). */
    fun ascii(
        messages: List<ObdMessage>,
        pid: Int,
    ): String? {
        val parts =
            messages
                .filter { it.bytes.size > HEADER_BYTES && it.bytes[0] == SERVICE_09_RESPONSE && it.bytes[1] == pid }
                .sortedBy { it.bytes[2] }
        if (parts.isEmpty()) return null
        val payload = parts.flatMap { it.bytes.drop(HEADER_BYTES) }
        val text =
            payload
                .dropWhile { it == 0 }
                .filter { it in 0x20..0x7E }
                .joinToString("") { it.toChar().toString() }
                .trim()
        return text.ifEmpty { null }
    }
}
