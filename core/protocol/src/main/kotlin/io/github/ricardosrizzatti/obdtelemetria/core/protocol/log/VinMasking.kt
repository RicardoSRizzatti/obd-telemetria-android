package io.github.ricardosrizzatti.obdtelemetria.core.protocol.log

import io.github.ricardosrizzatti.obdtelemetria.core.model.Vin
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl

/**
 * Máscara do VIN para exportação (P7, FR-01-19, Apêndice E.1): troca o VIN em texto ASCII e também os
 * bytes hexadecimais dele dentro das respostas `49 02` (CAN com e sem header, K-Line, com e sem
 * espaços). Posições mantidas: as mesmas de [Vin.mask].
 */
object VinMasking {
    private const val MASK_BYTE = "2A" // '*'
    private const val MAX_LINE_PREFIX_TOKENS = 3 // PCI ou "49 02 0N" no começo de cada linha
    private val HEX_PAIR = Regex("^[0-9A-Fa-f]{2}$")
    private val HEX_ONLY = Regex("^[0-9A-Fa-f]+$")
    private val FRAME_INDEX = Regex("^[0-9A-Fa-f]+:")

    private data class ByteToken(
        val value: Int,
        val start: Int,
        val firstInLine: Int,
        val indexInLine: Int,
    )

    fun maskText(
        text: String,
        vins: Collection<String>,
    ): String =
        vins.filter { it.length == Vin.LENGTH }.fold(text) { acc, vin ->
            maskHex(acc, vin).replace(vin, Vin.mask(vin))
        }

    fun maskEntry(
        entry: RawLogEntry,
        vins: Collection<String>,
    ): RawLogEntry =
        when (entry) {
            is RawLogEntry.Rx -> entry.copy(data = maskText(entry.data, vins))
            is RawLogEntry.Tx -> entry.copy(data = maskText(entry.data, vins))
            is RawLogEntry.Event -> entry.copy(detail = maskText(entry.detail, vins))
            is RawLogEntry.Meta -> entry
        }

    /** Mascara um log JSONL linha a linha; linhas inválidas recebem só a troca em texto. */
    fun maskJsonl(
        lines: Sequence<String>,
        vins: Collection<String>,
    ): Sequence<String> =
        lines.map { line ->
            val entry = RawLogJsonl.decode(line)
            if (entry == null) maskText(line, vins) else RawLogJsonl.encode(maskEntry(entry, vins))
        }

    private fun maskHex(
        text: String,
        vin: String,
    ): String {
        val tokens = tokenize(text)
        val target = vin.map { it.code }
        val masked = StringBuilder(text)
        var i = 0
        while (i < tokens.size) {
            val match = matchAt(tokens, i, target)
            if (match == null) {
                i++
                continue
            }
            match.forEachIndexed { k, tokenIndex ->
                if (Vin.mask(vin)[k] == '*') {
                    val start = tokens[tokenIndex].start
                    masked.replace(start, start + 2, MASK_BYTE)
                }
            }
            i = match.last() + 1
        }
        return masked.toString()
    }

    /** Casa o VIN a partir do token [start], pulando só prefixos de linha (PCI/serviço) entre bytes. */
    private fun matchAt(
        tokens: List<ByteToken>,
        start: Int,
        target: List<Int>,
    ): List<Int>? {
        val matched = mutableListOf<Int>()
        var j = start
        while (matched.size < target.size) {
            if (j >= tokens.size) return null
            val token = tokens[j]
            when {
                token.value == target[matched.size] -> matched += j
                matched.isNotEmpty() && token.indexInLine < MAX_LINE_PREFIX_TOKENS -> Unit
                else -> return null
            }
            j++
        }
        return matched
    }

    private fun tokenize(text: String): List<ByteToken> {
        val tokens = mutableListOf<ByteToken>()
        var lineStart = 0
        for (line in text.split('\r', '\n')) {
            tokens += tokenizeLine(line, lineStart)
            lineStart += line.length + 1
        }
        return tokens
    }

    private fun tokenizeLine(
        line: String,
        offset: Int,
    ): List<ByteToken> {
        val result = mutableListOf<ByteToken>()
        if (line.contains(' ')) {
            var pos = 0
            for (part in line.split(' ')) {
                if (HEX_PAIR.matches(part)) {
                    result += ByteToken(part.toInt(16), offset + pos, offset, result.size)
                }
                pos += part.length + 1
            }
            return result
        }
        var body = line
        var pos = 0
        FRAME_INDEX.find(body)?.let {
            pos = it.value.length
            body = body.substring(pos)
        }
        if (!HEX_ONLY.matches(body)) return result
        if (body.length % 2 == 1) {
            pos += 3 // header CAN de 11 bits
            body = body.drop(3)
        }
        for (k in body.indices step 2) {
            result += ByteToken(body.substring(k, k + 2).toInt(16), offset + pos + k, offset, result.size)
        }
        return result
    }
}
