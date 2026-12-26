# 0.32.3: revisa cada 10 minutos si hay una versión nueva del hub y la instala sola, sin que Jean toque la PC.
# Se enciende con .\install-actualizaciones.ps1 y se apaga con .\install-actualizaciones.ps1 -Remove.
# Solo instala lo que está en «main» y ya pasó las pruebas de GitHub. No toca el teléfono, no borra datos y no lee hub\.env.
# Cómo va: hub\actualizacion-estado.log (la última revisión) y hub\actualizacion-auto.log (lo que dijo actualizar.ps1).
param(
    [switch]$UnaVez,      # revisa una vez y termina
    [int]$Minutos = 10,
    [string]$Pruebas = "https://api.github.com/repos/Jeanixxx/aurora/actions/workflows/hub.yml/runs?branch=main&status=success&per_page=1"
)
if (-not $UnaVez) {
    # cada vuelta corre aparte, así usa siempre el código recién bajado
    while ($true) {
        & powershell.exe -NoProfile -ExecutionPolicy Bypass -File $PSCommandPath -UnaVez -Pruebas $Pruebas
        Start-Sleep -Seconds ($Minutos * 60)
    }
}

$ErrorActionPreference = "Continue"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12   # GitHub lo exige
$env:GIT_TERMINAL_PROMPT = "0"; $env:GCM_INTERACTIVE = "never"   # el repo es público: que git nunca abra una ventana
$hub = $PSScriptRoot
$raiz = Split-Path $hub
Set-Location $raiz
$estado = Join-Path $hub "actualizacion-estado.log"
$registro = Join-Path $hub "actualizacion-auto.log"
$pendiente = Join-Path $hub "actualizacion-pendiente.log"   # «<código del hub> <intentos>»: queda ahí si algo falló a la mitad

# Sin contraseña a propósito: un 401 también dice que está encendido
function Responde {
    try { Invoke-WebRequest -UseBasicParsing -Uri "http://localhost:8765/ping" -TimeoutSec 5 | Out-Null; return $true }
    catch { return [bool]$_.Exception.Response }
}

function Anota($resultado) {
    $m = Select-String -Path (Join-Path $hub "aurora\__init__.py") -Pattern '__version__\s*=\s*"([^"]+)"' | Select-Object -First 1
    Set-Content -Path $estado -Encoding UTF8 -Value @(
        "Revisado: $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')"
        "Versión del código: $(if ($m) { $m.Matches[0].Groups[1].Value } else { '?' })"
        "El hub responde: $(if (Responde) { 'sí' } else { 'no' })"
        "Resultado: $resultado"
    )
}

# ---------------------------------------------------------------- ¿hay algo nuevo del hub?
git fetch --quiet --no-tags origin main 2>&1 | Out-Null
if ($LASTEXITCODE -ne 0) { Anota "no pude hablar con GitHub; lo intento en la próxima vuelta"; exit 0 }
$nuevo = git rev-parse FETCH_HEAD
$hubNuevo = git rev-parse "${nuevo}:hub"      # la huella de la carpeta hub: un cambio solo de la app no reinicia nada
$hubPuesto = git rev-parse "HEAD:hub"

$previo = @(); if (Test-Path $pendiente) { $previo = @((Get-Content $pendiente -TotalCount 1) -split " ") }
if ($hubNuevo -eq $hubPuesto -and ($previo.Count -eq 0 -or (Responde))) {
    Remove-Item $pendiente -ErrorAction SilentlyContinue
    Anota "al día"
    exit 0
}
$intentos = 0; if ($previo.Count -eq 2 -and $previo[0] -eq $hubNuevo) { $intentos = [int]$previo[1] }
if ($intentos -ge 3) { Anota "la actualización falló 3 veces; no insisto hasta que haya otra versión. Detalle en hub\actualizacion-auto.log"; exit 1 }

# ---------------------------------------------------------------- ¿GitHub ya la probó?
$probado = $null
try { $probado = (Invoke-RestMethod -UseBasicParsing -Uri $Pruebas -Headers @{ "User-Agent" = "Aurora" } -TimeoutSec 20).workflow_runs[0].head_sha } catch { }
$hubProbado = $null; if ($probado) { $hubProbado = git rev-parse "${probado}:hub" 2>$null }
if ($hubProbado -ne $hubNuevo) { Anota "hay una versión nueva, pero GitHub todavía no la da por buena"; exit 0 }

# ---------------------------------------------------------------- instalar
$intentos++
Set-Content -Path $pendiente -Encoding ASCII -Value "$hubNuevo $intentos"
& powershell.exe -NoProfile -ExecutionPolicy Bypass -File (Join-Path $raiz "actualizar.ps1") -SinTelefono 2>&1 | Out-File -FilePath $registro -Encoding utf8
if ($LASTEXITCODE -eq 0 -and (Responde)) {
    Remove-Item $pendiente -ErrorAction SilentlyContinue
    Anota "actualizado"
    exit 0
}
Anota "la actualización falló (intento $intentos de 3). Detalle en hub\actualizacion-auto.log"
exit 1
