package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ReplayTransport
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlin.time.Duration.Companion.milliseconds

/** FR-01-21: replay com a latência original ou acelerada. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReplaySpeedTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun latencyOf(speed: ReplaySpeed): kotlin.time.Duration {
        var latency = kotlin.time.Duration.ZERO
        runTest {
            val env =
                CommLabEnvironment(
                    baseDir = tmp.newFolder(),
                    exportDir = tmp.newFolder(),
                    appVersion = "0.1.0",
                    appBuild = 1,
                    phone = PhoneSection("Test", "JVM", "17", 0),
                    now = { "t" },
                    ioDispatcher = StandardTestDispatcher(testScheduler),
                )
            val log = tmp.newFile("raw-${speed.name}.jsonl")
            log.writeText(
                listOf(RawLogEntry.Tx(0, "ATI\r"), RawLogEntry.Rx(1000, "ELM327 v1.5\r\r>"))
                    .joinToString("\n") { RawLogJsonl.encode(it) },
            )
            val connection = CommLabConnection(env, AndroidTransportFactory(android.content.ContextWrapper(null)))
            assertTrue(connection.connect(ConnectionTarget.Replay(log, ReplayTransport.Mode.STRICT, speed)).isSuccess)
            val before = testScheduler.currentTime
            val response = requireNotNull(connection.execute("ATI"))
            assertEquals(ElmStatus.DATA, response.status)
            latency = (testScheduler.currentTime - before).milliseconds
            connection.disconnect()
        }
        return latency
    }

    @Test
    fun `original keeps the recorded latency and fast divides it by ten`() {
        assertEquals(1000.milliseconds, latencyOf(ReplaySpeed.ORIGINAL))
        assertEquals(100.milliseconds, latencyOf(ReplaySpeed.FAST_10X))
    }
}
