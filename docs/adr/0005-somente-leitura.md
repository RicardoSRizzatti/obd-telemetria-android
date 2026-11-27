# ADR 0005 — Somente leitura (CommandGuard)

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §2 (P1), §3.2, §6.8

## Contexto

O app envia comandos a adaptadores e, por meio deles, a ECUs de veículos reais. Comandos de escrita, apagamento, mudança de sessão de diagnóstico ou acionamento de atuadores podem danificar o veículo ou criar riscos de segurança. A escrita na ECU é escopo do App 2, em outro repositório.

## Decisão

- Todo comando enviado ao adaptador, inclusive os digitados no terminal manual, passa por um `CommandGuard` com **lista de permissões**: o que não estiver na lista é negado.
- Comandos AT/ST e serviços OBD/UDS permitidos e negados seguem exatamente a tabela da §6.8.
- Apagar DTC (modo `04` e serviço `14`) está fora desta versão: o botão não existe.
- Um comando negado não é transmitido; o motivo é mostrado ao usuário e o evento fica no log bruto.
- O `CommandGuard` tem testes obrigatórios cobrindo cada item permitido e negado.

## Consequências

- Algumas ferramentas de diagnóstico avançado (rotinas, atuadores) ficam impossíveis neste app, por desenho.
- Ampliar a lista de permissões exige um novo ADR e mudança da constituição (P1).
