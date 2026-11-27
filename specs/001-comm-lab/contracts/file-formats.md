# Contrato — formatos de arquivo

Fonte: Apêndice E. Os dois formatos são versionados (`v`/`schema`) e qualquer mudança incompatível
sobe a versão.

## Log bruto — JSONL (`*_raw.jsonl`)

Uma linha JSON por evento, UTF-8, `\n` entre linhas.

```json
{"v":1,"type":"meta","app":"0.1.0","phone":"Xiaomi Poco M5s","android":"13","transport":"BLE","adapter":"OBDII","startedAt":"2026-12-01T10:00:00-03:00"}
{"t":0,"dir":"TX","data":"ATZ\r"}
{"t":812,"dir":"RX","data":"\r\rELM327 v1.5\r\r>"}
{"t":815,"dir":"EV","event":"STATE","detail":"CONFIGURING"}
```

- `t`: ms monotônicos desde o início da sessão (inteiro).
- `dir`: `TX`, `RX` ou `EV`. `TX`/`RX` têm `data` (texto com escapes JSON) e `hex` quando houver byte
  fora de `0x20–0x7E` exceto `\r`/`\n`. `EV` tem `event` e `detail`.
- Eventos usados na F01: `STATE`, `BLOCKED`, `TIMEOUT_RESYNC`, `STOPPED_VIOLATION`, `UNSOLICITED`,
  `LINK_LOST`, `RECONNECTED`, `TEST_START`, `TEST_END`, `LOG_LIMIT`, `PAUSED`, `RESUMED`.
- Limite: 50 MB por sessão; ao atingir, grava um `EV` `LOG_LIMIT` e para.
- Exportação com "mascarar VIN": todo VIN conhecido da sessão é trocado pela máscara também dentro de
  `data` dos `RX`, tanto em texto ASCII quanto na forma hexadecimal da resposta `49 02`.
- Leitura (replay): linhas inválidas são ignoradas e contadas; a primeira linha `meta` é opcional.

## Relatório do Comm Lab — JSON (`*_report.json`) e Markdown (`*_report.md`)

Campos do Apêndice E.2, mais os acréscimos marcados com ➕:

```json
{
  "schema": 1,
  "createdAt": "2026-12-01T10:12:00-03:00",
  "app": { "version": "0.1.0", "build": 1 },
  "phone": { "manufacturer": "Xiaomi", "model": "…", "android": "13", "sdk": 33 },
  "preset": "FULL",
  "adapter": {
    "transport": "BLE", "name": "OBDII", "address": "…", "dual": false,
    "ble": { "service": "FFF0", "write": "FFF2", "notify": "FFF1", "writeType": "WITHOUT_RESPONSE", "mtu": 23 },
    "elmVersion": "ELM327 v1.5", "isStn": false, "voltage": 12.4, "unsupportedCommands": ["ATAT2"]
  },
  "vehicle": {
    "vinMasked": "9BG******P*******", "protocol": "A6",
    "protocolName": "ISO 15765-4 CAN 11 bits 500 kbps", "ecus": ["7E8"],
    "supportedPids01": ["04", "05", "0B", "0C", "0D", "0F", "11"], "supportedPids09": ["02"]
  },
  "tests": [ { "id": "T01", "status": "PASSED", "durationMs": 3200, "notes": "" } ],
  "throughput": [
    { "strategy": "S2", "pids": 4, "pidsPerSecond": 9.8, "latencyP50Ms": 95, "latencyP95Ms": 160,
      "latencyMaxMs": 210, "errorRate": 0.0, "status": "PASSED", "approved": true }
  ],
  "rawLogFile": "2026-12-01_1000_raw.jsonl"
}
```

- ➕ `preset`: predefinição da bateria (`QUICK`, `FULL`, `GATE`).
- ➕ `throughput[].latencyMaxMs`, `status` e `approved` (FR-01-15).
- `ble` é `null` fora do BLE. `vinMasked` é `null` quando o VIN não foi lido.
- O relatório nunca contém o VIN completo (P7).
- O Markdown traz as mesmas informações em tabelas, em pt-BR.
