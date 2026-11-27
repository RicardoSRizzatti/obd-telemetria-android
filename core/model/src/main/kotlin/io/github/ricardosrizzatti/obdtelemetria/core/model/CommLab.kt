package io.github.ricardosrizzatti.obdtelemetria.core.model

import kotlinx.serialization.Serializable

/** Testes da bateria do Comm Lab (FR-01-15). */
enum class TestId { T01, T02, T03, T04, T05, T06, T07, T08, T09 }

/** PASSOU, FALHOU, NÃO SUPORTADO, PULADO, INTERROMPIDO. */
enum class TestStatus { PASSED, FAILED, NOT_SUPPORTED, SKIPPED, INTERRUPTED }

@Serializable
data class TestResult(
    val id: TestId,
    val status: TestStatus,
    val durationMs: Long,
    val notes: String = "",
)

/** Estratégias cumulativas do T07. */
enum class Strategy { S1, S2, S3, S4, S5 }

/** Uma linha da tabela de taxa do T07 (data-model.md `ThroughputRow`). */
@Serializable
data class ThroughputRow(
    val strategy: Strategy,
    val pids: Int,
    val pidsPerSecond: Double,
    val latencyP50Ms: Long,
    val latencyP95Ms: Long,
    val latencyMaxMs: Long,
    val errorRate: Double,
    val status: TestStatus,
    val approved: Boolean,
    val notes: String = "",
) {
    companion object {
        /** Erro acima deste limite reprova a estratégia (FR-01-15). */
        const val MAX_ERROR_RATE = 0.05

        fun measured(
            strategy: Strategy,
            pids: Int,
            pidsPerSecond: Double,
            latencyP50Ms: Long,
            latencyP95Ms: Long,
            latencyMaxMs: Long,
            errorRate: Double,
            notes: String = "",
        ): ThroughputRow {
            val approved = errorRate <= MAX_ERROR_RATE
            return ThroughputRow(
                strategy = strategy,
                pids = pids,
                pidsPerSecond = pidsPerSecond,
                latencyP50Ms = latencyP50Ms,
                latencyP95Ms = latencyP95Ms,
                latencyMaxMs = latencyMaxMs,
                errorRate = errorRate,
                status = if (approved) TestStatus.PASSED else TestStatus.FAILED,
                approved = approved,
                notes = notes,
            )
        }

        fun unavailable(
            strategy: Strategy,
            pids: Int,
            status: TestStatus,
            notes: String = "",
        ): ThroughputRow =
            ThroughputRow(
                strategy = strategy,
                pids = pids,
                pidsPerSecond = 0.0,
                latencyP50Ms = 0,
                latencyP95Ms = 0,
                latencyMaxMs = 0,
                errorRate = 0.0,
                status = status,
                approved = false,
                notes = notes,
            )
    }
}
