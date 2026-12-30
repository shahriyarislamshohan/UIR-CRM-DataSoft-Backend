# Stops only the Mailpit of UIR.
. "$PSScriptRoot\common.ps1"
$process = Get-UirProcess ([int](Read-UirSettings).MAIL_WEB_PORT) "$Tools\mailpit\mailpit.exe"
if (-not $process) { 'Mailpit is not running.'; return }
Stop-Process -Id $process.Id -Confirm:$false
'Mailpit is stopped.'
