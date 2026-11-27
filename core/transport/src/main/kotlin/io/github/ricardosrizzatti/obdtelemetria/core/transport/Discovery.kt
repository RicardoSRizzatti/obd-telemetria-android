package io.github.ricardosrizzatti.obdtelemetria.core.transport

import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** Rádio em que um dispositivo apareceu. */
enum class Radio { BLE, CLASSIC }

/** Dispositivo encontrado na varredura (data-model.md `DiscoveredDevice`). */
data class DiscoveredDevice(
    val name: String?,
    val address: String,
    val rssi: Int?,
    val serviceUuids: Set<String>,
    val radios: Set<Radio>,
    val bonded: Boolean,
    val obdCandidate: Boolean = DeviceClassifier.isObdCandidate(name, serviceUuids),
) {
    /** Apareceu por BLE e por Bluetooth Clássico (FR-01-05). */
    val isDual: Boolean get() = radios.size > 1
}

/** Regras de descoberta (FR-01-01, FR-01-05, FR-01-07). */
object DeviceClassifier {
    /** Trechos de nome que indicam adaptador OBD (sem diferenciar maiúsculas). */
    val NAME_TOKENS = listOf("OBD", "ELM", "V-LINK", "VLINK", "VGATE", "OBDLINK", "VEEPEAK", "ICAR", "KONNWEI")

    private val ELM_REPLY_TOKENS = listOf("ELM", "STN", "OBD")

    fun isObdCandidate(
        name: String?,
        serviceUuids: Collection<String>,
    ): Boolean {
        val upper = name?.uppercase().orEmpty()
        val byName = NAME_TOKENS.any { upper.contains(it) }
        val byService = serviceUuids.any { BleUuids.expand(it) in KnownBleProfiles.serviceUuids }
        return byName || byService
    }

    /**
     * Junta as listas BLE e Clássica; o mesmo endereço nas duas vira um item "dual". Adaptadores que usam
     * endereços diferentes em cada rádio aparecem separados (a confirmar no campo, §7.4).
     */
    fun merge(
        ble: List<DiscoveredDevice>,
        classic: List<DiscoveredDevice>,
    ): List<DiscoveredDevice> {
        val byAddress = linkedMapOf<String, DiscoveredDevice>()
        (ble + classic).forEach { device ->
            val key = device.address.uppercase()
            val existing = byAddress[key]
            byAddress[key] =
                if (existing == null) {
                    device
                } else {
                    val services = existing.serviceUuids + device.serviceUuids
                    val name = existing.name ?: device.name
                    existing.copy(
                        name = name,
                        rssi = existing.rssi ?: device.rssi,
                        serviceUuids = services,
                        radios = existing.radios + device.radios,
                        bonded = existing.bonded || device.bonded,
                        obdCandidate = existing.obdCandidate || device.obdCandidate,
                    )
                }
        }
        return byAddress.values.toList()
    }

    /** Resposta à sondagem `ATI` (FR-01-07): contém `ELM`, `STN`, `OBD` ou o prompt. */
    fun looksLikeElm(reply: String): Boolean {
        val upper = reply.uppercase()
        return upper.contains('>') || ELM_REPLY_TOKENS.any { upper.contains(it) }
    }
}

/** Limite do Android: no máximo [maxStarts] inícios de varredura BLE a cada [window] (FR-01-04). */
class ScanThrottle(
    private val maxStarts: Int = 5,
    private val window: Duration = 30.seconds,
    private val clockMs: () -> Long = System::currentTimeMillis,
) {
    private val starts = ArrayDeque<Long>()

    @Synchronized
    fun tryStart(): Boolean {
        prune()
        if (starts.size >= maxStarts) return false
        starts.addLast(clockMs())
        return true
    }

    /** Quanto falta para a próxima varredura ser permitida. */
    @Synchronized
    fun waitTime(): Duration {
        prune()
        if (starts.size < maxStarts) return Duration.ZERO
        return (starts.first() + window.inWholeMilliseconds - clockMs()).coerceAtLeast(0).milliseconds
    }

    private fun prune() {
        val limit = clockMs() - window.inWholeMilliseconds
        while (starts.isNotEmpty() && starts.first() <= limit) starts.removeFirst()
    }
}

/** Grau de confiança de um perfil do Apêndice D. */
enum class ProfileConfidence { REPORTED, ROLES_TO_CONFIRM, UNVERIFIED }

data class KnownBleProfile(
    val serviceUuid: String,
    val writeUuid: String,
    val notifyUuid: String,
    val confidence: ProfileConfidence,
)

/** Perfis BLE conhecidos — exatamente a tabela do Apêndice D, sem acréscimos. */
object KnownBleProfiles {
    val all: List<KnownBleProfile> =
        listOf(
            KnownBleProfile(BleUuids.expand("FFF0"), BleUuids.expand("FFF2"), BleUuids.expand("FFF1"), ProfileConfidence.REPORTED),
            KnownBleProfile(BleUuids.expand("FFE0"), BleUuids.expand("FFE1"), BleUuids.expand("FFE1"), ProfileConfidence.REPORTED),
            KnownBleProfile(
                BleUuids.expand("18F0"),
                BleUuids.expand("2AF1"),
                BleUuids.expand("2AF0"),
                ProfileConfidence.ROLES_TO_CONFIRM,
            ),
            KnownBleProfile(
                BleUuids.expand("E7810A71-73AE-499D-8C15-FAA9AEF0C3F2"),
                BleUuids.expand("BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F"),
                BleUuids.expand("BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F"),
                ProfileConfidence.UNVERIFIED,
            ),
        )

    val serviceUuids: Set<String> = all.map { it.serviceUuid }.toSet()
}

/** Escolha do par escrita/notificação (§6.5.1, passos 1 e 2; a sondagem fica no transporte). */
object GattPairSelector {
    private val STANDARD_SERVICES = setOf("1800", "1801", "180A", "180F").map(BleUuids::expand).toSet()

    fun candidates(services: List<GattService>): List<BlePair> {
        val result =
            KnownBleProfiles.all
                .mapNotNull { profile ->
                    val service = services.firstOrNull { BleUuids.expand(it.uuid) == profile.serviceUuid }
                    val write = service?.characteristic(profile.writeUuid)?.takeIf { it.canWrite }
                    val notifies = service?.characteristic(profile.notifyUuid)?.canNotify == true
                    if (service != null && write != null && notifies) {
                        pair(service, write, profile.notifyUuid, PairSource.KNOWN_PROFILE)
                    } else {
                        null
                    }
                }.toMutableList()
        val custom = services.filter { BleUuids.expand(it.uuid) !in STANDARD_SERVICES }
        for (service in custom) {
            service.characteristics.filter { it.canWrite && it.canNotify }.forEach {
                result += pair(service, it, it.uuid, PairSource.HEURISTIC)
            }
        }
        for (service in custom) {
            val notifiers = service.characteristics.filter { it.canNotify }
            val writers = service.characteristics.filter { it.canWrite }
            for (write in writers) {
                for (notify in notifiers) {
                    if (write.uuid != notify.uuid) result += pair(service, write, notify.uuid, PairSource.HEURISTIC)
                }
            }
        }
        return result.distinctBy { Triple(it.serviceUuid, it.writeUuid, it.notifyUuid) }
    }

    private fun GattService.characteristic(uuid: String) = characteristics.firstOrNull { BleUuids.expand(it.uuid) == uuid }

    private fun pair(
        service: GattService,
        write: GattCharacteristic,
        notifyUuid: String,
        source: PairSource,
    ) = BlePair(
        serviceUuid = BleUuids.expand(service.uuid),
        writeUuid = BleUuids.expand(write.uuid),
        notifyUuid = BleUuids.expand(notifyUuid),
        writeType = if (GattProperty.WRITE_NO_RESPONSE in write.properties) WriteType.WITHOUT_RESPONSE else WriteType.WITH_RESPONSE,
        source = source,
    )
}
