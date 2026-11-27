# Emulador de ELM327 (testes N1, sem carro)

Usamos o [ELM327-emulator](https://github.com/Ircama/ELM327-emulator) **só como ferramenta de
desenvolvimento** (licença CC BY-NC-SA): ele não é empacotado nem copiado para o app (§7.3).

## Subir

```powershell
./tools/emulator/start-emulator.ps1
```

- Na primeira execução, cria `tools/emulator/.venv` e instala o `ELM327-emulator==4.0.0`.
- Escuta em `127.0.0.1:35000`, cenário `car` (CAN 11 bits 500 kbps, ECU 7E8).
- **Velocidade fixa em 0 km/h**: o cenário original varia a velocidade, e o bloqueio de segurança do
  app (P6, FR-01-16) não deixaria a bateria rodar. Use `-Moving` para testar justamente o bloqueio.

## Conectar

| Onde | Endereço |
|---|---|
| CLI de bancada no notebook | `--host 127.0.0.1 --port 35000` |
| Android Emulator (AVD) | atalho **Emulador** do app = `10.0.2.2:35000` |
| Celular físico (mesma rede Wi-Fi) | rode com `-Listen 0.0.0.0`, use o IP do notebook e libere a porta 35000 no Firewall do Windows |

## CLI de bancada

```powershell
./gradlew :tools:cli:run --args="--host 127.0.0.1 --port 35000 --battery --preset quick"
```

Gera o relatório JSON/Markdown e o log bruto em `build/commlab/` (contrato em
`specs/001-comm-lab/contracts/cli.md`).
