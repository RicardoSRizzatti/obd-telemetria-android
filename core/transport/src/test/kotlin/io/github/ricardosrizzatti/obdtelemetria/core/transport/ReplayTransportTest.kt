package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class ReplayTransportTest {
    private val log =
        listOf(
            RawLogEntry.Meta(app = "0.1.0", phone = "p", android = "13", transport = "TCP", adapter = "emu", startedAt = "s"),
            RawLogEntry.Tx(0, "ATZ\r"),
            RawLogEntry.Rx(800, "ATZ\r\r\rELM327 v1.5\r\r>"),
            RawLogEntry.Event(801, "STATE", "CONFIGURING"),
            RawLogEntry.Tx(900, "0100\r"),
            RawLogEntry.Rx(950, "41 00 BE 3F "),
            RawLogEntry.Rx(960, "A8 13 \r\r>"),
            RawLogEntry.Tx(1000, "010D\r"),
            RawLogEntry.Rx(1040, "41 0D 00 \r\r>"),
            RawLogEntry.Tx(1100, "010D\r"),
            RawLogEntry.Rx(1140, "41 0D 05 \r\r>"),
        )

    private suspend fun TestScope.ask(
        transport: ReplayTransport,
        command: String,
    ): String {
        val reply =
            async(start = CoroutineStart.UNDISPATCHED) {
                val text = StringBuilder()
                transport.incoming.first { chunk ->
                    text.append(String(chunk, Charsets.ISO_8859_1))
                    text.contains('>')
                }
                text.toString()
            }
        transport.write("$command\r".toByteArray())
        return reply.await()
    }

    @Test
    fun `exchanges are rebuilt from the log`() {
        val exchanges = ReplayTransport.exchanges(log)
        assertEquals(listOf("ATZ", "0100", "010D", "010D"), exchanges.map { it.command })
        assertEquals("41 00 BE 3F A8 13 \r\r>", exchanges[1].response)
        assertEquals(60, exchanges[1].latencyMs)
    }

    @Test
    fun `strict mode replays in order with the original latency (AC-01-6)`() =
        runTest {
            val transport = ReplayTransport(log, backgroundScope, ReplayTransport.Mode.STRICT)
            assertEquals(TransportKind.REPLAY, transport.kind)
            transport.connect(1.seconds)
            assertIs<LinkState.Connected>(transport.state.value)
            assertTrue(ask(transport, "ATZ").contains("ELM327 v1.5"))
            assertEquals(800L, testScheduler.currentTime)
            assertEquals("41 00 BE 3F A8 13 \r\r>", ask(transport, "0100"))
            assertEquals("41 0D 00 \r\r>", ask(transport, "010d"))
        }

    @Test
    fun `strict mode fails the link when the command diverges`() =
        runTest {
            val transport = ReplayTransport(log, backgroundScope, ReplayTransport.Mode.STRICT)
            transport.connect(1.seconds)
            transport.write("ATI\r".toByteArray())
            val failed = assertIs<LinkState.Failed>(transport.state.value)
            assertTrue(failed.error.message.contains("ATZ"))
        }

    @Test
    fun `dictionary mode rotates recorded answers and has ELM-like defaults`() =
        runTest {
            val transport = ReplayTransport(log, backgroundScope, ReplayTransport.Mode.DICTIONARY, latencyFactor = 0.0)
            transport.connect(1.seconds)
            assertEquals("41 0D 00 \r\r>", ask(transport, "010D"))
            assertEquals("41 0D 05 \r\r>", ask(transport, "010D"))
            assertEquals("41 0D 00 \r\r>", ask(transport, "010D"))
            assertEquals("NO DATA\r\r>", ask(transport, "0902"))
            assertEquals("?\r\r>", ask(transport, "ATPC"))
            transport.close()
            assertEquals(LinkState.Closed, transport.state.value)
        }

    @Test
    fun `loads a JSONL file`() {
        val text = log.joinToString("\n") { RawLogJsonl.encode(it) }
        val exchanges = ReplayTransport.exchanges(RawLogJsonl.decodeAll(text.lineSequence()).entries)
        assertEquals(4, exchanges.size)
    }
}
