# Hace que el hub arranque solo al iniciar sesión en Windows (tarea programada, sin permisos de administrador).
# Uso (PowerShell, desde la carpeta hub):  .\install-autostart.ps1        Para quitarlo:  .\install-autostart.ps1 -Remove
# Requiere que exista hub\.env con la contraseña y la clave (así el arranque no pregunta nada).
param([switch]$Remove)
$name = "Aurora Hub"
if ($Remove) {
    Unregister-ScheduledTask -TaskName $name -Confirm:$false -ErrorAction SilentlyContinue
    Write-Host "Listo: el hub ya no arrancará solo."
    return
}
if (-not (Test-Path "$PSScriptRoot\.env")) { throw "Falta hub\.env (copia .env.example y llénalo) antes de activar el arranque automático." }
$action = New-ScheduledTaskAction -Execute "powershell.exe" `
    -Argument "-NoProfile -WindowStyle Hidden -ExecutionPolicy Bypass -File `"$PSScriptRoot\start-hub.ps1`"" -WorkingDirectory $PSScriptRoot
$trigger = New-ScheduledTaskTrigger -AtLogOn -User $env:USERNAME
$settings = New-ScheduledTaskSettingsSet -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries -ExecutionTimeLimit ([TimeSpan]::Zero) -RestartCount 3 -RestartInterval (New-TimeSpan -Minutes 1)
Register-ScheduledTask -TaskName $name -Action $action -Trigger $trigger -Settings $settings -Force | Out-Null
Write-Host "Listo: el hub arrancará solo cuando inicies sesión. Para probarlo ya: Start-ScheduledTask '$name'"
