package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.time.Duration

/**
 * Transporte TCP (§6.5.3) para o ELM327-emulator e, no futuro, adaptadores Wi-Fi. `TCP_NODELAY`
 * ligado, laço de leitura com buffer de 1 KB em [ioDispatcher]. Pode reconectar depois de uma queda.
 */
class TcpTransport(
    val host: String,
    val port: Int,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ObdTransport {
    override val kind: TransportKind = TransportKind.TCP
    override val maxChunkSize: Int = Int.MAX_VALUE

    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = BUFFERED_CHUNKS)
    override val incoming: SharedFlow<ByteArray> = _incoming.asSharedFlow()

    @Volatile private var socket: Socket? = null
    private var readJob: Job? = null

    override suspend fun connect(timeout: Duration) {
        closeSocket()
        _state.value = LinkState.Connecting
        val connected =
            withContext(ioDispatcher) {
                val s = Socket()
                try {
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(host, port), timeout.inWholeMilliseconds.toInt())
                    s
                } catch (e: IOException) {
                    runCatching { s.close() }
                    val error = LinkError(classify(e), "$host:$port — ${e.message ?: e.javaClass.simpleName}")
                    _state.value = LinkState.Failed(error)
                    throw TransportException(error, e)
                }
            }
        socket = connected
        _state.value = LinkState.Connected("tcp $host:$port")
        readJob = scope.launch(ioDispatcher) { readLoop(connected) }
    }

    override suspend fun write(bytes: ByteArray) {
        val s = socket ?: throw TransportException(LinkErrorKind.IO, "TCP não conectado")
        withContext(ioDispatcher) {
            try {
                s.getOutputStream().apply {
                    write(bytes)
                    flush()
                }
            } catch (e: IOException) {
                fail(s, e)
                throw TransportException(LinkError(LinkErrorKind.IO, e.message ?: "falha de escrita"), e)
            }
        }
    }

    override suspend fun close() {
        closeSocket()
        _state.value = LinkState.Closed
    }

    private suspend fun readLoop(s: Socket) {
        val buffer = ByteArray(READ_BUFFER)
        try {
            val input = s.getInputStream()
            while (true) {
                val n = input.read(buffer)
                if (n < 0) {
                    fail(s, IOException("conexão encerrada pelo adaptador"))
                    return
                }
                if (n > 0) _incoming.emit(buffer.copyOf(n))
            }
        } catch (e: IOException) {
            fail(s, e)
        }
    }

    /** Marca a queda só se o socket ainda é o atual (um `close()` explícito não vira falha). */
    private fun fail(
        s: Socket,
        e: IOException,
    ) {
        if (socket !== s) return
        socket = null
        runCatching { s.close() }
        _state.value = LinkState.Failed(LinkError(LinkErrorKind.IO, e.message ?: "link perdido"))
    }

    private fun closeSocket() {
        val s = socket
        socket = null
        readJob?.cancel()
        readJob = null
        runCatching { s?.close() }
    }

    companion object {
        private const val READ_BUFFER = 1024
        private const val BUFFERED_CHUNKS = 256

        /** Classifica a exceção de conexão (FR-01-09). */
        fun classify(e: IOException): LinkErrorKind =
            when (e) {
                is ConnectException -> LinkErrorKind.REFUSED
                is SocketTimeoutException -> LinkErrorKind.TIMEOUT
                is NoRouteToHostException -> LinkErrorKind.OUT_OF_RANGE
                is UnknownHostException -> LinkErrorKind.OUT_OF_RANGE
                else -> LinkErrorKind.IO
            }
    }
}
