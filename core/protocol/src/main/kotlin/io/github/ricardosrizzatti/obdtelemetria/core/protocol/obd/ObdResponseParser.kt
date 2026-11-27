package io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd

/**
 * Remonta as linhas normalizadas em mensagens OBD (§6.6.2): quadro único, várias ECUs, ISO-TP com e
 * sem header (incluindo o formato `014` / `0:…` do `ATCAF1`), headers CAN 11/29 bits e K-Line com
 * checksum.
 */
object ObdResponseParser {
    sealed interface Outcome {
        data class Ok(
            val messages: List<ObdMessage>,
        ) : Outcome

        data class Corrupt(
            val reason: String,
        ) : Outcome
    }

    private val HEX = Regex("^[0-9A-F]+$")
    private val LENGTH_LINE = Regex("^[0-9A-F]{3}$")
    private val FRAME_LINE = Regex("^([0-9A-F]):([0-9A-F]*)$")
    private const val CAN11_HEADER = 3
    private const val CAN29_HEADER = 8
    private const val KLINE_MIN_BYTES = 5
    private const val PCI_SINGLE = 0
    private const val PCI_FIRST = 1
    private const val PCI_CONSECUTIVE = 2

    fun parse(
        lines: List<String>,
        mode: HeaderMode,
    ): Outcome {
        val data = lines.filter { HEX.matches(it) || FRAME_LINE.matches(it) }
        return try {
            Outcome.Ok(
                when (mode) {
                    HeaderMode.NONE -> parseNoHeaders(data)
                    HeaderMode.CAN_11 -> parseCan(data, CAN11_HEADER)
                    HeaderMode.CAN_29 -> parseCan(data, CAN29_HEADER)
                    HeaderMode.KLINE -> data.map(::parseKLine)
                },
            )
        } catch (e: CorruptException) {
            Outcome.Corrupt(e.message.orEmpty())
        }
    }

    private fun parseNoHeaders(lines: List<String>): List<ObdMessage> {
        val messages = mutableListOf<ObdMessage>()
        var i = 0
        while (i < lines.size) {
            val line = lines[i]
            when {
                LENGTH_LINE.matches(line) && i + 1 < lines.size && FRAME_LINE.matches(lines[i + 1]) -> {
                    val length = line.toInt(16)
                    val hex = StringBuilder()
                    var expected = 0
                    i++
                    while (i < lines.size) {
                        val frame = FRAME_LINE.matchEntire(lines[i]) ?: break
                        val index = frame.groupValues[1].toInt(16)
                        if (index != expected % 16) corrupt("quadro $index fora de ordem")
                        hex.append(frame.groupValues[2])
                        expected++
                        i++
                    }
                    if (hex.length < length * 2) corrupt("multi-quadro incompleto")
                    messages += ObdMessage(null, bytes(hex.substring(0, length * 2)))
                }

                FRAME_LINE.matches(line) -> {
                    corrupt("quadro sem linha de tamanho")
                }

                line.length % 2 == 1 -> {
                    corrupt("linha de tamanho ímpar")
                }

                else -> {
                    messages += ObdMessage(null, bytes(line))
                    i++
                }
            }
        }
        return messages
    }

    private class Assembly(
        val length: Int,
    ) {
        val data = mutableListOf<Int>()
        var nextSequence = 1
    }

    private fun parseCan(
        lines: List<String>,
        headerLength: Int,
    ): List<ObdMessage> {
        val messages = mutableListOf<ObdMessage>()
        val assemblies = linkedMapOf<String, Assembly>()
        for (line in lines) {
            if (!HEX.matches(line) || line.length <= headerLength || (line.length - headerLength) % 2 == 1) {
                corrupt("linha CAN inválida: $line")
            }
            val header = line.substring(0, headerLength)
            val frame = bytes(line.substring(headerLength))
            val pci = frame[0]
            when (pci shr 4) {
                PCI_SINGLE -> {
                    val length = pci and 0x0F
                    if (frame.size < 1 + length) corrupt("quadro único curto")
                    messages += ObdMessage(header, frame.subList(1, 1 + length))
                }

                PCI_FIRST -> {
                    val length = ((pci and 0x0F) shl 8) or frame[1]
                    assemblies[header] = Assembly(length).also { it.data += frame.drop(2) }
                }

                PCI_CONSECUTIVE -> {
                    val assembly = assemblies[header] ?: corrupt("quadro consecutivo sem o primeiro")
                    if ((pci and 0x0F) != assembly.nextSequence % 16) corrupt("sequência ISO-TP inválida")
                    assembly.nextSequence++
                    assembly.data += frame.drop(1)
                }

                else -> {
                    corrupt("PCI desconhecido: %02X".format(pci))
                }
            }
        }
        for ((header, assembly) in assemblies) {
            if (assembly.data.size < assembly.length) corrupt("multi-quadro incompleto de $header")
            messages += ObdMessage(header, assembly.data.take(assembly.length))
        }
        return messages
    }

    private fun parseKLine(line: String): ObdMessage {
        if (line.length % 2 == 1) corrupt("linha K-Line de tamanho ímpar")
        val all = bytes(line)
        if (all.size < KLINE_MIN_BYTES) corrupt("mensagem K-Line curta")
        val checksum = all.last()
        val body = all.dropLast(1)
        if (body.sum() and 0xFF != checksum) corrupt("checksum K-Line inválido")
        return ObdMessage("%02X".format(body[2]), body.drop(3))
    }

    fun bytes(hex: String): List<Int> = List(hex.length / 2) { hex.substring(it * 2, it * 2 + 2).toInt(16) }

    private class CorruptException(
        message: String,
    ) : Exception(message)

    private fun corrupt(reason: String): Nothing = throw CorruptException(reason)
}
