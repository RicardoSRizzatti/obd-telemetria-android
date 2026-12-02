package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection

import android.content.Context
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab.PhoneSection
import io.github.ricardosrizzatti.obdtelemetria.core.transport.BlePair
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ObdTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogJsonl
import io.github.ricardosrizzatti.obdtelemetria.core.transport.ReplayTransport
import io.github.ricardosrizzatti.obdtelemetria.core.transport.TcpTransport
import io.github.ricardosrizzatti.obdtelemetria.transport.android.BleTransport
import io.github.ricardosrizzatti.obdtelemetria.transport.android.ClassicTransport
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.io.File

/** Onde e com o que o Comm Lab se conecta. */
sealed interface ConnectionTarget {
    val kind: TransportKind
    val label: String
    val address: String

    data class Tcp(
        val host: String,
        val port: Int,
    ) : ConnectionTarget {
        override val kind = TransportKind.TCP
        override val label get() = "TCP $host:$port"
        override val address get() = "$host:$port"
    }

    data class Ble(
        override val address: String,
        val name: String?,
        val pair: BlePair? = null,
    ) : ConnectionTarget {
        override val kind = TransportKind.BLE
        override val label get() = "BLE ${name ?: address}"
    }

    data class Classic(
        override val address: String,
        val name: String?,
    ) : ConnectionTarget {
        override val kind = TransportKind.CLASSIC
        override val label get() = "Clássico ${name ?: address}"
    }

    data class Replay(
        val file: File,
        val mode: ReplayTransport.Mode,
        val speed: ReplaySpeed = ReplaySpeed.ORIGINAL,
    ) : ConnectionTarget {
        override val kind = TransportKind.REPLAY
        override val label get() = "Replay ${mode.name.lowercase()} ${file.parentFile?.name ?: file.name}"
        override val address get() = file.name
    }
}

/** Velocidade do replay (FR-01-21): latência original ou acelerada; [latencyFactor] multiplica a gravada. */
enum class ReplaySpeed(
    val latencyFactor: Double,
) {
    ORIGINAL(1.0),
    FAST_10X(0.1),
}

/** Ambiente do app (injetável para testes): pastas, versão e celular (relatório E.2). */
data class CommLabEnvironment(
    /** `filesDir/commlab`: uma pasta por sessão com o log bruto e o relatório. */
    val baseDir: File,
    /** `cacheDir/export`: cópias (mascaradas) compartilhadas pelo FileProvider. */
    val exportDir: File,
    val appVersion: String,
    val appBuild: Int,
    val phone: PhoneSection,
    val now: () -> String,
    val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
)

/** Cria o transporte certo para cada alvo (P2: o resto do app só vê [ObdTransport]). */
fun interface TransportFactory {
    fun create(
        target: ConnectionTarget,
        scope: CoroutineScope,
    ): ObdTransport
}

class AndroidTransportFactory(
    private val context: Context,
) : TransportFactory {
    override fun create(
        target: ConnectionTarget,
        scope: CoroutineScope,
    ): ObdTransport =
        when (target) {
            is ConnectionTarget.Tcp -> {
                TcpTransport(target.host, target.port, scope)
            }

            is ConnectionTarget.Ble -> {
                BleTransport(context, target.address, scope, target.pair)
            }

            is ConnectionTarget.Classic -> {
                ClassicTransport(context, target.address, scope)
            }

            is ConnectionTarget.Replay -> {
                val entries = target.file.useLines { RawLogJsonl.decodeAll(it).entries }
                ReplayTransport(entries, scope, target.mode, target.speed.latencyFactor)
            }
        }
}
