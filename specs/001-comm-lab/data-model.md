# Data Model — F01 Comm Lab

Tipos de domínio (Kotlin puro). Pacote base `io.github.ricardosrizzatti.obdtelemetria`. Na F01 não
há banco de dados: o estado vive em memória e a evidência vai para arquivos (log bruto JSONL e
relatório JSON/Markdown).

## `:core:model`

| Tipo | Campos / valores | Regras |
|---|---|---|
| `TransportKind` | `BLE, CLASSIC, TCP, REPLAY, FAKE` | — |
| `LinkErrorKind` | `NO_PERMISSION, BLUETOOTH_OFF, LOCATION_OFF, OUT_OF_RANGE, REFUSED, NOT_ELM, TIMEOUT, IO` | Mensagens específicas de FR-01-09 (texto no app via `strings.xml`) |
| `LinkError` | `kind`, `message` | — |
| `LinkState` | `Idle`, `Connecting`, `Connected(details)`, `Failed(error)`, `Closed` | §6.4 |
| `SessionState` | `DISCONNECTED, LINK_UP, RESETTING, CONFIGURING, PROTOCOL_SEARCH, READY, BUSY, ERROR, RECONNECTING` | Transições abaixo |
| `ElmStatus` | `OK, DATA, NO_DATA, UNKNOWN_COMMAND, UNABLE_TO_CONNECT, CAN_ERROR, BUS_ERROR, BUS_BUSY, FB_ERROR, DATA_ERROR, RX_ERROR, BUFFER_FULL, STOPPED, LV_RESET, ACT_ALERT, ADAPTER_ERROR, ADAPTER_RESET, NEGATIVE_RESPONSE, TIMEOUT, BLOCKED, LINK_LOST` | Mapeamento do Apêndice B; `isError` = tudo exceto `OK`, `DATA`, `NO_DATA`, `UNKNOWN_COMMAND`, `NEGATIVE_RESPONSE` |
| `ObdProtocol` | `AUTO('0')`, `J1850_PWM('1')`, `J1850_VPW('2')`, `ISO_9141_2('3')`, `KWP_5BAUD('4')`, `KWP_FAST('5')`, `CAN_11_500('6')`, `CAN_29_500('7')`, `CAN_11_250('8')`, `CAN_29_250('9')`, `J1939('A')` | `isCan`, `isCan11`; `fromDpn("A6")` → `CAN_11_500`, `auto = true` |
| `AdapterInfo` | `elmVersion`, `description` (`AT@1`), `isStn`, `stnInfo`, `voltage: Double?`, `unsupportedCommands: List<String>` | `isStn` = `STI` não respondeu `?` |
| `ConnectionProfile` | `protocol: ObdProtocol = AUTO` | Mínimo na F01 (protocolo fixo opcional na inicialização); a F02 amplia (FR-02-01) |
| `PidKey` | `value: String` | Formatos `01.0C`, `22.1310@7E0`, `APP.GPS_SPEED` (§6.4) |
| `PidClass` | `FAST, MEDIUM, SLOW, ON_CONNECT` | Padrões do Apêndice C |
| `TestId` | `T01 … T09` | — |
| `TestStatus` | `PASSED, FAILED, NOT_SUPPORTED, SKIPPED, INTERRUPTED` | Nomes iguais no JSON |
| `TestResult` | `id`, `status`, `durationMs`, `notes` | — |
| `Strategy` | `S1 … S5` | Cumulativas (FR-01-15) |
| `ThroughputRow` | `strategy`, `pids`, `pidsPerSecond`, `latencyP50Ms`, `latencyP95Ms`, `latencyMaxMs`, `errorRate`, `status`, `approved` | `status = FAILED` se `errorRate > 0.05`; `approved` se `errorRate ≤ 0.05` |
| `Vin` (utilitário) | `isValid(vin)`, `mask(vin)` | 17 caracteres, sem `I`, `O`, `Q`; máscara mantém posições 1–3 e 10 |

## `:core:transport`

| Tipo | Campos | Regras |
|---|---|---|
| `GattProperty` | `READ, WRITE, WRITE_NO_RESPONSE, NOTIFY, INDICATE` | — |
| `GattCharacteristic` | `uuid`, `properties` | UUID em maiúsculas, forma longa |
| `GattService` | `uuid`, `characteristics` | — |
| `WriteType` | `WITH_RESPONSE, WITHOUT_RESPONSE` | Prefere `WITHOUT_RESPONSE` |
| `BlePair` | `serviceUuid`, `writeUuid`, `notifyUuid`, `writeType`, `source` (`KNOWN_PROFILE`/`HEURISTIC`/`MANUAL`) | — |
| `KnownBleProfile` | `serviceUuid`, `writeUuid`, `notifyUuid`, `confidence` | Tabela do Apêndice D, sem inventar |
| `DiscoveredDevice` | `name`, `address`, `rssi`, `serviceUuids`, `radios: Set<Radio>`, `bonded`, `obdCandidate` | `Radio = BLE, CLASSIC`; `dual` = as duas |
| `RawLogEntry` | `Meta(v, app, phone, android, transport, adapter, startedAt)`, `Tx(t, data, hex?)`, `Rx(t, data, hex?)`, `Event(t, event, detail)` | Apêndice E.1 |

## `:core:protocol`

| Tipo | Campos | Regras |
|---|---|---|
| `ElmResponse` | `command`, `lines`, `raw`, `status`, `latency`, `blockedReason?` | `lines` normalizadas (R5) |
| `GuardContext` | `allowMonitorAll` (só Comm Lab) | — |
| `GuardDecision` | `Allow`, `Deny(reason)` | §6.8 |
| `ObdRequest` | `service`, `pids`, `responseCount?` | Até 6 PIDs, só serviço `01` com multi-PID |
| `HeaderMode` | `NONE, CAN_11, CAN_29, KLINE` | — |
| `ObdMessage` | `ecu?` (header), `bytes` | Payload já remontado |
| `ObdResult` | `Values(map<PidKey, DecodedValue>, ecus)`, `Raw(messages)`, `NoData`, `Negative(nrc)`, `Corrupt(reason)`, `Failed(status)` | Validação de §6.6.2 |
| `PidDefinition` | `pid`, `key`, `bytes`, `unit`, `min`, `max`, `defaultClass`, `decode(IntArray): Double` | Apêndice C |
| `BatteryPreset` | `QUICK(10 s, 1 min)`, `FULL(30 s, 5 min)`, `GATE(30 s, 30 min)` | Clarificação 2026-11-27 |
| `BatteryConfig` | `tests: Set<TestId>`, `t07PerCombination`, `t08Duration`, `t03Timeout = 15 s`, `t09Enabled`, `reconnectTimeout = 15 s` | — |
| `BatteryEvent` | `Started`, `TestStarted(id)`, `TestFinished(result)`, `ThroughputMeasured(row)`, `Paused(reason)`, `Resumed`, `LinkLost`, `Reconnected(ms)`, `Finished(report)` | Fluxo para UI e CLI |
| `CommLabReport` | Campos do Apêndice E.2 (+ `throughput[].latencyMaxMs`, `throughput[].status`, `throughput[].approved`, `preset`) | `schema = 1` |

## Transições de `SessionState` (§6.6.3)

```
DISCONNECTED → LINK_UP            (transporte conectou)
LINK_UP → RESETTING               (initialize: ATZ)
RESETTING → CONFIGURING           (ELM327 respondeu)
CONFIGURING → PROTOCOL_SEARCH     (0100 enviado após ATSP0)
PROTOCOL_SEARCH → READY           (4100… ou UNABLE TO CONNECT tratado)
READY ⇄ BUSY                      (execute em andamento)
* → RESETTING                     (ELM327 v… / LV RESET inesperado)
* → ERROR                         (sem prompt após ressincronização, ATZ sem resposta)
* → DISCONNECTED                  (link fechado ou perdido)
DISCONNECTED → RECONNECTING       (só a bateria, uma vez — FR-01-24)
```
