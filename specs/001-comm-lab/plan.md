# Implementation Plan: F01 — Laboratório de Comunicação (Comm Lab)

**Branch**: `001-comm-lab` | **Date**: 2026-11-27 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/001-comm-lab/spec.md`

## Summary

Construir o laboratório de comunicação que prova e mede o caminho celular ↔ adaptador ELM327 ↔
carro: descoberta BLE/Clássico, conexão por BLE, Clássico, TCP e replay, terminal manual protegido
pelo `CommandGuard`, bateria T01–T09 com relatório JSON/Markdown e log bruto JSONL exportável. O
núcleo (framer, sessão, guard, parser, decodificadores, bateria) é Kotlin puro, testado antes na JVM
contra o `FakeTransport` e validado de ponta a ponta contra o ELM327-emulator por uma CLI de bancada,
antes de qualquer hardware. O app Android (Compose + Hilt) só orquestra transportes e telas.

## Technical Context

**Language/Version**: Kotlin 2.4.21 (bytecode Java 17); Gradle 9.9.2 no JBR 25; AGP 9.5.2 (ver
[research.md](research.md) R1–R3)

**Primary Dependencies**: Jetpack Compose (BOM 2026.11.01), Material 3 + Adaptive Navigation Suite,
Navigation Compose (rotas tipadas), Hilt 2.60.1 (só `:app`), Kable 0.46.0 (BLE), kotlinx-coroutines
1.11.0, kotlinx-serialization 1.13.0, Kermit 2.2.0

**Storage**: arquivos no armazenamento privado do app (log JSONL e relatórios); sem banco na F01

**Testing**: JVM — kotlin.test + JUnit 5.14.5, Turbine, kotlinx-coroutines-test (tempo virtual),
fakes em vez de mocks; Android — JUnit 4 + AndroidX Test + Compose UI Test; Kover (≥ 80% em
`:core:*`)

**Target Platform**: Android 8.0 (API 26) a 17 (API 37); núcleo e CLI na JVM do notebook

**Project Type**: mobile-app (Android multi-módulo) + bibliotecas JVM + CLI de bancada

**Performance Goals**: custo do app < 5 ms entre escrita e parse (NFR-02); T07 mede PIDs/s (meta de
referência 7–12 PIDs/s com adaptadores comuns)

**Constraints**: um comando por vez; timeout em toda operação; UI nunca bloqueia (P8); nada pesado
na main thread (NFR-03); log ≤ 50 MB por sessão; somente leitura (P1)

**Scale/Scope**: 7 módulos Gradle, ~8 telas do Comm Lab, 9 testes da bateria, 5 estratégias

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Princípio | Como o plano cumpre | Status |
|---|---|---|
| P1 Somente leitura | `ReadOnlyCommandGuard` dentro do `ElmSession.execute` — nenhum caminho de escrita o contorna; tabela de testes cobre §6.8; restauração pós-S5 via `ATD` (R8) | ✅ |
| P2 Transporte desacoplado | `ObdTransport` único; BLE/Clássico/TCP/Replay/Fake atrás dele; UI e bateria só veem `ElmSession` | ✅ |
| P3 Núcleo puro | `:core:model/transport/protocol/testing` e `:tools:cli` com `kotlin("jvm")`, sem Android SDK | ✅ |
| P4 Teste antes | Tarefas de `:core:*` começam pelo teste; Kover com regra de 80% no `check` | ✅ |
| P5 Observável | `RawLogSink` em toda escrita/leitura; latência em cada `ElmResponse`; métricas do T07 | ✅ |
| P6 Segurança do motorista | `SpeedWatcher` (PID `0D`) bloqueia terminal e bateria > 5 km/h; FR-01-16 no runner | ✅ |
| P7 Privacidade | Sem rede além do TCP escolhido; VIN mascarado no relatório e na exportação do log; Kermit sem VIN em release | ✅ |
| P8 Adaptador ruim | Timeouts e ressincronização (R6), detecção do Apêndice B, retentativa BLE 133 limitada | ✅ |
| P9 Simplicidade | Sem banco, sem backend; nenhuma dependência fora de §6.1 (ADRs 0001–0005 já cobrem) | ✅ |
| P10 Idioma | UI em `strings.xml` pt-BR; código/commits em inglês; docs em pt-BR | ✅ |

**Re-check pós-design (Fase 1):** sem violações. Duas notas: (a) `FakeTransport` movido para
`:core:testing` (R4) — refinamento, não violação; (b) o lançador do emulador fixa a velocidade em 0
só na ferramenta de bancada (R10); o produto mantém P6 estrito.

## Project Structure

### Documentation (this feature)

```text
specs/001-comm-lab/
├── plan.md              # Este arquivo
├── research.md          # Fase 0
├── data-model.md        # Fase 1
├── quickstart.md        # Fase 1
├── contracts/           # Fase 1: core-interfaces.md, file-formats.md, cli.md
├── checklists/          # requirements.md
└── tasks.md             # Fase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
settings.gradle.kts · build.gradle.kts · gradle/libs.versions.toml · gradle.properties
config/detekt/detekt.yml
.github/workflows/ci.yml

core/model/src/main/kotlin/io/github/ricardosrizzatti/obdtelemetria/core/model/
core/transport/src/main/kotlin/.../core/transport/
    ObdTransport.kt  TransportException.kt  TcpTransport.kt  ReplayTransport.kt
    RawLogJsonl.kt  GattModel.kt  GattPairSelector.kt  DeviceClassifier.kt  KnownBleProfiles.kt
core/protocol/src/main/kotlin/.../core/protocol/
    elm/      ElmFramer  ResponseNormalizer  ElmStatusDetector  ElmSession  DefaultElmSession
              InitSequence  SessionTimeouts  SpeedWatcher
    guard/    CommandGuard  ReadOnlyCommandGuard
    log/      RawLogSink  JsonlRawLogWriter  VinMasking
    obd/      ObdRequest  ObdResult  ObdResponseParser  IsoTp  PidCatalog  SupportedPids
              VinParser  ObdRequester  ElmObdRequester
    commlab/  CommLabRunner  BatteryConfig  BatteryEvent  BatteryInteraction  Throughput
              Percentiles  ReportContext  ReportBuilder  MarkdownReport
core/testing/src/main/kotlin/.../core/testing/   FakeTransport  Fixtures  ElmScript
core/testing/src/main/resources/fixtures/elm/    respostas do datasheet (golden files)
transport/android/src/main/kotlin/.../transport/android/
    BluetoothAvailability  BlePermissions  BleScanner  ClassicScanner  BleTransport
    ClassicTransport  ScanThrottle
tools/cli/src/main/kotlin/.../tools/cli/          Main  Args
tools/emulator/                                    README.md  start-emulator.ps1  parked_car.py
app/src/main/kotlin/io/github/ricardosrizzatti/obdtelemetria/
    MainActivity  ObdTelemetriaApp  di/  navigation/  ui/theme/
    feature/commlab/  connection/ scan/ gatt/ terminal/ battery/ reports/ replay/
```

Cada módulo `:core:*` tem `src/test/kotlin/...` espelhando o pacote; `:app` tem
`src/test` (ViewModels com fakes) e `src/androidTest` (Compose UI).

**Structure Decision**: multi-módulo da §6.2 restrito ao que a F01 usa (sem `:core:data`). Features
do app como pacotes (`feature.commlab`). Regra de dependência: `app → transport:android,
core:protocol, core:transport, core:model`; `transport:android → core:transport, core:model`;
`core:protocol → core:transport, core:model`; `core:transport → core:model`; `tools:cli →
core:protocol`; `core:testing → core:transport, core:model` (só `testImplementation` nos demais).

## Complexity Tracking

Sem violações da constituição a justificar.
