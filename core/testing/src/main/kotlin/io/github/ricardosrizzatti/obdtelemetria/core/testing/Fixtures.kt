package io.github.ricardosrizzatti.obdtelemetria.core.testing

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Resposta bruta de referência (golden file) com o comando que a produziu. */
@Serializable
data class ElmFixture(
    val id: String,
    val command: String,
    val raw: String,
    val source: String,
    val notes: String = "",
)

/** Acesso às fixtures em `src/main/resources/fixtures/` (§7.2). */
object Fixtures {
    private val json = Json { ignoreUnknownKeys = true }

    /** Respostas no formato do datasheet do ELM327 (exemplos sintéticos, sem dado real de veículo). */
    val datasheet: List<ElmFixture> by lazy { load("fixtures/elm/datasheet.json") }

    fun datasheet(id: String): ElmFixture = datasheet.first { it.id == id }

    /** Respostas reais do ELM327-emulator (N1), guardadas como regressão (P4). */
    val emulator: List<ElmFixture> by lazy { load("fixtures/elm/emulator.json") }

    fun emulator(id: String): ElmFixture = emulator.first { it.id == id }

    fun load(resource: String): List<ElmFixture> {
        val stream =
            Fixtures::class.java.classLoader.getResourceAsStream(resource)
                ?: error("fixture not found: $resource")
        return stream.bufferedReader().use { json.decodeFromString(it.readText()) }
    }
}
