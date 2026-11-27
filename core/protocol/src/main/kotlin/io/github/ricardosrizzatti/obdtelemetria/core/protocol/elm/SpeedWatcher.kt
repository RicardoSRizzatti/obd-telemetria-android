package io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm

import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Segurança do motorista (constituição P6): acompanha a velocidade do veículo (PID `0D`) em todo
 * tráfego da sessão e trava terminal e bateria acima de [LOCK_THRESHOLD_KMH]. Quem decodifica valores
 * por outro caminho (ex.: multi-PID na bateria) informa por [report].
 */
class SpeedWatcher(
    responses: Flow<ElmResponse>,
    scope: CoroutineScope,
) {
    private val _speedKmh = MutableStateFlow<Int?>(null)

    /** Última velocidade conhecida, em km/h; `null` enquanto o veículo não informou. */
    val speedKmh: StateFlow<Int?> = _speedKmh.asStateFlow()

    private val _locked = MutableStateFlow(false)

    /** `true` quando a última velocidade conhecida passa de 5 km/h. */
    val locked: StateFlow<Boolean> = _locked.asStateFlow()

    init {
        scope.launch {
            responses.collect { response -> parseSpeed(response)?.let(::report) }
        }
    }

    fun report(speedKmh: Int) {
        _speedKmh.value = speedKmh
        _locked.value = speedKmh > LOCK_THRESHOLD_KMH
    }

    companion object {
        const val LOCK_THRESHOLD_KMH = 5
        private val SPEED = Regex("410D([0-9A-F]{2})")

        /** Velocidade de uma resposta a `010D` (com ou sem header e dígito de respostas). */
        fun parseSpeed(response: ElmResponse): Int? {
            if (response.status != ElmStatus.DATA) return null
            if (!response.command.startsWith("010D")) return null
            return response.lines.firstNotNullOfOrNull { SPEED.find(it)?.groupValues?.get(1)?.toInt(16) }
        }
    }
}
