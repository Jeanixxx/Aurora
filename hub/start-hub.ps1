# Arranca el hub de Aurora. Uso (PowerShell, desde la carpeta hub):  .\start-hub.ps1
# Lee las claves de hub\.env; si no existe, te las pide esta vez sin guardarlas.
Set-Location $PSScriptRoot
if (-not (Test-Path .env)) {
    if (-not $env:AURORA_TOKEN) { $env:AURORA_TOKEN = Read-Host "Contraseña del hub (8+ caracteres, sin acentos)" }
    if (-not $env:ANTHROPIC_API_KEY) { $env:ANTHROPIC_API_KEY = Read-Host "Clave de Claude" }
}
# 0.26: si el hub se cierra por un error, vuelve a arrancar solo. Se detiene si sales normal (código 0, por ejemplo con
# Ctrl+C) o si falla 5 veces en una hora: entonces algo está mal de fondo (falta la clave, el puerto está ocupado) y
# reintentar sin fin solo llenaría el registro. Cada reinicio queda en hub\reinicios.log.
$fallas = New-Object System.Collections.Generic.List[datetime]
while ($true) {
    & .\.venv\Scripts\python.exe -m aurora.main
    $codigo = $LASTEXITCODE
    if ($codigo -eq 0) { break }
    $ahora = Get-Date
    $fallas.Add($ahora)
    $fallas.RemoveAll([Predicate[datetime]]{ param($t) $t -lt $ahora.AddHours(-1) }) | Out-Null
    Add-Content -Path reinicios.log -Value "$($ahora.ToString('yyyy-MM-dd HH:mm:ss')) el hub se cerró (código $codigo); falla $($fallas.Count) de 5 en la última hora"
    if ($fallas.Count -ge 5) {
        Add-Content -Path reinicios.log -Value "$($ahora.ToString('yyyy-MM-dd HH:mm:ss')) dejo de reintentar: revisa hub.log"
        exit $codigo
    }
    Start-Sleep -Seconds 10
}
