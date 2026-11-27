# ADR 0002 — Kable para BLE

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §6.1, §6.5.1, §6.10

## Contexto

A API BLE do Android é baseada em callbacks, tem erros conhecidos (status 133, filas de operações GATT) e não existe no iOS. O projeto precisa de varredura, descoberta de serviços, escrita (com e sem resposta), notificações e MTU, tudo com coroutines.

## Decisão

Usar a biblioteca **Kable** (`com.juul.kable`, Apache-2.0), versão fixada no catálogo `gradle/libs.versions.toml`, encapsulada no módulo `:transport:android` atrás da interface `ObdTransport`.

- As permissões BLE são declaradas à mão no manifesto (§6.10); o artefato de permissões padrão do Kable não é usado.
- Nenhuma camada acima de `:transport:android` conhece tipos do Kable.

## Consequências

- API em coroutines/Flow, coerente com o resto do app.
- Kable é multiplataforma (Android, iOS, JS), o que facilita o BLE no iOS no futuro.
- Mais uma dependência de terceiros a acompanhar. Ela não faz rede (NFR-08).
