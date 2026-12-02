package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ReplayTransport
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ReplaySpeed
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ReportsUi(
    val sessions: List<SessionRecord> = emptyList(),
    val selected: SessionRecord? = null,
    val markdown: String? = null,
    val maskVin: Boolean = true,
    val error: Boolean = false,
    val replaySpeed: ReplaySpeed = ReplaySpeed.ORIGINAL,
)

@HiltViewModel
class ReportsViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val store: ReportStore,
        private val exporter: Exporter,
        private val connection: CommLabConnection,
    ) : ViewModel() {
        val connectionState = connection.state
        private val _ui = MutableStateFlow(ReportsUi())
        val ui = _ui.asStateFlow()

        fun refresh() {
            viewModelScope.launch { _ui.update { it.copy(sessions = store.list()) } }
        }

        fun open(name: String) {
            viewModelScope.launch {
                val record = store.get(name)
                _ui.update { it.copy(selected = record, markdown = record?.let { r -> store.readMarkdown(r) }) }
            }
        }

        fun setMask(value: Boolean) = _ui.update { it.copy(maskVin = value) }

        fun setReplaySpeed(value: ReplaySpeed) = _ui.update { it.copy(replaySpeed = value) }

        /** FR-01-19: compartilhar log e relatório, VIN mascarado por padrão. */
        fun export() {
            val record = _ui.value.selected ?: return
            viewModelScope.launch {
                val files = exporter.prepare(record, _ui.value.maskVin)
                val intent = exporter.shareIntent(files, context.getString(R.string.report_share_title))
                context.startActivity(intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }

        /** FR-01-21: reproduz o log da sessão como adaptador. */
        fun replay(
            mode: ReplayTransport.Mode,
            onConnected: () -> Unit,
        ) {
            val record = _ui.value.selected ?: return
            viewModelScope.launch {
                if (connection.connect(ConnectionTarget.Replay(record.rawLog, mode, _ui.value.replaySpeed)).isSuccess) onConnected()
            }
        }

        fun delete(onDone: () -> Unit) {
            val record = _ui.value.selected ?: return
            viewModelScope.launch {
                store.delete(record)
                onDone()
            }
        }

        fun import(
            uri: android.net.Uri,
            onImported: (String) -> Unit,
        ) {
            viewModelScope.launch {
                val stream = context.contentResolver.openInputStream(uri)
                if (stream == null) {
                    _ui.update { it.copy(error = true) }
                    return@launch
                }
                val record = store.import(uri.lastPathSegment ?: "log.jsonl", stream)
                refresh()
                onImported(record.name)
            }
        }
    }

/** Sessões gravadas, com abertura de um log externo para replay (FR-01-17 a FR-01-21). */
@Composable
fun ReportsScreen(
    onBack: () -> Unit,
    onOpen: (String) -> Unit,
    viewModel: ReportsViewModel = hiltViewModel(),
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { viewModel.import(it, onOpen) } }
    LaunchedEffect(Unit) { viewModel.refresh() }
    CommLabScaffold(stringResource(R.string.reports_title), connection, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, modifier = Modifier.padding(top = 12.dp)) {
                    Text(stringResource(R.string.reports_open_file))
                }
                if (ui.error) Text(stringResource(R.string.report_import_failed), color = MaterialTheme.colorScheme.error)
                if (ui.sessions.isEmpty()) Text(stringResource(R.string.reports_empty))
            }
            items(ui.sessions, key = { it.name }) { record ->
                Card(Modifier.fillMaxWidth().clickable { onOpen(record.name) }) {
                    Column(Modifier.padding(12.dp)) {
                        Text(record.name, style = MaterialTheme.typography.titleSmall)
                        Text(
                            stringResource(
                                R.string.reports_size,
                                Formatter.formatShortFileSize(context, record.sizeBytes),
                                stringResource(if (record.hasReport) R.string.reports_has_report else R.string.reports_only_log),
                            ) + " · " + DateUtils.getRelativeTimeSpanString(record.lastModified),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }
    }
}

/** Relatório em Markdown (texto), exportação mascarada e replay (AC-01-6). */
@Composable
fun ReportDetailScreen(
    name: String,
    onBack: () -> Unit,
    onReplayConnected: () -> Unit,
    viewModel: ReportsViewModel = hiltViewModel(),
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    LaunchedEffect(name) { viewModel.open(name) }
    CommLabScaffold(stringResource(R.string.report_detail_title, name), connection, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 12.dp),
                ) {
                    Switch(checked = ui.maskVin, onCheckedChange = viewModel::setMask)
                    Text(stringResource(R.string.report_mask_vin))
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplaySpeed.entries.forEach { speed ->
                        FilterChip(
                            selected = ui.replaySpeed == speed,
                            onClick = { viewModel.setReplaySpeed(speed) },
                            label = {
                                Text(
                                    stringResource(
                                        if (speed == ReplaySpeed.ORIGINAL) R.string.replay_speed_original else R.string.replay_speed_fast,
                                    ),
                                )
                            },
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = viewModel::export, enabled = ui.selected != null) { Text(stringResource(R.string.report_export)) }
                    OutlinedButton(
                        onClick = { viewModel.replay(ReplayTransport.Mode.DICTIONARY, onReplayConnected) },
                        enabled =
                            ui.selected != null,
                    ) {
                        Text(stringResource(R.string.report_replay_dictionary))
                    }
                    OutlinedButton(
                        onClick = { viewModel.replay(ReplayTransport.Mode.STRICT, onReplayConnected) },
                        enabled =
                            ui.selected != null,
                    ) {
                        Text(stringResource(R.string.report_replay_strict))
                    }
                    OutlinedButton(onClick = { viewModel.delete(onBack) }, enabled = ui.selected != null) {
                        Text(stringResource(R.string.report_delete))
                    }
                }
            }
            item {
                val markdown = ui.markdown
                if (markdown == null) {
                    Text(stringResource(R.string.report_no_report))
                } else {
                    Text(
                        markdown,
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}
