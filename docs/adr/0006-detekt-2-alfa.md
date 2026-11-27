# ADR 0006 — detekt 2.0 (alfa) no lugar do 1.23

- **Status:** aceito
- **Data:** 2026-11-27
- **Referências:** docs/especificacao-tecnica.md §6.1 (Qualidade), NFR-11; specs/001-comm-lab/research.md R3

## Contexto

A especificação exige detekt no `./gradlew check`. A última versão estável (1.23.8, de fevereiro de
2025) embute o compilador Kotlin 2.0.21. No ambiente do projeto (Gradle rodando no JBR 25 do Android
Studio, código em Kotlin 2.4) ela falha antes de analisar qualquer arquivo: o compilador embutido não
reconhece a versão `25.0.4` do JDK nem aceita `--jvm-target 25`.

## Decisão

Usar o detekt **2.0.0-alpha.6** (`dev.detekt`, Apache-2.0), que embute o Kotlin 2.4.10. A
configuração `detekt` do Gradle fica fixada nessa versão do Kotlin e o `jvmTarget` das tarefas em 17.
Voltar para uma linha estável assim que o detekt 2.0 sair do alfa.

## Consequências

- O `check` volta a ter análise estática sem exigir um segundo JDK.
- Versão alfa: nomes de regras e de propriedades podem mudar entre releases; a atualização deve ser
  feita de forma deliberada (sem faixas de versão).
- Ferramenta só de build: não entra no APK e não faz rede (NFR-08).
