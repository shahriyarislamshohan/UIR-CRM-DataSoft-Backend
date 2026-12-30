# Empties the local database "uir". The next start of the backend makes all tables again.
# Everything in it is lost, so it runs only with: reset-demo-data.ps1 -Yes
param([switch]$Yes)
. "$PSScriptRoot\common.ps1"
$s = Read-UirSettings
if (-not $Yes) { throw "This deletes everything in the local database '$($s.DB_NAME)'. Run it again with -Yes to go on." }
if (Test-UirPort ([int]$s.BACKEND_PORT)) { throw 'The backend is running. Stop it first.' }
if (-not (Get-UirProcess ([int]$s.DB_PORT) "$MysqlBin\mysqld.exe")) { throw 'MySQL of UIR is not running. Run start-db.ps1 first.' }
Invoke-UirSql @"
DROP DATABASE IF EXISTS $($s.DB_NAME);
CREATE DATABASE $($s.DB_NAME) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
"@ @("--defaults-file=$RootCnf")
"The database '$($s.DB_NAME)' is empty."
