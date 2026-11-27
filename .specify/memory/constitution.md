# Constituição do OBD Telemetria (App 1)

Fonte: `docs/especificacao-tecnica.md` §2. "DEVE" e "NÃO DEVE" são obrigatórios.

## Core Principles

### P1 — Somente leitura (INEGOCIÁVEL)

O app NÃO DEVE enviar à ECU nenhum serviço que escreva, apague, reprograme, mude sessão de
diagnóstico ou acione atuadores. Todo comando, inclusive os digitados no terminal manual, DEVE
passar por um `CommandGuard` com lista de permissões (§6.8): o que não está na lista é negado.
Apagar DTC (modo `04`) está fora desta versão. Um comando negado NÃO DEVE ser transmitido.

*Razão:* o app fala com veículos reais; escrita na ECU é escopo do App 2 (ADR 0005).

### P2 — Transporte desacoplado

Toda comunicação DEVE passar por uma única interface `ObdTransport`. As camadas acima NÃO DEVEM
saber se o link é BLE, Clássico, TCP, replay ou falso.

### P3 — Núcleo em Kotlin puro

Protocolo, parser, decodificação, escalonador e modelos NÃO DEVEM depender do Android SDK. Ficam
em módulos JVM, testáveis no notebook e prontos para virar Kotlin Multiplatform (ADR 0003).

### P4 — Teste antes no núcleo

Código de `:core:*` DEVE nascer com teste (teste escrito e falhando antes da implementação). A
cobertura de linhas desses módulos DEVE ficar em 80% ou mais (Kover). Todo bug de campo DEVE
virar fixture + teste de regressão.

### P5 — Observável por padrão

Todo byte trocado com o adaptador DEVE poder ser gravado com timestamp (log bruto) e exportado.
PIDs/s, latência e taxa de erro DEVEM estar sempre visíveis.

### P6 — Segurança do motorista

Acima de 5 km/h, telas de configuração, terminal e bateria de testes DEVEM ficar bloqueados. O
painel é só leitura.

### P7 — Privacidade (LGPD)

Os dados DEVEM ficar no aparelho. Nada sai sem ação explícita do usuário (compartilhar um
arquivo). O MVP NÃO DEVE incluir analytics nem SDKs de terceiros que façam rede. VIN e GPS são
dados pessoais: DEVEM ser mascarados na exportação por padrão, e DEVE existir a opção de apagar
tudo. Em release, VIN e GPS NÃO DEVEM aparecer no Logcat.

### P8 — Adaptador ruim é o caso normal

O app DEVE assumir clones: timeout em toda operação, retentativas limitadas, detecção de resposta
corrompida e desligamento automático de otimizações que causem erro. A UI NUNCA DEVE travar
esperando o adaptador.

### P9 — Simplicidade

Só o que a feature atual pede: sem backend, sem conta de usuário e sem monetização no MVP
(ADR 0004). Dependência nova DEVE ser justificada num ADR em `docs/adr/`.

### P10 — Idioma e unidades

UI em pt-BR via `strings.xml` (pronta para tradução). Código, identificadores e mensagens de
commit em inglês. Documentação em pt-BR. Unidades métricas (km/h, °C, kPa, L/h).

## Restrições de escopo e domínio

- O agente de código NÃO DEVE inventar UUIDs, PIDs, fórmulas nem comandos: usa os apêndices de
  `docs/especificacao-tecnica.md` ou marca "a confirmar".
- Fora do escopo deste repositório: qualquer escrita na ECU, iOS, backend, nuvem, contas, Android
  Auto, escuta passiva do CAN, protocolo binário do Hardware 1 e adaptadores Wi-Fi reais (§3.2).
- Plataforma: Android, `minSdk 26`, `targetSdk`/`compileSdk 37`. Nada bloqueante na main thread.

## Fluxo de desenvolvimento

- Spec-Driven Development com o Spec Kit: uma feature por vez, na ordem F01 → F06, cada uma com
  `spec.md`, `plan.md` e `tasks.md` em `specs/NNN-*/`.
- F01 é o gate: nenhuma outra feature começa antes de o gate da §7.7 ser aprovado.
- Tarefas pequenas (até ~300 linhas de diff), cada uma com seu teste.
- Definição de pronto por tarefa: teste escrito e passando, `./gradlew check` verde, documentação
  atualizada se o comportamento mudou e um commit (Conventional Commits, em inglês).
- Merge de uma feature só quando os critérios de aceitação dela passarem.

## Governance

- Esta constituição prevalece sobre outras práticas do repositório. `docs/especificacao-tecnica.md`
  é a fonte da verdade dos requisitos; se uma decisão mudar, atualize-a (ou crie um ADR) antes de
  mudar o código.
- Mudar a constituição exige subir a versão dela (SemVer: MAJOR para remover ou redefinir
  princípio, MINOR para princípio ou seção nova, PATCH para redação) e registrar o motivo num ADR
  em `docs/adr/`.
- Todo plano (`/speckit-plan`) DEVE passar pelo "Constitution Check"; violações exigem
  justificativa na tabela de complexidade do plano.
- Revisões e PRs DEVEM verificar conformidade com P1–P10. Orientação de execução fica em
  `CLAUDE.md`.

**Version**: 1.0.0 | **Ratified**: 2026-11-27 | **Last Amended**: 2026-11-27
