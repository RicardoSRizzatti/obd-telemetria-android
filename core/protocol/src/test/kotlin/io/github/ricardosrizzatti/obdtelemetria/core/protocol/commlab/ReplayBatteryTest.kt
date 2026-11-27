package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.DefaultElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.MemoryRawLog
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ReplayTransport
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** AC-01-6: um log bruto gravado reproduz o terminal e a bateria em modo replay. */
class ReplayBatteryTest {
    private val context =
        ReportContext("0.1.0", 1, PhoneSection("Test", "JVM", "17", 0), TransportKind.REPLAY, "replay", "log", now = { "t" })

    private val config =
        BatteryConfig(
            preset = BatteryPreset.QUICK,
            tests = setOf(TestId.T01, TestId.T02, TestId.T03, TestId.T04, TestId.T05, TestId.T06),
            t07PerCombination = 1.seconds,
            t08Duration = 1.seconds,
        )

    @Test
    fun `battery recorded on one adapter replays with the same results`() =
        runTest {
            val log = MemoryRawLog()
            val fake = FakeTransport(backgroundScope, ElmScript.canCar(), latency = 10.milliseconds)
            fake.connect(1.seconds)
            val recordSession = DefaultElmSession(fake, backgroundScope, rawLog = log, timeSource = testScheduler.timeSource)
            val original =
                CommLabRunner(recordSession, config, BatteryInteraction.NonInteractive(), { false }, context, testScheduler.timeSource)
                    .run()
                    .toList()
                    .last() as BatteryEvent.Finished
            recordSession.dispose()

            // Grava e relê como JSONL, como no arquivo exportado.
            val jsonl = log.entries.joinToString("\n") { RawLogJsonl.encode(it) }
            val entries = RawLogJsonl.decodeAll(jsonl.lineSequence()).entries

            for (mode in ReplayTransport.Mode.entries) {
                val replay = ReplayTransport(entries, backgroundScope, mode)
                replay.connect(1.seconds)
                val session = DefaultElmSession(replay, backgroundScope, timeSource = testScheduler.timeSource)
                val replayed =
                    CommLabRunner(session, config, BatteryInteraction.NonInteractive(), { false }, context, testScheduler.timeSource)
                        .run()
                        .toList()
                        .last() as BatteryEvent.Finished
                assertEquals(original.report.tests.map { it.id to it.status }, replayed.report.tests.map { it.id to it.status }, "$mode")
                assertEquals(original.report.vehicle, replayed.report.vehicle, "$mode")
                assertEquals(TestStatus.PASSED, replayed.report.tests.single { it.id == TestId.T06 }.status)
                session.dispose()
            }
        }
}
