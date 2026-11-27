package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.testing.ElmScript
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** Teste de integração com um "adaptador" TCP local que responde como o [ElmScript]. */
class TcpTransportTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @AfterTest
    fun tearDown() = scope.cancel()

    /** Servidor de uma conexão: lê comandos até `\r` e responde pelo script. */
    private fun elmServer(onClient: (Socket) -> Unit = ::serveElm): ServerSocket {
        val server = ServerSocket(0)
        thread(isDaemon = true) {
            runCatching { server.accept().use(onClient) }
        }
        return server
    }

    private fun serveElm(socket: Socket) {
        val script = ElmScript.canCar()
        val input = socket.getInputStream()
        val output = socket.getOutputStream()
        val command = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return
            if (b == '\r'.code) {
                output.write(script.respond(command.toString()).toByteArray(Charsets.ISO_8859_1))
                output.flush()
                command.clear()
            } else {
                command.append(b.toChar())
            }
        }
    }

    private suspend fun TcpTransport.readUntilPrompt(): String {
        val text = StringBuilder()
        incoming.first { chunk ->
            text.append(String(chunk, Charsets.ISO_8859_1))
            text.contains('>')
        }
        return text.toString()
    }

    @Test
    fun `connects, writes and receives raw chunks`() =
        runBlocking {
            elmServer().use { server ->
                val transport = TcpTransport("127.0.0.1", server.localPort, scope)
                assertEquals(TransportKind.TCP, transport.kind)
                withTimeout(5.seconds) {
                    transport.connect(2.seconds)
                    assertIs<LinkState.Connected>(transport.state.value)
                    val reply =
                        async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { transport.readUntilPrompt() }
                    transport.write("ATI\r".toByteArray())
                    assertTrue(reply.await().contains("ELM327 v1.5"))
                }
                transport.close()
                assertEquals(LinkState.Closed, transport.state.value)
            }
        }

    @Test
    fun `refused connection is classified (FR-01-09)`() =
        runBlocking {
            val port = ServerSocket(0).use { it.localPort }
            val transport = TcpTransport("127.0.0.1", port, scope)
            val e = assertFailsWith<TransportException> { transport.connect(2.seconds) }
            assertEquals(LinkErrorKind.REFUSED, e.error.kind)
            assertIs<LinkState.Failed>(transport.state.value)
        }

    @Test
    fun `peer closing the socket fails the link and writes throw`() =
        runBlocking {
            elmServer { it.close() }.use { server ->
                val transport = TcpTransport("127.0.0.1", server.localPort, scope)
                transport.connect(2.seconds)
                withTimeout(5.seconds) { transport.state.first { it is LinkState.Failed } }
                assertFailsWith<TransportException> { transport.write("ATI\r".toByteArray()) }
            }
        }

    @Test
    fun `can reconnect after the link drops`() =
        runBlocking {
            val server = ServerSocket(0)
            thread(isDaemon = true) {
                runCatching { server.accept().close() }
                runCatching { server.accept().use(::serveElm) }
            }
            server.use {
                val transport = TcpTransport("127.0.0.1", server.localPort, scope)
                transport.connect(2.seconds)
                withTimeout(5.seconds) { transport.state.first { it is LinkState.Failed } }
                transport.connect(2.seconds)
                withTimeout(5.seconds) {
                    val reply =
                        async(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) { transport.readUntilPrompt() }
                    transport.write("ATRV\r".toByteArray())
                    assertTrue(reply.await().contains("12.6V"))
                }
                transport.close()
            }
        }

    @Test
    fun `exceptions map to link error kinds`() {
        assertEquals(LinkErrorKind.REFUSED, TcpTransport.classify(java.net.ConnectException("refused")))
        assertEquals(LinkErrorKind.TIMEOUT, TcpTransport.classify(java.net.SocketTimeoutException("t")))
        assertEquals(LinkErrorKind.OUT_OF_RANGE, TcpTransport.classify(java.net.NoRouteToHostException("n")))
        assertEquals(LinkErrorKind.IO, TcpTransport.classify(java.io.IOException("x")))
    }
}
