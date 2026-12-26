# 0.32.3: hace que esta PC instale sola las versiones nuevas del hub (tarea programada, sin permisos de administrador).
# Uso (PowerShell, desde la carpeta hub):  .\install-actualizaciones.ps1        Para quitarlo:  .\install-actualizaciones.ps1 -Remove
# Qué hace cada vuelta y dónde queda escrito: auto-actualizar.ps1.
param([switch]$Remove)
$ErrorActionPreference = "Stop"
$name = "Aurora Actualizaciones"
if ($Remove) {
    Stop-ScheduledTask -TaskName $name -ErrorAction SilentlyContinue
    Unregister-ScheduledTask -TaskName $name -Confirm:$false -ErrorAction SilentlyContinue
    Write-Host "Listo: el hub ya no se actualizará solo."
    return
}
# sin esta otra tarea, cada actualización abriría una ventana del hub que no se puede cerrar
if (-not (Get-ScheduledTask -TaskName "Aurora Hub" -ErrorAction SilentlyContinue)) { & "$PSScriptRoot\install-autostart.ps1" }
$action = New-ScheduledTaskAction -Execute "powershell.exe" `
    -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$PSScriptRoot\auto-actualizar.ps1`"" -WorkingDirectory $PSScriptRoot
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName $name -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
Start-ScheduledTask -TaskName $name
Write-Host "Listo: esta PC revisa cada 10 minutos si hay una versión nueva del hub y la instala sola."
Write-Host "Para quitarlo: .\install-actualizaciones.ps1 -Remove"
