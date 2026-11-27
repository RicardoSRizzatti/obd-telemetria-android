# Changelog

Formato baseado em [Keep a Changelog](https://keepachangelog.com/pt-BR/1.1.0/); versões em SemVer
(`versionName`). 0.1.0 = F01.

## [0.1.0] — não publicado

### Adicionado

- **F01 — Laboratório de Comunicação** (`specs/001-comm-lab/`):
  - Núcleo JVM: framer ELM327, normalizador e detector das mensagens do Apêndice B, `CommandGuard`
    somente leitura (§6.8), sessão serializada com timeouts e ressincronização, inicialização do
    Apêndice A, parser OBD (quadro único, várias ECUs, ISO-TP com e sem header, CAN 29 bits, K-Line,
    multi-PID, NRC), catálogo do Apêndice C, VIN e máscara.
  - Bateria T01–T09 com estratégias S1–S5, predefinições Rápida/Completa/Gate, bloqueio e pausa por
    velocidade (P6), uma reconexão quando o link cai (FR-01-24) e relatório JSON/Markdown (E.2).
  - Log bruto JSONL (E.1) ligado por padrão, limite de 50 MB, exportação com VIN mascarado e replay
    (estrito e dicionário).
  - Transportes TCP, BLE (Kable) e Bluetooth Clássico (RFCOMM), com varredura, candidatos OBD, "dual" e
    inspetor GATT com troca manual do par.
  - App Compose: conexão por rede, varredura, inspetor GATT, terminal, bateria e relatórios.
  - CLI de bancada (`:tools:cli`) e lançador do ELM327-emulator com o carro parado.
- Qualidade: Spotless/ktlint, detekt 2.0 (ADR 0006), Android Lint, Kover ≥ 80% em `:core:*`, CI no
  GitHub Actions.

### Corrigido durante a validação N1

- Sessão tratava um transporte reconectado como ainda desconectado (corrida com o observador de estado).
- Exportação não mascarava o VIN em respostas `0: 4902…` (formato do ELM327-emulator); virou fixture de
  regressão.
- Android 17: conexões TCP para a rede local exigem `ACCESS_LOCAL_NETWORK` (ADR 0007).
