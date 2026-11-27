package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.DenyCode
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.log.MemoryRawLog
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeDevice
import io.github.ricardosrizzatti.obdtelemetria.core.testing.FakeTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class DefaultElmSessionTest {
    private class Rig(
        val fake: FakeTransport,
        val session: DefaultElmSession,
        val log: MemoryRawLog,
    )

    private suspend fun TestScope.rig(
        device: FakeDevice = ElmScript.canCar(),
        maxChunkSize: Int = Int.MAX_VALUE,
        connect: Boolean = true,
    ): Rig {
        val fake = FakeTransport(backgroundScope, device, maxChunkSize = maxChunkSize)
        if (connect) fake.connect(1.seconds)
        val log = MemoryRawLog()
        val session = DefaultElmSession(fake, backgroundScope, rawLog = log, timeSource = testScheduler.timeSource)
        return Rig(fake, session, log)
    }

    @Test
    fun `execute returns normalized lines and logs TX and RX`() =
        runTest {
            val r = rig()
            val response = r.session.execute("010C")
            assertEquals(ElmStatus.DATA, response.status)
            assertEquals(listOf("410C1AF8"), response.lines)
            assertTrue(r.log.entries.any { it is RawLogEntry.Tx && it.data == "010C\r" })
            assertTrue(r.log.entries.any { it is RawLogEntry.Rx })
        }

    @Test
    fun `blocked command is not transmitted (AC-01-4)`() =
        runTest {
            val r = rig()
            val response = r.session.execute("04")
            assertEquals(ElmStatus.BLOCKED, response.status)
            assertEquals(DenyCode.CLEAR_DTC, response.denied?.code)
            assertTrue(r.fake.writes.isEmpty())
            assertTrue(r.log.entries.none { it is RawLogEntry.Tx })
            assertTrue(r.log.entries.any { it is RawLogEntry.Event && it.event == "BLOCKED" })
        }

    @Test
    fun `hidden second command is blocked as a whole`() =
        runTest {
            val r = rig()
            assertEquals(ElmStatus.BLOCKED, r.session.execute("0100\r04").status)
            assertTrue(r.fake.writes.isEmpty())
        }

    @Test
    fun `concurrent callers are serialized and never cause STOPPED (FR-01-13)`() =
        runTest {
            val r = rig()
            r.fake.latency = 100.milliseconds
            val commands = listOf("010C", "010D", "0105", "0111", "010B")
            val responses = commands.map { cmd -> async { r.session.execute(cmd) } }.awaitAll()
            assertEquals(0, r.fake.stoppedCount)
            responses.zip(commands).forEach { (response, cmd) ->
                assertEquals(cmd, response.command)
                assertEquals(ElmStatus.DATA, response.status)
                assertTrue(response.lines.single().startsWith("41" + cmd.substring(2)), response.toString())
            }
        }

    @Test
    fun `timeout sends CR, resynchronizes and the next command works (R6)`() =
        runTest {
            val r = rig()
            r.fake.dropResponse = { it == "0101" }
            val timedOut = r.session.execute("0101")
            assertEquals(ElmStatus.TIMEOUT, timedOut.status)
            assertEquals(listOf("0101", ""), r.fake.commands)
            assertTrue(r.log.entries.any { it is RawLogEntry.Event && it.event == "TIMEOUT_RESYNC" })
            val next = r.session.execute("010C")
            assertEquals(ElmStatus.DATA, next.status)
            assertEquals(listOf("410C1AF8"), next.lines)
        }

    @Test
    fun `late response inside the grace period is accepted`() =
        runTest {
            val r = rig()
            r.fake.latency = 1200.milliseconds
            val response = r.session.execute("010C", timeout = 1.seconds)
            assertEquals(ElmStatus.DATA, response.status)
            assertEquals(1200.milliseconds, response.latency)
        }

    @Test
    fun `silent adapter after resync puts the session in ERROR`() =
        runTest {
            val r = rig(device = { null })
            val response = r.session.execute("ATI")
            assertEquals(ElmStatus.TIMEOUT, response.status)
            assertEquals(SessionState.ERROR, r.session.state.value)
        }

    @Test
    fun `link lost while waiting returns LINK_LOST within one second (AC-01-5)`() =
        runTest {
            val r = rig()
            r.fake.latency = 5.seconds
            val pending = async { r.session.execute("010C", timeout = 10.seconds) }
            advanceTimeBy(100.milliseconds)
            r.fake.dropLink()
            val response = pending.await()
            assertEquals(ElmStatus.LINK_LOST, response.status)
            assertTrue(testScheduler.currentTime < 1000, "took ${testScheduler.currentTime} ms")
            assertEquals(SessionState.DISCONNECTED, r.session.state.value)
            val writesBefore = r.fake.writes.size
            assertEquals(ElmStatus.LINK_LOST, r.session.execute("010D").status)
            assertEquals(writesBefore, r.fake.writes.size)
        }

    @Test
    fun `reconnecting the transport brings the session back to LINK_UP`() =
        runTest {
            val r = rig()
            r.fake.dropLink()
            runCurrent()
            assertEquals(SessionState.DISCONNECTED, r.session.state.value)
            r.fake.restoreLink()
            r.fake.connect(1.seconds)
            runCurrent()
            assertEquals(SessionState.LINK_UP, r.session.state.value)
            assertEquals(ElmStatus.DATA, r.session.execute("010C").status)
        }

    @Test
    fun `write on a closed link returns LINK_LOST`() =
        runTest {
            val r = rig(connect = false)
            assertEquals(ElmStatus.LINK_LOST, r.session.execute("ATI").status)
        }

    @Test
    fun `STOPPED is recorded as our violation`() =
        runTest {
            val r = rig(device = { "STOPPED\r\r>" })
            assertEquals(ElmStatus.STOPPED, r.session.execute("010C").status)
            assertTrue(r.log.entries.any { it is RawLogEntry.Event && it.event == "STOPPED_VIOLATION" })
        }

    @Test
    fun `unexpected banner means the adapter restarted`() =
        runTest {
            val r = rig(device = { "\r\rELM327 v1.5\r\r>" })
            assertEquals(ElmStatus.ADAPTER_RESET, r.session.execute("010C").status)
            assertEquals(SessionState.RESETTING, r.session.state.value)
        }

    @Test
    fun `unsolicited frames are drained and logged before the next command`() =
        runTest {
            val r = rig()
            r.fake.inject("BUFFER FULL\r\r>")
            runCurrent()
            val response = r.session.execute("010C")
            assertEquals(listOf("410C1AF8"), response.lines)
            assertTrue(r.log.entries.any { it is RawLogEntry.Event && it.event == "UNSOLICITED" })
        }

    @Test
    fun `writes are split by the transport chunk size`() =
        runTest {
            val r = rig(maxChunkSize = 4)
            r.session.execute("010C0D")
            assertTrue(r.fake.writes.all { it.size <= 4 })
            assertEquals("010C0D\r", r.fake.writes.joinToString("") { String(it, Charsets.ISO_8859_1) })
        }

    @Test
    fun `byte by byte delivery with garbage gives the same response`() =
        runTest {
            val r = rig()
            r.fake.maxFragment = 1
            r.fake.garbagePrefix = "\u0000\u0000"
            val response = r.session.execute("010C")
            assertEquals(ElmStatus.DATA, response.status)
            assertEquals(listOf("410C1AF8"), response.lines)
        }

    @Test
    fun `responses are published to observers`() =
        runTest {
            val r = rig()
            val seen = mutableListOf<ElmResponse>()
            val job = backgroundScope.async { r.session.responses.collect { seen += it } }
            runCurrent()
            r.session.execute("010D")
            runCurrent()
            assertEquals("010D", seen.single().command)
            job.cancel()
        }

    @Test
    fun `app overhead per command stays below 5 ms (NFR-02)`() =
        runTest {
            val r = rig()
            repeat(50) { r.session.execute("010C") } // aquecimento
            val n = 500
            val start = System.nanoTime()
            repeat(n) { r.session.execute("010C") }
            val perCommandMs = (System.nanoTime() - start) / 1_000_000.0 / n
            assertTrue(perCommandMs < 5.0, "overhead $perCommandMs ms per command")
        }
}
