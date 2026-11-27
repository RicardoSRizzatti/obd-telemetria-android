# Contrato — interfaces do núcleo

Derivado de `docs/especificacao-tecnica.md` §6.4. Assinaturas em Kotlin; é o contrato que os testes
de `:core:*` verificam e que `:transport:android`, `:tools:cli` e `:app` consomem.

```kotlin
// :core:transport
interface ObdTransport {
    val kind: TransportKind
    val state: StateFlow<LinkState>
    /** Fluxo quente de pedaços crus. Uma resposta pode chegar cortada em qualquer byte. */
    val incoming: SharedFlow<ByteArray>
    /** BLE: MTU − 3; demais: Int.MAX_VALUE. */
    val maxChunkSize: Int
    suspend fun connect(timeout: Duration)   // lança TransportException(LinkError) na falha
    suspend fun write(bytes: ByteArray)      // lança TransportException se o link caiu
    suspend fun close()
}

object GattPairSelector {
    /** §6.5.1 passos 1–2: pares candidatos em ordem de preferência. */
    fun candidates(services: List<GattService>): List<BlePair>
}

object DeviceClassifier {
    fun isObdCandidate(name: String?, serviceUuids: Collection<String>): Boolean   // FR-01-01
}

// :core:protocol
fun interface RawLogSink { fun record(entry: RawLogEntry) }

sealed interface GuardDecision {
    data object Allow : GuardDecision
    data class Deny(val reason: String) : GuardDecision
}
fun interface CommandGuard { fun check(command: String, context: GuardContext): GuardDecision }

interface ElmSession {
    val state: StateFlow<SessionState>
    val adapterInfo: StateFlow<AdapterInfo?>
    /** Apêndice A. Devolve o que descobriu; comandos recusados vão para unsupportedCommands. */
    suspend fun initialize(profile: ConnectionProfile? = null): AdapterInfo
    /** Um comando por vez; nunca lança por timeout: devolve status TIMEOUT. Bloqueado → BLOCKED, nada transmitido. */
    suspend fun execute(command: String, timeout: Duration = 1.seconds): ElmResponse
}

interface ObdRequester {
    suspend fun request(request: ObdRequest): ObdResult
}

interface BatteryInteraction {
    /** FR-01-16: velocidade indisponível → pedir confirmação explícita de veículo parado. */
    suspend fun confirmStationary(): Boolean
    /** T09: orientar desligar/religar a ignição; false = pular o teste. */
    suspend fun guideIgnitionCycle(): Boolean
}

class CommLabRunner(
    session: ElmSession,
    requester: ObdRequester,
    config: BatteryConfig,
    interaction: BatteryInteraction,
    reconnect: suspend () -> Boolean,   // FR-01-24: chamado no máximo uma vez
    context: ReportContext,             // app, celular, transporte, adaptador, BLE
) {
    fun run(): Flow<BatteryEvent>      // termina sempre com Finished(report), inclusive parcial
}
```

## Garantias exigidas pelos testes

- `ElmSession.execute` nunca envia um comando antes do `>` do anterior (FR-01-13); concorrência
  externa é serializada.
- Comando negado pelo `CommandGuard` não gera nenhuma escrita no transporte nem linha `TX` no log
  (AC-01-4); gera um `EV` `BLOCKED` com o motivo.
- Toda escrita e todo pedaço recebido geram uma `RawLogEntry` (`TX`/`RX`) com `t` monotônico (P5).
- Link perdido durante `execute` → status `LINK_LOST` em até 1 s, sem travar (AC-01-5).
- Qualquer fragmentação de uma resposta produz o mesmo `ElmResponse` (SC-010).
