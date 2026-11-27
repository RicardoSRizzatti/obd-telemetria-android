package io.github.ricardosrizzatti.obdtelemetria.core.transport

import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkError
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkErrorKind
import io.github.ricardosrizzatti.obdtelemetria.core.model.LinkState
import io.github.ricardosrizzatti.obdtelemetria.core.model.TransportKind
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException
import kotlin.time.Duration

/**
 * Única porta de comunicação com o adaptador (constituição P2). As camadas acima não sabem se o link
 * é BLE, Clássico, TCP, replay ou falso.
 */
interface ObdTransport {
    val kind: TransportKind
    val state: StateFlow<LinkState>

    /** Fluxo quente de pedaços crus. Uma resposta pode chegar cortada em qualquer byte. */
    val incoming: SharedFlow<ByteArray>

    /** Maior pedaço aceito por escrita (BLE: MTU − 3; demais: [Int.MAX_VALUE]). */
    val maxChunkSize: Int

    /** Conecta ou lança [TransportException] com a causa (FR-01-09). */
    suspend fun connect(timeout: Duration)

    /** Escreve os bytes ou lança [TransportException] se o link caiu. */
    suspend fun write(bytes: ByteArray)

    suspend fun close()
}

/** Falha de transporte com a causa classificada (FR-01-09). */
class TransportException(
    val error: LinkError,
    cause: Throwable? = null,
) : IOException(error.message, cause) {
    constructor(kind: LinkErrorKind, message: String, cause: Throwable? = null) :
        this(LinkError(kind, message), cause)
}
