# Stops only the MySQL of UIR.
. "$PSScriptRoot\common.ps1"
$port = [int](Read-UirSettings).DB_PORT
$process = Get-UirProcess $port "$MysqlBin\mysqld.exe"
if (-not $process) { 'MySQL of UIR is not running.'; return }
& "$MysqlBin\mysqladmin.exe" "--defaults-file=$RootCnf" --protocol=TCP shutdown
if ($LASTEXITCODE -ne 0) { throw 'MySQL did not accept the stop command.' }
if (-not $process.WaitForExit(30000)) { throw 'MySQL is still stopping after 30 seconds.' }
'MySQL of UIR is stopped.'
