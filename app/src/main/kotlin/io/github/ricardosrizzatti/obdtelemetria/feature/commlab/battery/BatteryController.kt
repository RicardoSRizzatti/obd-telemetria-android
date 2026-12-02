package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestResult
import io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryConfig
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryEvent
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryInteraction
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.CommLabRunner
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Pergunta que a bateria faz ao usuário (FR-01-16 e T09). */
enum class BatteryPrompt { CONFIRM_STATIONARY, IGNITION_CYCLE }

data class BatteryUiState(
    val running: Boolean = false,
    val currentTest: TestId? = null,
    val results: List<TestResult> = emptyList(),
    val throughput: List<ThroughputRow> = emptyList(),
    val pausedKmh: Int? = null,
    val linkLost: Boolean = false,
    val reconnectedMs: Long? = null,
    val blocked: BatteryEvent.StartBlocked? = null,
    val finished: Boolean = false,
    val partial: Boolean = false,
    val reportDir: String? = null,
    val prompt: BatteryPrompt? = null,
)

/**
 * Roda a bateria no escopo do app (não morre ao trocar de tela). Ao terminar, salva o relatório; se for
 * parada no meio, salva o relatório parcial (AC-01-5).
 */
class BatteryController(
    private val connection: CommLabConnection,
) {
    private val _state = MutableStateFlow(BatteryUiState())
    val state: StateFlow<BatteryUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var pending: CompletableDeferred<Boolean>? = null

    private val interaction =
        object : BatteryInteraction {
            override suspend fun confirmStationary() = ask(BatteryPrompt.CONFIRM_STATIONARY)

            override suspend fun guideIgnitionCycle() = ask(BatteryPrompt.IGNITION_CYCLE)
        }

    fun start(config: BatteryConfig) {
        val session = connection.session ?: return
        if (_state.value.running) return
        val runner =
            CommLabRunner(
                session = session,
                config = config,
                interaction = interaction,
                reconnect = { connection.reconnect() },
                context = connection.reportContext(),
                speedWatcher = connection.speedWatcher,
            )
        _state.value = BatteryUiState(running = true)
        job =
            connection.scope.launch {
                var finished = false
                try {
                    runner.run().collect { event ->
                        reduce(event)
                        if (event is BatteryEvent.Finished) {
                            val dir = connection.saveReport(event.report)
                            finished = true
                            _state.update { it.copy(finished = true, reportDir = dir?.name, currentTest = null) }
                        }
                    }
                } finally {
                    if (!finished) {
                        withContext(NonCancellable) {
                            val dir = connection.saveReport(runner.partialReport())
                            _state.update { it.copy(partial = true, reportDir = dir?.name, currentTest = null) }
                        }
                    }
                    _state.update { it.copy(running = false, prompt = null) }
                }
            }
    }

    fun stop() {
        pending?.complete(false)
        job?.cancel()
    }

    fun answer(value: Boolean) {
        pending?.complete(value)
    }

    private suspend fun ask(prompt: BatteryPrompt): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        pending = deferred
        _state.update { it.copy(prompt = prompt) }
        return try {
            deferred.await()
        } finally {
            pending = null
            _state.update { it.copy(prompt = null) }
        }
    }

    private fun reduce(event: BatteryEvent) {
        _state.update { s ->
            when (event) {
                BatteryEvent.Started -> s
                is BatteryEvent.StartBlocked -> s.copy(blocked = event)
                is BatteryEvent.TestStarted -> s.copy(currentTest = event.id, pausedKmh = null)
                is BatteryEvent.TestFinished -> s.copy(results = s.results.filterNot { it.id == event.result.id } + event.result)
                is BatteryEvent.ThroughputMeasured -> s.copy(throughput = s.throughput + event.row)
                is BatteryEvent.Paused -> s.copy(pausedKmh = event.speedKmh)
                BatteryEvent.Resumed -> s.copy(pausedKmh = null)
                BatteryEvent.LinkLost -> s.copy(linkLost = true)
                is BatteryEvent.Reconnected -> s.copy(linkLost = false, reconnectedMs = event.afterMs)
                is BatteryEvent.Finished -> s
            }
        }
    }
}
