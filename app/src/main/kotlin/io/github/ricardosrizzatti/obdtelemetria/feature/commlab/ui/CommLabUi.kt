package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.DenyCode
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ReplayTransport
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionUiState

/** Tela do Comm Lab: barra superior com voltar e a barra de estado da conexão sempre visível (FR-01-23). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommLabScaffold(
    title: String,
    connection: ConnectionUiState,
    onBack: (() -> Unit)?,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(title) },
                    navigationIcon = {
                        if (onBack != null) {
                            IconButton(onClick = onBack) {
                                Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.action_back))
                            }
                        }
                    },
                )
                ConnectionStatusBar(connection)
            }
        },
    ) { padding -> content(padding) }
}

@Composable
fun ConnectionStatusBar(
    state: ConnectionUiState,
    modifier: Modifier = Modifier,
) {
    val linkText =
        when (state.link) {
            is LinkState.Connected -> stringResource(R.string.status_connected)
            LinkState.Connecting -> stringResource(R.string.status_connecting)
            is LinkState.Failed -> stringResource(R.string.status_failed)
            LinkState.Idle, LinkState.Closed -> stringResource(R.string.status_disconnected)
        }
    val latency = state.lastLatencyMs?.let { stringResource(R.string.status_latency_ms, it) } ?: stringResource(R.string.status_no_latency)
    val background = if (state.locked) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceVariant
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .background(background)
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        val target = state.target?.let { "${targetLabel(it)} · " }.orEmpty()
        Text(
            target + stringResource(R.string.status_line, linkText, state.session.name),
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            stringResource(R.string.status_metrics, state.commands, state.errors, latency) +
                (state.speedKmh?.let { " · " + stringResource(R.string.status_speed, it) } ?: ""),
            style = MaterialTheme.typography.labelMedium,
        )
        if (state.locked) Text(stringResource(R.string.status_locked), style = MaterialTheme.typography.labelMedium)
        if (state.logLimited) Text(stringResource(R.string.status_log_limit), style = MaterialTheme.typography.labelMedium)
    }
}

@Composable
fun ScreenColumn(
    padding: PaddingValues,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

/** Rótulo do alvo da conexão em pt-BR (P10). */
@Composable
fun targetLabel(target: ConnectionTarget): String =
    when (target) {
        is ConnectionTarget.Tcp -> {
            stringResource(R.string.target_tcp, target.address)
        }

        is ConnectionTarget.Ble -> {
            stringResource(R.string.target_ble, target.name ?: target.address)
        }

        is ConnectionTarget.Classic -> {
            stringResource(R.string.target_classic, target.name ?: target.address)
        }

        is ConnectionTarget.Replay -> {
            stringResource(
                R.string.target_replay,
                stringResource(
                    if (target.mode ==
                        ReplayTransport.Mode.STRICT
                    ) {
                        R.string.replay_mode_strict
                    } else {
                        R.string.replay_mode_dictionary
                    },
                ),
                target.file.parentFile?.name ?: target.file.name,
            )
        }
    }

@Composable
fun linkErrorText(error: LinkError): String =
    when (error.kind) {
        LinkErrorKind.NO_PERMISSION -> stringResource(R.string.error_no_permission)
        LinkErrorKind.BLUETOOTH_OFF -> stringResource(R.string.error_bluetooth_off)
        LinkErrorKind.LOCATION_OFF -> stringResource(R.string.error_location_off)
        LinkErrorKind.OUT_OF_RANGE -> stringResource(R.string.error_out_of_range)
        LinkErrorKind.REFUSED -> stringResource(R.string.error_refused)
        LinkErrorKind.NOT_ELM -> stringResource(R.string.error_not_elm)
        LinkErrorKind.TIMEOUT -> stringResource(R.string.error_timeout)
        LinkErrorKind.IO -> stringResource(R.string.error_io, error.message)
    }

/** Motivo de bloqueio do CommandGuard em pt-BR (P10); todo [DenyCode] tem uma string. */
private val DENY_STRINGS: Map<DenyCode, Int> =
    mapOf(
        DenyCode.EMPTY to R.string.deny_empty,
        DenyCode.MALFORMED to R.string.deny_malformed,
        DenyCode.TOO_LONG to R.string.deny_too_long,
        DenyCode.ADAPTER_MEMORY_WRITE to R.string.deny_adapter_memory_write,
        DenyCode.PROGRAMMABLE_PARAMETER to R.string.deny_programmable_parameter,
        DenyCode.BAUD_RATE to R.string.deny_baud_rate,
        DenyCode.MONITOR_NOT_ALLOWED to R.string.deny_monitor_not_allowed,
        DenyCode.AT_NOT_ALLOWED to R.string.deny_at_not_allowed,
        DenyCode.ST_NOT_ALLOWED to R.string.deny_st_not_allowed,
        DenyCode.CLEAR_DTC to R.string.deny_clear_dtc,
        DenyCode.SYSTEM_CONTROL to R.string.deny_system_control,
        DenyCode.SESSION_CONTROL to R.string.deny_session_control,
        DenyCode.ECU_RESET to R.string.deny_ecu_reset,
        DenyCode.SECURITY_ACCESS to R.string.deny_security_access,
        DenyCode.COMMUNICATION_CONTROL to R.string.deny_communication_control,
        DenyCode.WRITE to R.string.deny_write,
        DenyCode.ACTUATOR_CONTROL to R.string.deny_actuator_control,
        DenyCode.ROUTINE to R.string.deny_routine,
        DenyCode.DOWNLOAD_UPLOAD to R.string.deny_download_upload,
        DenyCode.TESTER_PRESENT to R.string.deny_tester_present,
        DenyCode.DTC_CONTROL to R.string.deny_dtc_control,
        DenyCode.SERVICE_NOT_ALLOWED to R.string.deny_service_not_allowed,
    )

@Composable
fun denyText(code: DenyCode): String = stringResource(DENY_STRINGS.getValue(code))

@Composable
fun statusText(status: TestStatus): String =
    stringResource(
        when (status) {
            TestStatus.PASSED -> R.string.test_status_passed
            TestStatus.FAILED -> R.string.test_status_failed
            TestStatus.NOT_SUPPORTED -> R.string.test_status_not_supported
            TestStatus.SKIPPED -> R.string.test_status_skipped
            TestStatus.INTERRUPTED -> R.string.test_status_interrupted
        },
    )

@Composable
fun testName(id: TestId): String =
    stringResource(
        when (id) {
            TestId.T01 -> R.string.test_t01
            TestId.T02 -> R.string.test_t02
            TestId.T03 -> R.string.test_t03
            TestId.T04 -> R.string.test_t04
            TestId.T05 -> R.string.test_t05
            TestId.T06 -> R.string.test_t06
            TestId.T07 -> R.string.test_t07
            TestId.T08 -> R.string.test_t08
            TestId.T09 -> R.string.test_t09
        },
    )
