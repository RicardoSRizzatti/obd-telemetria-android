package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryConfig
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryPreset
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.StartBlockCode
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.statusText
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.testName
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds

/** Configuração editável sobre a predefinição (clarificação de 2026-11-27). */
data class BatteryForm(
    val preset: BatteryPreset = BatteryPreset.FULL,
    val t07Seconds: String = preset.t07PerCombination.inWholeSeconds.toString(),
    val t08Seconds: String = preset.t08Duration.inWholeSeconds.toString(),
    /** Sequência configurável (FR-01-15); o T09 é guiado e fica fora por padrão. */
    val tests: Set<TestId> = TestId.entries.toSet() - TestId.T09,
) {
    fun toggle(id: TestId): BatteryForm = copy(tests = if (id in tests) tests - id else tests + id)

    fun toConfig(): BatteryConfig? {
        if (tests.isEmpty()) return null
        val t07 = t07Seconds.toLongOrNull()?.takeIf { it > 0 } ?: return null
        val t08 = t08Seconds.toLongOrNull()?.takeIf { it > 0 } ?: return null
        return BatteryConfig(
            preset = preset,
            tests = tests,
            t07PerCombination = t07.seconds,
            t08Duration = t08.seconds,
            t09Enabled = TestId.T09 in tests,
        )
    }
}

@HiltViewModel
class BatteryViewModel
    @Inject
    constructor(
        connection: CommLabConnection,
        private val controller: BatteryController,
    ) : ViewModel() {
        val connection = connection.state
        val battery = controller.state
        private val _form = MutableStateFlow(BatteryForm())
        val form = _form.asStateFlow()

        fun preset(preset: BatteryPreset) = _form.update { BatteryForm(preset = preset, tests = it.tests) }

        fun t07(value: String) = _form.update { it.copy(t07Seconds = value.filter(Char::isDigit)) }

        fun t08(value: String) = _form.update { it.copy(t08Seconds = value.filter(Char::isDigit)) }

        fun toggleTest(id: TestId) = _form.update { it.toggle(id) }

        fun start() {
            _form.value.toConfig()?.let(controller::start)
        }

        fun stop() = controller.stop()

        fun answer(value: Boolean) = controller.answer(value)
    }

private val PRESET_LABELS =
    mapOf(
        BatteryPreset.QUICK to R.string.battery_preset_quick,
        BatteryPreset.FULL to R.string.battery_preset_full,
        BatteryPreset.GATE to R.string.battery_preset_gate,
    )

/** Bateria T01–T09 com predefinições, progresso, pausa P6, queda de link e relatório (FR-01-15 a 17). */
@Composable
fun BatteryScreen(
    onBack: () -> Unit,
    onOpenReport: (String) -> Unit,
    viewModel: BatteryViewModel = hiltViewModel(),
) {
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    val battery by viewModel.battery.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    val idle = !battery.running

    battery.prompt?.let { BatteryPromptDialog(it, viewModel::answer) }

    CommLabScaffold(stringResource(R.string.battery_title), connection, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                if (!connection.connected) Text(stringResource(R.string.battery_not_connected), modifier = Modifier.padding(top = 12.dp))
                BatteryConfigSection(form, idle, viewModel)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::start,
                        enabled = idle && connection.connected && !connection.locked && form.toConfig() != null,
                    ) { Text(stringResource(R.string.battery_start)) }
                    OutlinedButton(onClick = viewModel::stop, enabled = battery.running) { Text(stringResource(R.string.battery_stop)) }
                    battery.reportDir?.let { dir ->
                        OutlinedButton(onClick = { onOpenReport(dir) }) { Text(stringResource(R.string.commlab_reports)) }
                    }
                }
                BatteryBanners(battery)
            }
            items(TestId.entries) { id ->
                val result = battery.results.firstOrNull { it.id == id }
                val status =
                    when {
                        result != null -> stringResource(R.string.test_result, statusText(result.status), result.durationMs)
                        battery.currentTest == id -> stringResource(R.string.test_running)
                        else -> ""
                    }
                Text("${testName(id)} — $status", style = MaterialTheme.typography.bodyMedium)
                result?.notes?.takeIf { it.isNotBlank() }?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
            if (battery.throughput.isNotEmpty()) {
                item { Text(stringResource(R.string.battery_throughput), style = MaterialTheme.typography.titleSmall) }
                items(battery.throughput) { row ->
                    Text(
                        stringResource(
                            R.string.battery_row,
                            row.strategy.name,
                            row.pids,
                            row.pidsPerSecond,
                            row.latencyP50Ms,
                            row.latencyP95Ms,
                            row.errorRate * PERCENT,
                            statusText(row.status),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

private const val PERCENT = 100.0

@Composable
private fun BatteryConfigSection(
    form: BatteryForm,
    idle: Boolean,
    viewModel: BatteryViewModel,
) {
    Text(stringResource(R.string.battery_preset), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BatteryPreset.entries.forEach { preset ->
            FilterChip(
                selected = form.preset == preset,
                onClick = { viewModel.preset(preset) },
                enabled = idle,
                label = { Text(stringResource(PRESET_LABELS.getValue(preset))) },
            )
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = form.t07Seconds,
            onValueChange = viewModel::t07,
            label = { Text(stringResource(R.string.battery_t07_seconds)) },
            enabled = idle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
            value = form.t08Seconds,
            onValueChange = viewModel::t08,
            label = { Text(stringResource(R.string.battery_t08_seconds)) },
            enabled = idle,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
        )
    }
    Text(stringResource(R.string.battery_tests), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TestId.entries.forEach { id ->
            FilterChip(
                selected = id in form.tests,
                onClick = { viewModel.toggleTest(id) },
                enabled = idle,
                label = { Text(id.name) },
            )
        }
    }
    if (form.tests.isEmpty()) Text(stringResource(R.string.battery_tests_empty), color = MaterialTheme.colorScheme.error)
}

@Composable
private fun BatteryBanners(battery: BatteryUiState) {
    val error = MaterialTheme.colorScheme.error
    battery.blocked?.let { blocked ->
        val reason =
            when (blocked.code) {
                StartBlockCode.MOVING -> stringResource(R.string.battery_block_moving, blocked.speedKmh ?: 0)
                StartBlockCode.NOT_CONFIRMED -> stringResource(R.string.battery_block_not_confirmed)
                StartBlockCode.LINK_UNAVAILABLE -> stringResource(R.string.battery_block_link)
            }
        Text(stringResource(R.string.battery_blocked, reason), color = error)
    }
    battery.pausedKmh?.let { Text(stringResource(R.string.battery_paused, it), color = error) }
    if (battery.linkLost) Text(stringResource(R.string.battery_link_lost), color = error)
    battery.reconnectedMs?.let { Text(stringResource(R.string.battery_reconnected, it)) }
    if (battery.finished) Text(stringResource(R.string.battery_finished))
    if (battery.partial) Text(stringResource(R.string.battery_partial))
}

@Composable
private fun BatteryPromptDialog(
    prompt: BatteryPrompt,
    onAnswer: (Boolean) -> Unit,
) {
    val (title, text, confirm) =
        when (prompt) {
            BatteryPrompt.CONFIRM_STATIONARY -> {
                Triple(
                    R.string.battery_confirm_title,
                    R.string.battery_confirm_text,
                    R.string.battery_confirm_yes,
                )
            }

            BatteryPrompt.IGNITION_CYCLE -> {
                Triple(
                    R.string.battery_ignition_title,
                    R.string.battery_ignition_text,
                    R.string.battery_ignition_done,
                )
            }
        }
    AlertDialog(
        onDismissRequest = { onAnswer(false) },
        title = { Text(stringResource(title)) },
        text = { Text(stringResource(text)) },
        confirmButton = { TextButton(onClick = { onAnswer(true) }) { Text(stringResource(confirm)) } },
        dismissButton = {
            TextButton(onClick = { onAnswer(false) }) {
                Text(stringResource(if (prompt == BatteryPrompt.IGNITION_CYCLE) R.string.battery_skip else R.string.cancel))
            }
        },
    )
}
