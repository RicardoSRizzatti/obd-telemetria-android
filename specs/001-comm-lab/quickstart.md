# Quickstart — validar a F01 de ponta a ponta

Roteiro de validação (não é guia de implementação). Comandos a partir da raiz do repositório, no
Windows (PowerShell). Contratos: [core-interfaces](contracts/core-interfaces.md),
[formatos](contracts/file-formats.md), [CLI](contracts/cli.md).

## 0. Pré-requisitos

- Android Studio 2026.2+ com SDK `platforms;android-37.0` e `build-tools;37.0.0`.
- `JAVA_HOME` apontando para o JBR do Android Studio:
  `$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"`.
- Python 3.11+ e o ELM327-emulator num venv: ver `tools/emulator/README.md`.

## 1. Núcleo (N0) — sem hardware

```powershell
./gradlew check
./gradlew koverHtmlReport   # cobertura de :core:* ≥ 80%
```

Esperado: tudo verde. Cobre framer (fragmentação byte a byte), normalizador, Apêndice B,
`CommandGuard` (tabela completa), sessão (timeouts, `STOPPED`, reinício), parser OBD, decodificadores,
VIN, `ReplayTransport`, `TcpTransport` (servidor local) e `CommLabRunner` contra o `FakeTransport`.

## 2. Emulador + CLI (N1) — AC-01-1 sem Android

```powershell
./tools/emulator/start-emulator.ps1            # cenário car, carro parado, porta 35000
./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery --preset quick"
```

Esperado: `build/commlab/*_report.md` com T01–T06 `PASSED` ou `NOT_SUPPORTED`, tabela do T07 com
números, T08 `PASSED`, T09 `SKIPPED` e os PIDs do cenário `car` listados.

## 3. App no Android Emulator (N1) — AC-01-1, AC-01-4, AC-01-6

1. Com o emulador de ELM327 rodando, `./gradlew :app:installDebug` num AVD (API 37).
2. Comm Lab → Conectar por rede → atalho **Emulador (10.0.2.2:35000)** → Conectar (no Android 17, permitir o acesso a dispositivos por perto/rede local — ADR 0007).
3. Terminal: `ATZ`, `ATI`, `0100` → TX/RX com timestamp; alternar ASCII/hex.
4. Terminal: `04` e `ATPP0E` → bloqueados com motivo; o log bruto não tem `TX` deles (AC-01-4).
5. Bateria → predefinição Rápida → Iniciar → relatório gerado; Exportar → VIN mascarado.
6. Relatórios → abrir o log exportado em **Replay** → repetir o passo 3 e a bateria (AC-01-6).
7. Desligar o emulador no meio da bateria → "Desconectado", teste INTERROMPIDO, uma tentativa de
   reconexão e relatório parcial exportável (AC-01-5, FR-01-24).

## Resultado registrado (2026-11-27)

§1–§3 executados: `./gradlew check` verde; CLI e app no AVD API 37 contra o ELM327-emulator com
AC-01-1, AC-01-4 e AC-01-6 verificados. Detalhes em `docs/campo/README.md` (rodada N1).

## 4. Bancada e carro (N2–N4) — marco M5, manual

Seguir §7.4 e §7.5 da especificação técnica com o clone, o Poco M5s, o Basalt e o Onix: varredura
(AC-01-2), inspetor GATT, bateria completa (AC-01-3) e o gate §7.7. Versionar as fixtures mascaradas
em `core/testing/src/main/resources/fixtures/field/` e o resumo em `docs/campo/`.
