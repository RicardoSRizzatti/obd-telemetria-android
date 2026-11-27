# ADR 0007 — Permissão de rede local para o transporte TCP (Android 17)

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §6.10, FR-01-03, FR-01-09; specs/001-comm-lab/research.md R17

## Contexto

Na validação N1 do app no Android Emulator (API 37) contra o ELM327-emulator em `10.0.2.2:35000`, a
conexão TCP terminava em timeout. O log do sistema mostrou `InetDiagMessage: Destroyed live tcp
sockets for uids={<app>}` logo após a tentativa. O Android 17 aplica a **proteção de rede local** a
apps com `targetSdk` 37: abrir conexões para endereços da rede local (como `10.0.2.2` e
`192.168.0.10`, o padrão de adaptadores Wi-Fi) exige a permissão
`android.permission.ACCESS_LOCAL_NETWORK` (desde a API 37.0, `protectionLevel` *dangerous*, ou seja,
pedida em tempo de execução). A §6.10 da especificação não a previa.

## Decisão

- Declarar `ACCESS_LOCAL_NETWORK` no manifesto do `:app`, junto com o `INTERNET` que o transporte TCP já
  usa (a permissão entra com a feature que a usa, §6.10).
- No Android 17+, pedir a permissão **no contexto**, ao tocar em "Conectar" na conexão por rede, com
  explicação; se negada, mostrar a mensagem específica (FR-01-09) e o atalho para as configurações do
  app. Nas versões anteriores nada muda.
- O núcleo continua sem saber de permissões (P3): a verificação fica na tela de conexão do app.

## Consequências

- O transporte TCP volta a funcionar no Android 17 (emulador no notebook e, no futuro, adaptador
  Wi-Fi).
- Mais uma permissão de tempo de execução para o usuário conceder; ela não dá acesso à internet nem a
  dados pessoais (P7 mantido).
- A §6.10 da especificação técnica foi atualizada.
