# 0.32: enciende el modelo local de reserva (llama.cpp) que Aurora usa cuando Claude no contesta. Pasos: docs/modelo-local.md
# Uso (PowerShell, desde la carpeta hub):  .\start-llama.ps1
#   -Modelo   ruta del archivo .gguf (por omisión, el primero que haya en hub\modelos)
#   -Programa ruta de llama-server.exe (por omisión hub\llama\llama-server.exe)
# Solo escucha en este equipo (127.0.0.1): nadie más en la red le habla. No baja nada por su cuenta.
param(
    [string]$Modelo = "",
    [string]$Programa = "$PSScriptRoot\llama\llama-server.exe",
    [int]$Puerto = 8081
)
Set-Location $PSScriptRoot
if (-not (Test-Path $Programa)) {
    Write-Host "No encuentro $Programa. Descomprime ahí el zip de llama.cpp para Windows (docs/modelo-local.md)."
    exit 1
}
if (-not $Modelo) {
    $hallado = Get-ChildItem -Path "$PSScriptRoot\modelos" -Filter *.gguf -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($hallado) { $Modelo = $hallado.FullName }
}
if (-not $Modelo -or -not (Test-Path $Modelo)) {
    Write-Host "No encuentro el modelo .gguf. Ponlo en hub\modelos o pásalo con -Modelo (docs/modelo-local.md)."
    exit 1
}
Write-Host "Modelo local: $Modelo en http://127.0.0.1:$Puerto (en hub\.env: AURORA_LOCAL_URL=http://127.0.0.1:$Puerto)"
# --jinja: usa la plantilla del modelo, que es la que sabe llamar herramientas; -c 8192: lo que cabe de conversación
& $Programa -m $Modelo --jinja --host 127.0.0.1 --port $Puerto -c 8192
