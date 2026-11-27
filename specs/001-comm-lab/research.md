# Research — F01 Comm Lab

Fase 0 do `/speckit-plan`. Cada item: **Decisão**, **Razão**, **Alternativas**. Versões consultadas
em 2026-11-27 no Maven Central, Google Maven, Gradle Plugin Portal e PyPI.

## R1 — Versões da toolchain e das bibliotecas

**Decisão** (fixadas em `gradle/libs.versions.toml`):

| Item | Versão | Observação |
|---|---|---|
| Gradle | 9.9.2 | Roda no JBR 25 do Android Studio |
| Android Gradle Plugin | 9.5.2 | Igual ao `buildVersion` embutido no Android Studio 2026.2.2 |
| Kotlin | 2.4.21 | Estável mais recente |
| KSP | 2.3.14 | Necessário para o Hilt |
| Compose BOM | 2026.11.01 | material3 1.5.0, ui 1.13.0, adaptive-navigation-suite 1.5.0 |
| activity-compose | 1.13.0 | |
| lifecycle (runtime/viewmodel compose) | 2.11.1 | |
| navigation-compose | 2.10.2 | Rotas tipadas com kotlinx.serialization |
| core-ktx | 1.19.1 | |
| Hilt / hilt-navigation-compose | 2.60.1 / 1.4.0 | |
| Kable | 0.46.0 | ADR 0002 |
| kotlinx-coroutines | 1.11.0 | |
| kotlinx-serialization-json | 1.13.0 | |
| Kermit | 2.2.0 | |
| Turbine | 1.2.1 | |
| JUnit (JVM) | 5.14.5 | A especificação pede JUnit 5; a linha 6.x existe, mas não traz ganho aqui |
| JUnit 4 / AndroidX Test (ext 1.3.0, runner 1.7.0, espresso 3.7.0) | 4.13.2 | Testes instrumentados |
| Kover | 0.9.9 | |
| Spotless / ktlint | 8.9.0 / 1.8.0 | |
| detekt | 2.0.0-alpha.6 | Ver R3 e ADR 0006 (o 1.23.8 não roda no JDK 25) |
| compileSdk | 37 (versão menor 2, `android-37.2`) | Compose 1.13/AndroidX exigem ≥ 37.1; `targetSdk` continua 37 |

**Razão:** versões estáveis mais recentes no momento do scaffold, como pede §6.1. O AGP fica na
mesma versão que o Android Studio instalado conhece, para a sincronização não reclamar.

**Alternativas:** AGP 9.5.3 (patch mais novo; adiado até o Android Studio atualizar), Kotlin
2.5.0-RC2 (não estável), JUnit 6.1.3 (desvio desnecessário da especificação).

## R2 — AGP 9 com Kotlin embutido e JDK

**Decisão:** módulos Android usam o suporte embutido a Kotlin do AGP 9 (sem o plugin
`org.jetbrains.kotlin.android`); o plugin `org.jetbrains.kotlin.plugin.compose` continua necessário no
`:app`. Módulos JVM usam `org.jetbrains.kotlin.jvm`. O Gradle roda no JBR 25 do Android Studio; o
bytecode é gerado para Java 17 (`jvmTarget = 17`, `release = 17`) em todos os módulos, sem toolchains
(evita baixar JDK pela rede).

**Razão:** é o modelo do AGP 9; JDK 17 é o piso pedido em §6.1 e é compatível com Android e com o CI.

**Alternativas:** toolchain JDK 17 com provisionamento automático (download de JDK no build e no CI,
mais lento e dependente de rede).

## R3 — detekt com Kotlin 2.4

**Decisão (revista no scaffold):** detekt **2.0.0-alpha.6** (`dev.detekt`), que embute o Kotlin
2.4.10; `jvmTarget` das tarefas fixado em 17 e a configuração `detekt` fixada no Kotlin 2.4.10. O
1.23.8 foi testado e falhou antes de analisar qualquer arquivo: o Kotlin 2.0.21 embutido não reconhece
o JDK 25 (`--jvm-target 25` e a versão `25.0.4`). Registrado no ADR 0006.

**Razão:** a especificação exige detekt no `./gradlew check`; a linha 2.x ainda é alfa.

**Alternativas:** remover o detekt (contraria §6.1/NFR-11); usar a 2.0 alfa desde já.

## R4 — Onde fica cada peça (refina §6.2)

**Decisão:**

- `FakeTransport` fica em `:core:testing` (T-003), não em `:core:transport`: só testes o usam, e
  assim o app não carrega código de teste. `TransportKind.FAKE` continua existindo.
- O algoritmo de escolha do par de características BLE (§6.5.1, passos 1 e 2) é lógica pura e fica
  em `:core:transport` (`GattPairSelector`), testável na JVM. O `:transport:android` só converte os
  serviços do Kable para o modelo e faz a sondagem.
- O codec JSONL do log bruto (Apêndice E.1) fica em `:core:transport`, porque o `ReplayTransport`
  lê o formato e o `ElmSession` (em `:core:protocol`) escreve.
- `:core:data` (Room/DataStore) **não** entra na F01 (Apêndice F, prompt do plano). Relatórios e
  logs são arquivos no armazenamento privado do app.

**Razão:** respeita P2/P3 e maximiza o que roda em teste JVM (P4).

## R5 — Normalização da resposta do ELM327

**Decisão:** remover `\0`; dividir por `\r`/`\n`; descartar linhas vazias, a linha de eco (igual ao
comando, ignorando espaços e maiúsculas), `SEARCHING...` e `BUS INIT: ...OK`; converter para
maiúsculas. Espaços são removidos **só nas linhas de dados hexadecimais** de pedidos OBD (para
cobrir clones que recusam `ATS0`); respostas de texto a comandos AT (ex.: `ATDP` →
`AUTO, ISO 15765-4 (CAN 11/500)`) mantêm os espaços internos.

**Razão:** §6.6.1 manda remover espaços "caso `ATS0` não seja aceito"; removê-los de texto livre
destruiria `ATI`/`ATDP`.

## R6 — Timeout e ressincronização (§6.6.1)

**Decisão:** `execute()` serializa por `Mutex`. Antes de enviar, descarta quadros pendentes (registra
como RX não solicitado). No timeout do comando, espera mais 500 ms pelo `>`; se não vier, envia
`\r`, descarta tudo até o próximo `>` (limite de 1 s) e devolve `TIMEOUT`. Se mesmo assim não houver
`>`, a sessão vai para `Error`. Um `STOPPED` é registrado como violação (evento `EV` no log).

## R7 — Recurso de reinício do adaptador no meio da sessão

**Decisão:** `ELM327 v…` numa resposta a um comando que não seja `ATZ`, `ATWS` ou `ATI`, ou
`LV RESET`/`ACT ALERT`/`ERRxx`, marcam o status correspondente e levam a sessão a `Resetting`; quem
chama (bateria ou terminal) decide reinicializar. A bateria reinicializa automaticamente.

## R8 — Restaurar o estado após S5 sem comandos fora da lista

**Decisão:** para desfazer `ATSH7E0`/`ATCRA7E8` e voltar ao modo padrão entre fases da bateria, usar
`ATD` (volta aos padrões; permitido) seguido dos comandos de configuração do Apêndice A (`ATE0`,
`ATL0`, `ATS0`, `ATH0`, `ATAT1`). `ATCRA` sem argumento e `ATAR` não são usados porque não estão na
lista de permissões (§6.8) — **a confirmar** se devem entrar num ADR futuro.

## R9 — Escolha dos N PIDs no T07

**Decisão:** para cada N ∈ {1, 4, 8}, pegar os primeiros N PIDs **suportados** na ordem
`0C, 0D, 05, 11, 0B, 0F, 04, 10`. Se houver menos que N suportados, usar todos os disponíveis; se o
conjunto resultante repetir o do N anterior, a linha é PULADO (sem medição duplicada).

## R10 — Velocidade para o bloqueio P6 e o emulador

**Decisão:** a velocidade vem do PID `0D` do próprio veículo (o GPS do celular só entra na F04). Um
`SpeedWatcher` observa toda resposta `410D` que passa pela sessão; a bateria lê `010D` antes de
começar e entre testes. O cenário `car` do ELM327-emulator devolve velocidades em rodízio (0 a
114 km/h), o que impediria o AC-01-1. Por isso `tools/emulator/` traz um lançador próprio que usa o
emulador como biblioteca e fixa a resposta de `SPEED` em `41 0D 00` ("carro parado"), sem copiar
código do emulador (licença CC BY-NC-SA).

**Alternativas:** desligar o P6 para transporte TCP (rejeitado: TCP também serve a adaptadores
Wi-Fi reais num carro em movimento).

## R11 — Medição de taxa e métricas

**Decisão:** PIDs/s = valores de PID decodificados com sucesso ÷ tempo decorrido; latência por
pedido (do fim da escrita ao `>`), com p50/p95/máx. por *nearest-rank*; erro = pedidos com falha
(timeout, corrompido, erro de barramento, `NO DATA` em PID suportado) ÷ pedidos. Tempo monotônico
por `kotlin.time.TimeSource`; relógio de parede injetável (`WallClock`) para testes.

## R12 — Linha de comando de bancada

**Decisão:** `:tools:cli` com parser de argumentos próprio (`--host`, `--port`, `--battery`,
`--preset`, `--out`, `--t07-seconds`, `--t08-seconds`), sem biblioteca nova (P9). Gera JSON,
Markdown e o log bruto JSONL na pasta de saída.

## R13 — BLE com Kable e Clássico com RFCOMM

**Decisão:** varredura com `Scanner` do Kable (parada em 15 s; contador local de inícios para o
limite de 5/30 s); conexão com `Peripheral`, leitura de `services`, notificações por `observe()`,
escrita `WithoutResponse` quando disponível; MTU pedido no Android e `maxChunkSize = MTU − 3` (20
até negociar). Status 133: nova tentativa após 600 ms, no máximo 2 vezes. Clássico: socket seguro e
depois inseguro, `cancelDiscovery()` antes, vigia de timeout que fecha o socket, laço de leitura com
buffer de 1 KB.

## R14 — Persistência e compartilhamento no app

**Decisão:** logs e relatórios em `filesDir/commlab/<sessão>/`; exportação por `FileProvider` +
`Intent.ACTION_SEND_MULTIPLE`; a cópia exportada é gerada em `cacheDir/export/` já com o VIN
mascarado quando a opção está ligada. Limite de 50 MB por log: ao atingir, a gravação para e emite um
evento de aviso.

## R15 — Identificação do app

**Decisão:** `applicationId`/`namespace` base `io.github.ricardosrizzatti.obdtelemetria`; pacotes dos
módulos: `…core.model`, `…core.transport`, `…core.protocol`, `…core.testing`, `…transport.android`,
`…tools.cli` e `…` (app). `versionName 0.1.0`, `versionCode 1`.

## R16 — Resultado N1 com o ELM327-emulator 4.0.0 (2026-11-27)

CLI de bancada contra `parked_car.py` (cenário `car`, porta 35000), predefinição QUICK com T07 de 2 s
e T08 de 10 s: T01–T06 **PASSOU**, T07 com tabela preenchida, T08 **PASSOU**, T09 PULADO (guiado). O
emulador se identifica como STN1100 (responde a `STI`), anuncia 42 PIDs no modo 01 e VIN `WP0…`.
Observações:

- O emulador responde `?` a pedidos multi-PID (`010C0D1`): a S4 fica NÃO SUPORTADO, como previsto.
- As respostas a `0904` e `090A` vêm sem o índice de quadro do `ATCAF1` (`23490402…`); o parser
  rejeita o formato e o T06 registra só o VIN. Comportamento a confirmar com adaptador real.
- Latência de 0–1 ms (sem barramento real): os PIDs/s do emulador não servem de referência de
  desempenho; a referência vem do campo (§7.5) e do Torque Pro (§7.8).

## R17 — Proteção de rede local do Android 17 (descoberta na validação N1)

**Decisão:** declarar e pedir em tempo de execução `android.permission.ACCESS_LOCAL_NETWORK` (API
37.0, *dangerous*) antes de conectar por TCP no Android 17+ (ADR 0007). Sem ela, o sistema destrói os
sockets do app para `10.0.2.2`/`192.168.x.x` e a conexão termina em timeout.

**Razão:** observado no AVD `Medium_Phone_API_37.0` (log `Destroyed live tcp sockets for uids`);
confirmado no `api-versions.xml` da plataforma 37.2 e no `pm list permissions` do aparelho.
