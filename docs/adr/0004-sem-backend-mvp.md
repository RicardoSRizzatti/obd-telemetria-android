# ADR 0004 — Sem backend no MVP

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §2 (P7, P9), §3.2, NFR-08

## Contexto

O MVP é telemetria local. VIN e GPS são dados pessoais pela LGPD. Um backend acrescentaria contas, infraestrutura, termos de uso e superfície de vazamento, sem ajudar a validar a comunicação com o adaptador.

## Decisão

- Nenhum backend, nuvem, conta de usuário, analytics ou SDK de terceiros que faça rede no MVP.
- Todos os dados ficam no armazenamento privado do app (Room, DataStore e arquivos).
- Dados só saem do aparelho por ação explícita do usuário (compartilhamento do Android), com VIN mascarado por padrão.
- A única conexão de rede permitida é o TCP escolhido pelo usuário (emulador de ELM327 e, no futuro, adaptador Wi-Fi).

## Consequências

- Revisão da Play mais simples e conformidade com a LGPD facilitada.
- Sem sincronização entre aparelhos e sem backup na nuvem gerenciado pelo app.
- Cada nova dependência precisa ser revisada quanto a acesso à rede (NFR-08).
