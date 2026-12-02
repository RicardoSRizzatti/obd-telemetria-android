package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestResult
import io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Predefinições de duração da bateria (clarificação de 2026-11-27). */
enum class BatteryPreset(
    val t07PerCombination: Duration,
    val t08Duration: Duration,
) {
    QUICK(10.seconds, 1.minutes),
    FULL(30.seconds, 5.minutes),
    GATE(30.seconds, 30.minutes),
}

/** Configuração da bateria (data-model.md `BatteryConfig`); durações editáveis sobre a predefinição. */
data class BatteryConfig(
    val preset: BatteryPreset = BatteryPreset.FULL,
    val tests: Set<TestId> = TestId.entries.toSet(),
    val t07PerCombination: Duration = preset.t07PerCombination,
    val t08Duration: Duration = preset.t08Duration,
    val protocolSearchTimeout: Duration = 15.seconds,
    /** FR-01-24: uma única tentativa de reconexão, com este limite. */
    val reconnectTimeout: Duration = 15.seconds,
    /** T09 é guiado (depende de ação física); desligado por padrão. */
    val t09Enabled: Boolean = false,
    val t09Timeout: Duration = 60.seconds,
    val t09PassLimit: Duration = 15.seconds,
    val speedPollInterval: Duration = 2.seconds,
    val vinTimeout: Duration = 2.seconds,
    val t09PollInterval: Duration = 500.milliseconds,
)

/** Eventos da bateria para a UI e a CLI. Termina sempre com [Finished]. */
sealed interface BatteryEvent {
    data object Started : BatteryEvent

    /** FR-01-16: a bateria não começou. [code] é traduzido pelo app (P10); [reason] serve à CLI e ao log. */
    data class StartBlocked(
        val reason: String,
        val code: StartBlockCode,
        val speedKmh: Int? = null,
    ) : BatteryEvent

    data class TestStarted(
        val id: TestId,
    ) : BatteryEvent

    data class TestFinished(
        val result: TestResult,
    ) : BatteryEvent

    data class ThroughputMeasured(
        val row: ThroughputRow,
    ) : BatteryEvent

    /** P6: velocidade acima de 5 km/h durante a execução. */
    data class Paused(
        val speedKmh: Int,
    ) : BatteryEvent

    data object Resumed : BatteryEvent

    data object LinkLost : BatteryEvent

    data class Reconnected(
        val afterMs: Long,
    ) : BatteryEvent

    /** [vin] completo fica só em memória para mascarar a exportação; o relatório tem só a máscara. */
    data class Finished(
        val report: CommLabReport,
        val vin: String?,
    ) : BatteryEvent
}

/** Por que a bateria não começou (FR-01-16). */
enum class StartBlockCode { MOVING, NOT_CONFIRMED, LINK_UNAVAILABLE }

/** Interação humana durante a bateria. */
interface BatteryInteraction {
    /** FR-01-16: velocidade indisponível → confirmação explícita de veículo parado. */
    suspend fun confirmStationary(): Boolean

    /** T09: pede para desligar e religar a ignição; devolve quando o usuário religou (`false` = pular). */
    suspend fun guideIgnitionCycle(): Boolean

    /** Sem pessoa por perto (CLI, testes automáticos). */
    class NonInteractive(
        private val stationaryConfirmed: Boolean = false,
    ) : BatteryInteraction {
        override suspend fun confirmStationary(): Boolean = stationaryConfirmed

        override suspend fun guideIgnitionCycle(): Boolean = false
    }
}
