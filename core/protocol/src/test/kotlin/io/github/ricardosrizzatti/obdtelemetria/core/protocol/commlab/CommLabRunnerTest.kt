package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.Strategy
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.DefaultElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeDevice
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class CommLabRunnerTest {
    private val context =
        ReportContext(
            appVersion = "0.1.0",
            appBuild = 1,
            phone = PhoneSection("Test", "JVM", "17", 0),
            transport = TransportKind.FAKE,
            adapterName = "fake",
            adapterAddress = "local",
            rawLogFile = "raw.jsonl",
            now = { "2026-11-27T10:00:00-03:00" },
        )

    private val fast =
        BatteryConfig(preset = BatteryPreset.QUICK, t07PerCombination = 1.seconds, t08Duration = 2.seconds)

    private class Run(
        val events: List<BatteryEvent>,
        val fake: FakeTransport,
        val runner: CommLabRunner,
        val session: DefaultElmSession,
    ) {
        val finished get() = events.last() as BatteryEvent.Finished
        val report get() = finished.report

        fun status(id: TestId) = report.tests.single { it.id == id }.status

        fun rows(strategy: Strategy) = report.throughput.filter { it.strategy == strategy }
    }

    private suspend fun TestScope.battery(
        device: FakeDevice = ElmScript.canCar(),
        config: BatteryConfig = fast,
        interaction: BatteryInteraction = BatteryInteraction.NonInteractive(),
        reconnect: (FakeTransport) -> (suspend () -> Boolean) = { { false } },
        fakeRef: ((FakeTransport) -> Unit)? = null,
    ): Run {
        val fake = FakeTransport(backgroundScope, device, latency = 20.milliseconds)
        fakeRef?.invoke(fake)
        fake.connect(1.seconds)
        val session = DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
        val runner =
            CommLabRunner(
                session = session,
                config = config,
                interaction = interaction,
                reconnect = reconnect(fake),
                context = context,
                timeSource = testScheduler.timeSource,
            )
        return Run(runner.run().toList(), fake, runner, session)
    }

    @Test
    fun `full battery on a CAN car passes T01-T08 and fills the report (AC-01-1)`() =
        runTest {
            val run = battery()
            assertIs<BatteryEvent.Started>(run.events.first())
            listOf(TestId.T01, TestId.T02, TestId.T03, TestId.T04, TestId.T05, TestId.T06, TestId.T07, TestId.T08)
                .forEach { assertEquals(TestStatus.PASSED, run.status(it), "$it: ${run.report.tests}") }
            assertEquals(TestStatus.SKIPPED, run.status(TestId.T09))

            val vehicle = run.report.vehicle
            assertEquals("A6", vehicle.protocol)
            assertEquals("ISO 15765-4 CAN 11 bits 500 kbps", vehicle.protocolName)
            assertEquals(listOf("7E8"), vehicle.ecus)
            assertTrue(listOf("04", "05", "0B", "0C", "0D", "0F", "10", "11").all { it in vehicle.supportedPids01 })
            assertEquals(listOf("02"), vehicle.supportedPids09)
            assertEquals("1D4******5*******", vehicle.vinMasked)
            assertEquals("1D4GP00R55B123456", run.finished.vin)
            assertFalse(run.report.toJson().contains("1D4GP00R55B123456"), "full VIN must not reach the report")

            assertEquals(15, run.report.throughput.size)
            assertTrue(run.report.throughput.all { it.status == TestStatus.PASSED }, run.report.throughput.toString())
            assertTrue(run.report.throughput.all { it.pidsPerSecond > 0 })
            assertEquals(listOf(1, 4, 8), run.rows(Strategy.S4).map { it.pids })
            assertEquals("ELM327 V1.5", run.report.adapter.elmVersion)
            assertEquals(12.6, run.report.adapter.voltage)
            assertTrue("ATD" in run.fake.commands, "adapter restored with ATD after T07 (R8)")
            assertEquals(0, run.fake.stoppedCount)
        }

    @Test
    fun `clone without response digit and ATAT2 marks S2 and S3 not supported`() =
        runTest {
            val script =
                ElmScript.canCar().apply {
                    rejectedCommands += "ATAT2"
                    acceptsResponseCountDigit = false
                }
            val run = battery(script)
            assertTrue(run.rows(Strategy.S2).all { it.status == TestStatus.NOT_SUPPORTED })
            assertTrue(run.rows(Strategy.S3).all { it.status == TestStatus.NOT_SUPPORTED })
            assertTrue(run.rows(Strategy.S4).all { it.status == TestStatus.PASSED })
            assertTrue("ATAT2" in run.report.adapter.unsupportedCommands)
            assertEquals(TestStatus.PASSED, run.status(TestId.T07))
        }

    @Test
    fun `K-Line vehicle skips CAN-only strategies`() =
        runTest {
            val script =
                ElmScript.canCar().apply {
                    protocolNumber = "A3"
                    protocolDescription = "AUTO, ISO 9141-2"
                    onWithHeaders("0100", "48 6B 10 41 00 BE 3F A8 13 BC")
                }
            val run = battery(script)
            assertEquals("A3", run.report.vehicle.protocol)
            assertEquals(listOf("10"), run.report.vehicle.ecus)
            assertTrue(run.rows(Strategy.S4).all { it.status == TestStatus.NOT_SUPPORTED })
            assertTrue(run.rows(Strategy.S5).all { it.status == TestStatus.NOT_SUPPORTED })
            assertTrue(run.rows(Strategy.S1).all { it.status == TestStatus.PASSED })
        }

    @Test
    fun `moving vehicle blocks the start (FR-01-16)`() =
        runTest {
            val run = battery(ElmScript.canCar().on("010D", "41 0D 30"))
            val blocked = run.events.filterIsInstance<BatteryEvent.StartBlocked>().single()
            assertEquals(StartBlockCode.MOVING, blocked.code)
            assertEquals(48, blocked.speedKmh)
            assertTrue(run.report.tests.all { it.status == TestStatus.SKIPPED })
            assertFalse("ATZ" in run.fake.commands)
        }

    @Test
    fun `unknown speed needs explicit confirmation`() =
        runTest {
            val ignitionOff = { ElmScript.canCar().apply { vehicleConnected = false } }
            val blocked = battery(ignitionOff())
            assertEquals(
                StartBlockCode.NOT_CONFIRMED,
                blocked.events.filterIsInstance<BatteryEvent.StartBlocked>().single().code,
            )

            val confirmed =
                battery(ignitionOff(), interaction = BatteryInteraction.NonInteractive(stationaryConfirmed = true))
            assertFalse(confirmed.events.any { it is BatteryEvent.StartBlocked })
            assertEquals(TestStatus.PASSED, confirmed.status(TestId.T01))
            assertEquals(TestStatus.FAILED, confirmed.status(TestId.T03))
            assertTrue(confirmed.report.tests.single { it.id == TestId.T03 }.notes.contains("UNABLE TO CONNECT"))
            assertEquals(TestStatus.NOT_SUPPORTED, confirmed.status(TestId.T07))
        }

    @Test
    fun `speed above 5 km per hour pauses and resumes (P6)`() =
        runTest {
            val script = ElmScript.canCar()
            val speeds = ArrayDeque<Int>()
            script.onDynamic("010D") { "41 0D %02X".format(speeds.removeFirstOrNull() ?: 0) }
            val device =
                FakeDevice { cmd ->
                    if (cmd == "ATDPN" && speeds.isEmpty()) speeds.addAll(listOf(0, 20, 20))
                    script.respond(cmd)
                }
            val run = battery(device)
            val paused = run.events.filterIsInstance<BatteryEvent.Paused>()
            assertTrue(paused.isNotEmpty(), run.events.toString())
            assertEquals(20, paused.first().speedKmh)
            assertTrue(run.events.any { it is BatteryEvent.Resumed })
            assertEquals(TestStatus.PASSED, run.status(TestId.T06))
        }

    private fun droppingDevice(
        script: ElmScript,
        dropOn: Set<String>,
        fake: () -> FakeTransport,
    ): FakeDevice {
        val pending = dropOn.toMutableSet()
        return FakeDevice { cmd ->
            if (pending.remove(cmd)) {
                fake().dropLink()
                null
            } else {
                script.respond(cmd)
            }
        }
    }

    @Test
    fun `link lost mid test reconnects once and continues (FR-01-24, AC-01-5)`() =
        runTest {
            lateinit var fakeRef: FakeTransport
            var attempts = 0
            val run =
                battery(
                    device = droppingDevice(ElmScript.canCar(), setOf("0120")) { fakeRef },
                    fakeRef = { fakeRef = it },
                    reconnect = { fake ->
                        {
                            attempts++
                            fake.restoreLink()
                            fake.connect(1.seconds)
                            true
                        }
                    },
                )
            assertEquals(1, attempts)
            assertEquals(TestStatus.INTERRUPTED, run.status(TestId.T05))
            assertTrue(run.events.any { it is BatteryEvent.LinkLost })
            assertTrue(run.events.any { it is BatteryEvent.Reconnected })
            assertEquals(TestStatus.PASSED, run.status(TestId.T06))
            assertIs<BatteryEvent.Finished>(run.events.last())
        }

    @Test
    fun `session reports RECONNECTING during the single attempt (data-model transitions)`() =
        runTest {
            lateinit var fake: FakeTransport
            fake = FakeTransport(backgroundScope, droppingDevice(ElmScript.canCar(), setOf("0120")) { fake }, latency = 20.milliseconds)
            fake.connect(1.seconds)
            val session = DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
            var seen: io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState? = null
            val runner =
                CommLabRunner(
                    session,
                    fast.copy(tests = setOf(TestId.T01, TestId.T05, TestId.T06)),
                    BatteryInteraction.NonInteractive(),
                    {
                        seen = session.state.value
                        fake.restoreLink()
                        fake.connect(1.seconds)
                        true
                    },
                    context,
                    testScheduler.timeSource,
                )
            runner.run().toList()
            assertEquals(io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState.RECONNECTING, seen)
        }

    @Test
    fun `failed reconnection skips the remaining tests and still reports`() =
        runTest {
            lateinit var fakeRef: FakeTransport
            val run =
                battery(
                    device = droppingDevice(ElmScript.canCar(), setOf("0120")) { fakeRef },
                    fakeRef = { fakeRef = it },
                )
            assertEquals(TestStatus.INTERRUPTED, run.status(TestId.T05))
            listOf(TestId.T06, TestId.T07, TestId.T08, TestId.T09).forEach {
                assertEquals(TestStatus.SKIPPED, run.status(it))
            }
            assertEquals(TestStatus.PASSED, run.status(TestId.T04))
            assertEquals(io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState.DISCONNECTED, run.session.state.value)
        }

    @Test
    fun `second link loss ends the battery without another attempt`() =
        runTest {
            lateinit var fakeRef: FakeTransport
            var attempts = 0
            val run =
                battery(
                    device = droppingDevice(ElmScript.canCar(), setOf("0120", "0902")) { fakeRef },
                    fakeRef = { fakeRef = it },
                    reconnect = { fake ->
                        {
                            attempts++
                            fake.restoreLink()
                            fake.connect(1.seconds)
                            true
                        }
                    },
                )
            assertEquals(1, attempts)
            assertEquals(TestStatus.INTERRUPTED, run.status(TestId.T06))
            assertEquals(TestStatus.SKIPPED, run.status(TestId.T07))
        }

    @Test
    fun `guided reconnection test passes when the adapter answers again`() =
        runTest {
            val interaction =
                object : BatteryInteraction {
                    override suspend fun confirmStationary() = true

                    override suspend fun guideIgnitionCycle() = true
                }
            val run = battery(config = fast.copy(t09Enabled = true), interaction = interaction)
            assertEquals(TestStatus.PASSED, run.status(TestId.T09))
        }

    @Test
    fun `silent adapter fails T01 and skips the rest`() =
        runTest {
            val run =
                battery(device = { null }, interaction = BatteryInteraction.NonInteractive(stationaryConfirmed = true))
            assertEquals(TestStatus.FAILED, run.status(TestId.T01))
            assertEquals(TestStatus.SKIPPED, run.status(TestId.T02))
        }

    @Test
    fun `partial report marks the running test as interrupted`() =
        runTest {
            val fake = FakeTransport(backgroundScope, ElmScript.canCar(), latency = 20.milliseconds)
            fake.connect(1.seconds)
            val session = DefaultElmSession(fake, backgroundScope, timeSource = testScheduler.timeSource)
            val runner =
                CommLabRunner(session, fast, BatteryInteraction.NonInteractive(), {
                    false
                }, context, testScheduler.timeSource)
            runner.run().takeWhile { !(it is BatteryEvent.TestStarted && it.id == TestId.T05) }.toList()
            val partial = runner.partialReport()
            assertEquals(TestStatus.PASSED, partial.tests.single { it.id == TestId.T04 }.status)
            assertEquals(TestStatus.INTERRUPTED, partial.tests.single { it.id == TestId.T05 }.status)
            assertEquals(TestStatus.SKIPPED, partial.tests.single { it.id == TestId.T06 }.status)
        }

    @Test
    fun `only the selected tests run`() =
        runTest {
            val run = battery(config = fast.copy(tests = setOf(TestId.T01, TestId.T02)))
            assertEquals(listOf(TestId.T01, TestId.T02), run.report.tests.map { it.id })
            assertTrue(run.report.throughput.isEmpty())
        }
}

class ReportTest {
    private val report =
        CommLabReport(
            createdAt = "2026-12-01T10:12:00-03:00",
            app = AppSection("0.1.0", 12),
            phone = PhoneSection("Xiaomi", "Poco M5s", "13", 33),
            preset = BatteryPreset.FULL,
            adapter =
                AdapterSection(
                    transport = "BLE",
                    name = "OBDII",
                    address = "AA:BB",
                    dual = false,
                    ble = BleSection("FFF0", "FFF2", "FFF1", "WITHOUT_RESPONSE", 23),
                    elmVersion = "ELM327 v1.5",
                    isStn = false,
                    voltage = 12.4,
                    unsupportedCommands = listOf("ATAT2"),
                ),
            vehicle =
                VehicleSection(
                    "9BG******P*******",
                    "A6",
                    "ISO 15765-4 CAN 11 bits 500 kbps",
                    listOf("7E8"),
                    listOf("0C", "0D"),
                    listOf("02"),
                ),
            tests =
                listOf(
                    io.github.ricardosrizzatti.obdtelemetria.core.model.TestResult(TestId.T01, TestStatus.PASSED, 3200),
                ),
            throughput =
                listOf(
                    io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
                        .measured(Strategy.S2, 4, 9.8, 95, 160, 210, 0.0),
                ),
            rawLogFile = "2026-12-01_1000_raw.jsonl",
        )

    @Test
    fun `JSON follows Appendix E-2 and round trips`() {
        val json = report.toJson()
        listOf(
            """"schema": 1""",
            """"vinMasked": "9BG******P*******"""",
            """"writeType": "WITHOUT_RESPONSE"""",
            """"status": "PASSED"""",
        )
            .forEach { assertTrue(json.contains(it), it) }
        assertEquals(report, CommLabReport.fromJson(json))
    }

    @Test
    fun `markdown is in pt-BR with all sections`() {
        val md = MarkdownReport.render(report)
        listOf(
            "# Relatório do Comm Lab",
            "## Adaptador",
            "## Veículo",
            "## Testes",
            "## Taxa (T07)",
            "PASSOU",
            "Inicialização",
            "ATAT2",
            "9.80",
        )
            .forEach { assertTrue(md.contains(it), it) }
        assertTrue(MarkdownReport.render(report.copy(throughput = emptyList())).contains("Sem medições."))
    }
}

class ThroughputTest {
    @Test
    fun `nearest rank percentiles`() {
        val values = listOf(10L, 20, 30, 40, 50, 60, 70, 80, 90, 100)
        assertEquals(50, Percentiles.nearestRank(values, 50.0))
        assertEquals(100, Percentiles.nearestRank(values, 95.0))
        assertEquals(10, Percentiles.nearestRank(values, 0.0))
        assertEquals(0, Percentiles.nearestRank(emptyList(), 50.0))
    }

    @Test
    fun `meter computes rate and error`() {
        val meter = ThroughputMeter()
        repeat(19) { meter.record(100.milliseconds, success = true, values = 4) }
        meter.record(1000.milliseconds, success = false, values = 0)
        val row = meter.toRow(Strategy.S4, 4, 2.seconds)
        assertEquals(38.0, row.pidsPerSecond)
        assertEquals(0.05, row.errorRate)
        assertEquals(TestStatus.PASSED, row.status)
        assertEquals(1000, row.latencyMaxMs)
        assertEquals(100, row.latencyP50Ms)
        assertEquals(0.0, ThroughputMeter().pidsPerSecond(0.seconds))
    }
}
