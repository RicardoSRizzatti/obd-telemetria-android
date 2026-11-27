# ADR 0001 — App nativo em Kotlin com Jetpack Compose

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §6.1, §6.12

## Contexto

O App 1 (telemetria) precisa falar com adaptadores OBD2 por BLE e por Bluetooth Clássico (RFCOMM/SPP). O Clássico só existe com a API nativa do Android, e a pesquisa do projeto mostra que ele costuma ser mais rápido e estável que o BLE no Android. O painel precisa desenhar 8 widgets a 10 Hz sem engasgos (NFR-01). Mais adiante, o mesmo núcleo deve servir a uma versão iOS.

## Decisão

- Linguagem: Kotlin 2.x (estável mais recente).
- UI: Jetpack Compose com Material 3 e Material 3 Adaptive (`NavigationSuiteScaffold`).
- Navegação: Navigation Compose com rotas tipadas.
- Injeção de dependência: Hilt só no `:app`; o núcleo usa injeção por construtor.
- Gráficos e mostradores: componentes próprios em Canvas do Compose.
- SDK: `compileSdk 37`, `targetSdk 37`, `minSdk 26`.

## Consequências

- Acesso direto a `BluetoothSocket` (RFCOMM) e às APIs de serviço em primeiro plano.
- Kotlin permite migrar o núcleo para Kotlin Multiplatform quando o iOS entrar (ver ADR 0003).
- Frameworks multiplataforma de UI (Flutter, React Native) foram descartados: exigiriam pontes nativas para o Clássico e acrescentariam uma camada de desempenho incerto no painel.
