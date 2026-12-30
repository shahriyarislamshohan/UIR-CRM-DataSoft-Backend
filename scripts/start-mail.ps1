# Starts Mailpit. It catches every email, so nothing is really sent.
. "$PSScriptRoot\common.ps1"
$s = Read-UirSettings
$exe = "$Tools\mailpit\mailpit.exe"
if (-not (Test-Path $exe)) { throw "Mailpit is missing. Unpack the ZIP so that $exe exists. See README.md." }
if (Get-UirProcess ([int]$s.MAIL_WEB_PORT) $exe) { "Mailpit is already running: http://localhost:$($s.MAIL_WEB_PORT)"; return }
if (Test-UirPort ([int]$s.MAIL_SMTP_PORT)) { throw "Port $($s.MAIL_SMTP_PORT) is used by another program. It was not touched." }
$process = Start-Process $exe -ArgumentList "--listen 127.0.0.1:$($s.MAIL_WEB_PORT) --smtp 127.0.0.1:$($s.MAIL_SMTP_PORT) --disable-version-check" -WindowStyle Hidden -PassThru
Wait-UirPort ([int]$s.MAIL_WEB_PORT) $process 'Mailpit'
"Mailpit is running: http://localhost:$($s.MAIL_WEB_PORT)"
