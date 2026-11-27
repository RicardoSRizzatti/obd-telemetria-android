# OBD Telemetria (App 1)

App Android de **telemetria somente leitura** com adaptador OBD2 (ELM327/STN) por Bluetooth (BLE e
Clássico) e TCP. Este repositório é desenvolvido com **Spec-Driven Development** (GitHub Spec Kit): a
especificação vem antes do código.

> Estado: **v0.1.0 — F01 Laboratório de Comunicação (Comm Lab)** implementada e validada sem hardware
> (núcleo + emulador de ELM327 + Android Emulator). O **gate da F01** (§7.7) depende dos testes de
> bancada e de campo com o adaptador e os carros — ver [`docs/campo/`](docs/campo/README.md).

## Fonte da verdade

| O quê | Onde |
|---|---|
| Especificação técnica (requisitos, arquitetura, apêndices de protocolo) | [`docs/especificacao-tecnica.md`](docs/especificacao-tecnica.md) |
| Constituição (princípios P1–P10) | [`.specify/memory/constitution.md`](.specify/memory/constitution.md) |
| Feature atual: spec, clarificações, plano, pesquisa, contratos, tarefas | [`specs/001-comm-lab/`](specs/001-comm-lab/) |
| Decisões de arquitetura | [`docs/adr/`](docs/adr/) |

Mudou uma decisão? Atualize a especificação (ou crie um ADR) **antes** do código.

## Módulos

```
:app                 Compose + Hilt: telas do Comm Lab (conexão, varredura, GATT, terminal, bateria, relatórios)
:core:model          Tipos de domínio (JVM)
:core:transport      ObdTransport, TCP, Replay, log bruto JSONL, regras de descoberta e GATT (JVM)
:core:protocol       ELM327: framer, sessão, CommandGuard, parser OBD, PIDs, bateria T01–T09, relatório (JVM)
:core:testing        FakeTransport, ElmScript e fixtures (JVM)
:transport:android   BLE (Kable), Clássico (RFCOMM), scanners e permissões
:tools:cli           CLI de bancada: roda a bateria por TCP no notebook
```

## Requisitos

- Android Studio 2026.2+ (JBR 25) com `platforms;android-37.2` e `build-tools;37.0.0`.
- No terminal: `JAVA_HOME` apontando para o JBR do Android Studio.
- Python 3.11+ para o ELM327-emulator (opcional, testes sem carro).

## Comandos

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
./gradlew check                 # testes, detekt, ktlint, Android Lint e cobertura ≥ 80% do núcleo
./gradlew :app:assembleDebug    # APK de debug
./gradlew koverHtmlReport       # relatório de cobertura

./tools/emulator/start-emulator.ps1   # ELM327-emulator, cenário car, carro parado, porta 35000
./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery --preset quick"
```

No Android Emulator, o atalho **Emulador (10.0.2.2:35000)** da tela "Conectar por rede" fala com o
ELM327-emulator do notebook. No Android 17, o app pede a permissão de rede local antes (ADR 0007).

## Regras do projeto

- **Somente leitura (P1):** todo comando passa pelo `CommandGuard`; nada que escreva, apague ou mude
  sessão na ECU é transmitido.
- **Núcleo em Kotlin puro (P3)** e **teste antes (P4)** em `:core:*`.
- **Privacidade (P7):** dados ficam no aparelho; a exportação mascara o VIN por padrão.
- **Segurança (P6):** acima de 5 km/h, terminal e bateria ficam bloqueados.
- Commits em inglês (Conventional Commits); documentação e UI em pt-BR.

## Licença

Ver [LICENSE](LICENSE).
