package io.github.ricardosrizzatti.obdtelemetria.core.model

import kotlinx.serialization.Serializable

/**
 * Identificador textual de um canal (§6.4): `01.0C` (padrão SAE), `22.1310@7E0` (customizado, com
 * header) ou `APP.GPS_SPEED` (canal interno do app).
 */
@Serializable
@JvmInline
value class PidKey(
    val value: String,
) {
    val isAppChannel: Boolean get() = value.startsWith(APP_PREFIX)

    override fun toString(): String = value

    companion object {
        private const val APP_PREFIX = "APP."

        fun standard(
            service: Int,
            pid: Int,
        ): PidKey = PidKey("%02X.%02X".format(service, pid))

        fun custom(
            service: Int,
            pid: Int,
            header: String?,
        ): PidKey {
            val base = "%02X.%X".format(service, pid)
            return PidKey(if (header.isNullOrBlank()) base else "$base@${header.uppercase()}")
        }

        fun app(name: String): PidKey = PidKey(APP_PREFIX + name)
    }
}

/** Classe de prioridade de leitura (§6.7, Apêndice C). */
enum class PidClass { FAST, MEDIUM, SLOW, ON_CONNECT }
