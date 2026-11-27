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
