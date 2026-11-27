# Testes de bancada e de campo (N2–N4)

Resumos dos testes com hardware real (§7.4, §7.5). Um arquivo por rodada:
`AAAA-MM-DD_<adaptador>_<carro-ou-bancada>.md`, com o relatório do Comm Lab e o log bruto **exportados
com o VIN mascarado** versionados em `core/testing/src/main/resources/fixtures/field/<mesmo nome>/`.

## Matriz (§7.6)

| Adaptador | Transporte | Carro | Celular | Status |
|---|---|---|---|---|
| ELM327-emulator 4.0.0 | TCP | Cenário `car` | Android Emulator (API 37) | ✅ 2026-11-27 — ver abaixo |
| ELM327-emulator | TCP | Cenário `car` | Poco M5s (Wi-Fi) | ☐ |
| Clone V1.5 | BLE (se houver) | Bancada | Poco M5s | ☐ |
| Clone V1.5 | Clássico (se houver) | Bancada | Poco M5s | ☐ |
| Clone V1.5 | Melhor transporte | Basalt 2026 | Poco M5s | ☐ |
| Clone V1.5 | Melhor transporte | Onix 2023 | Poco M5s | ☐ |

## Gate da F01 (§7.7)

| # | Critério | Status |
|---|---|---|
| 1 | Conexão + inicialização em ≥ 9/10 tentativas com o clone, por transporte | ☐ |
| 2 | Protocolo, ECUs, PIDs e VIN nos dois carros (ou causa documentada) | ☐ |
| 3 | Tabela do T07 nos dois carros; melhor estratégia como padrão do perfil | ☐ |
| 4 | 30 min de polling sem crash, memória estável (< 10% após aquecimento) — predefinição **Gate** | ☐ |
| 5 | Reconexão após ciclo de ignição em ≤ 15 s (T09) | ☐ |
| 6 | Fixtures reais mascaradas versionadas e usadas em testes de regressão | ☐ |

## Rodada N1 — 2026-11-27 (sem hardware)

- **CLI de bancada** contra `parked_car.py`: T01–T06 PASSOU, T07 com tabela (S4 NÃO SUPORTADO: o
  emulador responde `?` a multi-PID), T08 PASSOU, T09 PULADO (guiado).
- **App no AVD `Medium_Phone_API_37.0`** contra o mesmo emulador em `10.0.2.2:35000`: conexão e
  inicialização, terminal com TX/RX, `04` bloqueado sem TX no log (AC-01-4), bateria Rápida concluída
  com relatório salvo (AC-01-1), exportação com VIN mascarado e replay (AC-01-6).
- Descobertas que viraram correções: permissão `ACCESS_LOCAL_NETWORK` no Android 17 (ADR 0007) e
  máscara do VIN no formato `0: 4902…` (fixture `emu_vin_can_mixed_spacing`).
