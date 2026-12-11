# Arranca el hub de Aurora. Uso (PowerShell, desde la carpeta hub):  .\start-hub.ps1
# Lee las claves de hub\.env; si no existe, te las pide esta vez sin guardarlas.
Set-Location $PSScriptRoot
if (-not (Test-Path .env)) {
    if (-not $env:AURORA_TOKEN) { $env:AURORA_TOKEN = Read-Host "Contraseña del hub (8+ caracteres, sin acentos)" }
    if (-not $env:ANTHROPIC_API_KEY) { $env:ANTHROPIC_API_KEY = Read-Host "Clave de Claude" }
}
& .\.venv\Scripts\python.exe -m aurora.main
