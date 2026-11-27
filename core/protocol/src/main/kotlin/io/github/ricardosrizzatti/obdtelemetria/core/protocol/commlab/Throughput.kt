package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.Strategy
import io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
import kotlin.math.ceil
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** Percentil pelo método *nearest-rank* (research.md R11). */
object Percentiles {
    private const val HUNDRED = 100.0

    fun nearestRank(
        values: List<Long>,
        percentile: Double,
    ): Long {
        if (values.isEmpty()) return 0
        require(percentile in 0.0..HUNDRED) { "percentile must be in 0..100" }
        val sorted = values.sorted()
        val rank = ceil(percentile / HUNDRED * sorted.size).toInt().coerceIn(1, sorted.size)
        return sorted[rank - 1]
    }
}

/**
 * Acumula as medições de uma combinação (estratégia, N PIDs) do T07/T08 (R11): PIDs/s = valores
 * decodificados ÷ tempo; erro = pedidos com falha ÷ pedidos.
 */
class ThroughputMeter {
    private val latencies = mutableListOf<Long>()
    var requests: Int = 0
        private set
    var failures: Int = 0
        private set
    var decodedValues: Int = 0
        private set

    fun record(
        latency: Duration,
        success: Boolean,
        values: Int,
    ) {
        requests++
        latencies += latency.inWholeMilliseconds
        if (success) decodedValues += values else failures++
    }

    val errorRate: Double get() = if (requests == 0) 0.0 else failures.toDouble() / requests

    fun pidsPerSecond(elapsed: Duration): Double {
        val seconds = elapsed.toDouble(DurationUnit.SECONDS)
        return if (seconds <= 0.0) 0.0 else decodedValues / seconds
    }

    fun toRow(
        strategy: Strategy,
        pids: Int,
        elapsed: Duration,
        notes: String = "",
    ): ThroughputRow =
        ThroughputRow.measured(
            strategy = strategy,
            pids = pids,
            pidsPerSecond = round2(pidsPerSecond(elapsed)),
            latencyP50Ms = Percentiles.nearestRank(latencies, P50),
            latencyP95Ms = Percentiles.nearestRank(latencies, P95),
            latencyMaxMs = latencies.maxOrNull() ?: 0,
            errorRate = round4(errorRate),
            notes = notes.ifEmpty { "$requests pedidos, $failures com erro" },
        )

    private companion object {
        const val P50 = 50.0
        const val P95 = 95.0

        const val TWO_DECIMALS = 100.0
        const val FOUR_DECIMALS = 10_000.0

        fun round2(x: Double) = Math.round(x * TWO_DECIMALS) / TWO_DECIMALS

        fun round4(x: Double) = Math.round(x * FOUR_DECIMALS) / FOUR_DECIMALS
    }
}
