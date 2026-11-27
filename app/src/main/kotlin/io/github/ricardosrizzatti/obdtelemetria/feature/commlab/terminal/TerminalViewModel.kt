package io.github.ricardosrizzatti.obdtelemetria.feature.commlab.terminal

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.guard.DenyCode
import io.github.ricardosrizzatti.obdtelemetria.core.transport.RawLogEntry
import io.github.ricardosrizzatti.obdtelemetria.feature.commlab.connection.CommLabConnection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Uma linha do terminal: instante (ms), direção e o dado nas duas formas (FR-01-11). */
data class TerminalLine(
    val t: Long,
    val direction: Direction,
    val ascii: String,
    val hex: String,
) {
    enum class Direction { TX, RX, EV }
}

data class TerminalUi(
    val input: String = "",
    val hexMode: Boolean = false,
    val lines: List<TerminalLine> = emptyList(),
    val history: List<String> = emptyList(),
    val sending: Boolean = false,
    /** Último comando bloqueado pelo CommandGuard (FR-01-12). */
    val blocked: Blocked? = null,
) {
    data class Blocked(
        val command: String,
        val code: DenyCode,
    )
}

/** Formatação dos bytes do terminal: ASCII com controles visíveis ou hexadecimal. */
object TerminalFormat {
    private const val PRINTABLE_FIRST = 0x20
    private const val PRINTABLE_LAST = 0x7E

    fun ascii(data: String): String =
        buildString {
            data.forEach { c ->
                append(
                    when {
                        c == '\r' -> "␍"
                        c == '\n' -> "␊"
                        c == '\u0000' -> "␀"
                        c.code !in PRINTABLE_FIRST..PRINTABLE_LAST -> "·"
                        else -> c
                    },
                )
            }
        }

    fun hex(data: String): String = data.toByteArray(Charsets.ISO_8859_1).joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

    fun line(entry: RawLogEntry): TerminalLine? =
        when (entry) {
            is RawLogEntry.Tx -> {
                TerminalLine(entry.t, TerminalLine.Direction.TX, ascii(entry.data), hex(entry.data))
            }

            is RawLogEntry.Rx -> {
                TerminalLine(entry.t, TerminalLine.Direction.RX, ascii(entry.data), hex(entry.data))
            }

            is RawLogEntry.Event -> {
                val text = "${entry.event} ${entry.detail}".trim()
                TerminalLine(entry.t, TerminalLine.Direction.EV, text, text)
            }

            is RawLogEntry.Meta -> {
                null
            }
        }
}

@HiltViewModel
class TerminalViewModel
    @Inject
    constructor(
        private val connection: CommLabConnection,
    ) : ViewModel() {
        val connectionState = connection.state
        private val _ui = MutableStateFlow(TerminalUi())
        val ui = _ui.asStateFlow()

        init {
            viewModelScope.launch {
                connection.traffic.collect { entry ->
                    TerminalFormat.line(entry)?.let { line -> _ui.update { it.copy(lines = (it.lines + line).takeLast(MAX_LINES)) } }
                }
            }
        }

        fun setInput(value: String) = _ui.update { it.copy(input = value.replace("\r", "").replace("\n", "")) }

        fun toggleHex() = _ui.update { it.copy(hexMode = !it.hexMode) }

        fun clear() = _ui.update { it.copy(lines = emptyList(), blocked = null) }

        fun send(command: String = _ui.value.input) {
            val text = command.trim()
            if (text.isEmpty() || connectionState.value.locked) return
            _ui.update { it.copy(sending = true, blocked = null) }
            viewModelScope.launch {
                val response = connection.execute(text)
                _ui.update { ui ->
                    ui.copy(
                        sending = false,
                        input = if (command == ui.input) "" else ui.input,
                        history = (listOf(text) + ui.history.filterNot { it == text }).take(MAX_HISTORY),
                        blocked = response?.denied?.let { TerminalUi.Blocked(text, it.code) },
                    )
                }
            }
        }

        companion object {
            /** Atalhos de um toque (FR-01-14). */
            val SHORTCUTS = listOf("ATZ", "ATI", "AT@1", "ATRV", "ATDP", "ATDPN", "STI", "0100", "0902")
            private const val MAX_LINES = 1_000
            private const val MAX_HISTORY = 30
        }
    }
