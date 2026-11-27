<#
.SYNOPSIS
    Sobe o ELM327-emulator (cenário car, carro parado) na porta TCP 35000.

.DESCRIPTION
    Cria o venv em tools/emulator/.venv na primeira execução, instala o ELM327-emulator 4.0.0
    (só ferramenta de desenvolvimento, licença CC BY-NC-SA) e roda parked_car.py.

.EXAMPLE
    ./tools/emulator/start-emulator.ps1
    ./tools/emulator/start-emulator.ps1 -Listen 0.0.0.0    # celular físico na mesma rede
    ./tools/emulator/start-emulator.ps1 -Moving            # velocidade variável (testa o P6)
#>
param(
    [int]$Port = 35000,
    [string]$Listen = "127.0.0.1",
    [switch]$Moving
)

$ErrorActionPreference = "Stop"
$venv = Join-Path $PSScriptRoot ".venv"
$python = Join-Path $venv "Scripts/python.exe"

if (-not (Test-Path $python)) {
    Write-Host "Criando o venv do emulador em $venv ..."
    python -m venv $venv
    & $python -m pip install --quiet "ELM327-emulator==4.0.0"
}

$arguments = @((Join-Path $PSScriptRoot "parked_car.py"), "--port", $Port, "--host", $Listen)
if ($Moving) { $arguments += "--moving" }
& $python @arguments
