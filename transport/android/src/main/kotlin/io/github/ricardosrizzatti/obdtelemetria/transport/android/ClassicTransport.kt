package io.github.ricardosrizzatti.obdtelemetria.transport.android

import android.annotation.SuppressLint
import android.bluetooth.BluetoothSocket
import android.content.Context
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BleUuids
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration

/**
 * Bluetooth Clássico (SPP/RFCOMM, §6.5.2, FR-01-08): `cancelDiscovery()` antes, socket seguro e depois
 * inseguro, vigia que fecha o socket ao estourar o timeout, laço de leitura de 1 KB.
 */
class ClassicTransport(
    private val context: Context,
    val address: String,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : ObdTransport {
    override val kind: TransportKind = TransportKind.CLASSIC
    override val maxChunkSize: Int = Int.MAX_VALUE

    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = BUFFERED_CHUNKS)
    override val incoming: SharedFlow<ByteArray> = _incoming.asSharedFlow()

    @Volatile private var socket: BluetoothSocket? = null
    private var readJob: Job? = null

    @SuppressLint("MissingPermission")
    override suspend fun connect(timeout: Duration) {
        closeSocket()
        _state.value = LinkState.Connecting
        try {
            val issues = BluetoothRequirements.issues(context, forScan = false)
            when {
                BluetoothIssue.NOT_SUPPORTED in issues -> fail(LinkErrorKind.IO, "Bluetooth não suportado")
                BluetoothIssue.MISSING_PERMISSION in issues -> fail(LinkErrorKind.NO_PERMISSION, "sem permissão de Bluetooth")
                BluetoothIssue.BLUETOOTH_OFF in issues -> fail(LinkErrorKind.BLUETOOTH_OFF, "Bluetooth desligado")
            }
            val adapter = BluetoothRequirements.adapter(context) ?: fail(LinkErrorKind.IO, "Bluetooth não suportado")
            val device = adapter.getRemoteDevice(address)
            runCatching { adapter.cancelDiscovery() }
            val spp = UUID.fromString(BleUuids.SPP)
            val connected =
                openSocket(timeout) { device.createRfcommSocketToServiceRecord(spp) }
                    ?: openSocket(timeout) { device.createInsecureRfcommSocketToServiceRecord(spp) }
                    ?: fail(LinkErrorKind.OUT_OF_RANGE, "não conectou por RFCOMM (fora de alcance, desligado ou recusou)")
            socket = connected
            _state.value = LinkState.Connected("clássico $address")
            readJob = scope.launch(ioDispatcher) { readLoop(connected) }
        } catch (e: SecurityException) {
            fail(LinkErrorKind.NO_PERMISSION, e.message ?: "sem permissão de Bluetooth")
        }
    }

    /** Conecta com vigia de timeout; devolve `null` se falhar. */
    private suspend fun openSocket(
        timeout: Duration,
        create: () -> BluetoothSocket,
    ): BluetoothSocket? =
        withContext(ioDispatcher) {
            val s = runCatching(create).getOrNull() ?: return@withContext null
            val watchdog =
                scope.launch {
                    delay(timeout)
                    runCatching { s.close() }
                }
            try {
                s.connect()
                s
            } catch (e: IOException) {
                runCatching { s.close() }
                null
            } finally {
                watchdog.cancel()
            }
        }

    override suspend fun write(bytes: ByteArray) {
        val s = socket ?: throw TransportException(LinkErrorKind.IO, "Bluetooth Clássico não conectado")
        withContext(ioDispatcher) {
            try {
                s.outputStream.apply {
                    write(bytes)
                    flush()
                }
            } catch (e: IOException) {
                lose(s, e)
                throw TransportException(LinkError(LinkErrorKind.IO, e.message ?: "falha de escrita"), e)
            }
        }
    }

    override suspend fun close() {
        closeSocket()
        _state.value = LinkState.Closed
    }

    private suspend fun readLoop(s: BluetoothSocket) {
        val buffer = ByteArray(READ_BUFFER)
        try {
            val input = s.inputStream
            while (true) {
                val n = input.read(buffer)
                if (n < 0) {
                    lose(s, IOException("conexão encerrada pelo adaptador"))
                    return
                }
                if (n > 0) _incoming.emit(buffer.copyOf(n))
            }
        } catch (e: IOException) {
            lose(s, e)
        }
    }

    private fun lose(
        s: BluetoothSocket,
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

    private fun fail(
        kind: LinkErrorKind,
        message: String,
    ): Nothing {
        val error = LinkError(kind, message)
        _state.value = LinkState.Failed(error)
        throw TransportException(error)
    }

    private companion object {
        const val READ_BUFFER = 1024
        const val BUFFERED_CHUNKS = 256
    }
}
