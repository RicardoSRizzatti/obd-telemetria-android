package io.github.ricardosrizzatti.obdtelemetria.transport.android

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.content.ContextCompat
import com.juul.kable.Scanner
import io.github.ricardosrizzatti.obdtelemetria.core.transport.DiscoveredDevice
import io.github.ricardosrizzatti.obdtelemetria.core.transport.Radio
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ScanThrottle
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** O Android limita inícios de varredura; a UI deve esperar [wait] (FR-01-04). */
class ScanThrottledException(
    val wait: Duration,
) : IllegalStateException("aguarde $wait para varrer de novo")

/** Varredura BLE com Kable: mostra todos os dispositivos e para sozinha após 15 s (§6.5.1, FR-01-01/04). */
class BleScanner(
    private val throttle: ScanThrottle = ScanThrottle(),
) {
    /** Emite cada anúncio recebido até [duration]; o chamador junta por endereço. */
    fun scan(duration: Duration = DEFAULT_DURATION): Flow<DiscoveredDevice> =
        flow {
            if (!throttle.tryStart()) throw ScanThrottledException(throttle.waitTime())
            val scanner = Scanner { }
            withTimeoutOrNull(duration) {
                scanner.advertisements
                    .map { ad ->
                        DiscoveredDevice(
                            name = ad.name ?: ad.peripheralName,
                            address = ad.identifier.uppercase(),
                            rssi = ad.rssi,
                            serviceUuids = ad.uuids.map { it.toString().uppercase() }.toSet(),
                            radios = setOf(Radio.BLE),
                            bonded = false,
                        )
                    }.collect { emit(it) }
            }
        }

    companion object {
        val DEFAULT_DURATION = 15.seconds
    }
}

/** Bluetooth Clássico: pareados, descoberta e pareamento do sistema (§6.5.2, FR-01-02). */
class ClassicScanner(
    private val context: Context,
) {
    /** Dispositivos já pareados (exige `BLUETOOTH_CONNECT` no Android 12+). */
    @SuppressLint("MissingPermission")
    fun bonded(): List<DiscoveredDevice> {
        val adapter = BluetoothRequirements.adapter(context) ?: return emptyList()
        return adapter.bondedDevices.orEmpty().map { it.toDiscovered(bonded = true) }
    }

    /** Descoberta clássica (exige `BLUETOOTH_SCAN` no 12+ ou localização no 11-). Termina sozinha. */
    @SuppressLint("MissingPermission")
    fun discover(): Flow<DiscoveredDevice> =
        callbackFlow {
            val adapter = BluetoothRequirements.adapter(context)
            if (adapter == null) {
                close()
                return@callbackFlow
            }
            val receiver =
                object : BroadcastReceiver() {
                    override fun onReceive(
                        ctx: Context,
                        intent: Intent,
                    ) {
                        when (intent.action) {
                            BluetoothDevice.ACTION_FOUND -> {
                                val device = intent.device() ?: return
                                val rssi = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE).toInt()
                                trySend(
                                    device.toDiscovered(
                                        bonded = device.bondState == BluetoothDevice.BOND_BONDED,
                                        rssi = rssi.takeIf { it != Short.MIN_VALUE.toInt() },
                                    ),
                                )
                            }

                            android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                                close()
                            }
                        }
                    }
                }
            val filter =
                IntentFilter().apply {
                    addAction(BluetoothDevice.ACTION_FOUND)
                    addAction(android.bluetooth.BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
                }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
            adapter.startDiscovery()
            awaitClose {
                runCatching { adapter.cancelDiscovery() }
                context.unregisterReceiver(receiver)
            }
        }

    /** Abre o pareamento do sistema para o endereço (o usuário digita o PIN, comum `1234` ou `0000`). */
    @SuppressLint("MissingPermission")
    fun requestPairing(address: String): Boolean {
        val adapter = BluetoothRequirements.adapter(context) ?: return false
        return runCatching { adapter.getRemoteDevice(address).createBond() }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    private fun BluetoothDevice.toDiscovered(
        bonded: Boolean,
        rssi: Int? = null,
    ) = DiscoveredDevice(
        name = runCatching { name }.getOrNull(),
        address = address.uppercase(),
        rssi = rssi,
        serviceUuids = emptySet(),
        radios = setOf(Radio.CLASSIC),
        bonded = bonded,
    )

    private fun Intent.device(): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
        }
}
