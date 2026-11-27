package io.github.ricardosrizzatti.obdtelemetria.core.transport

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Uma linha do log bruto (Apêndice E.1; contracts/file-formats.md). */
sealed interface RawLogEntry {
    data class Meta(
        val v: Int = FORMAT_VERSION,
        val app: String,
        val phone: String,
        val android: String,
        val transport: String,
        val adapter: String,
        val startedAt: String,
    ) : RawLogEntry

    /** Entrada com instante monotônico em ms desde o início da sessão. */
    sealed interface Timed : RawLogEntry {
        val t: Long
    }

    /** Bytes enviados. [data] guarda cada byte como um caractere ISO-8859-1 (sem perda). */
    data class Tx(
        override val t: Long,
        val data: String,
    ) : Timed {
        fun bytes(): ByteArray = data.toByteArray(Charsets.ISO_8859_1)

        companion object {
            fun of(
                t: Long,
                bytes: ByteArray,
            ) = Tx(t, String(bytes, Charsets.ISO_8859_1))
        }
    }

    /** Bytes recebidos, exatamente como chegaram. */
    data class Rx(
        override val t: Long,
        val data: String,
    ) : Timed {
        fun bytes(): ByteArray = data.toByteArray(Charsets.ISO_8859_1)

        companion object {
            fun of(
                t: Long,
                bytes: ByteArray,
            ) = Rx(t, String(bytes, Charsets.ISO_8859_1))
        }
    }

    data class Event(
        override val t: Long,
        val event: String,
        val detail: String = "",
    ) : Timed

    companion object {
        const val FORMAT_VERSION = 1
    }
}

/** Codec JSONL do log bruto: uma linha JSON por evento. */
object RawLogJsonl {
    private val json = Json { ignoreUnknownKeys = true }

    data class DecodeResult(
        val entries: List<RawLogEntry>,
        val invalidLines: Int,
    )

    fun encode(entry: RawLogEntry): String {
        val obj =
            when (entry) {
                is RawLogEntry.Meta -> {
                    buildJsonObject {
                        put("v", entry.v)
                        put("type", "meta")
                        put("app", entry.app)
                        put("phone", entry.phone)
                        put("android", entry.android)
                        put("transport", entry.transport)
                        put("adapter", entry.adapter)
                        put("startedAt", entry.startedAt)
                    }
                }

                is RawLogEntry.Tx -> {
                    dataObject(entry.t, "TX", entry.data)
                }

                is RawLogEntry.Rx -> {
                    dataObject(entry.t, "RX", entry.data)
                }

                is RawLogEntry.Event -> {
                    buildJsonObject {
                        put("t", entry.t)
                        put("dir", "EV")
                        put("event", entry.event)
                        put("detail", entry.detail)
                    }
                }
            }
        return obj.toString()
    }

    /** Devolve `null` para linhas vazias ou inválidas. */
    fun decode(line: String): RawLogEntry? {
        if (line.isBlank()) return null
        val obj = runCatching { json.parseToJsonElement(line) as? JsonObject }.getOrNull() ?: return null
        return runCatching { decodeObject(obj) }.getOrNull()
    }

    fun decodeAll(lines: Sequence<String>): DecodeResult {
        var invalid = 0
        val entries =
            lines
                .filter { it.isNotBlank() }
                .mapNotNull { line -> decode(line).also { if (it == null) invalid++ } }
                .toList()
        return DecodeResult(entries, invalid)
    }

    private fun decodeObject(obj: JsonObject): RawLogEntry? {
        if (obj.string("type") == "meta") {
            return RawLogEntry.Meta(
                v = obj.long("v")?.toInt() ?: RawLogEntry.FORMAT_VERSION,
                app = obj.string("app").orEmpty(),
                phone = obj.string("phone").orEmpty(),
                android = obj.string("android").orEmpty(),
                transport = obj.string("transport").orEmpty(),
                adapter = obj.string("adapter").orEmpty(),
                startedAt = obj.string("startedAt").orEmpty(),
            )
        }
        val t = obj.long("t") ?: return null
        return when (obj.string("dir")) {
            "TX" -> RawLogEntry.Tx(t, payload(obj) ?: return null)
            "RX" -> RawLogEntry.Rx(t, payload(obj) ?: return null)
            "EV" -> RawLogEntry.Event(t, obj.string("event") ?: return null, obj.string("detail").orEmpty())
            else -> null
        }
    }

    private fun payload(obj: JsonObject): String? {
        val hex = obj.string("hex")
        if (hex != null) return String(Hex.decode(hex), Charsets.ISO_8859_1)
        return obj.string("data")
    }

    private fun dataObject(
        t: Long,
        dir: String,
        data: String,
    ): JsonObject =
        buildJsonObject {
            put("t", t)
            put("dir", dir)
            put("data", data)
            val bytes = data.toByteArray(Charsets.ISO_8859_1)
            if (bytes.any { !isPrintable(it) }) put("hex", Hex.encode(bytes))
        }

    private fun isPrintable(byte: Byte): Boolean {
        val b = byte.toInt() and 0xFF
        return b in 0x20..0x7E || b == '\r'.code || b == '\n'.code
    }

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf {
            it.isString
        }?.contentOrNull

    private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
}

/** Hexadecimal em maiúsculas, sem separadores. */
object Hex {
    private const val DIGITS = "0123456789ABCDEF"

    fun encode(bytes: ByteArray): String =
        buildString(bytes.size * 2) {
            bytes.forEach {
                val b = it.toInt() and 0xFF
                append(DIGITS[b ushr 4])
                append(DIGITS[b and 0x0F])
            }
        }

    /** Aceita espaços; lança [IllegalArgumentException] se o texto não for hexadecimal de tamanho par. */
    fun decode(text: String): ByteArray {
        val clean = text.filterNot { it.isWhitespace() }
        require(clean.length % 2 == 0) { "odd hex length" }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
