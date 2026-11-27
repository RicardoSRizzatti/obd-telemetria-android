# OBD Telemetria — Especificação Técnica do App Android

| Campo | Valor |
|---|---|
| Versão | 0.1 (rascunho para desenvolvimento orientado por especificação) |
| Data | 26/11/2026 |
| Repositório sugerido | `obd-telemetria-android` |
| Plataforma | Android (iOS fica para depois) |
| Método | Spec-Driven Development com GitHub Spec Kit + agente de código (Claude Code) |
| Base de contexto | Docs do projeto: `pesquisa-mercado/00` a `05`, `claude/regras-de-negocio.md`, `claude/referencias-de-interface.md` |

> **Fonte da verdade.** Este arquivo vai para `docs/especificacao-tecnica.md` no repositório. Os artefatos gerados pelo Spec Kit (`spec.md`, `plan.md`, `tasks.md`) derivam dele. Se uma decisão mudar, atualize este documento (ou crie um ADR) **antes** de mudar o código.

---

## Sumário

0. [Como usar este documento com o Spec Kit](#0-como-usar-este-documento-com-o-spec-kit)
1. [Contexto](#1-contexto)
2. [Constituição do projeto](#2-constituição-do-projeto--speckitconstitution)
3. [Escopo e roadmap](#3-escopo-e-roadmap)
4. [Glossário](#4-glossário)
5. [Features](#5-features--speckitspecify)
6. [Arquitetura](#6-arquitetura--speckitplan)
7. [Estratégia de testes e plano de validação da comunicação](#7-estratégia-de-testes-e-plano-de-validação-da-comunicação)
8. [Requisitos não funcionais](#8-requisitos-não-funcionais)
9. [Estrutura do repositório e convenções](#9-estrutura-do-repositório-e-convenções)
10. [Sequência de implementação](#10-sequência-de-implementação--speckittasks)
11. [Riscos e questões em aberto](#11-riscos-e-questões-em-aberto)
- Apêndices [A](#apêndice-a--sequência-de-inicialização-do-elm327) · [B](#apêndice-b--respostas-especiais-do-elm327) · [C](#apêndice-c--catálogo-inicial-de-pids) · [D](#apêndice-d--perfis-ble-conhecidos) · [E](#apêndice-e--formatos-de-arquivo) · [F](#apêndice-f--prompts-prontos-para-o-spec-kit) · [G](#apêndice-g--referências)

---

## 0. Como usar este documento com o Spec Kit

### 0.1 Pré-requisitos

- Git, `uv` e Python 3.11+ (exigidos pelo Specify CLI).
- Android Studio (versão estável mais recente) com SDK da API 37.
- Claude Code CLI no notebook.
- Python também para o emulador de ELM327 (seção 7.3).

### 0.2 Passo a passo

1. Crie o repositório vazio `obd-telemetria-android` no GitHub e clone.
2. Copie este arquivo para `docs/especificacao-tecnica.md` e faça o primeiro commit.
3. Instale o Specify CLI fixando a release mais recente:
   ```bash
   uv tool install specify-cli --from git+https://github.com/github/spec-kit.git@vX.Y.Z
   ```
4. Na raiz do repositório:
   ```bash
   specify init --here --integration claude   # em versões antigas do Spec Kit: --ai claude
   specify check
   ```
5. Abra o Claude Code na raiz e rode `/speckit.constitution` com o prompt do [Apêndice F](#apêndice-f--prompts-prontos-para-o-spec-kit).
6. Para **cada feature, uma de cada vez e na ordem F01 → F06**, rode o ciclo:
   `/speckit.specify` → `/speckit.clarify` → `/speckit.plan` → `/speckit.checklist` (opcional) → `/speckit.tasks` → `/speckit.analyze` → `/speckit.implement` → `/speckit.converge`.
   O Spec Kit cria uma branch e uma pasta em `specs/` para cada feature.
7. Só faça o merge da branch quando os critérios de aceitação da feature passarem. Na F01, isso inclui o **gate de campo** da seção 7.7.

### 0.3 Mapa: seção deste documento → comando

| Comando | O que passar | Seções |
|---|---|---|
| `/speckit.constitution` | Princípios inegociáveis | 2 |
| `/speckit.specify` | O quê e por quê de **uma** feature, sem stack | 5.x da feature + apêndices de domínio (A, B, C, D, E) |
| `/speckit.clarify` | Pontos ambíguos | 11 (questões em aberto) |
| `/speckit.plan` | Stack, arquitetura, restrições | 6, 7, 8, 9 |
| `/speckit.tasks` | Ordem e granularidade | 10 |

### 0.4 Regras de vibecoding para este repositório

- **F01 primeiro.** Ela valida a comunicação celular ↔ OBD2 e decide os padrões das outras features.
- Tarefas pequenas (até ~300 linhas de diff), cada uma com seu teste.
- Os módulos `:core:*` são escritos com **teste antes do código**.
- Ao fim de cada tarefa: `./gradlew check` verde e um commit.
- O agente **não inventa** UUIDs, PIDs, fórmulas nem comandos: usa os apêndices ou marca "a confirmar".
- Dependência nova só com justificativa num ADR (`docs/adr/`).

---

## 1. Contexto

### 1.1 Produto e fase

Este repositório é o **App 1** do projeto "Hardware e software para acessar a ECU via OBD2": **telemetria** com adaptador OBD2 Bluetooth e celular Android.

- A **escrita na ECU** (codificação, remap, flash) é o App 2, que fica em **outro repositório** e está fora deste escopo.
- No futuro, o app vai falar também com o **Hardware 1** próprio (ESP32-S3 com CAN + K-Line e protocolo binário por BLE) e ganhar versão **iOS**. A arquitetura já prevê as duas coisas, mas nenhuma delas entra agora.

**Fase atual:** a comunicação do celular com o adaptador OBD2 **ainda não foi testada**. Por isso a primeira feature (F01) é um laboratório de comunicação, que serve ao mesmo tempo de ferramenta de diagnóstico e de critério de passagem para o resto.

### 1.2 O que já sabemos (da pesquisa do projeto)

- Os adaptadores de mercado falam o **protocolo ELM327**: texto ASCII, comandos `AT` e pedidos OBD em hexadecimal, **um pedido por vez** (síncrono). Os chips STN (OBDLink) aceitam tudo isso e mais.
- **No Android**, Bluetooth Clássico (SPP) costuma ser mais rápido e estável que BLE. **No iOS**, só BLE, Wi-Fi ou MFi funcionam. Logo, o app Android precisa suportar **os dois** rádios.
- Taxas típicas: **7–12 PIDs/s** com adaptadores comuns. Um clone pode ser cerca de 3× pior que um bom adaptador.
- Técnicas de ganho conhecidas (Torque Pro e concorrentes): pedir só o que está na tela, *adaptive timing* (`ATAT1`/`ATAT2`), dígito de quantidade de respostas (`010C1`), **multi-PID** (até 6 por pedido no CAN) e protocolo fixo por perfil.
- Frota brasileira: CAN na maioria dos carros recentes. Parte da frota anterior a ~2010–2014 usa K-Line (ISO 9141-2 / KWP2000).
- Carros de teste: **Citroën Basalt 2026** (Stellantis; pode ter *Security Gateway*, que costuma liberar a leitura OBD legislada mas bloquear PIDs estendidos e escrita) e **Chevrolet Onix sedan 2023**. O protocolo de cada um ainda precisa ser confirmado.

### 1.3 O que ainda não sabemos (e a F01 tem que responder)

1. Se o clone que temos é **BLE, Clássico ou dual**, e quais UUIDs GATT ele usa.
2. Quais comandos AT ele aceita de verdade (`ATS0`, `ATAT2`, multi-PID, dígito de respostas).
3. Se ele conecta nos dois carros, em qual protocolo e com quantas ECUs respondendo.
4. Qual taxa real de PIDs/s dá para atingir no Poco M5s.
5. Se a conexão sobrevive com a tela apagada no HyperOS/MIUI.

### 1.4 Equipamento de teste

| Item | Papel |
|---|---|
| Clone "OBD2 ELM327 Advanced V1.5" (Amazon B0CZ4PG1C8) | Adaptador de **pior caso**; rádio desconhecido |
| Poco M5s (Xiaomi) | Celular principal; atenção às restrições de bateria do sistema |
| Notebook Acer Nitro | Android Studio, Claude Code, emulador de ELM327 |
| Citroën Basalt 2026 e Chevrolet Onix sedan 2023 | Veículos de teste |
| *Futuro:* vLinker MC+, OBDLink CX, WiCAN Pro | Referências de desempenho e base do Hardware 1 |
| *Opcional:* fonte de 12 V + conector OBD fêmea | Testes de bancada sem carro (seção 7.4) |

---

## 2. Constituição do projeto (→ `/speckit.constitution`)

Princípios que valem para todas as features. "DEVE" e "NÃO DEVE" são obrigatórios.

**P1 — Somente leitura (inegociável).** O app NÃO DEVE enviar à ECU nenhum serviço que escreva, apague, reprograme, mude sessão de diagnóstico ou acione atuadores. Todo comando, inclusive os digitados no terminal manual, DEVE passar por um `CommandGuard` com lista de permissões (seção 6.8). Apagar DTC (modo 04) está fora desta versão.

**P2 — Transporte desacoplado.** Toda comunicação DEVE passar por uma única interface `ObdTransport`. As camadas acima NÃO DEVEM saber se o link é BLE, Clássico, TCP, replay ou falso.

**P3 — Núcleo em Kotlin puro.** Protocolo, parser, decodificação, escalonador e modelos NÃO DEVEM depender do Android SDK. Ficam em módulos JVM, testáveis no notebook e prontos para virar Kotlin Multiplatform (iOS) depois.

**P4 — Teste antes no núcleo.** Código de `:core:*` DEVE nascer com teste. A cobertura de linhas desses módulos DEVE ficar em 80% ou mais. Todo bug de campo DEVE virar fixture + teste de regressão.

**P5 — Observável por padrão.** Todo byte trocado com o adaptador DEVE poder ser gravado com timestamp (log bruto) e exportado. PIDs/s, latência e taxa de erro DEVEM estar sempre visíveis.

**P6 — Segurança do motorista.** Acima de 5 km/h, telas de configuração, terminal e bateria de testes DEVEM ficar bloqueados. O painel é só leitura.

**P7 — Privacidade (LGPD).** Os dados DEVEM ficar no aparelho. Nada sai sem ação explícita do usuário (compartilhar um arquivo). O MVP NÃO DEVE incluir analytics nem SDKs de terceiros que façam rede. VIN e GPS são dados pessoais: DEVEM ser mascarados na exportação por padrão, e DEVE existir a opção de apagar tudo.

**P8 — Adaptador ruim é o caso normal.** O app DEVE assumir clones: timeout em toda operação, retentativas limitadas, detecção de resposta corrompida e desligamento automático de otimizações que causem erro. A UI NUNCA trava esperando o adaptador.

**P9 — Simplicidade.** Só o que a feature atual pede: sem backend, sem conta de usuário e sem monetização no MVP. Dependência nova exige ADR.

**P10 — Idioma e unidades.** UI em pt-BR via `strings.xml` (pronta para tradução). Código, identificadores e mensagens de commit em inglês. Documentação em pt-BR. Unidades métricas (km/h, °C, kPa, L/h).

**Governança:** mudar a constituição exige subir a versão dela e registrar o motivo num ADR.

---

## 3. Escopo e roadmap

### 3.1 Dentro do MVP

| ID | Feature | Prioridade |
|---|---|---|
| F01 | Laboratório de Comunicação (Comm Lab) | P0, **gate** |
| F02 | Conexão gerenciada e reconhecimento do veículo | P1 |
| F03 | Painel ao vivo | P1 |
| F04 | Datalog e exportação | P2 |
| F05 | Diagnóstico (só leitura de DTC) | P2 |
| F06 | Perfis de veículo e PIDs customizados | P3 |

### 3.2 Fora do escopo

- Qualquer escrita na ECU: modo 04, serviços UDS/KWP de escrita, sessão, segurança, rotinas e download (ver seção 6.8). Codificação, remap e flash ficam no App 2.
- iOS, backend, nuvem, contas de usuário e monetização.
- Android Auto (pendente de verificar se a categoria de app é permitida).
- Escuta passiva do barramento CAN (exige STN ou hardware próprio).
- Protocolo binário do Hardware 1. A interface `ObdRequester` (seção 6.4) deixa o encaixe pronto.
- Adaptadores Wi-Fi reais. O transporte TCP existe para o emulador; o suporte a adaptador Wi-Fi fica no backlog.

### 3.3 Roadmap com critérios de passagem

| Release | Features | Critério para seguir |
|---|---|---|
| v0.1 "Bancada" | F01 | Gate da seção 7.7 aprovado com o clone nos dois carros |
| v0.2 "Painel" | F02, F03 | 30 min de painel estável em condução real |
| v0.3 "Registro" | F04, F05 | Sessão de 1 h gravada e exportada; DTCs lidos nos dois carros |
| v0.4 "Perfis" | F06 | Um PID customizado funcionando em um dos carros |

---

## 4. Glossário

| Termo | Significado |
|---|---|
| **ELM327** | Chip/protocolo que traduz comandos de texto em protocolos do carro. Os "ELM327" à venda hoje são cópias |
| **STN** | Família de chips da OBDLink, compatível com ELM327 e com comandos `ST` próprios |
| **Modo / serviço** | Primeiro byte de um pedido OBD (ex.: `01` dados ao vivo, `03` DTCs, `09` informações do veículo) |
| **PID** | Identificador de parâmetro dentro de um modo (ex.: `01 0C` = rotação) |
| **DTC** | Código de falha (ex.: `P0301`) |
| **Prompt `>`** | Caractere que o ELM327 envia quando está pronto para o próximo comando |
| **SPP / RFCOMM** | Perfil serial do Bluetooth Clássico |
| **GATT** | Estrutura de serviços e características do BLE |
| **MTU** | Tamanho máximo de pacote BLE |
| **Header** | Endereço CAN do pedido ou da resposta (ex.: `7E0` → ECU do motor, `7E8` ← resposta dela) |
| **ISO-TP** | Transporte de mensagens longas no CAN, em vários quadros (ex.: o VIN) |
| **Multi-PID** | Vários PIDs do modo 01 num único pedido (até 6, só no CAN) |
| **Estratégia S1–S5** | Combinações de otimização medidas no teste T07 (seção 5.1) |
| **Fixture** | Arquivo com respostas reais ou de referência usado em testes automáticos |
| **Gate** | Critério que precisa passar antes de seguir para a próxima release |

---

## 5. Features (→ `/speckit.specify`)

Convenções: `US-xx-n` é user story; `FR-xx-nn` é requisito funcional; `AC-xx-n` é critério de aceitação no formato **Dado / Quando / Então**.

### 5.1 F01 — Laboratório de Comunicação (Comm Lab) · P0 · GATE

**Objetivo.** Provar e medir a comunicação celular ↔ adaptador ↔ carro. Identificar rádio, comandos aceitos e protocolo, e gerar evidência reaproveitável: logs e relatórios que viram fixtures de teste.

**Por quê.** Nenhuma outra feature é confiável antes disso. O relatório da F01 define as configurações padrão da F02 e da F03.

**User stories**

- **US-01-1** Como desenvolvedor, quero ver os adaptadores OBD por perto (BLE e Bluetooth Clássico) para descobrir o tipo de rádio do meu.
- **US-01-2** Quero conectar escolhendo o transporte e, no BLE, ver serviços e características.
- **US-01-3** Quero mandar comandos manuais (terminal) e ver os bytes brutos.
- **US-01-4** Quero rodar uma bateria automática de testes que gere um relatório com protocolo, PIDs suportados, VIN e taxa medida.
- **US-01-5** Quero exportar o log bruto e o relatório para guardar no repositório.
- **US-01-6** Quero testar tudo sem carro, contra um emulador no notebook.

**Requisitos funcionais**

*Descoberta*

- **FR-01-01** O sistema DEVE fazer varredura BLE e listar dispositivos com nome, endereço, RSSI e UUIDs de serviço anunciados. DEVE destacar como "candidato OBD" quem anunciar um serviço do Apêndice D ou tiver no nome (sem diferenciar maiúsculas) `OBD`, `ELM`, `V-LINK`, `VLINK`, `VGATE`, `OBDLINK`, `VEEPEAK`, `ICAR` ou `KONNWEI`.
- **FR-01-02** O sistema DEVE listar os dispositivos Bluetooth Clássico já pareados e permitir uma descoberta clássica. Quando o dispositivo pedir pareamento, DEVE orientar o usuário (PIN comum `1234` ou `0000`) e abrir o pareamento do sistema.
- **FR-01-03** O sistema DEVE permitir conexão TCP por `host:porta`, com dois atalhos: `10.0.2.2:35000` (emulador rodando no notebook, visto do Android Emulator) e `192.168.0.10:35000` (padrão de adaptadores Wi-Fi).
- **FR-01-04** A varredura BLE DEVE parar sozinha após 15 s e respeitar o limite do Android de 5 inícios de varredura a cada 30 s.
- **FR-01-05** Quando o mesmo adaptador aparecer nas duas listas (BLE e Clássico), o sistema DEVE indicá-lo como "dual".

*Conexão*

- **FR-01-06** Ao conectar por BLE, o sistema DEVE descobrir os serviços e escolher automaticamente o par (característica de escrita, característica de notificação) pelo algoritmo da seção 6.5.1. O usuário DEVE poder trocar essa escolha manualmente.
- **FR-01-07** Havendo mais de um par candidato, o sistema DEVE sondar cada um enviando `ATI\r` e aceitar o primeiro que responder, em até 2 s, com texto contendo `ELM`, `STN`, `OBD` ou o prompt `>`.
- **FR-01-08** Ao conectar por Clássico, o sistema DEVE abrir RFCOMM no UUID SPP `00001101-0000-1000-8000-00805F9B34FB`, tentando primeiro o modo seguro e, se falhar, o inseguro.
- **FR-01-09** Toda conexão DEVE ter timeout (padrão 10 s) e mensagem de erro específica: sem permissão, Bluetooth desligado, localização desligada (Android 11 ou anterior), fora de alcance, conexão recusada, ou "conectou, mas não respondeu como ELM327".
- **FR-01-10** Inspetor GATT: uma tela com serviços, características, propriedades (READ, WRITE, WRITE_NO_RESPONSE, NOTIFY, INDICATE) e o MTU negociado.

*Terminal*

- **FR-01-11** Terminal com campo de comando (o `\r` é adicionado automaticamente), histórico e exibição de TX/RX com timestamp em ms, alternando entre ASCII e hexadecimal.
- **FR-01-12** Todo comando do terminal DEVE passar pelo `CommandGuard`. Um comando bloqueado mostra o motivo e não é transmitido.
- **FR-01-13** O terminal NÃO DEVE enviar um comando antes do prompt `>` do anterior (ou do timeout), para não provocar `STOPPED`.
- **FR-01-14** Atalhos de um toque: `ATZ`, `ATI`, `AT@1`, `ATRV`, `ATDP`, `ATDPN`, `STI`, `0100`, `0902`.

*Bateria de testes*

- **FR-01-15** O sistema DEVE executar uma sequência configurável de testes. Cada teste termina como PASSOU, FALHOU, NÃO SUPORTADO, PULADO ou INTERROMPIDO, com duração e observações:

| ID | Teste | Como | Passa quando |
|---|---|---|---|
| T01 | Inicialização | Sequência do Apêndice A, registrando cada resposta e quais comandos voltaram `?` | Adaptador respondeu ao reset e chegou ao prompt |
| T02 | Identificação do adaptador | `ATI`, `AT@1`, `STI`/`STDI`, `ATRV` | Versão e tensão registradas; STN detectado ou descartado |
| T03 | Protocolo | `ATSP0` + `0100` (timeout 15 s), depois `ATDP` e `ATDPN`; registrar `SEARCHING...`, `BUS INIT` e o tempo até a primeira resposta | Protocolo identificado |
| T04 | ECUs | Com `ATH1`, enviar `0100` e listar os headers que responderam (ex.: `7E8`, `7E9`); voltar a `ATH0` | Lista de ECUs registrada |
| T05 | PIDs suportados | `0100`, `0120`, `0140`… enquanto o bit de continuação indicar; também `0900` | Lista de PIDs dos modos 01 e 09 |
| T06 | VIN e calibração | `0902` (multi-quadro), `0904` e `090A` se suportados | VIN de 17 caracteres válido (ou NÃO SUPORTADO) |
| T07 | Taxa | Para N ∈ {1, 4, 8} PIDs suportados (na ordem `0C, 0D, 05, 11, 0B, 0F, 04, 10`), rodar 30 s (configurável) em cada estratégia abaixo; medir PIDs/s, latência p50/p95/máx. e % de erro | Tabela preenchida; estratégia com erro > 5% marcada FALHOU, e o teste continua |
| T08 | Estabilidade | Polling contínuo com a melhor estratégia do T07 por 5 min (30 min no gate), registrando quedas e erros | Sem queda de link e erro < 2% |
| T09 | Reconexão (guiado) | O app pede para desligar e religar a ignição (ou tirar e recolocar o adaptador) e mede o tempo até voltar a ler | Voltou a ler em ≤ 15 s |

Estratégias do T07:

| ID | Estratégia | Comando de exemplo | Aplica-se a |
|---|---|---|---|
| S1 | Padrão, com `ATAT1` | `010C` | Todos |
| S2 | S1 + dígito de quantidade de respostas | `010C1` | Todos, com uma ECU respondendo |
| S3 | S2 + `ATAT2` | `010C1` | Todos |
| S4 | S3 + multi-PID (até 6 PIDs por pedido) | `010C0D11` + dígito | Só CAN |
| S5 | S4 + endereçamento físico da ECU do motor | `ATSH7E0` + `ATCRA7E8` | Só CAN 11 bits |

Predefinições de duração (editáveis): **Rápida** (T07 10 s por combinação, T08 1 min), **Completa** (T07 30 s, T08 5 min; padrão) e **Gate** (T07 30 s, T08 30 min).

As estratégias são cumulativas. PIDs não suportados pelo veículo são pulados na escolha dos N PIDs. Se o adaptador recusar (`?`) o comando que uma estratégia acrescenta, ela fica NÃO SUPORTADO e as seguintes rodam sem ele. Cada otimização com erro ≤ 5% fica marcada como **aprovada** no relatório; essas marcações alimentam o perfil de conexão (FR-02-01).

- **FR-01-16** A bateria só DEVE começar com o veículo parado: PID `0D` = 0, ou, se a velocidade ainda não estiver disponível, confirmação explícita do usuário. Se a velocidade passar de 5 km/h durante a execução, a bateria DEVE pausar (P6).
- **FR-01-17** Ao final (ou ao ser interrompida), o sistema DEVE gerar um relatório em JSON e em Markdown conforme o Apêndice E.2, com: data, versão do app, modelo do celular e versão do Android, transporte, identificação do adaptador, UUIDs usados, veículo (VIN mascarado), protocolo, ECUs, PIDs suportados, resultado de cada teste e a tabela de taxas.

*Log bruto*

- **FR-01-18** No Comm Lab, a gravação do log bruto (Apêndice E.1) DEVE vir ligada por padrão, com limite de 50 MB por sessão.
- **FR-01-19** O log e o relatório DEVEM poder ser exportados pelo compartilhamento do Android, com a opção "mascarar VIN" ligada por padrão.

*Sem carro*

- **FR-01-20** A F01 DEVE funcionar de ponta a ponta contra o ELM327-emulator via TCP (seção 7.3).
- **FR-01-21** Modo replay: carregar um log bruto exportado e reproduzi-lo como se fosse um adaptador, para depurar sem hardware.

**Critérios de aceitação**

- **AC-01-1** *Dado* o emulador rodando no notebook, *quando* conecto por TCP e rodo a bateria, *então* T01–T06 passam (ou ficam NÃO SUPORTADO quando o cenário não tiver o dado), T07 gera números e o relatório lista os PIDs do cenário do emulador.
- **AC-01-2** *Dado* o clone ligado no carro com a ignição ligada, *quando* abro a varredura, *então* ele aparece como candidato OBD (BLE e/ou Clássico) em até 15 s.
- **AC-01-3** *Dado* o clone conectado, *quando* rodo a bateria completa, *então* recebo um relatório com protocolo, VIN mascarado, PIDs suportados e taxa por estratégia, mesmo que algumas estratégias falhem.
- **AC-01-4** *Dado* um comando proibido no terminal (ex.: `04`, `2EF190…`, `3101…`, `ATPP…`), *quando* tento enviar, *então* o app bloqueia, explica o motivo e o log bruto confirma que nada foi transmitido.
- **AC-01-5** *Dado* que o adaptador desconecta no meio de um teste, *quando* o link cai, *então* o app mostra "Desconectado", marca o teste como INTERROMPIDO, não trava e permite exportar o relatório parcial.
  *Esclarecimento (2026-11-27):* o app tenta reconectar **uma vez** (até 15 s); se voltar, refaz a inicialização e segue com os testes restantes; se não voltar (ou numa segunda queda), os restantes ficam PULADO e o relatório parcial é gerado.
- **AC-01-6** *Dado* um log bruto exportado, *quando* o abro em modo replay, *então* o terminal e a bateria reproduzem as respostas gravadas.

**Fora do escopo da F01:** painel, gravação de valores decodificados e histórico de sessões.

---

### 5.2 F02 — Conexão gerenciada e reconhecimento do veículo · P1

**Objetivo.** Conectar sozinho ao adaptador e ao carro conhecidos, com a melhor configuração aprendida na F01, e manter a conexão viva com a tela apagada.

**User stories**

- **US-02-1** Como motorista, quero abrir o app e ele já conectar no meu adaptador e reconhecer o carro.
- **US-02-2** Quero que a leitura continue com a tela apagada e volte sozinha se a conexão cair.

**Requisitos funcionais**

- **FR-02-01** O sistema DEVE salvar um **Perfil de Conexão** por adaptador: transporte, endereço, UUIDs, tipo de escrita, protocolo fixo (`ATSPn`), otimizações aprovadas no T07 (dígito de respostas, `ATAT2`, multi-PID, endereçamento físico), se é STN e o máximo de PIDs por pedido.
- **FR-02-02** O perfil DEVE poder ser criado a partir de um relatório da F01 ("usar estas configurações") ou por uma detecção rápida (T01–T05 resumidos) na primeira conexão.
- **FR-02-03** Se o adaptador for dual, o padrão DEVE ser o transporte com melhor resultado no T07.
- **FR-02-04** Ao abrir o app, o sistema DEVE conectar ao último adaptador usado. Se não encontrar em 10 s, mostra a lista.
- **FR-02-05** O estado da sessão DEVE ficar visível: Desconectado → Conectando → Inicializando → Procurando protocolo → Pronto → Lendo, além de Erro e Reconectando.
- **FR-02-06** Reconexão automática com espera crescente (1, 2, 4, 8 e 15 s, com teto de 15 s) enquanto o app estiver aberto ou o serviço em primeiro plano estiver ativo.
- **FR-02-07** O sistema DEVE ler o VIN ao conectar. VIN novo cria um Veículo (com apelido editável). Sem VIN, o usuário cadastra o veículo manualmente e o sistema o associa ao par adaptador + protocolo.
- **FR-02-08** Enquanto houver leitura ativa, DEVE rodar um serviço em primeiro plano (tipo `connectedDevice`) com notificação persistente e botão "Parar".
- **FR-02-09** O sistema DEVE detectar fabricantes com restrição agressiva de bateria (Xiaomi/HyperOS, Samsung etc.) e mostrar um guia para liberar o app, sem pedir permissões restritas pela Play Store.
- **FR-02-10** Na primeira conexão, um checklist: ignição ligada, nenhum outro app conectado ao adaptador, Bluetooth ligado e permissões concedidas.
- **FR-02-11** Recuo automático: se a taxa de erro passar de 5% em 20 pedidos com uma otimização ativa, o sistema DEVE desligar essa otimização, registrar o evento e avisar o usuário.

**Critérios de aceitação**

- **AC-02-1** *Dado* um perfil salvo, *quando* abro o app no carro com a ignição ligada, *então* chego a "Pronto" em ≤ 10 s com o clone, sem tocar em nada.
- **AC-02-2** *Dado* o app lendo, *quando* desligo a ignição por 20 s e religo, *então* ele volta a "Lendo" em ≤ 15 s depois de religar.
- **AC-02-3** *Dado* o guia de bateria seguido no Poco M5s, *quando* deixo o app lendo com a tela apagada por 30 min, *então* a sessão continua sem queda do serviço.
- **AC-02-4** *Dado* um VIN já conhecido, *quando* conecto, *então* o veículo é selecionado automaticamente.

---

### 5.3 F03 — Painel ao vivo · P1

**Objetivo.** Mostrar dados do motor em tempo real, de forma configurável, pedindo ao carro só o que está na tela.

**User stories**

- **US-03-1** Quero ver rotação, velocidade, temperatura, carga etc. em mostradores.
- **US-03-2** Quero montar várias páginas do meu jeito.
- **US-03-3** Quero saber quantos PIDs por segundo estou recebendo.

**Requisitos funcionais**

- **FR-03-01** Catálogo de PIDs padrão do modo 01 (Apêndice C), filtrado pelos PIDs que o veículo suporta.
- **FR-03-02** Widgets: mostrador circular, barra, número grande e gráfico de linha (janela de 30, 60 ou 120 s). Cada widget tem PID, unidade, mínimo e máximo da escala, casas decimais e faixa de alerta (cor).
- **FR-03-03** Várias páginas por veículo, com navegação por deslize. A grade DEVE se adaptar a retrato, paisagem e tela grande, sem travar a orientação.
- **FR-03-04** O sistema DEVE pedir só os PIDs dos widgets visíveis (e do datalog ativo, F04). Trocar de página DEVE atualizar a assinatura em até um ciclo do escalonador.
- **FR-03-05** Escalonador por prioridade (seção 6.7): cada PID tem classe Rápida, Média ou Lenta (padrões no Apêndice C), editável.
- **FR-03-06** Barra de status com estado da conexão, PIDs/s totais, latência média e taxa de erro. Um toque abre a frequência efetiva de cada PID.
- **FR-03-07** Mínimo e máximo por widget, com botão para zerar a página.
- **FR-03-08** Canais internos do app (prefixo `APP.`): velocidade do GPS do celular, tensão do adaptador (`ATRV`) e PIDs/s. Eles se comportam como qualquer PID.
- **FR-03-09** Opções de manter a tela ligada e de tema noturno de alto contraste.
- **FR-03-10** Ao conectar num veículo novo, o sistema DEVE criar uma página padrão com rotação, velocidade, temperatura do motor, carga, borboleta e tensão, usando só os PIDs suportados.
- **FR-03-11** Acima de 5 km/h, a edição do painel fica bloqueada (P6).

**Critérios de aceitação**

- **AC-03-1** *Dado* 6 widgets visíveis com PIDs suportados, *quando* o motor está ligado, *então* todos atualizam e a UI cumpre o NFR-01.
- **AC-03-2** *Dado* que troco da página A (6 PIDs) para a B (2 PIDs), *então* o log bruto mostra que só os 2 PIDs da B passam a ser pedidos.
- **AC-03-3** *Dado* um PID da classe Lenta, *então* a frequência efetiva dele é no máximo 1/4 da de um PID Rápido.
- **AC-03-4** *Dado* um layout montado, *quando* fecho e reabro o app, *então* o layout volta igual.

---

### 5.4 F04 — Datalog e exportação · P2

**Requisitos funcionais**

- **FR-04-01** Iniciar e parar gravação manualmente, com opção de gravar automaticamente ao conectar.
- **FR-04-02** Gravar amostras decodificadas (tempo monotônico em ms + hora do relógio, PID, valor, unidade) dos PIDs escolhidos e, se o usuário ativar, o GPS do celular (latitude, longitude, velocidade e precisão, 1 Hz).
- **FR-04-03** A gravação DEVE continuar com a tela apagada (serviço em primeiro plano, com o tipo `location` acrescentado quando o GPS estiver ativo).
- **FR-04-04** Lista de sessões com data, veículo, duração, número de amostras e tamanho; renomear, anotar e apagar.
- **FR-04-05** Exportar CSV em formato **largo** (uma linha por instante e uma coluna por PID, reamostrado de 1 a 20 Hz) ou **longo** (`t, pid, valor`), mais um JSON de metadados. VIN mascarado por padrão.
- **FR-04-06** Visualizar uma sessão: gráfico de linha por PID, com zoom e cursor.
- **FR-04-07** Limite de armazenamento configurável. O sistema DEVE parar a gravação, com aviso, se o espaço livre ficar abaixo de 200 MB.

**Critérios de aceitação**

- **AC-04-1** *Dado* 10 PIDs em gravação por 60 min, *então* a perda é menor que 1% das amostras esperadas (comparado com as métricas do escalonador).
- **AC-04-2** *Dado* um CSV exportado, *quando* abro no Excel ou no pandas, *então* cabeçalho, unidades e separador decimal estão corretos.
- **AC-04-3** *Dado* o GPS indisponível ou negado, *então* a gravação dos PIDs continua normalmente.

---

### 5.5 F05 — Diagnóstico (só leitura) · P2

**Requisitos funcionais**

- **FR-05-01** Ler DTCs confirmados (modo `03`), pendentes (`07`) e permanentes (`0A`), decodificando a letra (P, C, B, U) e mostrando descrição para os códigos genéricos. Códigos de fabricante aparecem como "específico do fabricante".
- **FR-05-02** Mostrar a luz de falha (MIL), a quantidade de DTCs e os monitores de prontidão (completos, incompletos, não suportados) pelo PID `0101`.
- **FR-05-03** Ler o *freeze frame* (modo `02`, quadro 0) dos PIDs suportados.
- **FR-05-04** Ler de todas as ECUs que respondem (headers ligados) e agrupar o resultado por ECU.
- **FR-05-05** Exportar o diagnóstico em Markdown e JSON.
- **FR-05-06** Apagar DTCs (modo `04`) NÃO faz parte desta versão: o botão não existe (P1).
- **FR-05-07** A base de descrições DEVE ter licença compatível ou texto próprio. A origem fica registrada num ADR.

**Critérios de aceitação**

- **AC-05-1** *Dado* fixtures de resposta `43` em CAN e em K-Line, *então* o parser extrai os mesmos códigos esperados, ignorando o preenchimento `0000`.
- **AC-05-2** *Dado* um carro sem falhas, *então* a tela mostra "Nenhum código" e o estado dos monitores.

---

### 5.6 F06 — Perfis de veículo e PIDs customizados · P3

**Requisitos funcionais**

- **FR-06-01** Editor de PID customizado: nome, modo (só leitura: `01`, `21`, `22`), PID em hexadecimal, header opcional (ex.: `7E0`), equação, unidade, mínimo, máximo e classe de prioridade.
- **FR-06-02** Equações compatíveis com o Torque: variáveis `A`…`Z` (bytes da resposta depois de modo e PID), `+ - * /`, parênteses, números inteiros e decimais, `{A:n}` (bit *n* do byte A) e as funções `min`, `max` e `abs`. O avaliador DEVE ser próprio, sem `eval` nem script.
- **FR-06-03** Importar e exportar listas de PIDs no formato CSV do Torque, com relatório das linhas rejeitadas.
- **FR-06-04** Botão "Testar" antes de salvar: envia o pedido uma vez e mostra a resposta bruta e o valor calculado.
- **FR-06-05** PIDs customizados aparecem no catálogo do painel e do datalog daquele veículo.
- **FR-06-06** O `CommandGuard` DEVE recusar qualquer modo fora da lista de leitura.

**Critérios de aceitação**

- **AC-06-1** *Dado* a equação `((A*256)+B)/100` e a resposta `62 13 10 01 F4`, *então* o valor é 5,00.
- **AC-06-2** *Dado* um CSV do Torque com uma linha inválida, *quando* importo, *então* as válidas entram e a inválida aparece no relatório com o motivo.

---

### 5.7 Backlog (fora do MVP)

Alarmes por PID (voz e vibração); intents para Tasker e Home Assistant; upload web no formato do Torque; HUD espelhado; 0–100 km/h e 1/4 de milha; exportar VBO, KML e GPX; apagar DTC com confirmação dupla; Android Auto; adaptador Wi-Fi real; escuta passiva do CAN; protocolo binário do Hardware 1; iOS via Kotlin Multiplatform; PIDs de etanol por montadora (carros flex).

---

## 6. Arquitetura (→ `/speckit.plan`)

### 6.1 Stack

| Área | Escolha | Observação |
|---|---|---|
| Linguagem | Kotlin 2.x (estável mais recente) | |
| Build | Gradle Kotlin DSL + catálogo `gradle/libs.versions.toml`; AGP estável mais recente; JDK 17+ | Versões fixadas no catálogo no momento do scaffold |
| SDK | `compileSdk 37`, `targetSdk 37`, `minSdk 26` | A Play exige target ≥ 36 desde 31/08/2026; Android 17 = API 37 |
| UI | Jetpack Compose (BOM), Material 3, Material 3 Adaptive | `NavigationSuiteScaffold` para celular e tela grande |
| Navegação | Navigation Compose com rotas tipadas | |
| Injeção de dependência | Hilt no `:app`; núcleo com injeção por construtor, sem framework | Mantém `:core:*` portável |
| Concorrência | Coroutines + Flow | |
| BLE | Kable (`com.juul.kable`) | Multiplataforma; abre o caminho para o iOS |
| Bluetooth Clássico | API do Android (`BluetoothSocket` RFCOMM), encapsulada | Não existe no iOS |
| TCP | `java.net.Socket` em `Dispatchers.IO` | Fica num módulo JVM |
| Persistência | Room (sessões, amostras, veículos, perfis, painéis) + DataStore (preferências) | Esquemas exportados em `schemas/` |
| Serialização | kotlinx.serialization (JSON e JSONL) | |
| Log interno | Kermit | Multiplataforma |
| Localização | Fused Location Provider | Só na F04 |
| Gráficos | Canvas do Compose (mostradores e linhas próprios) | Controle fino de desempenho |
| Testes | JVM: kotlin.test + JUnit 5, Turbine, kotlinx-coroutines-test. Android: JUnit 4 (AndroidX Test) e Compose UI Test. Fakes no lugar de mocks (MockK só se não houver alternativa). Kover para cobertura | |
| Qualidade | Spotless + ktlint, detekt, Android Lint | |
| CI | GitHub Actions | |

### 6.2 Módulos

```
:app                 Android  UI Compose, navegação, Hilt, ViewModels, serviço em primeiro plano
                              Features como pacotes: feature.commlab, feature.dashboard,
                              feature.datalog, feature.diagnostics, feature.vehicles
:core:model          JVM      Tipos de domínio (PidKey, Sample, Vehicle, AdapterInfo, ConnectionProfile…)
:core:transport      JVM      Interface ObdTransport + TcpTransport, ReplayTransport, FakeTransport
:core:protocol       JVM      ELM327/STN: framing, parser, ElmSession, CommandGuard, ObdRequester,
                              decodificação SAE J1979, DTC, VIN, escalonador, métricas, CommLabRunner
:core:data           Android  Room, DataStore, repositórios, exportadores CSV/JSON
:core:testing        JVM      Fixtures (golden files), builders, fakes compartilhados
:transport:android   Android  BleTransport (Kable), ClassicTransport (RFCOMM), scanners, permissões
:tools:cli           JVM      CLI de bancada: roda ElmSession e a bateria de testes por TCP
```

**Regra de dependência:** `app → core:data, transport:android, core:protocol, core:transport, core:model`; `core:protocol → core:transport, core:model`; `core:transport → core:model`. Nenhum módulo `:core:*` JVM aplica o plugin Android. Um pacote de feature vira módulo próprio quando passar de ~3 mil linhas.

### 6.3 Fluxo de dados

```
 [Adaptador OBD]
       ⇅
 ObdTransport ── BLE | Classic | TCP | Replay | Fake
       │  incoming: Flow<ByteArray>   write(ByteArray)
       ▼
 ElmFramer ─────── junta bytes até o prompt '>' → resposta bruta
       ▼
 ElmSession ────── 1 comando por vez (Mutex), timeouts, init, CommandGuard, RawLogSink
       ▼
 ObdRequester ──── pedidos OBD → respostas decodificadas (multi-PID, ISO-TP, NRC)
       ▼            (amanhã: implementação binária para o Hardware 1)
 PollingScheduler  assinaturas → fila por prioridade → Flow<Sample> + métricas
       ▼
 Repositórios (:core:data) ── Room · exportação
       ▼
 ViewModels (StateFlow) ──► Compose UI
```

### 6.4 Contratos principais (esboço)

```kotlin
// :core:transport
enum class TransportKind { BLE, CLASSIC, TCP, REPLAY, FAKE }

sealed interface LinkState {
    data object Idle : LinkState
    data object Connecting : LinkState
    data class Connected(val details: String) : LinkState
    data class Failed(val error: LinkError) : LinkState
    data object Closed : LinkState
}

interface ObdTransport {
    val kind: TransportKind
    val state: StateFlow<LinkState>
    /** Fluxo quente de pedaços crus. Uma resposta pode chegar cortada em qualquer byte. */
    val incoming: SharedFlow<ByteArray>
    /** Maior pedaço aceito por escrita (BLE: MTU − 3; demais: Int.MAX_VALUE). */
    val maxChunkSize: Int
    suspend fun connect(timeout: Duration)
    suspend fun write(bytes: ByteArray)
    suspend fun close()
}

// :core:protocol
data class ElmResponse(
    val command: String,
    val lines: List<String>,   // sem eco, sem prompt, normalizadas
    val raw: String,
    val status: ElmStatus,     // OK, DATA, NO_DATA, UNKNOWN_COMMAND, BUS_ERROR, TIMEOUT, STOPPED…
    val latency: Duration,
)

interface ElmSession {
    val state: StateFlow<SessionState>
    suspend fun initialize(profile: ConnectionProfile?): AdapterInfo
    suspend fun execute(command: String, timeout: Duration = 1.seconds): ElmResponse
}

sealed interface GuardDecision { data object Allow : GuardDecision; data class Deny(val reason: String) : GuardDecision }
fun interface CommandGuard { fun check(command: String, context: GuardContext): GuardDecision }

/** Abstrai o ELM327 hoje e o protocolo binário do Hardware 1 amanhã. */
interface ObdRequester {
    suspend fun request(request: ObdRequest): ObdResult
}

interface PollingScheduler {
    fun subscribe(owner: String, pids: Set<PidSubscription>): Subscription
    val samples: SharedFlow<Sample>
    val metrics: StateFlow<PollingMetrics>
}

fun interface RawLogSink { fun record(entry: RawLogEntry) }
```

`PidKey` em texto: `01.0C` (padrão SAE), `22.1310@7E0` (customizado, com header) e `APP.GPS_SPEED` (canal interno).

### 6.5 Transportes

#### 6.5.1 BLE (Kable)

- **Varredura:** mostra todos os dispositivos e marca os candidatos (FR-01-01). Não reinicia a varredura em laço.
- **Escolha das características**, depois de conectar:
  1. Se algum serviço estiver no Apêndice D, usa o par mapeado.
  2. Senão, ignora os serviços padrão (`1800`, `1801`, `180A`, `180F`) e, em cada serviço restante, monta candidatos: notificação = característica com NOTIFY ou INDICATE; escrita = WRITE ou WRITE_NO_RESPONSE. Prefere a mesma característica para as duas funções (estilo `FFE1`) e, depois, pares dentro do mesmo serviço.
  3. Sonda os pares com `ATI\r` (FR-01-07).
- **Tipo de escrita:** WRITE_NO_RESPONSE quando disponível, senão WRITE. Configurável, com troca automática se houver erro.
- **Fragmentação:** divide a escrita em pedaços de `maxChunkSize` (20 bytes até negociar o MTU). Comandos ELM costumam caber num pacote.
- **Erros conhecidos do Android:** status 133 → nova tentativa após 600 ms, no máximo 2 vezes.
- As notificações são publicadas em `incoming` exatamente como chegam. Quem monta a resposta é o `ElmFramer`.

#### 6.5.2 Bluetooth Clássico (SPP)

- Lista os pareados. A descoberta exige `BLUETOOTH_SCAN`; sempre chamar `cancelDiscovery()` antes de conectar.
- `createRfcommSocketToServiceRecord(SPP)` e, se falhar, `createInsecureRfcommSocketToServiceRecord(SPP)`.
- `connect()` bloqueia: rodar em `Dispatchers.IO` com um vigia que fecha o socket ao estourar o timeout.
- Laço de leitura numa coroutine com buffer de 1 KB, publicando em `incoming`. Escrita com `flush()`.

#### 6.5.3 TCP

- `Socket` com timeout de conexão e `TCP_NODELAY` ligado. Mesmo laço de leitura do Clássico.
- Para adaptador Wi-Fi real (backlog), será preciso amarrar o socket à rede Wi-Fi, que não tem internet; senão o Android manda o tráfego pelos dados móveis.

#### 6.5.4 Replay

- Lê um log bruto JSONL (Apêndice E.1).
- **Modo estrito:** cada TX enviado precisa ser igual ao próximo TX gravado; responde com o RX gravado, respeitando a latência original (ou acelerada).
- **Modo dicionário:** comando → lista de respostas gravadas, em rodízio. Serve para a bateria e para o painel.

#### 6.5.5 Fake (para testes)

Programável: mapa comando → resposta, latência (fixa ou aleatória), fragmentação aleatória (pedaços de 1 a N bytes), injeção de lixo, perda de resposta e desconexão depois de N comandos. É a base da maioria dos testes do núcleo.

### 6.6 Protocolo ELM327

#### 6.6.1 Regras de comunicação

- Terminador de envio: `\r` (CR).
- **Um comando por vez:** só enviar depois do `>` ou do timeout. No timeout, esperar mais 500 ms pelo `>`; se não vier, enviar `\r`, descartar tudo até o próximo `>` e marcar a resposta como TIMEOUT.
- Normalização da resposta: remover `\0`, `\n`, a linha de eco (igual ao comando), espaços (caso `ATS0` não seja aceito) e linhas vazias; converter para maiúsculas.
- Detectar as mensagens especiais do Apêndice B.
- Timeouts padrão: comando AT 1 s; `ATZ` 2,5 s; primeiro pedido depois de `ATSP0` 15 s; pedido OBD 1 s (ajustável depois com `ATSThh`, em que hh × 4 ms).

#### 6.6.2 Parser de respostas OBD

| Caso | Exemplo (com `ATS0`) | Tratamento |
|---|---|---|
| Quadro único, sem header | `410C1AF8` | Serviço `0x41` = `0x01` + `0x40`; PID `0C`; dados `1A F8` |
| Várias ECUs, sem header | duas linhas `4100…` | Ambíguo: usar header (`ATH1`) na F05 ou endereçamento físico (S5) no painel |
| Header CAN 11 bits | `7E8 04 41 0C 1A F8` (com ou sem espaços) | 3 dígitos de header, byte PCI e dados |
| Multi-quadro, sem header (`ATCAF1`) | `014` / `0:490201…` / `1:…` | 1ª linha = tamanho em hex; linhas `N:` concatenadas e cortadas no tamanho |
| Multi-quadro, com header | quadros `10 xx` e `21`, `22`… | Remontar pelo PCI ISO-TP |
| Multi-PID | `410C1AF80D321140` | Dividir pelo tamanho de cada PID (Apêndice C). PID desconhecido no meio = erro de parse |
| Resposta negativa | `7F2231` | Código NRC → status NÃO SUPORTADO |
| K-Line com header | `486B10410C1AF8xx` | 3 bytes de header + checksum. No MVP, preferir K-Line sem header |

**Validação obrigatória:** serviço da resposta = serviço pedido + `0x40`; PID ecoado igual ao pedido; tamanho dos dados coerente com o catálogo. Qualquer divergência vira `CorruptResponse` e conta como erro nas métricas.

#### 6.6.3 Estados da sessão

`Disconnected → LinkUp → Resetting → Configuring → ProtocolSearch → Ready ⇄ Busy`, além de `Error` e `Reconnecting`. Um `ELM327 v…` ou `LV RESET` inesperado no meio de uma resposta leva de volta a `Resetting`.

### 6.7 Escalonador de polling

- **Entrada:** assinaturas (dono → PIDs + classe). A união é deduplicada; o mesmo PID pedido por painel e datalog é lido uma vez só.
- **Classes:** Rápida (todo ciclo), Média (a cada 4 ciclos) e Lenta (a cada 16 ciclos), configuráveis.
- **Montagem dos pedidos:** se o perfil aprovou multi-PID, agrupa até `maxPidsPerRequest` (≤ 6) PIDs do modo 01. Senão, um por pedido. Aplica o dígito de respostas se ele foi aprovado e houver uma única ECU respondendo (ou endereçamento físico ativo). Em K-Line, multi-PID e endereçamento físico nunca se aplicam.
- **Saída:** `Sample(pidKey, value, unit, tMonoNanos, tWallMillis)` num `SharedFlow` com buffer. A UI consome com *conflation*.
- **Métricas** (janela deslizante de 5 s): PIDs/s, pedidos/s, latência p50 e p95, % de erro e frequência por PID.
- **Recuo** (FR-02-11): desliga a otimização ativa de maior risco, nesta ordem: multi-PID, `ATAT2`, dígito de respostas e, por último, endereçamento físico.
- Pausar e retomar sem perder assinaturas; cancelamento sempre seguro.

### 6.8 CommandGuard (somente leitura)

**Regra geral: tudo que não está na lista de permissões é negado.**

*Comandos de configuração do adaptador*

- **Permitidos:** `ATZ`, `ATWS`, `ATD`, `ATE0/1`, `ATL0/1`, `ATS0/1`, `ATH0/1`, `ATSPx`, `ATTPx`, `ATDP`, `ATDPN`, `ATAT0/1/2`, `ATSThh`, `ATRV`, `ATI`, `AT@1`, `ATCAF0/1`, `ATCRAhhh`, `ATSHhhh` (e headers de 29 bits), `ATPC`, `ATMA` (só no Comm Lab), `STI`, `STDI`, `STPRS`.
- **Negados:** `AT@3` (grava a memória do adaptador), `ATPP…` (parâmetros programáveis), `ATBRD`/`ATBRT` (mudam a velocidade serial e podem "perder" o adaptador) e qualquer comando `ST` fora da lista.

*Pedidos ao veículo (hex; o primeiro byte é o serviço)*

- **Permitidos:** `01`, `02`, `03`, `06`, `07`, `09`, `0A`; `21` e `22` (leitura por identificador, F06); `19` (leitura de DTC UDS, F05).
- **Negados:** `04` (apaga DTC), `08` (controle de sistemas), `10` (sessão), `11` (reset da ECU), `14` (apaga DTC UDS), `27` (acesso de segurança), `28` (controle de comunicação), `2E`/`3B`/`3D` (escrita), `2F` (controle de atuadores), `31` (rotinas), `34`–`37` (download/upload), `3E` (*tester present*), `85` (controle de DTC) e qualquer outro.
- Formato: só dígitos hexadecimais, quantidade par, no máximo 7 bytes (`01` + 6 PIDs).

Testes obrigatórios: uma tabela de comandos permitidos e negados cobrindo cada item acima.

### 6.9 Persistência

| Entidade | Campos principais |
|---|---|
| `Vehicle` | id, vin, apelido, marca/modelo/ano (opcionais), protocolo, criadoEm |
| `AdapterProfile` | id, nome, endereço, transporte, serviceUuid, writeUuid, notifyUuid, tipoEscrita, isStn, versãoElm, protocoloFixo, suportaDígitoResposta, suportaMultiPid, maxPidsPorPedido, suportaEndereçamentoFísico, últimaConexão |
| `Dashboard` / `Widget` | painel por veículo, ordem; widget com tipo, pidKey, posição (coluna, linha, largura, altura) e configuração em JSON |
| `Session` | id, veículo, adaptador, início, fim, título, notas, nºAmostras, temGps |
| `Sample` | sessão, tMono, pidKey, valor. Índice (sessão, pidKey, tMono). Inserção em lote a cada 1 s |
| `GpsFix` | sessão, t, lat, lon, velocidade, precisão |
| `CustomPid` (F06) e `DtcSnapshot` (F05) | |

Arquivos fora do banco, no armazenamento privado do app: logs brutos, relatórios do Comm Lab e exportações. Migrações com Room e esquemas versionados no repositório.

### 6.10 Permissões e manifesto

```xml
<!-- Android 12+ -->
<uses-permission android:name="android.permission.BLUETOOTH_SCAN"
    android:usesPermissionFlags="neverForLocation" />
<uses-permission android:name="android.permission.BLUETOOTH_CONNECT" />
<!-- Android 11 e anteriores -->
<uses-permission android:name="android.permission.BLUETOOTH" android:maxSdkVersion="30" />
<uses-permission android:name="android.permission.BLUETOOTH_ADMIN" android:maxSdkVersion="30" />
<!-- Varredura no Android ≤ 11 e GPS do datalog (F04) -->
<uses-permission android:name="android.permission.ACCESS_FINE_LOCATION" />
<!-- TCP: emulador e, no futuro, adaptador Wi-Fi -->
<uses-permission android:name="android.permission.INTERNET" />
<!-- Android 17+: conexões para a rede local (10.0.2.2, 192.168.x.x) — ADR 0007 -->
<uses-permission android:name="android.permission.ACCESS_LOCAL_NETWORK" />
<!-- Serviço em primeiro plano (F02/F04) -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE" />
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_LOCATION" />
<uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

<uses-feature android:name="android.hardware.bluetooth" android:required="false" />
<uses-feature android:name="android.hardware.bluetooth_le" android:required="false" />
```

- Cada permissão entra no manifesto **junto com a feature que a usa** (ex.: `FOREGROUND_SERVICE_*` na F02, `FOREGROUND_SERVICE_LOCATION` e o uso de GPS só na F04), para não pedir nada sem necessidade nem complicar a revisão da Play.
- Pedir cada permissão **no contexto**, com uma tela explicando o motivo. Tratar "não perguntar novamente" abrindo as configurações do app.
- `ACCESS_LOCAL_NETWORK` (Android 17+, tempo de execução) é pedida ao conectar por TCP; sem ela o sistema derruba os sockets para endereços da rede local (ADR 0007).
- `ACCESS_FINE_LOCATION` só é pedida em dois casos: varredura no Android 11 ou anterior (que também exige a localização do sistema ligada; o app detecta e orienta) e GPS no datalog.
- Declarar as permissões à mão (não usar o artefato de permissões padrão do Kable), para manter o controle explícito.

### 6.11 Serviço em primeiro plano e bateria

- `TelemetryService` com `foregroundServiceType="connectedDevice"` (e `location` só quando o GPS do datalog estiver ligado). Ele é dono da `ElmSession` e do escalonador durante a leitura; a UI observa pelos repositórios.
- Iniciar o serviço só com o app em primeiro plano (restrição do Android 12+).
- Notificação com estado, PIDs/s e botão "Parar".
- *WakeLock* parcial só durante datalog ativo, liberado ao parar. Medir o impacto na bateria.
- Guia por fabricante (FR-02-09). No Xiaomi/HyperOS: economia de bateria "Sem restrições" e início automático ligado. Referência: dontkillmyapp.com.

### 6.12 UI e navegação

- **Telas:** Início (estado + atalhos), Comm Lab (Varredura, Conexão/Inspetor GATT, Terminal, Bateria, Relatórios), Painel, Sessões, Diagnóstico, Veículos e Configurações.
- `NavigationSuiteScaffold`: barra inferior no celular e trilho lateral em tela grande.
- **Sem travar a orientação.** No Android 16 e 17, apps com target 36/37 têm as travas de orientação e tamanho ignoradas em telas a partir de 600 dp; o layout precisa se adaptar de qualquer forma.
- Componentes próprios em Canvas: `Gauge`, `BigNumber`, `BarGauge` e `LineChart` (com buffer circular).
- Tema claro e escuro, e alto contraste no painel.
- Acessibilidade: `contentDescription` com valor e unidade; fonte escalável.
- Seguir os padrões de `claude/referencias-de-interface.md` §1 e §2 (indicador de conexão, auto-reconnect, checklist antes de conectar, painel montável, reset de mín./máx.).

---

## 7. Estratégia de testes e plano de validação da comunicação

### 7.1 Níveis

| Nível | Onde | Precisa de hardware? | O que valida |
|---|---|---|---|
| **N0** Unitário | JVM (`:core:*`) | Não | Framer, parser, guard, decodificadores, escalonador, com fixtures e o `FakeTransport` |
| **N1** Emulador | Notebook + Android Emulator ou celular na mesma rede | Não | Transporte TCP, sessão e bateria de ponta a ponta; CLI de bancada |
| **N2** Bancada | Adaptador alimentado por fonte, sem carro | Adaptador | Rádio (BLE/Clássico), GATT, comandos AT, reconexão |
| **N3** Carro parado | Ignição ligada e motor em marcha lenta | Adaptador + carro | Protocolo, ECUs, PIDs, VIN, taxa (T01–T08) |
| **N4** Condução | Outra pessoa dirige ou o app roda sem interação | Adaptador + carro | Estabilidade, tela apagada, reconexão (T08 longo, T09) |

### 7.2 Testes do núcleo (N0)

- **Golden files:** respostas do datasheet do ELM327 e, depois da F01, respostas reais dos dois carros (seção 7.5), em `core/testing/src/main/resources/fixtures/`.
- **Fragmentação:** para cada fixture, testar que **qualquer** corte em pedaços (inclusive byte a byte) produz a mesma resposta parseada.
- **Ruído:** `\0`, eco, linhas vazias, `SEARCHING...`, ausência de `>` e lixo antes do prompt.
- **Falhas de link:** desconexão no meio, timeout, `STOPPED`, `BUFFER FULL`, `LV RESET` e reinício do adaptador.
- **CommandGuard:** tabela completa de permitidos e negados.
- **Escalonador:** com tempo virtual (`runTest`), checar a frequência por classe, a deduplicação de assinaturas e o recuo automático.

### 7.3 Emulador de ELM327 no notebook (N1)

```bash
python -m pip install ELM327-emulator
python -m elm -n 35000 -s car          # servidor TCP na porta 35000, cenário "car"
```

- **Android Emulator:** conectar em `10.0.2.2:35000`.
- **Celular físico:** usar o IP do notebook na mesma rede Wi-Fi e liberar a porta 35000 no firewall do Windows.
- **CLI de bancada:** `./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery"` gera o mesmo relatório da F01, sem Android.
- A licença do ELM327-emulator é CC BY-NC-SA: usar só como ferramenta de desenvolvimento, sem empacotar nem copiar código dele para o app.

### 7.4 Bancada (N2)

- Alimentar o adaptador por um conector OBD fêmea: pino 16 = +12 V; pinos 4 e 5 = terra.
- Sem ECU, os comandos AT respondem e `0100` devolve `UNABLE TO CONNECT` ou `NO DATA`, que é o esperado.
- Serve para T01, T02, para o Inspetor GATT e para testar conexão, desconexão e reconexão dos transportes. Também é o jeito mais rápido de descobrir se o clone é BLE, Clássico ou dual (doc 05 §7).

### 7.5 Carro (N3 e N4)

Roteiro por carro (Basalt e Onix):

1. Carro parado e freado; se o motor for ligado, em local ventilado.
2. **Fase A**, ignição ligada e motor desligado: T01–T06.
3. **Fase B**, motor em marcha lenta: T07 e T08 (5 min).
4. **Fase C**, condução: T08 por 30 min, com o app iniciado antes de sair e sem interação (P6).
5. T09 (reconexão).
6. Exportar o relatório e o log bruto com VIN mascarado e versionar em `core/testing/src/main/resources/fixtures/field/<data>_<adaptador>_<carro>/`, junto com um resumo em `docs/campo/`.
7. Repetir a medição de taxa no Torque Pro (seção 7.8).

### 7.6 Matriz de testes

| Adaptador | Transporte | Carro | Celular | Status |
|---|---|---|---|---|
| ELM327-emulator | TCP | Cenário `car` | Android Emulator | ☐ |
| ELM327-emulator | TCP | Cenário `car` | Poco M5s (Wi-Fi) | ☐ |
| Clone V1.5 | BLE (se houver) | Bancada | Poco M5s | ☐ |
| Clone V1.5 | Clássico (se houver) | Bancada | Poco M5s | ☐ |
| Clone V1.5 | Melhor transporte | Basalt 2026 | Poco M5s | ☐ |
| Clone V1.5 | Melhor transporte | Onix 2023 | Poco M5s | ☐ |
| *Futuro:* vLinker MC+ / OBDLink CX | BLE e Clássico | Os dois | Poco M5s | ☐ |

### 7.7 Gate da F01 (critério para seguir para F02 e F03)

1. Conexão + inicialização completas em **pelo menos 9 de 10 tentativas** com o clone, em cada transporte que ele suportar.
2. Protocolo, ECUs, PIDs suportados e VIN obtidos **nos dois carros**, ou a causa da falha documentada.
3. Tabela de taxa (T07) preenchida para os dois carros, com a melhor estratégia escolhida como padrão do perfil.
4. **30 min de polling contínuo** sem crash nem travamento, com memória estável (variação menor que 10% depois do aquecimento, medida no Profiler do Android Studio).
5. Reconexão depois de desligar e religar a ignição em **≤ 15 s**.
6. Fixtures reais (logs mascarados + relatórios) versionadas e usadas em testes de regressão do parser.

**Plano B:** se o clone falhar nos itens 1 ou 2, comprar o vLinker MC+ (doc 05) e repetir. O clone continua no repositório como caso de teste de pior caso.

### 7.8 Linha de base com o Torque Pro

Mesma condição (clone, carro, celular): medir PIDs/s com 2, 6 e 12 gauges, com e sem "Faster communication", e com protocolo fixo e automático (doc 04 §4). **Meta:** o app igualar ou superar o Torque na mesma condição.

---

## 8. Requisitos não funcionais

| ID | Requisito | Meta / verificação |
|---|---|---|
| NFR-01 | Fluidez do painel | 8 widgets a 10 Hz com ≥ 95% dos quadros abaixo de 16 ms (JankStats/Macrobenchmark). Redesenho limitado a 30 Hz por widget |
| NFR-02 | Custo do app por comando | < 5 ms entre a escrita e o parse, medido com `FakeTransport` de latência zero |
| NFR-03 | Nada pesado na thread principal | Bluetooth, disco e rede fora da main thread; StrictMode ligado no debug |
| NFR-04 | Partida a frio | < 2 s até a tela inicial no Poco M5s (build de release) |
| NFR-05 | Bateria | Meta inicial: < 8%/h em leitura contínua com tela apagada no Poco M5s (calibrar depois da F02) |
| NFR-06 | Robustez | Nenhum crash em todos os cenários de falha do `FakeTransport` |
| NFR-07 | Armazenamento | 1 h de log com 10 PIDs a 10 Hz ocupando ≤ 50 MB no banco |
| NFR-08 | Privacidade | Nenhuma conexão de rede além do TCP escolhido pelo usuário; revisar dependências a cada ADR |
| NFR-09 | Acessibilidade | Fonte em 200%, TalkBack nos controles principais, contraste nível AA |
| NFR-10 | Compatibilidade | Android 8.0 (API 26) a 17 (API 37); retrato, paisagem e tablet |
| NFR-11 | Qualidade | `./gradlew check` (testes, detekt, ktlint, lint) verde em todo PR; cobertura de `:core:*` ≥ 80% |
| NFR-12 | Logs | Em release, nenhum dado pessoal (VIN, GPS) no Logcat |

---

## 9. Estrutura do repositório e convenções

### 9.1 Árvore

```
obd-telemetria-android/
├── .claude/                     # gerado pelo Spec Kit (comandos do agente)
├── .specify/                    # gerado pelo Spec Kit (constituição, templates, scripts)
├── specs/                       # gerado: uma pasta por feature (spec.md, plan.md, tasks.md…)
├── docs/
│   ├── especificacao-tecnica.md # ESTE documento
│   ├── adr/                     # 0001-kotlin-nativo.md, 0002-kable.md …
│   └── campo/                   # resumos dos testes de campo
├── app/
├── core/
│   ├── model/
│   ├── transport/
│   ├── protocol/
│   ├── data/
│   └── testing/                 # fixtures: elm/, field/, replay/
├── transport/
│   └── android/
├── tools/
│   ├── cli/
│   └── emulator/README.md       # como subir o ELM327-emulator
├── gradle/libs.versions.toml
├── .github/workflows/ci.yml
├── CLAUDE.md
├── CHANGELOG.md
└── README.md
```

### 9.2 CI (GitHub Actions)

Em todo push e PR: JDK + cache do Gradle → `./gradlew check :app:assembleDebug` → publicar o APK de debug, os relatórios de teste e a cobertura (Kover) como artefatos.

### 9.3 Convenções

- **Branches:** as do Spec Kit (`001-comm-lab`, `002-…`).
- **Commits:** Conventional Commits em inglês, por exemplo `feat(protocol): parse ISO-TP multi-frame responses`.
- **ADR:** um arquivo por decisão em `docs/adr/NNNN-titulo.md` (contexto, decisão, consequências). ADRs iniciais: 0001 Kotlin nativo + Compose; 0002 Kable para BLE; 0003 núcleo em Kotlin puro; 0004 sem backend no MVP; 0005 somente leitura.
- **Versão do app:** SemVer no `versionName` (0.1.0 = F01) e `versionCode` incremental.
- **Definição de pronto (por tarefa):** teste escrito e passando, `./gradlew check` verde, documentação atualizada se o comportamento mudou, commit feito.

### 9.4 Modelo de `CLAUDE.md`

O `/speckit.plan` acrescenta ao `CLAUDE.md` um bloco com a stack da feature. Mantenha o bloco abaixo no topo do arquivo e deixe o Spec Kit escrever depois dele.

```markdown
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
```

---

## 10. Sequência de implementação (→ `/speckit.tasks`)

### F01 em marcos

**M0 — Fundação**
- T-001 Scaffold multi-módulo (seção 6.2), catálogo de versões, app Compose + Hilt mínimo, SDKs. *Pronto quando:* `./gradlew :app:assembleDebug` funciona.
- T-002 Qualidade: Spotless/ktlint, detekt, Kover, Lint; CI no GitHub Actions.
- T-003 `:core:testing` com `FakeTransport` e as primeiras fixtures (exemplos do datasheet).

**M1 — Núcleo do protocolo (teste antes, sem hardware)**
- T-010 `ElmFramer` (bytes → respostas até o `>`) + testes de fragmentação.
- T-011 Normalizador + detector de mensagens especiais (Apêndice B).
- T-012 `CommandGuard` + tabela de testes.
- T-013 `ElmSession`: fila serializada, timeouts, inicialização (Apêndice A), `RawLogSink`.
- T-014 Parser OBD: quadro único, com e sem header, ISO-TP multi-quadro, multi-PID, NRC.
- T-015 Decodificadores do Apêndice C, máscara de PIDs suportados e VIN.

**M2 — Transporte JVM e CLI**
- T-020 `TcpTransport` + teste de integração com servidor falso local.
- T-021 `ReplayTransport` (estrito e dicionário) + leitura e escrita de JSONL.
- T-022 `CommLabRunner` no núcleo: T01–T08 e relatório JSON/Markdown.
- T-023 `:tools:cli` rodando a bateria contra o ELM327-emulator. *Pronto quando:* o relatório é gerado no notebook.

**M3 — Transportes Android**
- T-030 Fluxo de permissões (Android ≤ 11 e ≥ 12) e estados do Bluetooth.
- T-031 Varredura BLE (Kable) + lista de pareados do Clássico.
- T-032 `BleTransport` com escolha de características e sondagem (seção 6.5.1).
- T-033 `ClassicTransport` RFCOMM (seção 6.5.2).

**M4 — UI do Comm Lab**
- T-040 Telas de Varredura e de Conexão/Inspetor GATT.
- T-041 Terminal.
- T-042 Bateria + relatório + exportação (compartilhar, mascarar VIN).
- T-043 Conexão TCP e modo replay na UI.
- T-044 Bloqueio por velocidade (P6).

**M5 — Campo e gate**
- T-050 Bancada (seção 7.4) e emulador com o celular físico.
- T-051 Basalt e Onix (seção 7.5) + linha de base do Torque (seção 7.8).
- T-052 Versionar fixtures mascaradas, criar testes de regressão, preencher a matriz 7.6 e definir os padrões do perfil.
- T-053 Revisar o gate 7.7 e atualizar este documento (riscos e Apêndice D).

Tarefas de módulos independentes (por exemplo T-020/T-021 e T-031/T-033) podem ser marcadas como paralelizáveis.

### Depois do gate

- **F02:** perfil de conexão e repositório → máquina de estados com reconexão → serviço em primeiro plano → guia de bateria → VIN e veículos.
- **F03:** escalonador (seção 6.7) → componentes de mostrador → painel e editor → métricas na UI.
- **F04:** gravação em lote → GPS → lista de sessões → exportação CSV → visualização.
- **F05:** parser de DTC → base de descrições (ADR de licença) → monitores e freeze frame → exportação.
- **F06:** avaliador de equações → editor + "Testar" → importação e exportação no formato do Torque.

---

## 11. Riscos e questões em aberto

### 11.1 Riscos

| Risco | Impacto | Mitigação |
|---|---|---|
| Clone não conecta ou fica instável | Trava o MVP | Plano B (vLinker MC+); clone vira caso de pior caso |
| Clone BLE com UUIDs fora do padrão | Conexão automática falha | Descoberta genérica + sondagem + escolha manual (FR-01-06/07) |
| Basalt 2026 com gateway filtrando | PIDs estendidos indisponíveis | A leitura OBD legislada deve passar; registrar o que falha |
| HyperOS encerra o serviço em segundo plano | Leitura para com a tela apagada | Guia por fabricante + AC-02-3 |
| BLE mais lento que o Clássico | Taxa baixa | Medir no T07; preferir Clássico no Android quando for dual |
| Base de DTC com licença incompatível | Problema legal | ADR; usar fonte aberta ou texto próprio |
| Escopo crescer no vibecoding | Atraso e código frágil | Constituição P9, uma feature por vez, `/speckit.analyze` antes de implementar |
| Android Auto com categorias restritas | Feature do backlog inviável | Pesquisar antes de prometer |

### 11.2 Questões em aberto (decisões suas)

| # | Questão | Padrão proposto |
|---|---|---|
| Q1 | Nome do app e `applicationId` | **Decidido (2026-11-27):** `io.github.ricardosrizzatti.obdtelemetria` |
| Q2 | `minSdk` 26 (mais aparelhos) ou 29 (menos casos de permissão) | 26 |
| Q3 | Licença do repositório | Privado/proprietário por enquanto |
| Q4 | Código em inglês e UI em pt-BR | Sim |
| Q5 | Distribuição dos testes | APK de debug pelo CI; teste fechado na Play depois da v0.2 |
| Q6 | Quando comprar o kit de referência (vLinker MC+, OBDLink CX) | Depois do resultado do clone na F01 |

---

## Apêndice A — Sequência de inicialização do ELM327

| # | Comando | Para quê | Resposta esperada | Timeout | Se falhar |
|---|---|---|---|---|---|
| 1 | `ATZ` | Reset | `ELM327 vX.X` | 2,5 s | Tentar `ATWS`; sem resposta → "não respondeu como ELM327" |
| 2 | `ATE0` | Desliga o eco | `OK` | 1 s | Seguir; o normalizador remove o eco |
| 3 | `ATL0` | Desliga o *line feed* | `OK` | 1 s | Seguir |
| 4 | `ATS0` | Tira os espaços | `OK` | 1 s | Seguir; o normalizador remove os espaços (clones antigos respondem `?`) |
| 5 | `ATH0` | Sem headers | `OK` | 1 s | — |
| 6 | `ATAT1` | *Adaptive timing* | `OK` | 1 s | Seguir |
| 7 | `ATSP0` (ou `ATSPn` do perfil) | Protocolo automático ou fixo | `OK` | 1 s | — |
| 8 | `ATI`, `AT@1` | Identificação | Texto | 1 s | — |
| 9 | `ATRV` | Tensão da bateria | ex.: `12.6V` | 1 s | — |
| 10 | `STI` | É STN? | Texto ou `?` | 1 s | `?` = não é STN |
| 11 | `0100` | Primeira consulta (busca de protocolo) | `4100…` | 15 s | `UNABLE TO CONNECT` → orientar sobre a ignição |
| 12 | `ATDPN` | Protocolo encontrado | ex.: `A6` (o `A` indica detecção automática) | 1 s | — |

Números de protocolo: `1` J1850 PWM · `2` J1850 VPW · `3` ISO 9141-2 · `4` ISO 14230-4 KWP (init 5 baud) · `5` ISO 14230-4 KWP (init rápido) · `6` CAN 11 bits 500 kbps · `7` CAN 29 bits 500 kbps · `8` CAN 11 bits 250 kbps · `9` CAN 29 bits 250 kbps · `A` SAE J1939.

## Apêndice B — Respostas especiais do ELM327

| Texto | Significado | Tratamento |
|---|---|---|
| `>` | Pronto para o próximo comando | Fim da resposta |
| `OK` | Comando AT aceito | — |
| `?` | Comando não reconhecido | `UNKNOWN_COMMAND`; marcar como não suportado |
| `SEARCHING...` | Procurando protocolo | Ignorar a linha e continuar esperando |
| `BUS INIT: ...OK` / `...ERROR` | Inicialização K-Line | Ignorar / erro de barramento |
| `NO DATA` | A ECU não respondeu ao pedido | PID não suportado ou timeout curto; não é erro de link |
| `UNABLE TO CONNECT` | Nenhum protocolo encontrado | Verificar ignição e compatibilidade |
| `CAN ERROR` | Problema no barramento CAN | Erro; verificar a conexão física |
| `BUS ERROR`, `BUS BUSY`, `FB ERROR` | Erro no barramento | Erro + novas tentativas limitadas |
| `DATA ERROR`, `<DATA ERROR`, `<RX ERROR` | Resposta corrompida | Descartar e contar erro |
| `BUFFER FULL` | Buffer do adaptador estourou | Reduzir a taxa ou desligar headers |
| `STOPPED` | Comando interrompido por caractere recebido | **Bug nosso** (enviou antes do `>`): registrar como violação |
| `LV RESET` | Reset por tensão baixa | Reiniciar a sessão |
| `ACT ALERT` | Sem atividade (vai dormir) | Reinicializar |
| `ERRxx` (ex.: `ERR94`) | Erro interno do adaptador | Reinicializar |
| `ELM327 v…` no meio de uma resposta | O adaptador reiniciou | Inicialização completa |
| `7F xx yy` | Resposta negativa (código NRC `yy`) | Serviço ou identificador não suportado |
| `\0` | Lixo enviado por clones | Remover |

## Apêndice C — Catálogo inicial de PIDs

Modo `01`. "Bytes" é o tamanho dos dados (usado para dividir respostas multi-PID). "Conexão" = lido uma vez ao conectar.

| PID | Nome | Bytes | Fórmula | Unidade | Faixa | Classe padrão |
|---|---|---|---|---|---|---|
| `00` `20` `40`… | PIDs suportados (próximos 32) | 4 | Máscara de bits: bit 7 de A = PID+1 … bit 0 de D = próximo bloco | — | — | Conexão |
| `01` | Status desde a limpeza de DTCs (MIL, nº de DTCs, monitores) | 4 | Bits | — | — | Lenta |
| `04` | Carga calculada do motor | 1 | A×100/255 | % | 0–100 | Média |
| `05` | Temperatura do líquido de arrefecimento | 1 | A−40 | °C | −40–215 | Lenta |
| `06` | Ajuste de combustível de curto prazo, banco 1 | 1 | (A−128)×100/128 | % | −100–99,2 | Média |
| `07` | Ajuste de combustível de longo prazo, banco 1 | 1 | (A−128)×100/128 | % | −100–99,2 | Lenta |
| `0B` | Pressão absoluta do coletor (MAP) | 1 | A | kPa | 0–255 | Rápida |
| `0C` | Rotação do motor | 2 | (256A+B)/4 | rpm | 0–16.383,75 | Rápida |
| `0D` | Velocidade do veículo | 1 | A | km/h | 0–255 | Rápida |
| `0E` | Avanço de ignição | 1 | A/2−64 | ° antes do PMS | −64–63,5 | Média |
| `0F` | Temperatura do ar de admissão | 1 | A−40 | °C | −40–215 | Lenta |
| `10` | Fluxo de ar (MAF) | 2 | (256A+B)/100 | g/s | 0–655,35 | Rápida |
| `11` | Posição da borboleta | 1 | A×100/255 | % | 0–100 | Rápida |
| `1C` | Norma OBD do veículo | 1 | Enumerado | — | — | Conexão |
| `1F` | Tempo desde a partida | 2 | 256A+B | s | 0–65.535 | Lenta |
| `21` | Distância percorrida com a MIL acesa | 2 | 256A+B | km | 0–65.535 | Conexão |
| `2F` | Nível de combustível | 1 | A×100/255 | % | 0–100 | Lenta |
| `33` | Pressão barométrica | 1 | A | kPa | 0–255 | Lenta |
| `42` | Tensão do módulo de controle | 2 | (256A+B)/1000 | V | 0–65,535 | Lenta |
| `46` | Temperatura ambiente | 1 | A−40 | °C | −40–215 | Lenta |
| `49` | Posição do pedal do acelerador D | 1 | A×100/255 | % | 0–100 | Rápida |
| `51` | Tipo de combustível | 1 | Enumerado | — | — | Conexão |
| `52` | Percentual de etanol no combustível | 1 | A×100/255 | % | 0–100 | Lenta |
| `5C` | Temperatura do óleo do motor | 1 | A−40 | °C | −40–210 | Lenta |
| `5E` | Consumo de combustível do motor | 2 | (256A+B)/20 | L/h | 0–3.276,75 | Média |

Modo `09`: `02` VIN (17 caracteres ASCII, multi-quadro; no CAN a resposta é `49 02 01` + 17 bytes), `04` ID de calibração, `0A` nome da ECU.

**DTC (modos 03, 07 e 0A):** cada código ocupa 2 bytes. Bits 15–14 = letra (`00` P, `01` C, `10` B, `11` U); bits 13–12 = primeiro dígito (0–3); os 3 *nibbles* seguintes = os três dígitos hexadecimais. No CAN, a resposta traz um byte de quantidade (`43 NN …`); fora do CAN, vêm 3 códigos por linha, com `0000` de preenchimento.

> O PID `52` (etanol) costuma não ser suportado. A F01 confirma isso pela máscara de PIDs suportados nos dois carros.

## Apêndice D — Perfis BLE conhecidos

UUIDs curtos se expandem para `0000xxxx-0000-1000-8000-00805F9B34FB`.

| Serviço | Escrita | Notificação | Onde aparece | Confiança |
|---|---|---|---|---|
| `FFF0` | `FFF2` | `FFF1` | Muitos clones ELM327 BLE | Relatado (doc 05) |
| `FFE0` | `FFE1` | `FFE1` (a mesma) | Clones com módulo BLE serial genérico | Relatado (doc 05) |
| `18F0` | `2AF1` | `2AF0` | Alguns adaptadores | Serviço relatado (doc 05); papel das características **a confirmar** |
| `E7810A71-73AE-499D-8C15-FAA9AEF0C3F2` | `BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F` | A mesma | Vgate iCar Pro BLE / vLinker (relatos da comunidade) | **Não verificado** |

Bluetooth Clássico (SPP): `00001101-0000-1000-8000-00805F9B34FB`.

A tabela é só o ponto de partida: a F01 confirma ou corrige os valores, e o relatório de campo atualiza este apêndice.

## Apêndice E — Formatos de arquivo

### E.1 Log bruto (JSONL, uma linha por evento)

```json
{"v":1,"type":"meta","app":"0.1.0","phone":"Xiaomi Poco M5s","android":"13","transport":"BLE","adapter":"OBDII","startedAt":"2026-12-01T10:00:00-03:00"}
{"t":0,"dir":"TX","data":"ATZ\r"}
{"t":812,"dir":"RX","data":"\r\rELM327 v1.5\r\r>"}
{"t":815,"dir":"EV","event":"STATE","detail":"Configuring"}
{"t":2051,"dir":"TX","data":"010C\r"}
{"t":2140,"dir":"RX","data":"410C1AF8\r\r>"}
```

- `t` = ms monotônicos desde o início da sessão. `dir` ∈ `TX`, `RX`, `EV` (evento).
- `data` em texto com escapes JSON; o campo `hex` é acrescentado quando houver bytes não imprimíveis.
- O VIN aparece completo no arquivo interno. Na exportação com "mascarar VIN", ele é substituído também dentro das linhas `RX`.

### E.2 Relatório do Comm Lab (JSON; o Markdown é gerado a partir dele)

```json
{
  "schema": 1,
  "createdAt": "2026-12-01T10:12:00-03:00",
  "app": { "version": "0.1.0", "build": 12 },
  "phone": { "manufacturer": "Xiaomi", "model": "…", "android": "13", "sdk": 33 },
  "adapter": {
    "transport": "BLE",
    "name": "OBDII",
    "address": "…",
    "dual": false,
    "ble": { "service": "FFF0", "write": "FFF2", "notify": "FFF1", "writeType": "WITHOUT_RESPONSE", "mtu": 23 },
    "elmVersion": "ELM327 v1.5",
    "isStn": false,
    "voltage": 12.4,
    "unsupportedCommands": ["ATAT2"]
  },
  "vehicle": {
    "vinMasked": "9BG******P*******",
    "protocol": "A6",
    "protocolName": "ISO 15765-4 CAN 11 bits 500 kbps",
    "ecus": ["7E8"],
    "supportedPids01": ["04", "05", "0B", "0C", "0D", "0F", "11"],
    "supportedPids09": ["02"]
  },
  "tests": [
    { "id": "T01", "status": "PASSED", "durationMs": 3200, "notes": "" }
  ],
  "throughput": [
    { "strategy": "S2", "pids": 4, "pidsPerSecond": 9.8, "latencyP50Ms": 95, "latencyP95Ms": 160, "errorRate": 0.0 }
  ],
  "rawLogFile": "2026-12-01_1000_raw.jsonl"
}
```

**Máscara do VIN:** mantém os 3 primeiros caracteres (fabricante) e o 10º (ano-modelo); o resto vira `*`.

## Apêndice F — Prompts prontos para o Spec Kit

**Constituição**
```
/speckit.constitution Crie a constituição a partir da seção 2 de docs/especificacao-tecnica.md (princípios P1–P10), mantendo DEVE/NÃO DEVE. Inclua a regra de governança: mudar a constituição exige ADR em docs/adr/.
```

**F01 — especificar**
```
/speckit.specify Feature F01 "Laboratório de Comunicação", conforme docs/especificacao-tecnica.md §5.1: user stories US-01-*, requisitos FR-01-01 a FR-01-21 e critérios AC-01-1 a AC-01-6. Use os apêndices A, B, D e E como requisitos de domínio. Não inclua decisões de stack.
```

**F01 — esclarecer**
```
/speckit.clarify Foque em: comportamento no timeout do ELM327, ordem e duração das estratégias do T07, conteúdo do relatório e o que acontece quando o link cai no meio da bateria.
```

**F01 — planejar**
```
/speckit.plan Use a stack e a arquitetura de docs/especificacao-tecnica.md §6 (módulos §6.2, contratos §6.4, transportes §6.5, protocolo §6.6, CommandGuard §6.8, permissões §6.10) e a estratégia de testes §7. Nesta feature, implemente só :core:model, :core:transport, :core:protocol, :core:testing, :transport:android, :tools:cli e as telas do Comm Lab no :app. Siga os marcos M0–M4 de §10.
```

**F01 — tarefas**
```
/speckit.tasks Quebre em tarefas pequenas (até ~300 linhas de diff), com teste antes da implementação nos módulos :core:*, seguindo a ordem M0→M4 de §10. Marque como paralelizáveis as tarefas de módulos independentes. Cada tarefa termina com ./gradlew check verde.
```

**Depois:** `/speckit.analyze` → `/speckit.implement` → `/speckit.converge`.

**F02 em diante** (mesmo ciclo), por exemplo:
```
/speckit.specify Feature F02 "Conexão gerenciada e reconhecimento do veículo", conforme docs/especificacao-tecnica.md §5.2. Considere os resultados de campo em docs/campo/ para os valores padrão do perfil de conexão.
```

## Apêndice G — Referências

**Docs do projeto**
- `pesquisa-mercado/00-panorama-e-oportunidades.md` — conclusões para o Hardware 1 e a sequência do projeto
- `pesquisa-mercado/02-telemetria-bluetooth.md` — apps e adaptadores de telemetria
- `pesquisa-mercado/04-torque-pro.md` — otimizações do Torque e números de referência de taxa
- `pesquisa-mercado/05-dispositivos-obd2.md` — adaptadores, UUIDs BLE e roteiro de identificação do clone
- `claude/regras-de-negocio.md` — LGPD, Anatel e regras de segurança
- `claude/referencias-de-interface.md` — padrões de UI de conexão e painel

**Externas**
- GitHub Spec Kit (comandos e fluxo): https://github.github.com/spec-kit/reference/agentic-sdd.html
- Requisitos de target SDK da Google Play: https://developer.android.com/google/play/requirements/target-sdk
- Android 17 e as mudanças de orientação e redimensionamento: https://developer.android.com/blog/posts/android-17-is-here
- Kable (BLE em Kotlin): https://github.com/JuulLabs/kable
- ELM327-emulator: https://github.com/Ircama/ELM327-emulator
- Datasheet do ELM327 (ELM Electronics, ELM327DS): comandos AT, mensagens e *timing*
- SAE J1979 / ISO 15031-5 (PIDs e modos) e ISO 15765-4 (OBD sobre CAN)
- Don't kill my app (restrições de bateria por fabricante): https://dontkillmyapp.com
