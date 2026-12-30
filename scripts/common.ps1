# Shared by all scripts. Uses only %USERPROFILE%\uir-tools and this project.
$ErrorActionPreference = 'Stop'
$Root     = (Resolve-Path "$PSScriptRoot\..\..").Path
$Tools    = "$env:USERPROFILE\uir-tools"
$MysqlBin = "$Tools\mysql\bin"
$DataDir  = "$Tools\data"
$MyIni    = "$Tools\my.ini"
$RootCnf  = "$Tools\root.cnf"
$Utf8     = New-Object System.Text.UTF8Encoding $false

function Read-UirSettings {
    if (-not (Test-Path "$Root\.env")) { throw "There is no .env yet. Run backend\scripts\setup-db.ps1 first." }
    $settings = @{}
    foreach ($line in [IO.File]::ReadAllLines("$Root\.env")) {
        if ($line -match '^\s*([A-Z_]+)\s*=(.*)$') { $settings[$Matches[1]] = $Matches[2].Trim() }
    }
    return $settings
}

function Test-UirPort([int]$Port) {
    return [bool](Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue)
}

# The program that listens on the port, only when it is started from the given file.
function Get-UirProcess([int]$Port, [string]$Exe) {
    $listener = Get-NetTCPConnection -State Listen -LocalPort $Port -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $listener) { return $null }
    $process = Get-Process -Id $listener.OwningProcess
    if ($process.Path -ne $Exe) { throw "Port $Port is used by another program: $($process.ProcessName) ($($process.Id)). It was not touched." }
    return $process
}

function Wait-UirPort([int]$Port, [System.Diagnostics.Process]$Process, [string]$Name) {
    foreach ($i in 1..120) {
        if (Test-UirPort $Port) { return }
        if ($Process.HasExited) { throw "$Name stopped during the start. Look in $Tools\logs." }
        Start-Sleep -Milliseconds 250
    }
    throw "$Name did not start in 30 seconds. Look in $Tools\logs."
}

# SQL goes in through standard input, so no password is visible in the list of processes.
function Invoke-UirSql([string]$Sql, [string[]]$Login) {
    $Sql | & "$MysqlBin\mysql.exe" @Login --protocol=TCP --batch --skip-column-names
    if ($LASTEXITCODE -ne 0) { throw 'MySQL refused the command. See the message above.' }
}

function Test-UirLogin([string[]]$Login) {
    $ErrorActionPreference = 'SilentlyContinue'
    & "$MysqlBin\mysql.exe" @Login --protocol=TCP -e 'SELECT 1' 2>$null | Out-Null
    return $LASTEXITCODE -eq 0
}
