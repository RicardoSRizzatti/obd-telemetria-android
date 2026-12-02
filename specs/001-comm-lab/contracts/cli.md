# Contrato — CLI de bancada (`:tools:cli`)

```
./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery [opções]"
```

| Opção | Padrão | Efeito |
|---|---|---|
| `--host <h>` | `127.0.0.1` | Host TCP do adaptador/emulador |
| `--port <p>` | `35000` | Porta TCP |
| `--battery` | — | Roda a bateria (sem ela: só conecta, inicializa e imprime `AdapterInfo`) |
| `--preset quick\|full\|gate` | `quick` | Predefinição de durações |
| `--t07-seconds <n>` | da predefinição | Duração de cada combinação do T07 |
| `--t08-seconds <n>` | da predefinição | Duração do T08 |
| `--out <dir>` | `build/commlab` | Pasta de saída |
| `--confirm-stationary` | desligado | Confirma veículo parado quando a velocidade não estiver disponível |
| `--tests T01,T03,…` | todos | Testes a rodar (FR-01-15, sequência configurável) |

- Saída: `<data>_report.json`, `<data>_report.md` e `<data>_raw.jsonl` em `--out`; resumo legível no
  stdout.
- T09 fica `SKIPPED` (sem interação humana).
- Código de saída: `0` se a bateria terminou (mesmo com testes FALHOU); `1` erro de argumento; `2`
  falha de conexão/inicialização.
