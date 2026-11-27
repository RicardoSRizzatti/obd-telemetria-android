package io.github.ricardosrizzatti.obdtelemetria.core.transport

/** Propriedades de característica GATT relevantes para o inspetor (FR-01-10). */
enum class GattProperty { READ, WRITE, WRITE_NO_RESPONSE, NOTIFY, INDICATE }

/** Característica GATT em forma independente de biblioteca. UUID em maiúsculas, forma longa. */
data class GattCharacteristic(
    val uuid: String,
    val properties: Set<GattProperty>,
) {
    val canWrite: Boolean get() = GattProperty.WRITE in properties || GattProperty.WRITE_NO_RESPONSE in properties
    val canNotify: Boolean get() = GattProperty.NOTIFY in properties || GattProperty.INDICATE in properties
}

data class GattService(
    val uuid: String,
    val characteristics: List<GattCharacteristic>,
)

enum class WriteType { WITH_RESPONSE, WITHOUT_RESPONSE }

/** De onde veio a escolha do par escrita/notificação. */
enum class PairSource { KNOWN_PROFILE, HEURISTIC, MANUAL }

/** Par (característica de escrita, característica de notificação) usado para falar com o ELM327. */
data class BlePair(
    val serviceUuid: String,
    val writeUuid: String,
    val notifyUuid: String,
    val writeType: WriteType,
    val source: PairSource,
)

/** Conversões entre UUIDs curtos (`FFF0`) e a forma longa da base Bluetooth (Apêndice D). */
object BleUuids {
    private const val BASE_SUFFIX = "-0000-1000-8000-00805F9B34FB"
    private const val SHORT_PREFIX = "0000"
    private val SHORT = Regex("^[0-9A-F]{4}$")

    /** `FFF0` → `0000FFF0-0000-1000-8000-00805F9B34FB`; UUID longo volta em maiúsculas. */
    fun expand(uuid: String): String {
        val upper = uuid.trim().uppercase()
        return if (SHORT.matches(upper)) "$SHORT_PREFIX$upper$BASE_SUFFIX" else upper
    }

    /** Forma curta quando o UUID pertence à base Bluetooth; senão o próprio UUID em maiúsculas. */
    fun display(uuid: String): String {
        val long = expand(uuid)
        return if (long.startsWith(SHORT_PREFIX) && long.endsWith(BASE_SUFFIX)) long.substring(4, 8) else long
    }

    /** SPP do Bluetooth Clássico (FR-01-08). */
    const val SPP = "00001101-0000-1000-8000-00805F9B34FB"
}
