# ADR 0003 — Núcleo em Kotlin puro (módulos JVM)

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §2 (P2, P3, P4), §6.2

## Contexto

Protocolo ELM327, parser, decodificação SAE J1979, `CommandGuard`, escalonador e modelos são a parte mais crítica e mais testável do app. Eles precisam rodar no notebook (testes N0, CLI de bancada contra o emulador) e, no futuro, no iOS.

## Decisão

- `:core:model`, `:core:transport`, `:core:protocol`, `:core:testing` e `:tools:cli` são módulos **JVM** (plugin `kotlin("jvm")`), sem o plugin Android e sem dependência do Android SDK.
- Toda comunicação passa por `ObdTransport` (P2). As implementações Android (BLE, Clássico) ficam em `:transport:android`.
- Regra de dependência: `app → core:data, transport:android, core:protocol, core:transport, core:model`; `core:protocol → core:transport, core:model`; `core:transport → core:model`.
- Testes do núcleo com kotlin.test + JUnit 5, Turbine e kotlinx-coroutines-test; cobertura de linhas ≥ 80% (Kover).

## Consequências

- Testes rápidos sem emulador; o `FakeTransport` reproduz fragmentação, ruído e quedas.
- A conversão para Kotlin Multiplatform depois deve ser mecânica: trocar `kotlin("jvm")` por `kotlin("multiplatform")` e isolar `java.net.Socket` e `java.io`.
- Nada de `android.util.Log` no núcleo: usar Kermit (multiplataforma).
