package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.ScreenColumn
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.linkErrorText
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ConnectForm(
    val host: String = EMULATOR_HOST,
    val port: String = DEFAULT_PORT.toString(),
    val initError: String? = null,
) {
    val portNumber: Int? get() = port.toIntOrNull()?.takeIf { it in 1..MAX_PORT }

    companion object {
        /** Notebook visto do Android Emulator (FR-01-03). */
        const val EMULATOR_HOST = "10.0.2.2"

        /** Padrão de adaptadores Wi-Fi (FR-01-03). */
        const val WIFI_HOST = "192.168.0.10"
        const val DEFAULT_PORT = 35000
        private const val MAX_PORT = 65_535
    }
}

@HiltViewModel
class ConnectViewModel
    @Inject
    constructor(
        private val connection: CommLabConnection,
    ) : ViewModel() {
        val state = connection.state
        private val _form = MutableStateFlow(ConnectForm())
        val form = _form.asStateFlow()

        fun setHost(value: String) = _form.update { it.copy(host = value.trim()) }

        fun setPort(value: String) = _form.update { it.copy(port = value.filter(Char::isDigit)) }

        fun shortcut(host: String) = _form.update { it.copy(host = host, port = ConnectForm.DEFAULT_PORT.toString()) }

        fun connect() {
            val form = _form.value
            val port = form.portNumber ?: return
            viewModelScope.launch {
                if (connection.connect(ConnectionTarget.Tcp(form.host, port)).isSuccess) initialize()
            }
        }

        fun initialize() {
            viewModelScope.launch {
                val result = connection.initialize()
                _form.update { it.copy(initError = result.exceptionOrNull()?.message) }
            }
        }

        fun disconnect() {
            viewModelScope.launch { connection.disconnect() }
        }
    }

/** Conexão por rede: emulador no notebook ou adaptador Wi-Fi (FR-01-03, FR-01-09, FR-01-20). */
@Composable
fun ConnectScreen(
    onBack: () -> Unit,
    onOpenTerminal: () -> Unit,
    viewModel: ConnectViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val form by viewModel.form.collectAsStateWithLifecycle()
    CommLabScaffold(stringResource(R.string.connect_title), state, onBack) { padding ->
        ScreenColumn(padding) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = form.host,
                    onValueChange = viewModel::setHost,
                    label = { Text(stringResource(R.string.connect_host)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = form.port,
                    onValueChange = viewModel::setPort,
                    label = { Text(stringResource(R.string.connect_port)) },
                    singleLine = true,
                    isError = form.portNumber == null,
                    supportingText = { if (form.portNumber == null) Text(stringResource(R.string.connect_invalid_port)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = { viewModel.shortcut(ConnectForm.EMULATOR_HOST) },
                        label = { Text(stringResource(R.string.connect_shortcut_emulator)) },
                    )
                    AssistChip(
                        onClick = { viewModel.shortcut(ConnectForm.WIFI_HOST) },
                        label = { Text(stringResource(R.string.connect_shortcut_wifi)) },
                    )
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::connect, enabled = !state.busy && form.portNumber != null) {
                        Text(stringResource(R.string.connect_action))
                    }
                    OutlinedButton(onClick = viewModel::initialize, enabled = state.connected && !state.locked) {
                        Text(stringResource(R.string.connect_initialize))
                    }
                    OutlinedButton(onClick = viewModel::disconnect, enabled = state.connected) {
                        Text(stringResource(R.string.connect_disconnect))
                    }
                    OutlinedButton(onClick = onOpenTerminal, enabled = state.connected) {
                        Text(stringResource(R.string.commlab_terminal))
                    }
                }
                state.lastError?.let { Text(linkErrorText(it), color = MaterialTheme.colorScheme.error) }
                form.initError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                state.adapter?.let { AdapterInfoText(it) }
            }
        }
    }
}

@Composable
fun AdapterInfoText(info: AdapterInfo) {
    val unknown = stringResource(R.string.unknown)
    Text(
        stringResource(
            R.string.adapter_info,
            info.elmVersion ?: unknown,
            info.description ?: unknown,
            info.voltage?.let { "$it V" } ?: unknown,
            stringResource(if (info.isStn) R.string.yes else R.string.no),
            info.protocol?.let { "${it.dpn} — ${it.protocol.displayName}" } ?: unknown,
            info.unsupportedCommands.joinToString(", ").ifEmpty { stringResource(R.string.none) },
        ),
        fontFamily = FontFamily.Monospace,
        style = MaterialTheme.typography.bodySmall,
    )
}
