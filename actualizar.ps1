# Actualiza Aurora de un jalón. Uso (PowerShell, desde la carpeta Aurora):  .\actualizar.ps1
#   1. Baja la última versión del código (git pull) e instala sus dependencias; si algo falla ahí, regresa a la anterior y no toca el hub.
#   2. Cierra el hub viejo y arranca el nuevo (con la tarea automática si la instalaste; si no, en otra ventana).
#   3. Comprueba que el hub responde.
#   4. Descarga los APK más nuevos de Aurora y de JeanLauncher (y de Ábaco con -ConAbaco, de Eureka con -ConEureka <enlace>). Si el teléfono
#      está conectado con adb, los instala encima; si no, los deja en tu carpeta Descargas.
# Nunca desinstala nada: si Android pide desinstalar (cambio de firma), se detiene y te dice qué hacer, porque
# desinstalar Ábaco borraría tus datos.
param(
    [switch]$ConAbaco,      # también descarga/instala Ábaco
    [string]$ConEureka,     # también descarga/instala Eureka: pásale el enlace de su APK (ej. -ConEureka https://.../eureka.apk)
    [switch]$SinLauncher,   # no toca JeanLauncher (la pantalla de inicio)
    [switch]$SinTelefono    # solo actualiza el hub
)
$ErrorActionPreference = "Stop"
[Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12   # GitHub lo exige; PowerShell 5 no siempre lo usa
Set-Location $PSScriptRoot
$hub = Join-Path $PSScriptRoot "hub"
$auroraApk = "https://github.com/jeanixxx/aurora/releases/download/ultima/aurora.apk"
$abacoApk = "https://github.com/Jeanixxx/-baco-app/releases/download/ultima/abaco.apk"
$launcherRepo = "https://github.com/Jeanixxx/JeanLauncher.git"   # privado; su rama «apk» solo tiene el APK más nuevo

function Paso($t) { Write-Host ""; Write-Host "==> $t" -ForegroundColor Cyan }
function Bien($t) { Write-Host "    $t" -ForegroundColor Green }
function Aviso($t) { Write-Host "    $t" -ForegroundColor Yellow }

# ---------------------------------------------------------------- 1. código
Paso "Bajando la última versión"
$cambios = git status --porcelain --untracked-files=no
if ($cambios) {
    Aviso "Hay archivos del repo modificados en esta PC; no los toco:"
    $cambios | ForEach-Object { Aviso "  $_" }
    throw "Guarda o descarta esos cambios (o mándale este mensaje a Claude) y vuelve a correr el script."
}
$antes = git rev-parse HEAD
# Desde 0.23.0 la rama principal es «main». Si esta PC sigue en la rama vieja, se pasa a main una sola vez
# (solo si main ya contiene todo lo de aquí: nunca se pierde nada).
$rama = git rev-parse --abbrev-ref HEAD
if ($rama -ne "main") {
    $ErrorActionPreference = "Continue"
    git fetch origin main 2>&1 | Out-Null
    $hayMain = ($LASTEXITCODE -eq 0)
    if ($hayMain) { git merge-base --is-ancestor HEAD origin/main; $contenida = ($LASTEXITCODE -eq 0) } else { $contenida = $false }
    $ErrorActionPreference = "Stop"
    if ($hayMain -and $contenida) {
        git checkout -B main --track origin/main
        if ($LASTEXITCODE -ne 0) { throw "No pude cambiar a la rama main. Copia el mensaje de arriba y mándaselo a Claude." }
        Bien "Ahora esta PC sigue la rama main (antes: $rama)."
    } elseif ($hayMain) {
        Aviso "La rama $rama tiene cambios que main no tiene; me quedo en $rama. Mándale este mensaje a Claude."
    }
}
# solo la rama que usa esta PC: bajar las demás traía cientos de MB de capturas de pantalla y la conexión se cortaba
$rama = git rev-parse --abbrev-ref HEAD
for ($i = 1; $i -le 3; $i++) {
    git pull --ff-only --no-tags origin $rama
    if ($LASTEXITCODE -eq 0) { break }
    if ($i -lt 3) { Aviso "No se pudo bajar; lo intento otra vez."; Start-Sleep -Seconds 3 }
}
if ($LASTEXITCODE -ne 0) { throw "git pull falló. Copia el mensaje de arriba y mándaselo a Claude." }
$despues = git rev-parse HEAD
if ($antes -eq $despues) { Bien "Ya tenías la última versión." } else { Bien "Actualizado: $(git log -1 --format=%s)" }

# dependencias: solo si cambiaron. Las versiones exactas viven en hub/requirements.lock (0.26).
# 0.34: se revisa cada pip. Va antes de cerrar el hub, así que si falla el de siempre sigue encendido; además se regresa el código a la
# versión anterior, para que un reinicio no arranque lo nuevo con librerías viejas. Lo ya instalado queda anotado en .venv, así una
# instalación a medias se repite en la siguiente vuelta aunque no haya código nuevo.
$py = Join-Path (Join-Path (Join-Path $hub ".venv") "Scripts") "python.exe"
$marca = Join-Path (Join-Path $hub ".venv") "aurora-dependencias.txt"

function InstalarDependencias {
    $ErrorActionPreference = "Continue"   # pip escribe avisos normales por stderr
    & $py -m pip install -q -r (Join-Path $hub "requirements.lock") | Out-Host
    if ($LASTEXITCODE -ne 0) { return "las librerías de requirements.lock" }
    & $py -m pip install -q --no-deps -e $hub | Out-Host
    if ($LASTEXITCODE -ne 0) { return "el propio hub (pyproject.toml)" }
    return ""
}

function RegresarCodigo {
    if ($antes -eq $despues) { return $true }
    $ErrorActionPreference = "Continue"
    git reset --keep $antes 2>&1 | Out-Host   # solo mueve lo que bajó este script; nunca pisa cambios de esta PC
    return ($LASTEXITCODE -eq 0)
}

$fallo = ""
if (-not (Test-Path $py)) {
    $fallo = "el entorno de Python (falta hub\.venv; se crea con los pasos «PC nueva» de hub\README.md)"
} else {
    $huella = "$(git rev-parse HEAD:hub/requirements.lock) $(git rev-parse HEAD:hub/pyproject.toml)"
    $puesta = ""; if (Test-Path $marca) { $puesta = Get-Content $marca -TotalCount 1 }
    if ($huella -ne $puesta) {
        Paso "Instalando dependencias nuevas del hub"
        $fallo = InstalarDependencias
        if (-not $fallo) { Set-Content -Path $marca -Encoding ASCII -Value $huella; Bien "Dependencias listas." }
    }
}
if ($fallo) {
    Remove-Item $marca -ErrorAction SilentlyContinue
    $regreso = RegresarCodigo
    if ($regreso -and $antes -ne $despues -and (Test-Path $py)) { InstalarDependencias | Out-Null }   # las de la versión anterior, por si pip alcanzó a cambiar algo
    $como = if ($antes -eq $despues) { "No había código nuevo" } elseif ($regreso) { "El código quedó en la versión anterior" } else { "No pude regresar el código a la versión anterior" }
    throw "No pude instalar $fallo. $como y no cerré el hub: el que estaba encendido sigue igual. Revisa el internet y vuelve a correr el script; si se repite, copia el mensaje de arriba y mándaselo a Claude."
}

# ---------------------------------------------------------------- 2. reiniciar el hub
Paso "Reiniciando el hub"
# desde 0.26 start-hub.ps1 vuelve a arrancar el hub si se cierra: primero se cierra ese vigilante, luego el hub
$vigilantes = Get-CimInstance Win32_Process -Filter "Name='powershell.exe' OR Name='pwsh.exe'" | Where-Object { $_.CommandLine -like "*start-hub.ps1*" }
foreach ($p in $vigilantes) { Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
$viejos = Get-CimInstance Win32_Process -Filter "Name='python.exe'" | Where-Object { $_.CommandLine -like "*aurora.main*" }
foreach ($p in $viejos) { Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue }
if ($viejos) { Bien "Hub anterior cerrado."; Start-Sleep -Seconds 2 }
$tarea = Get-ScheduledTask -TaskName "Aurora Hub" -ErrorAction SilentlyContinue
if ($tarea) {
    Start-ScheduledTask -TaskName "Aurora Hub"
    Bien "Arrancado con la tarea automática (en segundo plano)."
} else {
    Start-Process powershell.exe -ArgumentList "-NoExit", "-ExecutionPolicy", "Bypass", "-File", "`"$hub\start-hub.ps1`"" -WorkingDirectory $hub
    Bien "Arrancado en una ventana nueva: déjala abierta."
}

# ---------------------------------------------------------------- 3. ¿responde?
Paso "Comprobando que el hub responde"
$token = $null
if (Test-Path "$hub\.env") {
    $linea = Get-Content "$hub\.env" | Where-Object { $_ -match '^\s*AURORA_TOKEN\s*=' } | Select-Object -First 1
    if ($linea) { $token = ($linea -split '=', 2)[1].Trim().Trim('"') }   # se usa, nunca se muestra
}
$listo = $false
for ($i = 0; $i -lt 20 -and -not $listo; $i++) {
    Start-Sleep -Seconds 1
    try {
        $h = @{}; if ($token) { $h["Authorization"] = "Bearer $token" }
        $r = Invoke-WebRequest -UseBasicParsing -Uri "http://localhost:8765/ping" -Headers $h -TimeoutSec 3
        $listo = $true
    } catch {
        if ($_.Exception.Response -and [int]$_.Exception.Response.StatusCode -eq 401) { $listo = $true }  # responde; la contraseña la pide la ventana
    }
}
if ($listo) { Bien "El hub está encendido." } else { Aviso "El hub no respondió en 20 s. Mira la ventana del hub (o el archivo hub\hub.log) y mándale el error a Claude." }

if ($SinTelefono) {
    if (-not $listo) { exit 1 }   # 0.32.3: hub\auto-actualizar.ps1 necesita saber si quedó encendido
    Write-Host ""; Bien "Listo (solo hub)."; return
}

# ---------------------------------------------------------------- 4. APKs
$descargas = Join-Path $env:USERPROFILE "Downloads"
$adb = Get-Command adb -ErrorAction SilentlyContinue
$telefono = $null
if ($adb) {
    $ErrorActionPreference = "Continue"   # adb escribe avisos normales por stderr: no son errores
    $telefono = (& adb devices 2>$null) | Select-String "\tdevice$" | Select-Object -First 1
    $ErrorActionPreference = "Stop"
}

function Instalar($nombre, $url, $archivo) {
    Paso "Descargando $nombre"
    $destino = Join-Path $descargas $archivo
    try { Invoke-WebRequest -UseBasicParsing -Uri $url -OutFile $destino }
    catch { Aviso "No pude descargarlo ($url). ¿Ya terminó de compilar en GitHub?"; return }
    Poner $nombre $destino "abre en el teléfono $url"
}

# El repositorio de JeanLauncher es privado: git lo baja con la sesión de GitHub de esta PC (la primera vez puede abrir una ventana para entrar)
function InstalarLauncher {
    Paso "Descargando JeanLauncher"
    $carpeta = Join-Path $env:TEMP "jeanlauncher-apk"
    if (Test-Path $carpeta) { Remove-Item $carpeta -Recurse -Force }
    $ErrorActionPreference = "Continue"   # git escribe avisos normales por stderr
    git clone -q --depth 1 --single-branch --branch apk $launcherRepo $carpeta 2>&1 | Out-Null
    $bajo = ($LASTEXITCODE -eq 0) -and (Test-Path (Join-Path $carpeta "JeanLauncher.apk"))
    $ErrorActionPreference = "Stop"
    if (-not $bajo) { Aviso "No pude bajarlo. En el teléfono: Ajustes de JeanLauncher > Actualizar."; return }
    $destino = Join-Path $descargas "JeanLauncher.apk"
    Copy-Item (Join-Path $carpeta "JeanLauncher.apk") $destino -Force
    Remove-Item $carpeta -Recurse -Force
    Poner "JeanLauncher" $destino "en el teléfono abre Ajustes de JeanLauncher > Actualizar"
}

# Instala encima un APK ya descargado; nunca desinstala
function Poner($nombre, $destino, $otraForma) {
    Bien "Guardado en $destino"
    if (-not $telefono) {
        Aviso "Teléfono no conectado con adb: pásalo al teléfono o $otraForma"
        return
    }
    $ErrorActionPreference = "Continue"
    $out = (& adb install -r $destino 2>&1) | Out-String
    $ErrorActionPreference = "Stop"
    if ($out -match "Success") { Bien "$nombre instalado en el teléfono." }
    elseif ($out -match "INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match") {
        Aviso "Android pide desinstalar $nombre porque cambió la firma. NO lo hice (borraría sus datos)."
        Aviso "Haz un respaldo en la app, desinstálala tú, y vuelve a correr el script."
    } else { Aviso "La instalación de $nombre falló: $out" }
}

Instalar "Aurora" $auroraApk "aurora.apk"
if (-not $SinLauncher) { InstalarLauncher }
if ($ConAbaco) { Instalar "Ábaco" $abacoApk "abaco.apk" }
if ($ConEureka) { Instalar "Eureka" $ConEureka "eureka.apk" }
Write-Host ""
Bien "Listo."
