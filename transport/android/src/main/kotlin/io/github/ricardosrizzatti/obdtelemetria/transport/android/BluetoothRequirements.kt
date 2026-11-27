package io.github.ricardosrizzatti.obdtelemetria.transport.android

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat

/** Problemas que impedem varredura ou conexão Bluetooth (FR-01-09). */
enum class BluetoothIssue { NOT_SUPPORTED, MISSING_PERMISSION, BLUETOOTH_OFF, LOCATION_OFF }

/**
 * Permissões e estado do Bluetooth por versão do Android (§6.10, T-030):
 * - Android 12+ (API 31): `BLUETOOTH_SCAN` (sem localização) e `BLUETOOTH_CONNECT`.
 * - Android 11 e anteriores: `ACCESS_FINE_LOCATION` para varrer, e a localização do sistema ligada.
 */
object BluetoothRequirements {
    private const val ANDROID_12 = Build.VERSION_CODES.S

    // As constantes do Android 12 só são usadas quando sdk >= 31 (o Lint não enxerga o parâmetro).
    @SuppressLint("InlinedApi")
    fun scanPermissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdk >= ANDROID_12) {
            listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    @SuppressLint("InlinedApi")
    fun connectPermissions(sdk: Int = Build.VERSION.SDK_INT): List<String> =
        if (sdk >= ANDROID_12) listOf(Manifest.permission.BLUETOOTH_CONNECT) else emptyList()

    fun missing(
        context: Context,
        permissions: List<String>,
    ): List<String> = permissions.filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }

    fun adapter(context: Context): BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter

    /** Lista o que falta para varrer ([forScan]) ou só para conectar. Vazia = pronto. */
    fun issues(
        context: Context,
        forScan: Boolean,
        sdk: Int = Build.VERSION.SDK_INT,
    ): List<BluetoothIssue> {
        val adapter = adapter(context) ?: return listOf(BluetoothIssue.NOT_SUPPORTED)
        val result = mutableListOf<BluetoothIssue>()
        val permissions = if (forScan) scanPermissions(sdk) else connectPermissions(sdk)
        if (missing(context, permissions).isNotEmpty()) result += BluetoothIssue.MISSING_PERMISSION
        if (!adapter.isEnabled) result += BluetoothIssue.BLUETOOTH_OFF
        if (forScan && sdk < ANDROID_12 && !isLocationEnabled(context)) result += BluetoothIssue.LOCATION_OFF
        return result
    }

    private fun isLocationEnabled(context: Context): Boolean {
        val manager = context.getSystemService(LocationManager::class.java) ?: return false
        return LocationManagerCompat.isLocationEnabled(manager)
    }
}
