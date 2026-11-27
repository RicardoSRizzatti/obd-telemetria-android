package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

/**
 * Junta pedaços de bytes até o prompt `>` (§6.3). Cada quadro é o texto bruto antes do `>`, sem
 * nenhuma limpeza. Não é thread-safe: deve ser alimentado por uma única coroutine.
 */
class ElmFramer {
    private val buffer = StringBuilder()

    /** Texto recebido depois do último `>` (resposta ainda incompleta). */
    val pending: String get() = buffer.toString()

    /** Alimenta um pedaço e devolve os quadros completos, na ordem. */
    fun feed(chunk: ByteArray): List<String> {
        if (chunk.isEmpty()) return emptyList()
        val frames = mutableListOf<String>()
        for (byte in chunk) {
            val c = (byte.toInt() and 0xFF).toChar()
            if (c == PROMPT) {
                frames += buffer.toString()
                buffer.setLength(0)
            } else {
                buffer.append(c)
            }
        }
        return frames
    }

    fun reset() {
        buffer.setLength(0)
    }

    companion object {
        const val PROMPT = '>'
    }
}
