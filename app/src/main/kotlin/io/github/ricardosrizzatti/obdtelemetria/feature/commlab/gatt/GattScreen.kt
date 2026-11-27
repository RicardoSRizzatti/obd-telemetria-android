package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.gatt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BlePair
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BleUuids
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattProperty
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattService
import io.github.ricardosrizzatti.obdtelemetria.core.transport.PairSource
import io.github.ricardosrizzatti.obdtelemetria.core.transport.WriteType
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Escolha manual do par (serviço, característica). */
data class ManualPair(
    val service: String? = null,
    val write: String? = null,
    val writeWithoutResponse: Boolean = false,
    val notify: String? = null,
)

@HiltViewModel
class GattViewModel
    @Inject
    constructor(
        private val connection: CommLabConnection,
    ) : ViewModel() {
        val connectionState = connection.state
        val transport get() = connection.bleTransport
        private val _manual = MutableStateFlow(ManualPair())
        val manual = _manual.asStateFlow()

        fun chooseWrite(
            service: String,
            uuid: String,
            withoutResponse: Boolean,
        ) = _manual.update { it.copy(service = service, write = uuid, writeWithoutResponse = withoutResponse) }

        fun chooseNotify(
            service: String,
            uuid: String,
        ) = _manual.update { it.copy(service = it.service ?: service, notify = uuid) }

        /** FR-01-06: troca manual do par, reconectando com ele. */
        fun apply() {
            val m = _manual.value
            val target = connection.state.value.target as? ConnectionTarget.Ble ?: return
            if (m.service == null || m.write == null || m.notify == null) return
            val pair =
                BlePair(
                    serviceUuid = m.service,
                    writeUuid = m.write,
                    notifyUuid = m.notify,
                    writeType = if (m.writeWithoutResponse) WriteType.WITHOUT_RESPONSE else WriteType.WITH_RESPONSE,
                    source = PairSource.MANUAL,
                )
            viewModelScope.launch {
                if (connection.connect(target.copy(pair = pair)).isSuccess) connection.initialize()
            }
        }
    }

/** Inspetor GATT: serviços, características, propriedades e MTU; troca manual do par (FR-01-06, FR-01-10). */
@Composable
fun GattScreen(
    onBack: () -> Unit,
    viewModel: GattViewModel = hiltViewModel(),
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val manual by viewModel.manual.collectAsStateWithLifecycle()
    val transport = viewModel.transport
    CommLabScaffold(stringResource(R.string.gatt_title), connection, onBack) { padding ->
        if (transport == null) {
            Text(stringResource(R.string.gatt_not_ble), modifier = Modifier.padding(padding).padding(16.dp))
            return@CommLabScaffold
        }
        val services by transport.services.collectAsState()
        val pair by transport.pair.collectAsState()
        val mtu by transport.mtu.collectAsState()
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(
                    stringResource(R.string.gatt_mtu, mtu?.toString() ?: stringResource(R.string.unknown)),
                    modifier = Modifier.padding(top = 12.dp),
                )
                pair?.let {
                    Text(
                        stringResource(
                            R.string.gatt_pair,
                            BleUuids.display(it.writeUuid),
                            BleUuids.display(it.notifyUuid),
                            it.writeType.name,
                            it.source.name,
                        ),
                    )
                }
                if (manual.write != null || manual.notify != null) {
                    Text(
                        stringResource(
                            R.string.gatt_selected,
                            manual.write?.let(BleUuids::display) ?: "—",
                            manual.notify?.let(BleUuids::display) ?: "—",
                        ),
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Button(onClick = viewModel::apply, enabled = manual.write != null && manual.notify != null) {
                        Text(stringResource(R.string.gatt_apply))
                    }
                }
            }
            items(services) { service -> ServiceCard(service, manual, viewModel) }
        }
    }
}

@Composable
private fun ServiceCard(
    service: GattService,
    manual: ManualPair,
    viewModel: GattViewModel,
) {
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(stringResource(R.string.gatt_service, BleUuids.display(service.uuid)), style = MaterialTheme.typography.titleSmall)
            service.characteristics.forEach { c ->
                Text(
                    stringResource(R.string.gatt_characteristic, BleUuids.display(c.uuid), c.properties.joinToString(", ") { it.name }),
                    style = MaterialTheme.typography.bodySmall,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (c.canWrite) {
                        FilterChip(
                            selected = manual.write == c.uuid,
                            onClick = { viewModel.chooseWrite(service.uuid, c.uuid, GattProperty.WRITE_NO_RESPONSE in c.properties) },
                            label = { Text(stringResource(R.string.gatt_use_write)) },
                        )
                    }
                    if (c.canNotify) {
                        FilterChip(
                            selected = manual.notify == c.uuid,
                            onClick = { viewModel.chooseNotify(service.uuid, c.uuid) },
                            label = { Text(stringResource(R.string.gatt_use_notify)) },
                        )
                    }
                }
            }
        }
    }
}
