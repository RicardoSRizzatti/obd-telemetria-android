# CLAUDE.md — obd-telemetria-android

## Fonte da verdade
- docs/especificacao-tecnica.md (requisitos, arquitetura, apêndices de protocolo)
- .specify/ (constituição) e specs/NNN-*/ (spec, plan, tasks da feature atual)

## Regras inegociáveis
- Somente leitura: todo comando passa pelo CommandGuard (§6.8). Nunca implementar escrita na ECU.
- Núcleo (:core:*) sem dependência do Android SDK.
- Teste antes do código em :core:*. Todo bug corrigido ganha teste de regressão.
- Não inventar UUIDs, PIDs, fórmulas ou comandos AT: usar os apêndices ou marcar "a confirmar".
- Dependência nova só com ADR em docs/adr/.

## Comandos
- Build: ./gradlew :app:assembleDebug
- Tudo antes de concluir uma tarefa: ./gradlew check
- Cobertura: ./gradlew koverHtmlReport
- Emulador ELM327: python -m elm -n 35000 -s car
- CLI de bancada: ./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery"

## Estilo
- Código e commits em inglês; UI em pt-BR (strings.xml); unidades métricas.
- Coroutines/Flow; nada bloqueante na main thread.

## Ambiente local (notebook de desenvolvimento, Windows)
- JDK: o JBR do Android Studio (`C:\Program Files\Android\Android Studio\jbr`). Exportar `JAVA_HOME` para ele antes de rodar o Gradle no terminal.
- Android SDK: `%LOCALAPPDATA%\Android\Sdk` (platforms;android-37.0, build-tools;37.0.0). O caminho fica em `local.properties` (não versionado).

## Feature atual: 001-comm-lab (F01 — Comm Lab)
- Spec/plano/tarefas: specs/001-comm-lab/ (spec.md, plan.md, research.md, data-model.md, contracts/, tasks.md)
- Stack: Kotlin 2.4.21 (bytecode 17), AGP 9.5.2 com Kotlin embutido, Gradle 9.9.2, Compose BOM 2026.11.01,
  Material 3 Adaptive, Navigation Compose tipada, Hilt 2.60.1 (só :app), Kable 0.46.0, coroutines 1.11.0,
  kotlinx-serialization 1.13.0, Kermit 2.2.0; testes JUnit 5.14.5 + kotlin.test + Turbine; Kover 0.9.9;
  Spotless/ktlint 1.8.0; detekt 2.0.0-alpha.6 (ADR 0006). compileSdk 37.2 (minor), targetSdk 37.
- Módulos da F01: :core:model, :core:transport, :core:protocol, :core:testing, :transport:android,
  :tools:cli, :app (sem :core:data). FakeTransport fica em :core:testing.
- Pacote base: io.github.ricardosrizzatti.obdtelemetria
- Emulador para testes: tools/emulator/start-emulator.ps1 (cenário car com velocidade fixa em 0).
