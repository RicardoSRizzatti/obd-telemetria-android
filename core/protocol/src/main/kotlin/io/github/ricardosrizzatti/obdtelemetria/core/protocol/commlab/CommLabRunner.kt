package io.github.ricardosrizzatti.obdtelemetria.core.protocol.commlab

import io.github.ricardosrizzatti.obdtelemetria.core.model.AdapterInfo
import io.github.ricardosrizzatti.obdtelemetria.core.model.DetectedProtocol
import io.github.ricardosrizzatti.obdtelemetria.core.model.ElmStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.ObdProtocol
import io.github.ricardosrizzatti.obdtelemetria.core.model.SessionState
import io.github.ricardosrizzatti.obdtelemetria.core.model.Strategy
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestId
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestResult
import io.github.ricardosrizzatti.obdtelemetria.core.model.TestStatus
import io.github.ricardosrizzatti.obdtelemetria.core.model.ThroughputRow
import io.github.ricardosrizzatti.obdtelemetria.core.model.Vin
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ElmResponse
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.ElmSession
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.NotElmException
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.elm.SpeedWatcher
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ElmObdRequester
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.HeaderMode
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ObdMessage
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ObdRequest
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ObdResponseParser
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.ObdResult
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.PidCatalog
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.SupportedPids
import io.github.ricardosrizzatti.obdtelemetria.core.protocol.obd.VinParser
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.ZERO
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Bateria de testes T01–T09 do Comm Lab (FR-01-15 a FR-01-17, FR-01-24).
 *
 * - Só começa com o veículo parado ou com confirmação explícita (FR-01-16) e pausa acima de 5 km/h (P6).
 * - Link perdido: o teste vira INTERROMPIDO e há **uma** tentativa de reconexão; se falhar (ou numa
 *   segunda queda), os testes restantes ficam PULADO. O fluxo sempre termina com [BatteryEvent.Finished].
 */
@Suppress("TooManyFunctions")
class CommLabRunner(
    private val session: ElmSession,
    private val config: BatteryConfig,
    private val interaction: BatteryInteraction,
    private val reconnect: suspend () -> Boolean,
    private val context: ReportContext,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    private val speedWatcher: SpeedWatcher? = null,
) {
    private class LinkLostException : Exception("link perdido")

    private data class Outcome(
        val status: TestStatus,
        val notes: String,
    )

    /** Otimizações ativas (cumulativas) de cada estratégia do T07. */
    private data class Features(
        val digit: Boolean = false,
        val atat2: Boolean = false,
        val multiPid: Boolean = false,
        val physical: Boolean = false,
    )

    private val requester = ElmObdRequester(session)
    private val results = linkedMapOf<TestId, TestResult>()
    private val rows = mutableListOf<ThroughputRow>()
    private val featuresByStrategy = mutableMapOf<Strategy, Features>()
    private val unsupported = linkedSetOf<String>()
    private val ecus = mutableListOf<String>()
    private val supported01 = sortedSetOf<Int>()
    private val supported09 = sortedSetOf<Int>()

    @Volatile private var currentTest: TestId? = null
    private var adapter: AdapterInfo? = null
    private var protocol: DetectedProtocol? = null
    private var vin: String? = null
    private var lastSpeed: Int? = null
    private var reconnectUsed = false
    private var abortReason: String? = null

    fun run(): Flow<BatteryEvent> =
        channelFlow {
            send(BatteryEvent.Started)
            val blocked = checkStationary()
            if (blocked != null) {
                session.event("BATTERY_BLOCKED", blocked.reason)
                send(blocked)
                abortReason = blocked.reason
                send(BatteryEvent.Finished(buildReport(), vin))
                return@channelFlow
            }
            for (id in TestId.entries.filter { it in config.tests }) {
                currentTest = id
                val skip = abortReason
                val result =
                    if (skip != null) {
                        TestResult(id, TestStatus.SKIPPED, 0, skip)
                    } else {
                        send(BatteryEvent.TestStarted(id))
                        session.event("TEST_START", id.name)
                        runSafely(id, this).also { session.event("TEST_END", "${it.id} ${it.status}") }
                    }
                results[id] = result
                send(BatteryEvent.TestFinished(result))
            }
            currentTest = null
            send(BatteryEvent.Finished(buildReport(), vin))
        }

    /** Relatório com o que já rodou; o teste em andamento fica INTERROMPIDO (AC-01-5). */
    fun partialReport(): CommLabReport = buildReport(interrupted = currentTest)

    private suspend fun runSafely(
        id: TestId,
        events: SendChannel<BatteryEvent>,
    ): TestResult {
        val mark = timeSource.markNow()
        return try {
            if (id != TestId.T01) refreshSpeed()
            pauseIfMoving(events)
            val outcome = runTest(id, events)
            TestResult(id, outcome.status, mark.elapsedNow().inWholeMilliseconds, outcome.notes)
        } catch (e: LinkLostException) {
            events.send(BatteryEvent.LinkLost)
            val elapsed = mark.elapsedNow().inWholeMilliseconds
            val result = TestResult(id, TestStatus.INTERRUPTED, elapsed, "link caiu durante o teste")
            recoverLink(events)
            result
        }
    }

    private suspend fun runTest(
        id: TestId,
        events: SendChannel<BatteryEvent>,
    ): Outcome =
        when (id) {
            TestId.T01 -> t01Initialization()
            TestId.T02 -> t02Identification()
            TestId.T03 -> t03Protocol()
            TestId.T04 -> t04Ecus()
            TestId.T05 -> t05SupportedPids()
            TestId.T06 -> t06Vin()
            TestId.T07 -> t07Throughput(events)
            TestId.T08 -> t08Stability(events)
            TestId.T09 -> t09Reconnection()
        }

    // ---- FR-01-16, P6 -------------------------------------------------------------------------

    private suspend fun checkStationary(): BatteryEvent.StartBlocked? {
        val response = session.execute("010D", config.protocolSearchTimeout)
        if (response.status == ElmStatus.LINK_LOST) {
            return BatteryEvent.StartBlocked("link com o adaptador indisponível", StartBlockCode.LINK_UNAVAILABLE)
        }
        val kmh = SpeedWatcher.parseSpeed(response)
        if (kmh != null) {
            reportSpeed(kmh)
            return if (kmh > 0) {
                BatteryEvent.StartBlocked("veículo em movimento ($kmh km/h): $MOVING_SUFFIX", StartBlockCode.MOVING, kmh)
            } else {
                null
            }
        }
        return if (interaction.confirmStationary()) null else BatteryEvent.StartBlocked(NOT_CONFIRMED, StartBlockCode.NOT_CONFIRMED)
    }

    private suspend fun refreshSpeed() {
        if (protocol == null) return
        SpeedWatcher.parseSpeed(exec("010D", OBD_TIMEOUT))?.let(::reportSpeed)
    }

    private fun reportSpeed(kmh: Int) {
        lastSpeed = kmh
        speedWatcher?.report(kmh)
    }

    /** Pausa enquanto a velocidade passar de 5 km/h; retoma com o veículo parado. Devolve o tempo pausado. */
    private suspend fun pauseIfMoving(events: SendChannel<BatteryEvent>): Duration {
        val speed = lastSpeed ?: return ZERO
        if (speed <= SpeedWatcher.LOCK_THRESHOLD_KMH) return ZERO
        val mark = timeSource.markNow()
        session.event("PAUSED", "$speed km/h")
        events.send(BatteryEvent.Paused(speed))
        while ((lastSpeed ?: 0) != 0) {
            delay(config.speedPollInterval)
            SpeedWatcher.parseSpeed(exec("010D", OBD_TIMEOUT))?.let(::reportSpeed)
        }
        session.event("RESUMED")
        events.send(BatteryEvent.Resumed)
        return mark.elapsedNow()
    }

    // ---- FR-01-24 ------------------------------------------------------------------------------

    private suspend fun recoverLink(events: SendChannel<BatteryEvent>) {
        if (reconnectUsed) {
            abortReason = "link perdido pela segunda vez"
            return
        }
        reconnectUsed = true
        session.reconnecting()
        val mark = timeSource.markNow()
        val ok = runCatching { withTimeoutOrNull(config.reconnectTimeout) { reconnect() } == true }.getOrDefault(false)
        if (!ok) {
            session.reconnecting(active = false)
            abortReason = "link perdido; a reconexão não voltou em ${config.reconnectTimeout}"
            return
        }
        val reinit = runCatching { session.initialize() }
        if (reinit.isFailure) {
            abortReason = "reconectou, mas a reinicialização falhou"
            return
        }
        reinit.getOrNull()?.let { info -> info.protocol?.let { protocol = it } }
        val ms = mark.elapsedNow().inWholeMilliseconds
        session.event("RECONNECTED", "$ms ms")
        events.send(BatteryEvent.Reconnected(ms))
    }

    // ---- helpers --------------------------------------------------------------------------------

    private suspend fun exec(
        command: String,
        timeout: Duration = AT_TIMEOUT,
    ): ElmResponse {
        val response = session.execute(command, timeout)
        if (response.status == ElmStatus.LINK_LOST) throw LinkLostException()
        if (response.status == ElmStatus.UNKNOWN_COMMAND && command.startsWith("AT")) unsupported += command
        return response
    }

    private suspend fun obd(request: ObdRequest): ObdResult {
        val result = requester.request(request)
        if (result is ObdResult.Failed && result.status == ElmStatus.LINK_LOST) throw LinkLostException()
        (result as? ObdResult.Values)?.values?.get(SPEED_PID)?.value?.let { reportSpeed(it.toInt()) }
        return result
    }

    private fun messages(
        lines: List<String>,
        mode: HeaderMode = HeaderMode.NONE,
    ): List<ObdMessage>? = (ObdResponseParser.parse(lines, mode) as? ObdResponseParser.Outcome.Ok)?.messages

    private fun hex(pid: Int) = "%02X".format(pid)

    // ---- T01–T06 --------------------------------------------------------------------------------

    private suspend fun t01Initialization(): Outcome {
        val info =
            try {
                session.initialize()
            } catch (e: NotElmException) {
                if (session.state.value == SessionState.DISCONNECTED) throw LinkLostException()
                abortReason = "o adaptador não respondeu como ELM327"
                return Outcome(TestStatus.FAILED, e.message.orEmpty())
            }
        if (session.state.value == SessionState.DISCONNECTED) throw LinkLostException()
        adapter = info
        protocol = info.protocol
        unsupported += info.unsupportedCommands
        val refused = info.unsupportedCommands.joinToString(", ").ifEmpty { "nenhum" }
        return Outcome(TestStatus.PASSED, "Reset: ${info.elmVersion ?: "?"}; comandos recusados: $refused")
    }

    private suspend fun t02Identification(): Outcome {
        val ati = exec("ATI").textOrNull()
        val description = exec("AT@1").textOrNull()
        val sti = exec("STI")
        val stdi = exec("STDI")
        val voltage = exec("ATRV").textOrNull()?.removeSuffix("V")?.trim()?.toDoubleOrNull()
        val isStn = sti.status == ElmStatus.DATA || stdi.status == ElmStatus.DATA
        val stnInfo = listOfNotNull(sti.textOrNull(), stdi.textOrNull()).joinToString(" / ").takeIf { isStn }
        adapter =
            (adapter ?: AdapterInfo()).copy(
                elmVersion = ati ?: adapter?.elmVersion,
                description = description,
                isStn = isStn,
                stnInfo = stnInfo,
                voltage = voltage,
            )
        val stn = if (isStn) "sim ($stnInfo)" else "não"
        val notes = "ATI: ${ati ?: "—"}; AT@1: ${description ?: "—"}; STN: $stn; ATRV: ${voltage ?: "—"} V"
        val ok = ati != null && voltage != null
        return Outcome(if (ok) TestStatus.PASSED else TestStatus.FAILED, notes)
    }

    private suspend fun t03Protocol(): Outcome {
        exec("ATSP0")
        val mark = timeSource.markNow()
        val first = exec("0100", config.protocolSearchTimeout)
        val ms = mark.elapsedNow().inWholeMilliseconds
        val flags =
            listOfNotNull(
                "SEARCHING...".takeIf { first.raw.contains("SEARCHING") },
                "BUS INIT".takeIf { first.raw.contains("BUS INIT") },
            ).joinToString(", ")
        if (first.status == ElmStatus.UNABLE_TO_CONNECT) {
            return Outcome(TestStatus.FAILED, "UNABLE TO CONNECT após $ms ms — $CHECK_IGNITION")
        }
        if (first.status != ElmStatus.DATA) return Outcome(TestStatus.FAILED, "0100 → ${first.status} após $ms ms")
        val description = exec("ATDP").textOrNull()
        val detected =
            exec("ATDPN").textOrNull()?.let(ObdProtocol::fromDpn)
                ?: return Outcome(TestStatus.FAILED, "ATDPN não identificou o protocolo")
        protocol = detected
        adapter = adapter?.copy(protocol = detected)
        return Outcome(
            TestStatus.PASSED,
            "${detected.dpn} — ${detected.protocol.displayName} (ATDP: ${description ?: "—"}); " +
                "primeira resposta em $ms ms" + if (flags.isNotEmpty()) "; $flags" else "",
        )
    }

    private suspend fun t04Ecus(): Outcome {
        val p = protocol?.protocol ?: return Outcome(TestStatus.NOT_SUPPORTED, "protocolo desconhecido (T03)")
        if (exec("ATH1").status != ElmStatus.OK) return Outcome(TestStatus.FAILED, "ATH1 recusado")
        val response =
            try {
                exec("0100", OBD_TIMEOUT)
            } finally {
                runCatching { exec("ATH0") }
            }
        val found = messages(response.lines, headerModeFor(p))?.mapNotNull { it.ecu }?.distinct().orEmpty()
        ecus.clear()
        ecus += found
        return if (found.isEmpty()) {
            Outcome(TestStatus.FAILED, "nenhuma ECU identificada (0100 → ${response.status})")
        } else {
            Outcome(TestStatus.PASSED, "ECUs: ${found.joinToString(", ")}")
        }
    }

    private suspend fun t05SupportedPids(): Outcome {
        supported01.clear()
        var base = 0
        var hasNext = true
        while (hasNext) {
            val response = exec("01" + hex(base), OBD_TIMEOUT)
            if (response.status != ElmStatus.DATA && base == 0) {
                return Outcome(TestStatus.FAILED, "0100 → ${response.status}")
            }
            val masks = if (response.status == ElmStatus.DATA) masks(response, MODE_01_RESPONSE, base) else emptyList()
            if (response.status == ElmStatus.DATA && masks.isEmpty()) {
                return Outcome(TestStatus.FAILED, "máscara 01${hex(base)} inválida")
            }
            masks.forEach { supported01 += SupportedPids.decode(base, it) }
            hasNext = masks.any(SupportedPids::hasNextBlock) && base < LAST_BLOCK
            base += BLOCK_SIZE
        }
        supported01.removeAll(PidCatalog.SUPPORTED_BLOCKS.toSet())
        supported09.clear()
        val mode09 = exec("0900", OBD_TIMEOUT)
        if (mode09.status == ElmStatus.DATA) {
            masks(mode09, MODE_09_RESPONSE, 0).forEach { supported09 += SupportedPids.decode(0, it) }
        }
        val notes =
            "Modo 01: ${supported01.size} PIDs (${supported01.joinToString(" ") { hex(it) }}); " +
                "modo 09: ${supported09.joinToString(" ") { hex(it) }.ifEmpty { "—" }}"
        return Outcome(if (supported01.isEmpty()) TestStatus.FAILED else TestStatus.PASSED, notes)
    }

    private fun masks(
        response: ElmResponse,
        service: Int,
        base: Int,
    ): List<List<Int>> =
        messages(response.lines).orEmpty()
            .filter { it.bytes.size >= MASK_MESSAGE_SIZE && it.bytes[0] == service && it.bytes[1] == base }
            .map { it.bytes.subList(2, MASK_MESSAGE_SIZE) }

    private suspend fun t06Vin(): Outcome {
        if (supported09.isNotEmpty() && VIN_PID !in supported09) {
            return Outcome(TestStatus.NOT_SUPPORTED, "VIN (09 02) não aparece na máscara 0900")
        }
        val response = exec("09" + hex(VIN_PID), config.vinTimeout)
        if (response.status == ElmStatus.NO_DATA || response.status == ElmStatus.NEGATIVE_RESPONSE) {
            return Outcome(TestStatus.NOT_SUPPORTED, "0902 → ${response.status}")
        }
        if (response.status != ElmStatus.DATA) return Outcome(TestStatus.FAILED, "0902 → ${response.status}")
        val text = messages(response.lines)?.let(VinParser::parse)
        val extras = mutableListOf<String>()
        if (CALIBRATION_PID in supported09) {
            ascii09("0904", CALIBRATION_PID)?.let { extras += "CALID $it" }
        }
        if (ECU_NAME_PID in supported09) {
            ascii09("090A", ECU_NAME_PID)?.let { extras += "ECU $it" }
        }
        val suffix = if (extras.isEmpty()) "" else "; " + extras.joinToString("; ")
        if (text == null || !Vin.isValid(text)) {
            return Outcome(TestStatus.FAILED, "VIN inválido: ${text?.let(Vin::mask) ?: "vazio"}$suffix")
        }
        vin = text
        return Outcome(TestStatus.PASSED, "VIN ${Vin.mask(text)}$suffix")
    }

    private suspend fun ascii09(
        command: String,
        pid: Int,
    ): String? = messages(exec(command, config.vinTimeout).lines)?.let { VinParser.ascii(it, pid) }

    // ---- T07–T09 --------------------------------------------------------------------------------

    private fun referencePids() = PidCatalog.THROUGHPUT_ORDER.filter { it in supported01 }

    private suspend fun t07Throughput(events: SendChannel<BatteryEvent>): Outcome {
        val ordered = referencePids()
        if (ordered.isEmpty()) return Outcome(TestStatus.NOT_SUPPORTED, "nenhum PID de referência suportado")
        val sets = THROUGHPUT_SIZES.map { ordered.take(it) }.distinct()
        var features = Features()
        for (strategy in Strategy.entries) {
            val (next, reason) = enable(strategy, features, ordered)
            if (reason != null) {
                sets.forEach {
                    emitRow(events, ThroughputRow.unavailable(strategy, it.size, TestStatus.NOT_SUPPORTED, reason))
                }
                continue
            }
            features = next
            featuresByStrategy[strategy] = features
            sets.forEach { emitRow(events, measure(strategy, it, features, config.t07PerCombination, events)) }
        }
        restoreBaseConfig()
        val measured = rows.filter { it.status == TestStatus.PASSED || it.status == TestStatus.FAILED }
        if (measured.isEmpty()) return Outcome(TestStatus.FAILED, "nenhuma estratégia pôde ser medida")
        val best = measured.filter { it.approved }.maxByOrNull { it.pidsPerSecond }
        val approved = rows.groupBy { it.strategy }.filter { (_, r) -> r.all { it.approved } }.keys.joinToString(", ")
        val bestText =
            best?.let { "melhor: ${it.strategy} com ${it.pids} PIDs, ${it.pidsPerSecond} PIDs/s" } ?: "nenhuma aprovada"
        return Outcome(TestStatus.PASSED, "$bestText; aprovadas: ${approved.ifEmpty { "nenhuma" }}")
    }

    private suspend fun emitRow(
        events: SendChannel<BatteryEvent>,
        row: ThroughputRow,
    ) {
        rows += row
        events.send(BatteryEvent.ThroughputMeasured(row))
    }

    /** Liga a otimização que a estratégia acrescenta; devolve o motivo se ela não se aplica. */
    private suspend fun enable(
        strategy: Strategy,
        current: Features,
        pids: List<Int>,
    ): Pair<Features, String?> {
        val p = protocol?.protocol
        return when (strategy) {
            Strategy.S1 -> {
                exec("ATAT1")
                current to null
            }

            Strategy.S2 -> {
                when {
                    ecus.size > 1 -> {
                        current to "mais de uma ECU respondeu (T04)"
                    }

                    exec(ObdRequest(MODE_01, listOf(pids.first()), 1).command, OBD_TIMEOUT).status ==
                        ElmStatus.UNKNOWN_COMMAND -> {
                        unsupported += "dígito de respostas"
                        current to "adaptador recusou o dígito de quantidade de respostas"
                    }

                    else -> {
                        current.copy(digit = true) to null
                    }
                }
            }

            Strategy.S3 -> {
                if (exec("ATAT2").status == ElmStatus.UNKNOWN_COMMAND) {
                    current to "adaptador recusou ATAT2"
                } else {
                    current.copy(atat2 = true) to null
                }
            }

            Strategy.S4 -> {
                when {
                    p?.isCan != true -> {
                        current to "multi-PID só se aplica ao CAN"
                    }

                    pids.size < 2 -> {
                        current to "só um PID de referência suportado"
                    }

                    else -> {
                        val probe = obd(ObdRequest(MODE_01, pids.take(2), if (current.digit) 1 else null))
                        if (probe is ObdResult.Values && probe.values.keys.containsAll(pids.take(2))) {
                            current.copy(multiPid = true) to null
                        } else {
                            current to "adaptador ou veículo não aceitou multi-PID"
                        }
                    }
                }
            }

            Strategy.S5 -> {
                if (p?.isCan11 != true) {
                    current to "endereçamento físico só se aplica ao CAN 11 bits"
                } else if (refused("ATSH7E0") || refused("ATCRA7E8")) {
                    current to "adaptador recusou ATSH/ATCRA"
                } else {
                    current.copy(physical = true) to null
                }
            }
        }
    }

    private suspend fun refused(command: String): Boolean = exec(command).status == ElmStatus.UNKNOWN_COMMAND

    private suspend fun measure(
        strategy: Strategy,
        pids: List<Int>,
        features: Features,
        duration: Duration,
        events: SendChannel<BatteryEvent>,
    ): ThroughputRow {
        val meter = ThroughputMeter()
        val groups = if (features.multiPid) pids.chunked(ObdRequest.MAX_PIDS) else pids.map { listOf(it) }
        val count = if (features.digit) 1 else null
        val start = timeSource.markNow()
        var paused = ZERO
        while (start.elapsedNow() - paused < duration && meter.requests < MAX_REQUESTS) {
            for (group in groups) {
                val result = obd(ObdRequest(MODE_01, group, count))
                val ok = result is ObdResult.Values && result.values.keys.containsAll(group)
                meter.record(result.latency, ok, if (ok) group.size else 0)
                paused += pauseIfMoving(events)
            }
        }
        return meter.toRow(strategy, pids.size, start.elapsedNow() - paused)
    }

    private suspend fun restoreBaseConfig() {
        exec("ATD")
        BASE_CONFIG.forEach { exec(it) }
        exec("ATSP${protocol?.protocol?.code ?: ObdProtocol.AUTO.code}")
    }

    private suspend fun t08Stability(events: SendChannel<BatteryEvent>): Outcome {
        val passed = rows.filter { it.status == TestStatus.PASSED }
        val maxPids =
            passed.maxOfOrNull { it.pids } ?: return Outcome(TestStatus.SKIPPED, "sem estratégia aprovada no T07")
        val best = passed.filter { it.pids == maxPids }.maxBy { it.pidsPerSecond }
        val features = featuresByStrategy[best.strategy] ?: Features()
        restoreBaseConfig()
        if (features.atat2) exec("ATAT2")
        if (features.physical) {
            exec("ATSH7E0")
            exec("ATCRA7E8")
        }
        val row = measure(best.strategy, referencePids().take(maxPids), features, config.t08Duration, events)
        restoreBaseConfig()
        val pct = "%.2f".format(java.util.Locale.ROOT, row.errorRate * PERCENT)
        val notes =
            "${best.strategy}, $maxPids PIDs por ${config.t08Duration}: ${row.pidsPerSecond} PIDs/s, " +
                "erro $pct%, p95 ${row.latencyP95Ms} ms"
        return Outcome(if (row.errorRate < STABILITY_MAX_ERROR) TestStatus.PASSED else TestStatus.FAILED, notes)
    }

    private suspend fun t09Reconnection(): Outcome {
        if (!config.t09Enabled) return Outcome(TestStatus.SKIPPED, "teste guiado não habilitado nesta execução")
        if (!interaction.guideIgnitionCycle()) return Outcome(TestStatus.SKIPPED, "pulado pelo usuário")
        val mark = timeSource.markNow()
        while (mark.elapsedNow() < config.t09Timeout) {
            val response = session.execute("0100", T09_REQUEST_TIMEOUT)
            when (response.status) {
                ElmStatus.DATA -> {
                    val elapsed = mark.elapsedNow()
                    val ok = elapsed <= config.t09PassLimit
                    val status = if (ok) TestStatus.PASSED else TestStatus.FAILED
                    return Outcome(status, "voltou a ler em ${elapsed.inWholeMilliseconds} ms")
                }

                ElmStatus.LINK_LOST -> {
                    val back =
                        runCatching { withTimeoutOrNull(config.t09Timeout) { reconnect() } == true }.getOrDefault(false)
                    if (back) runCatching { session.initialize() }
                }

                else -> {
                    delay(config.t09PollInterval)
                }
            }
        }
        return Outcome(TestStatus.FAILED, "não voltou a ler em ${config.t09Timeout}")
    }

    // ---- relatório ------------------------------------------------------------------------------

    private fun buildReport(interrupted: TestId? = null): CommLabReport {
        val tests =
            TestId.entries.filter { it in config.tests }.map { id ->
                results[id] ?: if (id == interrupted) {
                    TestResult(id, TestStatus.INTERRUPTED, 0, "bateria interrompida")
                } else {
                    TestResult(id, TestStatus.SKIPPED, 0, abortReason ?: "não executado")
                }
            }
        val a = adapter
        return CommLabReport(
            createdAt = context.now(),
            app = AppSection(context.appVersion, context.appBuild),
            phone = context.phone,
            preset = config.preset,
            adapter =
                AdapterSection(
                    transport = context.transport.name,
                    name = context.adapterName,
                    address = context.adapterAddress,
                    dual = context.dual,
                    ble = context.ble,
                    elmVersion = a?.elmVersion,
                    isStn = a?.isStn ?: false,
                    voltage = a?.voltage,
                    unsupportedCommands = unsupported.toList(),
                ),
            vehicle =
                VehicleSection(
                    vinMasked = vin?.let(Vin::mask),
                    protocol = protocol?.dpn,
                    protocolName = protocol?.protocol?.displayName,
                    ecus = ecus.toList(),
                    supportedPids01 = supported01.map(::hex),
                    supportedPids09 = supported09.map(::hex),
                ),
            tests = tests,
            throughput = rows.toList(),
            rawLogFile = context.rawLogFile,
        )
    }

    private fun ElmResponse.textOrNull(): String? =
        lines.firstOrNull().takeIf { status == ElmStatus.DATA || status == ElmStatus.OK }

    private companion object {
        val AT_TIMEOUT = 1.seconds
        val OBD_TIMEOUT = 1.seconds
        val T09_REQUEST_TIMEOUT = 2.seconds
        val BASE_CONFIG = listOf("ATE0", "ATL0", "ATS0", "ATH0", "ATAT1")
        val THROUGHPUT_SIZES = listOf(1, 4, 8)
        const val MODE_01 = 0x01
        const val MODE_01_RESPONSE = 0x41
        const val MODE_09_RESPONSE = 0x49
        const val SPEED_PID = 0x0D
        const val VIN_PID = 0x02
        const val CALIBRATION_PID = 0x04
        const val ECU_NAME_PID = 0x0A
        const val BLOCK_SIZE = 0x20
        const val LAST_BLOCK = 0xC0
        const val MASK_MESSAGE_SIZE = 6
        const val STABILITY_MAX_ERROR = 0.02
        const val PERCENT = 100.0
        const val MOVING_SUFFIX = "a bateria só começa com o veículo parado"
        const val NOT_CONFIRMED = "velocidade indisponível e o veículo parado não foi confirmado"
        const val CHECK_IGNITION = "verifique se a ignição está ligada"
        const val MAX_REQUESTS = 100_000

        fun headerModeFor(protocol: ObdProtocol): HeaderMode =
            when {
                protocol.isCan11 -> HeaderMode.CAN_11
                protocol.isCan -> HeaderMode.CAN_29
                else -> HeaderMode.KLINE
            }
    }
}
