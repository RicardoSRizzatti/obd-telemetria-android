package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.battery

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryConfig
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.BatteryPreset
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.CommLabReport
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabEnvironment
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.ConnectionTarget
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.Exporter
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.reports.ReportStore
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@OptIn(ExperimentalCoroutinesApi::class)
class BatteryControllerTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun `battery saves the report and the export masks the VIN everywhere (FR-01-17, FR-01-19)`() =
        runTest {
            val dispatcher = StandardTestDispatcher(testScheduler)
            val env =
                CommLabEnvironment(
                    baseDir = tmp.newFolder("commlab"),
                    exportDir = tmp.newFolder("export"),
                    appVersion = "0.1.0",
                    appBuild = 1,
                    phone = PhoneSection("Test", "JVM", "17", 0),
                    now = { "2026-11-27T10:00:00-03:00" },
                    ioDispatcher = dispatcher,
                )
            val connection =
                CommLabConnection(env) { _, scope -> FakeTransport(scope, ElmScript.canCar(), latency = 20.milliseconds) }
            connection.connect(ConnectionTarget.Tcp("10.0.2.2", 35000))
            val controller = BatteryController(connection)
            controller.start(BatteryConfig(preset = BatteryPreset.QUICK, t07PerCombination = 1.seconds, t08Duration = 1.seconds))
            advanceUntilIdle()

            val state = controller.state.value
            assertTrue(state.finished)
            assertFalse(state.running)
            assertEquals(TestStatus.PASSED, state.results.single { it.id == TestId.T06 }.status)
            val dir = env.baseDir.resolve(requireNotNull(state.reportDir))
            val report = CommLabReport.fromJson(dir.resolve(CommLabConnection.REPORT_JSON).readText())
            assertEquals("1D4******5*******", report.vehicle.vinMasked)

            // O log interno guarda o VIN completo (E.1); a exportação mascarada não.
            val record = requireNotNull(ReportStore(env).get(dir.name))
            assertTrue(record.rawLog.readText().contains("31 44 34") || record.rawLog.readText().contains("314434"))
            val exported = Exporter(android.content.ContextWrapper(null), env).prepare(record, maskVin = true)
            assertEquals(3, exported.size)
            val rawExport = exported.single { it.name.endsWith("_raw.jsonl") }.readText()
            assertFalse(rawExport.contains("47503030523535"))
            assertTrue(rawExport.contains("2A2A2A2A2A2A35"))
            connection.disconnect()
        }
}
