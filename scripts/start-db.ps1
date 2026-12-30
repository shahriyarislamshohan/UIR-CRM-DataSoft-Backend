# Starts the MySQL of UIR. Does nothing when it is already running.
. "$PSScriptRoot\common.ps1"
$settings = Read-UirSettings
$port = [int]$settings.DB_PORT
if (-not (Test-Path "$DataDir\mysql")) { throw 'The database is not set up. Run backend\scripts\setup-db.ps1 first.' }
if (Get-UirProcess $port "$MysqlBin\mysqld.exe") { "MySQL is already running on port $port."; return }
$process = Start-Process "$MysqlBin\mysqld.exe" -ArgumentList "--defaults-file=`"$MyIni`"" -WindowStyle Hidden -PassThru
Wait-UirPort $port $process 'MySQL'
"MySQL is running on port $port."
