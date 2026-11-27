package io.github.ricardosrizzatti.obdtelemetria.transport.android

import android.content.Context
import com.juul.kable.AndroidPeripheral
import com.juul.kable.DiscoveredService
import com.juul.kable.GattStatusException
import com.juul.kable.Peripheral
import com.juul.kable.State
import com.juul.kable.characteristicOf
import com.juul.kable.indicate
import com.juul.kable.notify
import com.juul.kable.read
import com.juul.kable.write
import com.juul.kable.writeWithoutResponse
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BlePair
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BleUuids
import io.github.ricardosrizzatti.obdtelemetria.core.transport.DeviceClassifier
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattCharacteristic
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattPairSelector
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattProperty
import io.github.ricardosrizzatti.obdtelemetria.core.transport.GattService
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.PairSource
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TransportException
import io.github.ricardosrizzatti.obdtelemetria.core.transport.WriteType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import com.juul.kable.WriteType as KableWriteType

/**
 * Transporte BLE com Kable (§6.5.1): descobre serviços, escolhe o par escrita/notificação (Apêndice D,
 * heurística e sondagem `ATI` em até 2 s — FR-01-06/07), publica as notificações como chegam, fragmenta
 * a escrita em `MTU − 3` e tenta de novo após status 133 (até 2 vezes, 600 ms).
 *
 * [manualPair] substitui a escolha automática (troca manual no inspetor GATT).
 */
@OptIn(ExperimentalUuidApi::class)
class BleTransport(
    private val context: Context,
    val address: String,
    private val scope: CoroutineScope,
    private val manualPair: BlePair? = null,
    private val probeTimeout: Duration = 2.seconds,
) : ObdTransport {
    override val kind: TransportKind = TransportKind.BLE

    private val _state = MutableStateFlow<LinkState>(LinkState.Idle)
    override val state: StateFlow<LinkState> = _state.asStateFlow()

    private val _incoming = MutableSharedFlow<ByteArray>(extraBufferCapacity = BUFFERED_CHUNKS)
    override val incoming: SharedFlow<ByteArray> = _incoming.asSharedFlow()

    private val _services = MutableStateFlow<List<GattService>>(emptyList())

    /** Serviços e características descobertos (inspetor GATT, FR-01-10). */
    val services: StateFlow<List<GattService>> = _services.asStateFlow()

    private val _pair = MutableStateFlow<BlePair?>(null)

    /** Par em uso. */
    val pair: StateFlow<BlePair?> = _pair.asStateFlow()

    private val _mtu = MutableStateFlow<Int?>(null)
    val mtu: StateFlow<Int?> = _mtu.asStateFlow()

    @Volatile private var chunk = DEFAULT_CHUNK
    override val maxChunkSize: Int get() = chunk

    private var peripheral: Peripheral? = null
    private var jobs = emptyList<Job>()
    private var writeType = WriteType.WITHOUT_RESPONSE

    override suspend fun connect(timeout: Duration) {
        close()
        _state.value = LinkState.Connecting
        val issues = BluetoothRequirements.issues(context, forScan = false)
        when {
            BluetoothIssue.NOT_SUPPORTED in issues -> fail(LinkErrorKind.IO, "Bluetooth não suportado")
            BluetoothIssue.MISSING_PERMISSION in issues -> fail(LinkErrorKind.NO_PERMISSION, "sem permissão de Bluetooth")
            BluetoothIssue.BLUETOOTH_OFF in issues -> fail(LinkErrorKind.BLUETOOTH_OFF, "Bluetooth desligado")
        }
        val p =
            try {
                Peripheral(address.uppercase())
            } catch (e: IllegalStateException) {
                fail(LinkErrorKind.IO, e.message ?: "Bluetooth indisponível")
            }
        peripheral = p
        try {
            connectWithRetry(p, timeout)
            val discovered = p.services.first { it != null }.orEmpty()
            _services.value = discovered.map { it.toModel() }
            (p as? AndroidPeripheral)?.mtu?.value?.let { mtu ->
                _mtu.value = mtu
                chunk = (mtu - ATT_OVERHEAD).coerceAtLeast(DEFAULT_CHUNK)
            }
            val chosen = choosePair(p, _services.value) ?: fail(LinkErrorKind.NOT_ELM, "conectou, mas não respondeu como ELM327")
            _pair.value = chosen
            writeType = chosen.writeType
            jobs = listOf(forwardNotifications(p, chosen), watchDisconnect(p))
            _state.value =
                LinkState.Connected("BLE $address (${BleUuids.display(chosen.writeUuid)}/${BleUuids.display(chosen.notifyUuid)})")
        } catch (e: TransportException) {
            runCatching { p.disconnect() }
            throw e
        } catch (e: SecurityException) {
            runCatching { p.disconnect() }
            fail(LinkErrorKind.NO_PERMISSION, e.message ?: "sem permissão de Bluetooth")
        } catch (e: TimeoutCancellationException) {
            runCatching { p.disconnect() }
            fail(LinkErrorKind.OUT_OF_RANGE, "sem resposta em $timeout (fora de alcance ou desligado)")
        } catch (e: Exception) {
            runCatching { p.disconnect() }
            fail(LinkErrorKind.REFUSED, e.message ?: "conexão recusada")
        }
    }

    /** Status 133 do Android: nova tentativa após 600 ms, no máximo 2 vezes (§6.5.1). */
    private suspend fun connectWithRetry(
        p: Peripheral,
        timeout: Duration,
    ) {
        var attempt = 0
        while (true) {
            try {
                withTimeout(timeout) { p.connect() }
                return
            } catch (e: GattStatusException) {
                if (attempt >= MAX_RETRIES_133) throw e
                attempt++
                delay(RETRY_DELAY)
            }
        }
    }

    private suspend fun choosePair(
        p: Peripheral,
        services: List<GattService>,
    ): BlePair? {
        manualPair?.let { return it.copy(source = PairSource.MANUAL) }
        val candidates = GattPairSelector.candidates(services)
        if (candidates.size <= 1) return candidates.firstOrNull()
        return candidates.firstOrNull { probe(p, it) }
    }

    /** FR-01-07: envia `ATI\r` e aceita se a resposta contiver ELM, STN, OBD ou `>` em até 2 s. */
    private suspend fun probe(
        p: Peripheral,
        candidate: BlePair,
    ): Boolean {
        val reply = StringBuilder()
        val notify = characteristic(candidate.serviceUuid, candidate.notifyUuid)
        val write = characteristic(candidate.serviceUuid, candidate.writeUuid)
        return runCatching {
            withTimeoutOrNull(probeTimeout) {
                p
                    .observe(notify) {
                        p.write(write, PROBE, candidate.writeType.toKable())
                    }.first { bytes ->
                        reply.append(String(bytes, Charsets.ISO_8859_1))
                        DeviceClassifier.looksLikeElm(reply.toString())
                    }
                true
            } ?: false
        }.getOrDefault(false)
    }

    private fun forwardNotifications(
        p: Peripheral,
        chosen: BlePair,
    ): Job =
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            p.observe(characteristic(chosen.serviceUuid, chosen.notifyUuid)).collect { _incoming.emit(it) }
        }

    private fun watchDisconnect(p: Peripheral): Job =
        scope.launch {
            p.state.first { it is State.Disconnected }
            if (_state.value is LinkState.Connected) {
                _state.value = LinkState.Failed(LinkError(LinkErrorKind.IO, "BLE desconectado"))
            }
        }

    override suspend fun write(bytes: ByteArray) {
        val (p, chosen) = connectedPair()
        val target = characteristic(chosen.serviceUuid, chosen.writeUuid)
        try {
            p.write(target, bytes, writeType.toKable())
        } catch (e: Exception) {
            // Troca automática do tipo de escrita se houver erro (§6.5.1).
            if (writeType == WriteType.WITHOUT_RESPONSE) {
                writeType = WriteType.WITH_RESPONSE
                runCatching { p.write(target, bytes, KableWriteType.WithResponse) }
                    .onSuccess { return }
            }
            _state.value = LinkState.Failed(LinkError(LinkErrorKind.IO, e.message ?: "falha de escrita BLE"))
            throw TransportException(LinkErrorKind.IO, e.message ?: "falha de escrita BLE", e)
        }
    }

    private fun connectedPair(): Pair<Peripheral, BlePair> {
        val p = peripheral
        val chosen = _pair.value
        if (p == null || chosen == null) throw TransportException(LinkErrorKind.IO, "BLE não conectado")
        return p to chosen
    }

    override suspend fun close() {
        jobs.forEach { it.cancel() }
        jobs = emptyList()
        peripheral?.let { runCatching { it.disconnect() } }
        peripheral = null
        if (_state.value !is LinkState.Idle) _state.value = LinkState.Closed
    }

    private fun characteristic(
        service: String,
        characteristic: String,
    ) = characteristicOf(Uuid.parse(service.lowercase()), Uuid.parse(characteristic.lowercase()))

    private fun DiscoveredService.toModel(): GattService =
        GattService(
            uuid = BleUuids.expand(serviceUuid.toString()),
            characteristics =
                characteristics.map { c ->
                    val props = c.properties
                    GattCharacteristic(
                        uuid = BleUuids.expand(c.characteristicUuid.toString()),
                        properties =
                            buildSet {
                                if (props.read) add(GattProperty.READ)
                                if (props.write) add(GattProperty.WRITE)
                                if (props.writeWithoutResponse) add(GattProperty.WRITE_NO_RESPONSE)
                                if (props.notify) add(GattProperty.NOTIFY)
                                if (props.indicate) add(GattProperty.INDICATE)
                            },
                    )
                },
        )

    private fun WriteType.toKable() =
        when (this) {
            WriteType.WITH_RESPONSE -> KableWriteType.WithResponse
            WriteType.WITHOUT_RESPONSE -> KableWriteType.WithoutResponse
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
        /** 20 bytes até negociar o MTU (MTU padrão 23 − 3). */
        const val DEFAULT_CHUNK = 20
        const val ATT_OVERHEAD = 3
        const val MAX_RETRIES_133 = 2
        const val BUFFERED_CHUNKS = 256
        val RETRY_DELAY = 600.milliseconds
        val PROBE = "ATI\r".toByteArray(Charsets.ISO_8859_1)
    }
}
