# Feature Specification: F01 — Laboratório de Comunicação (Comm Lab)

**Feature Branch**: `001-comm-lab`

**Created**: 2026-11-27

**Status**: Draft

**Input**: User description: "Feature F01 'Laboratório de Comunicação', conforme docs/especificacao-tecnica.md §5.1: user stories US-01-*, requisitos FR-01-01 a FR-01-21 e critérios AC-01-1 a AC-01-6. Use os apêndices A, B, D e E como requisitos de domínio. Não inclua decisões de stack."

**Objetivo.** Provar e medir a comunicação celular ↔ adaptador OBD2 ↔ carro. Identificar o tipo de
rádio do adaptador, os comandos que ele aceita e o protocolo do veículo, e gerar evidência
reaproveitável (logs brutos e relatórios) que depois vira caso de teste automático.

**Por quê.** Nenhuma outra feature é confiável antes disso. O relatório da F01 define as
configurações padrão das features F02 (conexão gerenciada) e F03 (painel). A F01 é o **gate** da
release v0.1 "Bancada".

**Rastreabilidade.** Os identificadores `US-01-n`, `FR-01-nn` e `AC-01-n` são os mesmos de
`docs/especificacao-tecnica.md` §5.1, que continua sendo a fonte da verdade.

## Clarifications

### Session 2026-11-27

- Q: Qual identificador (applicationId e pacote base do código) o app deve usar? → A:
  `io.github.ricardosrizzatti.obdtelemetria` (decide a Q1 da §11.2).
- Q: Se o link com o adaptador cair no meio da bateria, o que deve acontecer? → A: o teste em
  andamento vira INTERROMPIDO; o app tenta reconectar **uma vez** (até 15 s); se voltar, refaz a
  inicialização e segue com os testes restantes; se não voltar, os restantes ficam PULADO e o
  relatório parcial fica disponível para exportar.
- Q: Como oferecer as durações da bateria? → A: três predefinições — **Rápida** (T07 10 s por
  combinação, T08 1 min), **Completa** (valores da especificação: T07 30 s, T08 5 min) e **Gate**
  (Completa com T08 de 30 min) — com valores editáveis.

## User Scenarios & Testing *(mandatory)*

O ator principal é o **desenvolvedor/testador** do projeto, com um celular Android, um adaptador
OBD2 do tipo ELM327 (pior caso: um clone barato de rádio desconhecido) e, quando disponível, um
carro. Sem carro, ele usa um emulador de ELM327 rodando no notebook.

### User Story 1 - Conversar com o adaptador sem carro (Priority: P1)

Como desenvolvedor, quero conectar o app a um emulador de ELM327 no notebook (por rede) e mandar
comandos manuais num terminal, vendo os bytes brutos de ida e volta, para validar a comunicação
antes de ter hardware à mão. (US-01-3, US-01-6)

**Why this priority**: É o menor caminho que prova o fluxo completo (conectar → comando → resposta
→ log) sem depender do adaptador nem do carro. Todo o resto se apoia nele.

**Independent Test**: Com o emulador rodando, conectar por `host:porta`, enviar `ATZ`, `ATI` e
`0100` pelo terminal e conferir as respostas e o log bruto gravado.

**Acceptance Scenarios**:

1. **Given** o emulador rodando no notebook, **When** escolho o atalho do emulador e conecto,
   **Then** a conexão é aberta e o terminal fica disponível.
2. **Given** o terminal conectado, **When** digito `ATI` e envio, **Then** o app acrescenta o
   terminador, mostra o TX e o RX com timestamp em ms, e eu posso alternar entre ASCII e
   hexadecimal.
3. **Given** um comando proibido no terminal (ex.: `04`, `2EF190…`, `3101…`, `ATPP…`), **When**
   tento enviar, **Then** o app bloqueia, explica o motivo e o log bruto confirma que nada foi
   transmitido. (AC-01-4)
4. **Given** um comando ainda aguardando resposta, **When** tento enviar outro, **Then** o app só
   envia depois que o anterior terminar (prompt `>` recebido ou timeout).

---

### User Story 2 - Bateria automática de testes com relatório (Priority: P1)

Como desenvolvedor, quero rodar uma bateria automática de testes (T01–T09) que gere um relatório
com protocolo, ECUs, PIDs suportados, VIN e taxa medida, para saber de forma objetiva o que o par
adaptador + carro suporta. (US-01-4)

**Why this priority**: O relatório é o produto da F01: ele alimenta o gate (§7.7) e o perfil de
conexão da F02.

**Independent Test**: Contra o emulador, rodar a bateria completa e obter o relatório JSON e
Markdown com T01–T06 aprovados ou NÃO SUPORTADO e a tabela de taxa preenchida.

**Acceptance Scenarios**:

1. **Given** o emulador rodando no notebook, **When** conecto por rede e rodo a bateria, **Then**
   T01–T06 passam (ou ficam NÃO SUPORTADO quando o cenário não tiver o dado), T07 gera números e o
   relatório lista os PIDs do cenário do emulador. (AC-01-1)
2. **Given** o clone conectado no carro, **When** rodo a bateria completa, **Then** recebo um
   relatório com protocolo, VIN mascarado, PIDs suportados e taxa por estratégia, mesmo que algumas
   estratégias falhem. (AC-01-3)
3. **Given** que o adaptador desconecta no meio de um teste, **When** o link cai, **Then** o app
   mostra "Desconectado", marca o teste como INTERROMPIDO, não trava e permite exportar o
   relatório parcial. (AC-01-5)
4. **Given** que o link caiu no meio da bateria, **When** o adaptador volta em até 15 s, **Then** o
   app reconecta uma única vez, refaz a inicialização e continua com os testes restantes; **When**
   não volta, **Then** os testes restantes ficam PULADO e o relatório parcial é gerado. (FR-01-24)
5. **Given** a velocidade do veículo acima de 0 (ou desconhecida sem confirmação do usuário),
   **When** peço para iniciar a bateria, **Then** ela não começa; e se a velocidade passar de
   5 km/h durante a execução, a bateria pausa. (FR-01-16)
6. **Given** a tela da bateria, **When** escolho a predefinição Rápida, Completa ou Gate, **Then**
   as durações do T07 e do T08 mudam para os valores dela e ainda posso editá-las. (FR-01-15)

---

### User Story 3 - Descobrir adaptadores por perto (Priority: P2)

Como desenvolvedor, quero ver os adaptadores OBD por perto, por BLE e por Bluetooth Clássico, para
descobrir o tipo de rádio do meu adaptador. (US-01-1)

**Why this priority**: Necessário para usar hardware real (N2–N4), mas o núcleo pode ser validado
antes pelo emulador.

**Independent Test**: Com o adaptador alimentado (bancada ou carro), abrir a varredura e ver o
adaptador marcado como candidato OBD, com o tipo de rádio indicado.

**Acceptance Scenarios**:

1. **Given** o clone ligado no carro com a ignição ligada, **When** abro a varredura, **Then** ele
   aparece como candidato OBD (BLE e/ou Clássico) em até 15 s. (AC-01-2)
2. **Given** um adaptador que aparece nas listas BLE e Clássico, **When** vejo a lista, **Then** ele
   está indicado como "dual". (FR-01-05)
3. **Given** um adaptador Clássico não pareado, **When** tento usá-lo, **Then** o app orienta o
   pareamento (PIN comum `1234` ou `0000`) e abre o pareamento do sistema. (FR-01-02)

---

### User Story 4 - Conectar por BLE ou Clássico e inspecionar o GATT (Priority: P2)

Como desenvolvedor, quero conectar escolhendo o transporte e, no BLE, ver serviços e
características, para entender como o adaptador se comunica e corrigir a escolha automática se for
preciso. (US-01-2)

**Why this priority**: É o que permite testar o clone de rádio desconhecido (§1.3, itens 1 e 2).

**Independent Test**: Com o adaptador em bancada, conectar por BLE, ver o inspetor GATT com
propriedades e MTU, e confirmar que o par escrita/notificação escolhido responde a `ATI`.

**Acceptance Scenarios**:

1. **Given** um adaptador BLE com serviço conhecido (Apêndice D), **When** conecto, **Then** o par
   escrita/notificação é escolhido automaticamente e posso trocá-lo manualmente.
2. **Given** um adaptador BLE com UUIDs fora da tabela, **When** conecto, **Then** o app sonda os
   pares candidatos com `ATI` e aceita o primeiro que responder como ELM327 em até 2 s.
3. **Given** uma falha de conexão, **When** ela acontece, **Then** vejo uma mensagem específica
   (sem permissão, Bluetooth desligado, localização desligada no Android 11 ou anterior, fora de
   alcance, conexão recusada, ou "conectou, mas não respondeu como ELM327").

---

### User Story 5 - Exportar log bruto e relatório (Priority: P2)

Como desenvolvedor, quero exportar o log bruto e o relatório para guardar no repositório e
transformá-los em casos de teste. (US-01-5)

**Why this priority**: Sem exportação, a evidência de campo se perde e o gate (§7.7 item 6) não é
cumprido.

**Independent Test**: Depois de uma sessão no terminal ou de uma bateria, exportar pelo
compartilhamento do Android e conferir que o VIN saiu mascarado nos dois arquivos.

**Acceptance Scenarios**:

1. **Given** uma sessão com log bruto gravado, **When** exporto com "mascarar VIN" ligado (padrão),
   **Then** o VIN aparece mascarado no relatório e também dentro das linhas recebidas do log.
2. **Given** uma sessão que passou de 50 MB de log, **When** continuo usando, **Then** a gravação
   para de crescer e o app avisa.

---

### User Story 6 - Reproduzir um log gravado (replay) (Priority: P3)

Como desenvolvedor, quero carregar um log bruto exportado e reproduzi-lo como se fosse um
adaptador, para depurar sem hardware. (FR-01-21)

**Why this priority**: Acelera a depuração de problemas de campo, mas não bloqueia o gate.

**Independent Test**: Abrir um log exportado em modo replay e rodar o terminal e a bateria.

**Acceptance Scenarios**:

1. **Given** um log bruto exportado, **When** o abro em modo replay, **Then** o terminal e a
   bateria reproduzem as respostas gravadas. (AC-01-6)

---

### Edge Cases

- Resposta chega cortada em qualquer byte (inclusive byte a byte) ou com lixo (`\0`, eco, linhas
  vazias, `SEARCHING...`) antes do prompt `>`.
- O prompt `>` não chega: após o timeout, o app espera mais 500 ms; se ainda não vier, envia um
  terminador, descarta tudo até o próximo `>` e marca a resposta como TIMEOUT.
- O adaptador responde `STOPPED`: é uma violação nossa (envio antes do `>`) e precisa ser
  registrada como tal.
- O adaptador reinicia no meio da sessão (`ELM327 v…` ou `LV RESET` inesperado): a sessão volta à
  inicialização.
- O adaptador recusa (`?`) um comando de configuração da inicialização (ex.: `ATS0` em clones
  antigos): a inicialização segue e o comando fica registrado como não suportado.
- Ignição desligada: `0100` devolve `UNABLE TO CONNECT`; o app orienta a ligar a ignição.
- Várias ECUs respondendo ao mesmo pedido: o teste de ECUs lista todas pelos headers.
- O adaptador recusa a otimização de uma estratégia do T07: ela fica NÃO SUPORTADO e as seguintes
  rodam sem ela.
- Veículo K-Line: estratégias exclusivas de CAN (S4, S5) ficam NÃO SUPORTADO.
- O link cai durante a bateria (AC-01-5, FR-01-24: uma tentativa de reconexão) ou durante um
  comando do terminal (o comando termina com erro de link; o terminal não reconecta sozinho).
- O link cai uma segunda vez na mesma bateria: a bateria termina sem nova tentativa.
- Varredura BLE pedida repetidamente: o app respeita o limite do sistema (5 inícios a cada 30 s).
- Falha transitória conhecida de conexão BLE no Android: nova tentativa limitada antes de desistir.
- VIN ausente, menor que 17 caracteres ou com caracteres inválidos: T06 fica NÃO SUPORTADO ou
  FALHOU, com o motivo nas observações.

## Requirements *(mandatory)*

### Functional Requirements

*Descoberta*

- **FR-01-01**: O sistema DEVE fazer varredura BLE e listar dispositivos com nome, endereço, RSSI e
  UUIDs de serviço anunciados. DEVE destacar como "candidato OBD" quem anunciar um serviço do
  Apêndice D ou tiver no nome (sem diferenciar maiúsculas) `OBD`, `ELM`, `V-LINK`, `VLINK`, `VGATE`,
  `OBDLINK`, `VEEPEAK`, `ICAR` ou `KONNWEI`.
- **FR-01-02**: O sistema DEVE listar os dispositivos Bluetooth Clássico já pareados e permitir uma
  descoberta clássica. Quando o dispositivo pedir pareamento, DEVE orientar o usuário (PIN comum
  `1234` ou `0000`) e abrir o pareamento do sistema.
- **FR-01-03**: O sistema DEVE permitir conexão por rede (`host:porta`), com dois atalhos:
  `10.0.2.2:35000` (emulador no notebook, visto do emulador Android) e `192.168.0.10:35000` (padrão
  de adaptadores Wi-Fi).
- **FR-01-04**: A varredura BLE DEVE parar sozinha após 15 s e respeitar o limite do Android de 5
  inícios de varredura a cada 30 s.
- **FR-01-05**: Quando o mesmo adaptador aparecer nas duas listas (BLE e Clássico), o sistema DEVE
  indicá-lo como "dual".

*Conexão*

- **FR-01-06**: Ao conectar por BLE, o sistema DEVE descobrir os serviços e escolher
  automaticamente o par (característica de escrita, característica de notificação): (1) se algum
  serviço estiver no Apêndice D, usa o par mapeado; (2) senão, ignora os serviços padrão `1800`,
  `1801`, `180A` e `180F` e monta candidatos (notificação = NOTIFY ou INDICATE; escrita = WRITE ou
  WRITE_NO_RESPONSE), preferindo a mesma característica para as duas funções e, depois, pares do
  mesmo serviço. O usuário DEVE poder trocar essa escolha manualmente.
- **FR-01-07**: Havendo mais de um par candidato, o sistema DEVE sondar cada um enviando `ATI\r` e
  aceitar o primeiro que responder, em até 2 s, com texto contendo `ELM`, `STN`, `OBD` ou o prompt
  `>`.
- **FR-01-08**: Ao conectar por Clássico, o sistema DEVE abrir o canal serial no UUID SPP
  `00001101-0000-1000-8000-00805F9B34FB`, tentando primeiro o modo seguro e, se falhar, o inseguro.
- **FR-01-09**: Toda conexão DEVE ter timeout (padrão 10 s) e mensagem de erro específica: sem
  permissão, Bluetooth desligado, localização desligada (Android 11 ou anterior), fora de alcance,
  conexão recusada, ou "conectou, mas não respondeu como ELM327".
- **FR-01-10**: Inspetor GATT: uma tela com serviços, características, propriedades (READ, WRITE,
  WRITE_NO_RESPONSE, NOTIFY, INDICATE) e o MTU negociado.

*Terminal*

- **FR-01-11**: Terminal com campo de comando (o `\r` é adicionado automaticamente), histórico e
  exibição de TX/RX com timestamp em ms, alternando entre ASCII e hexadecimal.
- **FR-01-12**: Todo comando do terminal DEVE passar pelo filtro de comandos somente leitura
  (CommandGuard, Apêndice CG abaixo). Um comando bloqueado mostra o motivo e não é transmitido.
- **FR-01-13**: O terminal NÃO DEVE enviar um comando antes do prompt `>` do anterior (ou do
  timeout), para não provocar `STOPPED`.
- **FR-01-14**: Atalhos de um toque: `ATZ`, `ATI`, `AT@1`, `ATRV`, `ATDP`, `ATDPN`, `STI`, `0100`,
  `0902`.

*Bateria de testes*

- **FR-01-15**: O sistema DEVE executar uma sequência configurável de testes. Cada teste termina
  como PASSOU, FALHOU, NÃO SUPORTADO, PULADO ou INTERROMPIDO, com duração e observações:

  | ID | Teste | Como | Passa quando |
  |---|---|---|---|
  | T01 | Inicialização | Sequência do Apêndice A, registrando cada resposta e quais comandos voltaram `?` | Adaptador respondeu ao reset e chegou ao prompt |
  | T02 | Identificação do adaptador | `ATI`, `AT@1`, `STI`/`STDI`, `ATRV` | Versão e tensão registradas; STN detectado ou descartado |
  | T03 | Protocolo | `ATSP0` + `0100` (timeout 15 s), depois `ATDP` e `ATDPN`; registrar `SEARCHING...`, `BUS INIT` e o tempo até a primeira resposta | Protocolo identificado |
  | T04 | ECUs | Com `ATH1`, enviar `0100` e listar os headers que responderam (ex.: `7E8`, `7E9`); voltar a `ATH0` | Lista de ECUs registrada |
  | T05 | PIDs suportados | `0100`, `0120`, `0140`… enquanto o bit de continuação indicar; também `0900` | Lista de PIDs dos modos 01 e 09 |
  | T06 | VIN e calibração | `0902` (multi-quadro), `0904` e `090A` se suportados | VIN de 17 caracteres válido (ou NÃO SUPORTADO) |
  | T07 | Taxa | Para N ∈ {1, 4, 8} PIDs suportados (na ordem `0C, 0D, 05, 11, 0B, 0F, 04, 10`), rodar 30 s (configurável) em cada estratégia; medir PIDs/s, latência p50/p95/máx. e % de erro | Tabela preenchida; estratégia com erro > 5% marcada FALHOU, e o teste continua |
  | T08 | Estabilidade | Polling contínuo com a melhor estratégia do T07 por 5 min (30 min no gate), registrando quedas e erros | Sem queda de link e erro < 2% |
  | T09 | Reconexão (guiado) | O app pede para desligar e religar a ignição (ou tirar e recolocar o adaptador) e mede o tempo até voltar a ler | Voltou a ler em ≤ 15 s |

  Estratégias do T07 (cumulativas):

  | ID | Estratégia | Comando de exemplo | Aplica-se a |
  |---|---|---|---|
  | S1 | Padrão, com `ATAT1` | `010C` | Todos |
  | S2 | S1 + dígito de quantidade de respostas | `010C1` | Todos, com uma ECU respondendo |
  | S3 | S2 + `ATAT2` | `010C1` | Todos |
  | S4 | S3 + multi-PID (até 6 PIDs por pedido) | `010C0D11` + dígito | Só CAN |
  | S5 | S4 + endereçamento físico da ECU do motor | `ATSH7E0` + `ATCRA7E8` | Só CAN 11 bits |

  PIDs não suportados pelo veículo são pulados na escolha dos N PIDs. Se o adaptador recusar (`?`)
  o comando que uma estratégia acrescenta, ela fica NÃO SUPORTADO e as seguintes rodam sem ele.
  Cada otimização com erro ≤ 5% fica marcada como **aprovada** no relatório.

  Predefinições de duração (valores editáveis): **Rápida** — T07 10 s por combinação, T08 1 min;
  **Completa** (padrão) — T07 30 s, T08 5 min; **Gate** — T07 30 s, T08 30 min.
- **FR-01-16**: A bateria só DEVE começar com o veículo parado: PID `0D` = 0, ou, se a velocidade
  ainda não estiver disponível, confirmação explícita do usuário. Se a velocidade passar de 5 km/h
  durante a execução, a bateria DEVE pausar.
- **FR-01-17**: Ao final (ou ao ser interrompida), o sistema DEVE gerar um relatório em JSON e em
  Markdown conforme o Apêndice E.2, com: data, versão do app, modelo do celular e versão do
  Android, transporte, identificação do adaptador, UUIDs usados, veículo (VIN mascarado),
  protocolo, ECUs, PIDs suportados, resultado de cada teste e a tabela de taxas.

*Log bruto*

- **FR-01-18**: No Comm Lab, a gravação do log bruto (Apêndice E.1) DEVE vir ligada por padrão,
  com limite de 50 MB por sessão.
- **FR-01-19**: O log e o relatório DEVEM poder ser exportados pelo compartilhamento do Android,
  com a opção "mascarar VIN" ligada por padrão.

*Sem carro*

- **FR-01-20**: A F01 DEVE funcionar de ponta a ponta contra o ELM327-emulator por rede, tanto no
  app quanto numa ferramenta de linha de comando de bancada que gera o mesmo relatório no notebook.
- **FR-01-21**: Modo replay: carregar um log bruto exportado e reproduzi-lo como se fosse um
  adaptador, em dois modos: **estrito** (cada comando enviado precisa ser igual ao próximo
  gravado, respondendo com o gravado e respeitando a latência original ou acelerada) e
  **dicionário** (comando → respostas gravadas, em rodízio).

*Segurança e observabilidade (da constituição)*

- **FR-01-22**: Acima de 5 km/h, terminal e bateria DEVEM ficar bloqueados (P6).
- **FR-01-23**: O estado do link e da sessão, a latência de cada comando e a contagem de erros
  DEVEM estar sempre visíveis no Comm Lab (P5).
- **FR-01-24**: Se o link cair durante a bateria, o teste em andamento DEVE ser marcado
  INTERROMPIDO e o sistema DEVE tentar reconectar **uma única vez**, com limite de 15 s. Se
  reconectar, DEVE refazer a inicialização (Apêndice A) e seguir com os testes restantes, registrando
  a queda e o tempo de reconexão nas observações; se não reconectar, os testes restantes DEVEM ficar
  PULADO e o relatório parcial DEVE ser gerado. Uma segunda queda na mesma bateria encerra a
  bateria sem nova tentativa.

### Domain Requirements

**DR-A — Sequência de inicialização (Apêndice A).** A inicialização DEVE seguir esta ordem; um
comando que falhe com `?` é registrado e a sequência segue, salvo indicação:

| # | Comando | Para quê | Esperado | Timeout | Se falhar |
|---|---|---|---|---|---|
| 1 | `ATZ` | Reset | `ELM327 vX.X` | 2,5 s | Tentar `ATWS`; sem resposta → "não respondeu como ELM327" |
| 2 | `ATE0` | Desliga o eco | `OK` | 1 s | Seguir; o eco é removido na normalização |
| 3 | `ATL0` | Desliga o *line feed* | `OK` | 1 s | Seguir |
| 4 | `ATS0` | Tira os espaços | `OK` | 1 s | Seguir; os espaços são removidos na normalização |
| 5 | `ATH0` | Sem headers | `OK` | 1 s | — |
| 6 | `ATAT1` | *Adaptive timing* | `OK` | 1 s | Seguir |
| 7 | `ATSP0` (ou `ATSPn` do perfil) | Protocolo automático ou fixo | `OK` | 1 s | — |
| 8 | `ATI`, `AT@1` | Identificação | Texto | 1 s | — |
| 9 | `ATRV` | Tensão da bateria | ex.: `12.6V` | 1 s | — |
| 10 | `STI` | É STN? | Texto ou `?` | 1 s | `?` = não é STN |
| 11 | `0100` | Primeira consulta (busca de protocolo) | `4100…` | 15 s | `UNABLE TO CONNECT` → orientar sobre a ignição |
| 12 | `ATDPN` | Protocolo encontrado | ex.: `A6` (`A` = automático) | 1 s | — |

Números de protocolo: `1` J1850 PWM · `2` J1850 VPW · `3` ISO 9141-2 · `4` ISO 14230-4 KWP (init 5
baud) · `5` ISO 14230-4 KWP (init rápido) · `6` CAN 11 bits 500 kbps · `7` CAN 29 bits 500 kbps ·
`8` CAN 11 bits 250 kbps · `9` CAN 29 bits 250 kbps · `A` SAE J1939.

**DR-B — Regras de comunicação e respostas especiais (Apêndice B, §6.6.1).**

- Terminador de envio: `\r`. Um comando por vez: só enviar depois do `>` ou do timeout.
- Normalização: remover `\0`, `\n`, a linha de eco (igual ao comando), espaços e linhas vazias;
  converter para maiúsculas.
- Timeouts padrão: comando AT 1 s; `ATZ` 2,5 s; primeiro pedido depois de `ATSP0` 15 s; pedido OBD
  1 s.

| Texto | Significado | Tratamento |
|---|---|---|
| `>` | Pronto para o próximo comando | Fim da resposta |
| `OK` | Comando AT aceito | — |
| `?` | Comando não reconhecido | Não suportado |
| `SEARCHING...` | Procurando protocolo | Ignorar a linha e continuar esperando |
| `BUS INIT: ...OK` / `...ERROR` | Inicialização K-Line | Ignorar / erro de barramento |
| `NO DATA` | A ECU não respondeu | PID não suportado ou timeout curto; não é erro de link |
| `UNABLE TO CONNECT` | Nenhum protocolo encontrado | Verificar ignição e compatibilidade |
| `CAN ERROR` | Problema no barramento CAN | Erro; verificar a conexão física |
| `BUS ERROR`, `BUS BUSY`, `FB ERROR` | Erro no barramento | Erro + novas tentativas limitadas |
| `DATA ERROR`, `<DATA ERROR`, `<RX ERROR` | Resposta corrompida | Descartar e contar erro |
| `BUFFER FULL` | Buffer do adaptador estourou | Reduzir a taxa ou desligar headers |
| `STOPPED` | Comando interrompido | Violação nossa: registrar |
| `LV RESET` | Reset por tensão baixa | Reiniciar a sessão |
| `ACT ALERT` | Sem atividade | Reinicializar |
| `ERRxx` | Erro interno do adaptador | Reinicializar |
| `ELM327 v…` no meio de uma resposta | O adaptador reiniciou | Inicialização completa |
| `7F xx yy` | Resposta negativa (NRC `yy`) | Serviço ou identificador não suportado |
| `\0` | Lixo enviado por clones | Remover |

**DR-C — Respostas OBD (§6.6.2 e Apêndice C).** O sistema DEVE interpretar: quadro único com e sem
header (CAN 11 bits), várias ECUs, multi-quadro com e sem header (VIN), multi-PID e resposta
negativa. Validação obrigatória: serviço da resposta = serviço pedido + `0x40`; PID ecoado igual ao
pedido; tamanho dos dados coerente com o catálogo. Divergência = resposta corrompida, contada como
erro. Os PIDs e fórmulas usados na F01 são os do Apêndice C (máscaras `00/20/40…`, `04`, `05`,
`0B`, `0C`, `0D`, `0F`, `10`, `11` e os demais do catálogo) e, no modo `09`, `02` (VIN), `04`
(calibração) e `0A` (nome da ECU).

**DR-D — Perfis BLE conhecidos (Apêndice D).** UUIDs curtos se expandem para
`0000xxxx-0000-1000-8000-00805F9B34FB`.

| Serviço | Escrita | Notificação | Confiança |
|---|---|---|---|
| `FFF0` | `FFF2` | `FFF1` | Relatado |
| `FFE0` | `FFE1` | `FFE1` (a mesma) | Relatado |
| `18F0` | `2AF1` | `2AF0` | Serviço relatado; papéis **a confirmar** |
| `E7810A71-73AE-499D-8C15-FAA9AEF0C3F2` | `BEF8D6C9-9C21-4C9E-B632-BD58C1009F9F` | A mesma | **Não verificado** |

Bluetooth Clássico (SPP): `00001101-0000-1000-8000-00805F9B34FB`. A F01 confirma ou corrige esta
tabela, e o relatório de campo atualiza o Apêndice D.

**DR-E — Formatos de arquivo (Apêndice E).**

- *Log bruto* (JSONL, uma linha por evento): primeira linha `meta` (versão do formato, app,
  celular, Android, transporte, adaptador, início); depois eventos com `t` (ms monotônicos desde o
  início), `dir` ∈ `TX`/`RX`/`EV` e `data` em texto com escapes (com campo `hex` quando houver bytes
  não imprimíveis) ou `event`/`detail` para eventos.
- *Relatório* (JSON `schema: 1`, e Markdown gerado a partir dele) com os campos do Apêndice E.2:
  `createdAt`, `app`, `phone`, `adapter` (transporte, nome, endereço, dual, BLE, versão ELM, STN,
  tensão, comandos não suportados), `vehicle` (VIN mascarado, protocolo, ECUs, PIDs 01 e 09),
  `tests`, `throughput` e `rawLogFile`.
- *Máscara do VIN*: mantém os 3 primeiros caracteres e o 10º; o resto vira `*`. Na exportação
  mascarada, o VIN é substituído também dentro das linhas `RX` do log.

**Apêndice CG — Filtro de comandos somente leitura (§6.8).** Tudo que não está na lista de
permissões é negado.

- AT/ST permitidos: `ATZ`, `ATWS`, `ATD`, `ATE0/1`, `ATL0/1`, `ATS0/1`, `ATH0/1`, `ATSPx`, `ATTPx`,
  `ATDP`, `ATDPN`, `ATAT0/1/2`, `ATSThh`, `ATRV`, `ATI`, `AT@1`, `ATCAF0/1`, `ATCRAhhh`, `ATSHhhh`
  (e headers de 29 bits), `ATPC`, `ATMA` (só no Comm Lab), `STI`, `STDI`, `STPRS`.
- AT/ST negados: `AT@3`, `ATPP…`, `ATBRD`/`ATBRT` e qualquer `ST` fora da lista.
- Serviços permitidos: `01`, `02`, `03`, `06`, `07`, `09`, `0A`, `21`, `22`, `19`.
- Serviços negados: `04`, `08`, `10`, `11`, `14`, `27`, `28`, `2E`, `3B`, `3D`, `2F`, `31`,
  `34`–`37`, `3E`, `85` e qualquer outro.
- Formato de pedido: só dígitos hexadecimais, quantidade par, no máximo 7 bytes; o dígito de
  quantidade de respostas (um dígito hexadecimal no fim) é aceito.

### Key Entities *(include if feature involves data)*

- **Dispositivo descoberto**: nome, endereço, RSSI, UUIDs anunciados, rádios em que apareceu (BLE,
  Clássico, ambos), se é candidato OBD, se está pareado.
- **Conexão (link)**: transporte (BLE, Clássico, rede, replay), endereço, estado, para BLE o par
  escrita/notificação, tipo de escrita e MTU.
- **Sessão ELM**: estado (Desconectado → Link ativo → Reiniciando → Configurando → Procurando
  protocolo → Pronto ⇄ Ocupado, além de Erro), informações do adaptador e comandos não suportados.
- **Comando e resposta**: comando enviado, linhas normalizadas, texto bruto, status (OK, DADOS, SEM
  DADOS, DESCONHECIDO, ERRO DE BARRAMENTO, TIMEOUT, INTERROMPIDO…), latência.
- **Entrada do log bruto**: instante, direção (TX/RX/EV), dados ou evento.
- **Resultado de teste**: ID (T01–T09), status, duração, observações, dados coletados.
- **Medição de taxa**: estratégia, N de PIDs, PIDs/s, latência p50/p95/máx., % de erro, aprovada.
- **Relatório do Comm Lab**: agrega os itens acima conforme o Apêndice E.2.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: Contra o emulador, a bateria completa termina com T01–T06 aprovados ou NÃO
  SUPORTADO, a tabela do T07 preenchida e um relatório JSON + Markdown, sem nenhum hardware
  (AC-01-1), tanto no app quanto na ferramenta de linha de comando.
- **SC-002**: 100% dos comandos da tabela de negados são bloqueados e nenhum byte deles aparece
  como TX no log bruto (AC-01-4).
- **SC-003**: O clone aparece como candidato OBD em até 15 s após abrir a varredura (AC-01-2).
- **SC-004**: Conexão + inicialização completas em pelo menos 9 de 10 tentativas com o clone, em
  cada transporte que ele suportar (gate §7.7 item 1).
- **SC-005**: Protocolo, ECUs, PIDs suportados e VIN obtidos nos dois carros de teste, ou a causa
  da falha documentada (gate §7.7 item 2).
- **SC-006**: 30 min de polling contínuo sem crash nem travamento, com memória estável (variação
  menor que 10% depois do aquecimento) (gate §7.7 item 4).
- **SC-007**: Reconexão em ≤ 15 s depois de desligar e religar a ignição (gate §7.7 item 5).
- **SC-008**: Quando o link cai no meio da bateria, o app continua responsivo e o relatório
  parcial pode ser exportado em 100% dos casos (AC-01-5).
- **SC-009**: Um log exportado reproduz no replay as mesmas respostas da sessão original (AC-01-6).
- **SC-010**: Qualquer forma de fragmentação da resposta (inclusive byte a byte) produz o mesmo
  resultado interpretado.

## Assumptions

- O equipamento de teste é o da §1.4: clone "OBD2 ELM327 Advanced V1.5", Poco M5s, Citroën Basalt
  2026 e Chevrolet Onix 2023. SC-003 a SC-007 só são verificáveis em campo (marco M5) e dependem
  desse equipamento.
- Fora do escopo da F01: painel, gravação de valores decodificados, histórico de sessões, perfil
  de conexão persistente (F02) e qualquer escrita na ECU.
- O ELM327-emulator (licença CC BY-NC-SA) é usado só como ferramenta de desenvolvimento, nunca
  empacotado nem copiado para o app.
- O transporte por rede existe para o emulador; adaptadores Wi-Fi reais ficam no backlog.
- T09 é guiado e depende de ação física: na execução sem interação (ex.: emulador) ele fica PULADO.
- As durações do T07 e do T08 seguem as predefinições (Rápida, Completa, Gate) e são editáveis;
  na ferramenta de linha de comando e nos testes automáticos podem ser encurtadas.
- Identificação do app: `io.github.ricardosrizzatti.obdtelemetria` (Q1 da §11.2 decidida em
  2026-11-27).
