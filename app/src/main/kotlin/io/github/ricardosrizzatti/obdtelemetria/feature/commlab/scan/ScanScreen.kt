package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.scan

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.transport.DeviceClassifier
import io.github.ricardosrizzatti.obdtelemetria.core.transport.DiscoveredDevice
import io.github.ricardosrizzatti.obdtelemetria.core.transport.Radio
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.linkErrorText
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BleScanner
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BluetoothIssue
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BluetoothRequirements
import io.github.ricardosrizzatti.obdtelemetria.transport.android.ClassicScanner
import io.github.ricardosrizzatti.obdtelemetria.transport.android.ScanThrottledException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ScanUi(
    val devices: List<DiscoveredDevice> = emptyList(),
    val scanning: Boolean = false,
    val classicScanning: Boolean = false,
    val throttledSeconds: Long? = null,
    val issues: List<BluetoothIssue> = emptyList(),
    val error: String? = null,
)

@HiltViewModel
class ScanViewModel
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val bleScanner: BleScanner,
        private val classicScanner: ClassicScanner,
        private val connection: CommLabConnection,
    ) : ViewModel() {
        val connectionState = connection.state
        private val _ui = MutableStateFlow(ScanUi())
        val ui = _ui.asStateFlow()
        private val ble = linkedMapOf<String, DiscoveredDevice>()
        private val classic = linkedMapOf<String, DiscoveredDevice>()
        private var job: Job? = null

        fun refreshIssues() {
            _ui.update { it.copy(issues = BluetoothRequirements.issues(context, forScan = true)) }
            if (_ui.value.issues.isEmpty()) loadBonded()
        }

        private fun loadBonded() {
            runCatching { classicScanner.bonded() }.getOrDefault(emptyList()).forEach { classic[it.address] = it }
            publish()
        }

        /** Varredura BLE de 15 s (FR-01-01, FR-01-04). */
        fun scanBle() {
            if (job?.isActive == true) return
            job =
                viewModelScope.launch {
                    _ui.update { it.copy(scanning = true, throttledSeconds = null, error = null) }
                    try {
                        bleScanner.scan(BleScanner.DEFAULT_DURATION).collect { device ->
                            ble[device.address] = device
                            publish()
                        }
                    } catch (e: ScanThrottledException) {
                        _ui.update { it.copy(throttledSeconds = e.wait.inWholeSeconds + 1) }
                    } catch (e: Exception) {
                        _ui.update { it.copy(error = e.message) }
                    } finally {
                        _ui.update { it.copy(scanning = false) }
                    }
                }
        }

        /** Descoberta clássica (FR-01-02). */
        fun discoverClassic() {
            viewModelScope.launch {
                _ui.update { it.copy(classicScanning = true) }
                try {
                    classicScanner.discover().collect { device ->
                        classic[device.address] = device
                        publish()
                    }
                } catch (e: Exception) {
                    _ui.update { it.copy(error = e.message) }
                } finally {
                    _ui.update { it.copy(classicScanning = false) }
                }
            }
        }

        fun pair(address: String) = classicScanner.requestPairing(address)

        fun connect(
            device: DiscoveredDevice,
            radio: Radio,
            onConnected: (Boolean) -> Unit,
        ) {
            job?.cancel()
            viewModelScope.launch {
                val target =
                    when (radio) {
                        Radio.BLE -> ConnectionTarget.Ble(device.address, device.name)
                        Radio.CLASSIC -> ConnectionTarget.Classic(device.address, device.name)
                    }
                if (connection.connect(target).isSuccess) {
                    connection.initialize()
                    onConnected(radio == Radio.BLE)
                }
            }
        }

        private fun publish() {
            val merged =
                DeviceClassifier
                    .merge(ble.values.toList(), classic.values.toList())
                    .sortedWith(compareByDescending<DiscoveredDevice> { it.obdCandidate }.thenByDescending { it.rssi ?: Int.MIN_VALUE })
            _ui.update { it.copy(devices = merged) }
        }
    }

/** Varredura BLE + Clássico com candidatos OBD e "dual" destacados (FR-01-01 a FR-01-05). */
@Composable
fun ScanScreen(
    onBack: () -> Unit,
    onConnected: (Boolean) -> Unit,
    viewModel: ScanViewModel = hiltViewModel(),
) {
    val connection by viewModel.connectionState.collectAsStateWithLifecycle()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val permissions =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { viewModel.refreshIssues() }
    var selected by remember { mutableStateOf<DiscoveredDevice?>(null) }
    LaunchedEffect(Unit) { viewModel.refreshIssues() }

    selected?.let { device ->
        DeviceDialog(
            device = device,
            onDismiss = { selected = null },
            onConnect = { radio ->
                selected = null
                viewModel.connect(device, radio, onConnected)
            },
            onPair = {
                viewModel.pair(device.address)
                selected = null
            },
            onOpenBluetooth = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
        )
    }

    CommLabScaffold(stringResource(R.string.scan_title), connection, onBack) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                IssuesSection(
                    issues = ui.issues,
                    onGrant = { permissions.launch(BluetoothRequirements.scanPermissions().toTypedArray()) },
                    context = context,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    Button(onClick = viewModel::scanBle, enabled = ui.issues.isEmpty() && !ui.scanning) {
                        Text(stringResource(if (ui.scanning) R.string.scan_running else R.string.scan_start))
                    }
                    OutlinedButton(onClick = viewModel::discoverClassic, enabled = ui.issues.isEmpty() && !ui.classicScanning) {
                        Text(stringResource(R.string.scan_classic_discovery))
                    }
                }
                ui.throttledSeconds?.let { Text(stringResource(R.string.scan_throttled, it), color = MaterialTheme.colorScheme.error) }
                ui.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                connection.lastError?.let { Text(linkErrorText(it), color = MaterialTheme.colorScheme.error) }
                if (ui.devices.isEmpty()) Text(stringResource(R.string.scan_empty), modifier = Modifier.padding(top = 8.dp))
            }
            items(ui.devices, key = { it.address }) { device ->
                DeviceCard(device, onClick = { selected = device })
            }
        }
    }
}

@Composable
private fun IssuesSection(
    issues: List<BluetoothIssue>,
    onGrant: () -> Unit,
    context: Context,
) {
    if (issues.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
        if (BluetoothIssue.MISSING_PERMISSION in issues) {
            Text(stringResource(R.string.scan_permission_rationale))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onGrant) { Text(stringResource(R.string.scan_grant)) }
                OutlinedButton(
                    onClick = {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                        )
                    },
                ) { Text(stringResource(R.string.scan_open_settings)) }
            }
        }
        if (BluetoothIssue.BLUETOOTH_OFF in
            issues
        ) {
            Text(stringResource(R.string.error_bluetooth_off), color = MaterialTheme.colorScheme.error)
        }
        if (BluetoothIssue.LOCATION_OFF in issues) {
            Text(stringResource(R.string.error_location_off), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }) {
                Text(stringResource(R.string.scan_open_settings))
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: DiscoveredDevice,
    onClick: () -> Unit,
) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Column(Modifier.padding(12.dp)) {
            Text(device.name ?: stringResource(R.string.scan_unnamed), style = MaterialTheme.typography.titleSmall)
            Text(
                device.address + (device.rssi?.let { " · " + stringResource(R.string.scan_rssi, it) } ?: ""),
                style = MaterialTheme.typography.bodySmall,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (device.obdCandidate) SuggestionChip(onClick = onClick, label = { Text(stringResource(R.string.scan_chip_candidate)) })
                if (device.isDual) SuggestionChip(onClick = onClick, label = { Text(stringResource(R.string.scan_chip_dual)) })
                if (Radio.BLE in device.radios) SuggestionChip(onClick = onClick, label = { Text(stringResource(R.string.scan_chip_ble)) })
                if (Radio.CLASSIC in
                    device.radios
                ) {
                    SuggestionChip(onClick = onClick, label = { Text(stringResource(R.string.scan_chip_classic)) })
                }
                if (device.bonded) SuggestionChip(onClick = onClick, label = { Text(stringResource(R.string.scan_chip_bonded)) })
            }
            if (device.serviceUuids.isNotEmpty()) {
                Text(device.serviceUuids.joinToString(", "), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun DeviceDialog(
    device: DiscoveredDevice,
    onDismiss: () -> Unit,
    onConnect: (Radio) -> Unit,
    onPair: () -> Unit,
    onOpenBluetooth: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(device.name ?: device.address) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (Radio.BLE in device.radios) {
                    Button(onClick = {
                        onConnect(Radio.BLE)
                    }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.scan_connect_ble)) }
                }
                if (Radio.CLASSIC in device.radios && device.bonded) {
                    Button(onClick = { onConnect(Radio.CLASSIC) }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.scan_connect_classic))
                    }
                }
                if (Radio.CLASSIC in device.radios && !device.bonded) {
                    Text(stringResource(R.string.scan_pair_hint))
                    OutlinedButton(onClick = onPair, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.scan_pair)) }
                    OutlinedButton(onClick = onOpenBluetooth, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.scan_open_bt_settings))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
