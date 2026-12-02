---

description: "Task list for F01 — Comm Lab"
---

# Tasks: F01 — Laboratório de Comunicação (Comm Lab)

**Input**: Design documents from `/specs/001-comm-lab/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/

**Tests**: obrigatórios em `:core:*` (constituição P4, §7.2): a tarefa de teste vem antes e deve
falhar antes da implementação. No `:app`, testes de ViewModel com fakes.

**Organization**: por user story (spec.md). A coluna "§10" liga cada tarefa aos marcos da
especificação técnica (T-0xx).

**Definição de pronto (cada tarefa)**: teste passando, `./gradlew check` verde, doc atualizada se o
comportamento mudou, um commit (Conventional Commits).

## Format: `[ID] [P?] [Story] Description`

- **[P]**: pode rodar em paralelo (arquivos diferentes, sem dependência pendente)
- **[Story]**: US1–US6 de spec.md
- Abreviação de caminho: `<pkg>` = `io/github/ricardosrizzatti/obdtelemetria`

---

## Phase 1: Setup (M0 — T-001, T-002)

**Purpose**: scaffold multi-módulo, qualidade e CI

- [X] T001 Create Gradle wrapper 9.9.2, `settings.gradle.kts`, root `build.gradle.kts`, `gradle/libs.versions.toml` (versões de research.md R1), `gradle.properties` e `.gitattributes`
- [X] T002 [P] Create JVM module skeletons `core/model`, `core/transport`, `core/protocol`, `core/testing`, `tools/cli` with `build.gradle.kts` (kotlin jvm, bytecode 17, JUnit 5) per research.md R2
- [X] T003 [P] Create Android library skeleton `transport/android/build.gradle.kts` (AGP 9 built-in Kotlin, minSdk 26, compileSdk 37) and its manifest with Bluetooth permissions of §6.10
- [X] T004 Create `:app` skeleton: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`, `<pkg>/ObdTelemetriaApp.kt` (Hilt), `<pkg>/MainActivity.kt`, `NavigationSuiteScaffold` com Início e Comm Lab, `res/values/strings.xml` pt-BR — pronto quando `./gradlew :app:assembleDebug` funciona
- [X] T005 Configure quality gates: Spotless + ktlint, detekt (`config/detekt/detekt.yml`, Kotlin fixado para a configuração detekt — research.md R3), Kover com regra ≥ 80% de linhas nos `:core:*`, Android Lint; `./gradlew check` verde
- [X] T006 [P] Add CI workflow `.github/workflows/ci.yml` (JDK 17+, cache Gradle, `./gradlew check :app:assembleDebug`, artefatos APK/relatórios/Kover)

---

## Phase 2: Foundational (M0 T-003, M1 T-010…T-013)

**Purpose**: modelo, contrato de transporte, fake, framer, normalizador, guard e sessão — base de
todas as histórias

**⚠️ CRITICAL**: nenhuma história começa antes desta fase

- [X] T007 [P] Write tests for model utilities (`Vin.isValid`, `Vin.mask`, `ObdProtocol.fromDpn`, `PidKey`) in `core/model/src/test/kotlin/<pkg>/core/model/`
- [X] T008 Implement model types of data-model.md (`TransportKind`, `LinkError`, `LinkState`, `SessionState`, `ElmStatus`, `ObdProtocol`, `AdapterInfo`, `ConnectionProfile`, `PidKey`, `PidClass`, `TestId`, `TestStatus`, `TestResult`, `Strategy`, `ThroughputRow`, `Vin`) in `core/model/src/main/kotlin/<pkg>/core/model/` — cita data-model.md `Vin.isValid`, `Vin.mask`, `ObdProtocol.fromDpn`, `ThroughputRow.status`, `ThroughputRow.approved`, `ConnectionProfile.protocol`
- [X] T009 Define `ObdTransport`, `TransportException` and GATT model types (data-model.md `GattService`, `GattCharacteristic`, `BlePair`) in `core/transport/src/main/kotlin/<pkg>/core/transport/`
- [X] T010 [P] Write tests then implement the raw log JSONL codec (data-model.md `RawLogEntry`; contracts/file-formats.md) in `core/transport/src/main/kotlin/<pkg>/core/transport/RawLogJsonl.kt`
- [X] T011 Implement programmable `FakeTransport` (respostas por comando, latência, fragmentação aleatória, lixo, perda, desconexão após N comandos — §6.5.5) and datasheet golden files in `core/testing/src/main/kotlin/<pkg>/core/testing/` and `core/testing/src/main/resources/fixtures/elm/` (T-003)
- [X] T012 Write fragmentation tests (qualquer corte, byte a byte) then implement `ElmFramer` in `core/protocol/src/main/kotlin/<pkg>/core/protocol/elm/ElmFramer.kt` (T-010)
- [X] T013 Write tests then implement `ResponseNormalizer` and `ElmStatusDetector` (Apêndice B; research.md R5, R7) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/elm/` (T-011)
- [X] T014 Write the allow/deny table test (§6.8, cada item) then implement `ReadOnlyCommandGuard` in `core/protocol/src/main/kotlin/<pkg>/core/protocol/guard/` (T-012)
- [X] T015 Write tests then implement `DefaultElmSession.execute` (Mutex, timeouts + ressincronização R6, `BLOCKED` sem TX, `STOPPED`, `LINK_LOST`, RX não solicitado, `RawLogSink`; teste de custo < 5 ms com fake de latência zero — NFR-02) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/elm/` (T-013)
- [X] T016 Write tests then implement `initialize()` with the Apêndice A sequence (`?` registrado, fallback `ATWS`, `UNABLE TO CONNECT`, `AdapterInfo`, estados de data-model.md) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/elm/InitSequence.kt` (T-013)
- [X] T017 [P] Write tests then implement `JsonlRawLogWriter` (limite 50 MB, evento `LOG_LIMIT`) and `VinMasking` for export (texto e hex `49 02`) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/log/`

**Checkpoint**: núcleo de comunicação pronto e testado contra o `FakeTransport`

---

## Phase 3: User Story 1 — Conversar com o adaptador sem carro (P1) 🎯 MVP

**Goal**: conectar por TCP ao emulador e usar o terminal com TX/RX, guard e log bruto

**Independent Test**: emulador rodando → app conecta em `10.0.2.2:35000` → `ATZ`, `ATI`, `0100`
respondem; `04` é bloqueado sem TX no log (AC-01-4)

- [X] T018 [P] [US1] Write integration test with a local `ServerSocket` then implement `TcpTransport` (`TCP_NODELAY`, timeout de conexão, laço de leitura 1 KB) in `core/transport/src/main/kotlin/<pkg>/core/transport/TcpTransport.kt` (T-020)
- [X] T019 [P] [US1] Add `tools/emulator/README.md`, `tools/emulator/start-emulator.ps1` and `tools/emulator/parked_car.py` (cenário car com `SPEED` = 0 — research.md R10)
- [X] T020 [US1] Write tests then implement `SpeedWatcher` (P6: observa `410D`, bloqueio > 5 km/h) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/elm/SpeedWatcher.kt`
- [X] T021 [US1] Implement `CommLabConnection` (dono do transporte + sessão + log em `filesDir/commlab/`) and Hilt module in `app/src/main/kotlin/<pkg>/feature/commlab/connection/` and `app/src/main/kotlin/<pkg>/di/`
- [X] T022 [US1] Implement TCP connection screen (host:porta + atalhos FR-01-03, erros FR-01-09, barra de estado FR-01-23) in `app/src/main/kotlin/<pkg>/feature/commlab/connection/`
- [X] T023 [US1] Implement Terminal screen + ViewModel (FR-01-11…14, bloqueio P6/FR-01-22) with ViewModel tests over `FakeTransport` in `app/src/main/kotlin/<pkg>/feature/commlab/terminal/` and `app/src/test/kotlin/<pkg>/feature/commlab/terminal/` (T-041, T-043)

**Checkpoint**: US1 funcional no Android Emulator contra o ELM327-emulator

---

## Phase 4: User Story 2 — Bateria automática com relatório (P1)

**Goal**: T01–T09 com relatório JSON/Markdown no app e na CLI

**Independent Test**: CLI contra o emulador gera relatório com T01–T06 PASSED/NOT_SUPPORTED e tabela
do T07 (AC-01-1)

- [X] T024 [P] [US2] Write parser tests (quadro único, headers 11/29 bits, várias ECUs, ISO-TP com e sem header, multi-PID, NRC, K-Line, validação §6.6.2) then implement `ObdResponseParser` in `core/protocol/src/main/kotlin/<pkg>/core/protocol/obd/` (T-014)
- [X] T025 [P] [US2] Write tests then implement `PidCatalog` (Apêndice C), `SupportedPids` and `VinParser` in `core/protocol/src/main/kotlin/<pkg>/core/protocol/obd/` (T-015)
- [X] T026 [US2] Write tests then implement `ElmObdRequester` (pedido → `ObdResult`, dígito de respostas; data-model.md `ObdRequest.pids`, `ObdRequest.responseCount`) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/obd/ElmObdRequester.kt`
- [X] T027 [P] [US2] Write tests then implement `Percentiles` and throughput measurement (research.md R11) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/Throughput.kt`
- [X] T028 [US2] Write tests then implement `CommLabRunner` T01–T06 (data-model.md `BatteryConfig`, `BatteryEvent`, `TestResult`) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/` (T-022)
- [X] T029 [US2] Write tests then implement T07–T08 (S1–S5 cumulativas, NOT_SUPPORTED em cascata, data-model.md `ThroughputRow.status` e `ThroughputRow.approved`, escolha de N — research.md R9, restauração R8) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/` (T-022)
- [X] T030 [US2] Write tests then implement FR-01-16 (parado/confirmação, pausa > 5 km/h), FR-01-24 (uma reconexão), T09 guiado, cancelamento com relatório parcial (AC-01-5) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/CommLabRunner.kt`
- [X] T031 [US2] Write tests then implement `ReportBuilder` (JSON de contracts/file-formats.md, `BatteryPreset` de data-model.md) and `MarkdownReport` (pt-BR) in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/` (FR-01-17)
- [X] T032 [US2] Implement CLI (`Args`, `Main`) per contracts/cli.md in `tools/cli/src/main/kotlin/<pkg>/tools/cli/` with args tests; validate against the emulator (quickstart §2) (T-023)
- [X] T033 [US2] Implement Battery screen + ViewModel (predefinições, progresso, diálogos parado/T09, pausa, link caiu) in `app/src/main/kotlin/<pkg>/feature/commlab/battery/` (T-042)
- [X] T034 [US2] Implement Reports list + viewer (arquivos em `filesDir/commlab/`) in `app/src/main/kotlin/<pkg>/feature/commlab/reports/` (T-042)

**Checkpoint**: AC-01-1 e AC-01-5 verificáveis sem hardware

---

## Phase 5: User Story 3 — Descobrir adaptadores (P2)

**Goal**: varredura BLE e lista/descoberta Clássica com candidatos OBD e "dual"

**Independent Test**: adaptador em bancada aparece como candidato OBD em ≤ 15 s (AC-01-2)

- [X] T035 [P] [US3] Write tests then implement `DeviceClassifier` (FR-01-01 nomes/serviços; FR-01-05 dual) and `ScanThrottle` (5 inícios/30 s) in `core/transport/src/main/kotlin/<pkg>/core/transport/`
- [X] T036 [US3] Implement permission requirements and Bluetooth/location availability (Android ≤ 11 e ≥ 12) in `transport/android/src/main/kotlin/<pkg>/transport/android/BluetoothAvailability.kt` (T-030)
- [X] T037 [US3] Implement `BleScanner` (Kable, parada em 15 s, `ScanThrottle`) and `ClassicScanner` (pareados, descoberta, pareamento do sistema) in `transport/android/src/main/kotlin/<pkg>/transport/android/` (T-031)
- [X] T038 [US3] Implement Scan screen with in-context permission rationale and PIN guidance (FR-01-02) in `app/src/main/kotlin/<pkg>/feature/commlab/scan/` (T-040)

---

## Phase 6: User Story 4 — Conectar por BLE/Clássico e inspecionar o GATT (P2)

**Goal**: conexão BLE com escolha automática/manual do par e Clássico RFCOMM

**Independent Test**: em bancada, inspetor GATT mostra serviços/propriedades/MTU e o par escolhido
responde a `ATI`

- [X] T039 [P] [US4] Write tests then implement `KnownBleProfiles` (Apêndice D) and `GattPairSelector` (§6.5.1) in `core/transport/src/main/kotlin/<pkg>/core/transport/`
- [X] T040 [US4] Implement `BleTransport` (Kable: serviços, par, sondagem `ATI` 2 s FR-01-07, MTU, fragmentação, status 133, erros FR-01-09 → data-model.md `LinkError.kind`) in `transport/android/src/main/kotlin/<pkg>/transport/android/BleTransport.kt` (T-032)
- [X] T041 [P] [US4] Implement `ClassicTransport` (SPP seguro → inseguro, vigia de timeout, `cancelDiscovery`, erros FR-01-09 → data-model.md `LinkError.kind`) in `transport/android/src/main/kotlin/<pkg>/transport/android/ClassicTransport.kt` (T-033)
- [X] T042 [US4] Implement BLE/Classic connect flow and GATT Inspector screen with manual pair change (FR-01-06, FR-01-10) in `app/src/main/kotlin/<pkg>/feature/commlab/gatt/` (T-040)

---

## Phase 7: User Story 5 — Exportar log e relatório (P2)

**Goal**: compartilhar log e relatório com VIN mascarado por padrão

**Independent Test**: exportar após uma bateria e conferir o VIN mascarado no relatório e nos RX

- [X] T043 [US5] Implement export (cópias mascaradas em `cacheDir/export/`, `FileProvider`, `ACTION_SEND_MULTIPLE`, opção "mascarar VIN" ligada) in `app/src/main/kotlin/<pkg>/feature/commlab/reports/Exporter.kt` and `app/src/main/res/xml/file_paths.xml` (FR-01-19, T-042)

---

## Phase 8: User Story 6 — Replay (P3)

**Goal**: reproduzir um log exportado como adaptador

**Independent Test**: abrir log em replay → terminal e bateria reproduzem as respostas (AC-01-6)

- [X] T044 [P] [US6] Write tests then implement `ReplayTransport` (estrito e dicionário, latência original/acelerada) in `core/transport/src/main/kotlin/<pkg>/core/transport/ReplayTransport.kt` (T-021)
- [X] T045 [US6] Implement replay selection (abrir arquivo pelo seletor do sistema ou relatório salvo) in `app/src/main/kotlin/<pkg>/feature/commlab/replay/` (T-043)

---

## Phase 9: Polish & Cross-Cutting

- [X] T046 Review P6 lock across Comm Lab screens, `StrictMode` in debug (NFR-03) and Kermit release config without VIN/GPS (NFR-12, P7) in `app/src/main/kotlin/<pkg>/` (T-044)
- [X] T047 [P] Update `README.md`, `CHANGELOG.md` (0.1.0) and `docs/` with how to build, test and run the emulator
- [X] T048 Run quickstart.md §1–§3 (N0/N1): `./gradlew check`, CLI contra o emulador, app no AVD; registrar o resultado
- [ ] T049 [Manual — M5] Bancada e carros (T-050…T-053): matriz §7.6, gate §7.7, fixtures de campo mascaradas e testes de regressão

---

## Dependencies & Execution Order

- Setup (T001–T006) → Foundational (T007–T017) → histórias.
- US1 (T018–T023) é o MVP. US2 depende de US1 só no app (T033/T034 usam `CommLabConnection`); o núcleo
  da US2 (T024–T031) e a CLI (T032) dependem apenas da Fase 2 + `TcpTransport` (T018).
- US3 e US4 dependem da Fase 2; US4 usa o scanner da US3 no app (T042 depois de T038).
- US5 depende de US2 (relatório) e de T017 (máscara). US6 depende de T010 (codec JSONL).
- Polish por último; T049 é manual (hardware) e fecha o gate.

## Parallel Opportunities

- T002 ‖ T003; T006 ‖ T005.
- Fase 2: T007 ‖ T010 ‖ T017 (arquivos diferentes).
- US2: T024 ‖ T025 ‖ T027.
- Transportes independentes (§10): T018 ‖ T044; T040 ‖ T041; T035 ‖ T039.

## Implementation Strategy

1. **MVP**: Setup + Foundational + US1 → validar no AVD contra o emulador.
2. **Bateria**: US2 núcleo + CLI → AC-01-1 no notebook; depois telas.
3. **Hardware**: US3 + US4 (precisam do clone para validar de verdade).
4. **Evidência**: US5 + US6.
5. **Gate**: T049 em campo, pelo desenvolvedor.

---

## Phase 10: Convergence

- [ ] T050 Add Compose UI tests (terminal blocking a forbidden command, status bar states) in `app/src/androidTest/kotlin/<pkg>/feature/commlab/` per plan: Testing — Compose UI Test (partial)
- [ ] T051 Let the user choose which tests the battery runs (app screen and CLI `--tests`) in `app/src/main/kotlin/<pkg>/feature/commlab/battery/BatteryScreen.kt` and `tools/cli/src/main/kotlin/<pkg>/tools/cli/Args.kt` per FR-01-15 (partial)
- [ ] T052 Expose replay speed (original or accelerated, data-model.md `ReplayTransport` latency factor) in `app/src/main/kotlin/<pkg>/feature/commlab/reports/ReportsScreen.kt` per FR-01-21 (partial)
- [X] T053 Emit `SessionState.RECONNECTING` during the single reconnection attempt in `core/protocol/src/main/kotlin/<pkg>/core/protocol/commlab/CommLabRunner.kt` per data-model.md `SessionState` transitions (partial)
- [ ] T054 Map initialization errors and battery block reasons to codes rendered from `strings.xml` in `app/src/main/kotlin/<pkg>/feature/commlab/` per Constitution P10 (partial)
