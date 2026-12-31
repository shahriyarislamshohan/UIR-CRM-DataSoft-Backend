# Only for tests: starts UIR so that other computers in the same network can open it, with the demo people. Never for real data.
# Runs the backend and the page server in this window. Stop both with Ctrl+C. MySQL and Mailpit must be running.
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\use-tools.ps1"
$s = Read-UirSettings
foreach ($line in [IO.File]::ReadAllLines("$Root\.env.example")) {
    if ($line -match '^(LAN_[A-Z_]+)=(.*)$' -and -not $s[$Matches[1]]) { $s[$Matches[1]] = $Matches[2].Trim() }
}
foreach ($name in 'BACKEND_PORT', 'FRONTEND_PORT', 'LAN_PORT', 'LAN_MAIL_PORT') {
    if (Test-UirPort ([int]$s[$name])) { throw "Port $($s[$name]) is already used. Stop the normal backend and page server first. Nothing was started." }
}
if (-not (Test-UirPort ([int]$s.MAIL_WEB_PORT))) { throw 'Mailpit is not running. Run start-mail.ps1 first.' }
if (-not (Test-Path "$Root\frontend\dist\browser\index.html")) { throw 'There are no built pages. Run: cd frontend; npm run build' }

$address = Get-NetIPConfiguration | Where-Object { $_.IPv4DefaultGateway -and $_.NetAdapter.Status -eq 'Up' } |
    ForEach-Object { $_.IPv4Address.IPAddress } | Where-Object { $_ -notlike '169.254.*' } | Select-Object -First 1
if (-not $address) { throw 'This computer is in no network.' }

# A certificate for this address, made here. It is not put into Windows, so each browser shows a warning.
$folder = "$Tools\lan-test"
New-Item -ItemType Directory -Force $folder | Out-Null
$file = "$folder\$address.p12"
$env:UIR_LAN_CERTIFICATE_PASSWORD = 'uir-lan-test'
if (-not (Test-Path $file)) {
    $ErrorActionPreference = 'Continue'
    & keytool -genkeypair -alias uir -keyalg RSA -keysize 2048 -validity 365 -storetype PKCS12 -keystore $file -storepass:env UIR_LAN_CERTIFICATE_PASSWORD -dname 'CN=UIR LAN test' -ext "san=ip:$address"
    $ErrorActionPreference = 'Stop'
    if ($LASTEXITCODE -ne 0) { throw 'The certificate could not be made.' }
}
$env:UIR_LAN_CERTIFICATE = $file
$env:UIR_LAN_ADDRESS = $address
$env:LAN_PORT = $s.LAN_PORT
$env:LAN_MAIL_PORT = $s.LAN_MAIL_PORT
# Links in emails, live updates and the login cookie need this address. UIR_LAN_TEST lets the demo people be there.
$env:UIR_BASE_URL = "https://${address}:$($s.LAN_PORT)"
$env:UIR_LAN_TEST = 'true'

Push-Location "$Root\frontend"
$pages = $null
try {
    $pages = Start-Process "$Tools\node-22\node.exe" -ArgumentList 'lan.mjs' -NoNewWindow -PassThru
    Set-Location "$Root\backend"
    & .\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.profiles=dev"
} finally {
    Pop-Location
    if ($pages -and -not $pages.HasExited) { Stop-Process -Id $pages.Id -Force }
    Remove-Item Env:UIR_BASE_URL, Env:UIR_LAN_TEST, Env:UIR_LAN_ADDRESS, Env:UIR_LAN_CERTIFICATE, Env:UIR_LAN_CERTIFICATE_PASSWORD, Env:LAN_PORT, Env:LAN_MAIL_PORT
}
