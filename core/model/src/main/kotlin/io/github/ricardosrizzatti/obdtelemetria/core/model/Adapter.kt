package io.github.ricardosrizzatti.obdtelemetria.core.model

/** O que a inicialização descobriu sobre o adaptador (Apêndice A, T01/T02). */
data class AdapterInfo(
    /** Resposta do `ATZ`/`ATI`, ex.: `ELM327 v1.5`. */
    val elmVersion: String? = null,
    /** Resposta do `AT@1`. */
    val description: String? = null,
    /** `STI` respondeu algo diferente de `?`. */
    val isStn: Boolean = false,
    val stnInfo: String? = null,
    /** Tensão lida com `ATRV`, em volts. */
    val voltage: Double? = null,
    /** Comandos que o adaptador recusou com `?` (ex.: `ATS0` em clones antigos). */
    val unsupportedCommands: List<String> = emptyList(),
    /** Protocolo encontrado após a busca (`ATDPN`). */
    val protocol: DetectedProtocol? = null,
)

/** Perfil de conexão mínimo da F01; a F02 amplia (FR-02-01). */
data class ConnectionProfile(
    val protocol: ObdProtocol = ObdProtocol.AUTO,
)
