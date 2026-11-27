package io.github.ricardosrizzatti.obdtelemetria.feature.commlab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ricardosrizzatti.obdtelemetria.R
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery.BatteryScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.gatt.GattScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.ReportDetailScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.ReportsScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.scan.ScanScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal.TerminalScreen
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.ui.CommLabScaffold
import kotlinx.serialization.Serializable
import javax.inject.Inject

@Serializable
data object CommLabMenuRoute

@Serializable
data object ConnectRoute

@Serializable
data object ScanRoute

@Serializable
data object GattRoute

@Serializable
data object TerminalRoute

@Serializable
data object BatteryRoute

@Serializable
data object ReportsRoute

@Serializable
data class ReportDetailRoute(
    val name: String,
)

/** Navegação interna do Comm Lab (§6.12): Varredura, Conexão/Inspetor GATT, Terminal, Bateria, Relatórios. */
@Composable
fun CommLabNavHost(modifier: Modifier = Modifier) {
    val nav = rememberNavController()
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(navController = nav, startDestination = CommLabMenuRoute, modifier = modifier) {
        composable<CommLabMenuRoute> { CommLabMenuScreen(onOpen = { nav.navigate(it) }) }
        composable<ConnectRoute> { ConnectScreen(onBack = back, onOpenTerminal = { nav.navigate(TerminalRoute) }) }
        composable<ScanRoute> {
            ScanScreen(onBack = back, onConnected = { ble -> nav.navigate(if (ble) GattRoute else TerminalRoute) })
        }
        composable<GattRoute> { GattScreen(onBack = back) }
        composable<TerminalRoute> { TerminalScreen(onBack = back) }
        composable<BatteryRoute> { BatteryScreen(onBack = back, onOpenReport = { nav.navigate(ReportDetailRoute(it)) }) }
        composable<ReportsRoute> { ReportsScreen(onBack = back, onOpen = { nav.navigate(ReportDetailRoute(it)) }) }
        composable<ReportDetailRoute> { entry ->
            ReportDetailScreen(
                name = entry.toRoute<ReportDetailRoute>().name,
                onBack = back,
                onReplayConnected = { nav.navigate(TerminalRoute) },
            )
        }
    }
}

@HiltViewModel
class CommLabMenuViewModel
    @Inject
    constructor(
        connection: CommLabConnection,
    ) : ViewModel() {
        val connection = connection.state
    }

private data class MenuItem(
    val route: Any,
    val title: Int,
    val description: Int,
)

private val MENU =
    listOf(
        MenuItem(ConnectRoute, R.string.commlab_connect, R.string.commlab_connect_desc),
        MenuItem(ScanRoute, R.string.commlab_scan, R.string.commlab_scan_desc),
        MenuItem(GattRoute, R.string.commlab_gatt, R.string.commlab_gatt_desc),
        MenuItem(TerminalRoute, R.string.commlab_terminal, R.string.commlab_terminal_desc),
        MenuItem(BatteryRoute, R.string.commlab_battery, R.string.commlab_battery_desc),
        MenuItem(ReportsRoute, R.string.commlab_reports, R.string.commlab_reports_desc),
    )

@Composable
private fun CommLabMenuScreen(
    onOpen: (Any) -> Unit,
    viewModel: CommLabMenuViewModel = hiltViewModel(),
) {
    val connection by viewModel.connection.collectAsStateWithLifecycle()
    CommLabScaffold(stringResource(R.string.commlab_title), connection, onBack = null) { padding ->
        LazyColumn(modifier = Modifier.padding(padding).padding(16.dp)) {
            items(MENU) { item ->
                Card(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clickable { onOpen(item.route) },
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text(stringResource(item.title), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(item.description), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
