package io.github.ricardosrizzatti.obdtelemetria.core.model

/** Tipo de link com o adaptador (§6.4). */
enum class TransportKind { BLE, CLASSIC, TCP, REPLAY, FAKE }

/** Causas de falha de conexão com mensagem específica (FR-01-09). */
enum class LinkErrorKind {
    NO_PERMISSION,
    BLUETOOTH_OFF,
    LOCATION_OFF,
    OUT_OF_RANGE,
    REFUSED,
    NOT_ELM,
    TIMEOUT,
    IO,
}

data class LinkError(
    val kind: LinkErrorKind,
    val message: String,
)

/** Estado do link físico/lógico com o adaptador. */
sealed interface LinkState {
    data object Idle : LinkState

    data object Connecting : LinkState

    data class Connected(
        val details: String,
    ) : LinkState

    data class Failed(
        val error: LinkError,
    ) : LinkState

    data object Closed : LinkState
}

/** Estados da sessão ELM327 (§6.6.3). */
enum class SessionState {
    DISCONNECTED,
    LINK_UP,
    RESETTING,
    CONFIGURING,
    PROTOCOL_SEARCH,
    READY,
    BUSY,
    ERROR,
    RECONNECTING,
}

/** Resultado de um comando ao ELM327 (Apêndice B). */
enum class ElmStatus {
    OK,
    DATA,
    NO_DATA,
    UNKNOWN_COMMAND,
    UNABLE_TO_CONNECT,
    CAN_ERROR,
    BUS_ERROR,
    BUS_BUSY,
    FB_ERROR,
    DATA_ERROR,
    RX_ERROR,
    BUFFER_FULL,
    STOPPED,
    LV_RESET,
    ACT_ALERT,
    ADAPTER_ERROR,
    ADAPTER_RESET,
    NEGATIVE_RESPONSE,
    TIMEOUT,
    BLOCKED,
    LINK_LOST,
    ;

    /** Conta como erro nas métricas. `NO DATA`, `?` e respostas negativas não são erro de link. */
    val isError: Boolean get() = this !in NON_ERRORS

    /** O adaptador reiniciou ou entrou em estado que exige nova inicialização. */
    val requiresReinit: Boolean get() = this in REINIT

    private companion object {
        val NON_ERRORS = setOf(OK, DATA, NO_DATA, UNKNOWN_COMMAND, NEGATIVE_RESPONSE, BLOCKED)
        val REINIT = setOf(LV_RESET, ACT_ALERT, ADAPTER_ERROR, ADAPTER_RESET)
    }
}
