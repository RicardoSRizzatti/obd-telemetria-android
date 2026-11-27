package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.denyText

/** Terminal manual (FR-01-11 a FR-01-14), bloqueado acima de 5 km/h (FR-01-22). */
@Composable
fun TerminalScreen(
    onBack: () -> Unit,
    viewModel: TerminalViewModel = hiltViewModel(),
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val enabled = connection.connected && !connection.locked
    val listState = rememberLazyListState()
    LaunchedEffect(ui.lines.size) { if (ui.lines.isNotEmpty()) listState.animateScrollToItem(ui.lines.lastIndex) }

    CommLabScaffold(stringResource(R.string.terminal_title), connection, onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!connection.connected) Text(stringResource(R.string.terminal_not_connected), modifier = Modifier.padding(top = 8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
                items(TerminalViewModel.SHORTCUTS) { shortcut ->
                    AssistChip(onClick = { viewModel.send(shortcut) }, enabled = enabled, label = { Text(shortcut) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !ui.hexMode, onClick = {
                    if (ui.hexMode) viewModel.toggleHex()
                }, label = { Text(stringResource(R.string.terminal_ascii)) })
                FilterChip(selected = ui.hexMode, onClick = {
                    if (!ui.hexMode) viewModel.toggleHex()
                }, label = { Text(stringResource(R.string.terminal_hex)) })
                TextButton(onClick = viewModel::clear) { Text(stringResource(R.string.terminal_clear)) }
            }
            LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                items(ui.lines) { line ->
                    val color =
                        when (line.direction) {
                            TerminalLine.Direction.TX -> MaterialTheme.colorScheme.primary
                            TerminalLine.Direction.RX -> MaterialTheme.colorScheme.onSurface
                            TerminalLine.Direction.EV -> MaterialTheme.colorScheme.tertiary
                        }
                    Text(
                        "%7d ms %s %s".format(line.t, line.direction.name, if (ui.hexMode) line.hex else line.ascii),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                    )
                }
            }
            ui.blocked?.let {
                Text(stringResource(R.string.terminal_blocked, it.command, denyText(it.code)), color = MaterialTheme.colorScheme.error)
            }
            if (ui.sending) Text(stringResource(R.string.terminal_waiting), style = MaterialTheme.typography.labelMedium)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 12.dp),
            ) {
                OutlinedTextField(
                    value = ui.input,
                    onValueChange = viewModel::setInput,
                    label = { Text(stringResource(R.string.terminal_input)) },
                    singleLine = true,
                    enabled = enabled,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { viewModel.send() }),
                    modifier = Modifier.weight(1f),
                )
                Button(onClick = {
                    viewModel.send()
                }, enabled = enabled && ui.input.isNotBlank()) { Text(stringResource(R.string.terminal_send)) }
            }
            if (ui.history.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                    items(ui.history) { previous -> AssistChip(onClick = { viewModel.setInput(previous) }, label = { Text(previous) }) }
                }
            }
        }
    }
}
