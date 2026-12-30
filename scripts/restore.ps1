# Brings back a backup made with backup.ps1.
#   restore.ps1 -From <folder> -Test   loads it into a separate test database, compares everything, and deletes that database again
#   restore.ps1 -From <folder> -Yes    loads it into the real database. This one must be empty, and the backend stopped
param([Parameter(Mandatory)][string]$From, [switch]$Test, [switch]$Yes)
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\backup-parts.ps1"
if ($Test -eq $Yes) { throw 'Choose one: -Test tries the backup, -Yes brings it back.' }
$s = Read-UirSettings
$login = @("--defaults-file=$RootCnf")
$From = (Resolve-Path $From).Path
foreach ($name in 'database.sql', 'rows.txt') { if (-not (Test-Path "$From\$name")) { throw "$name is missing in $From. This is not a complete backup." } }
if (-not (Get-UirProcess ([int]$s.DB_PORT) "$MysqlBin\mysqld.exe")) { throw 'MySQL of UIR is not running. Run start-db.ps1 first.' }

function Compare-UirRows([string]$Database) {
    $wrong = Compare-Object ([IO.File]::ReadAllLines("$From\rows.txt")) @(Get-UirRows $Database)
    if ($wrong) {
        $wrong | ForEach-Object { "$(if ($_.SideIndicator -eq '<=') { 'backup:  ' } else { 'restored:' }) $($_.InputObject)" }
        throw 'The restored data is not the same. If UIR was used during the backup, make a new backup and try again.'
    }
}

# The names of all files in the database that are not in the backup.
function Test-UirFiles([string]$Database) {
    $needed = @(Invoke-UirSql "SELECT storage_key FROM ``$Database``.attachment;" $login)
    if (-not $needed) { return 'There are no uploaded files.' }
    if (-not (Test-Path "$From\files.zip")) { throw "files.zip is missing, but the database names $($needed.Count) files." }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead("$From\files.zip")
    try { $saved = @($zip.Entries | ForEach-Object { $_.FullName -replace '\\', '/' }) } finally { $zip.Dispose() }
    $missing = @($needed | Where-Object { $saved -notcontains $_ })
    if ($missing) { throw "$($missing.Count) of $($needed.Count) uploaded files are missing in files.zip." }
    return "All $($needed.Count) uploaded files are there."
}

if ($Test) {
    $database = "$($s.DB_NAME)_restore_test"
    Invoke-UirSql "DROP DATABASE IF EXISTS $database; CREATE DATABASE $database CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" $login
    try {
        Import-UirDump "$From\database.sql" $database
        Compare-UirRows $database
        "The database is complete: $(@([IO.File]::ReadAllLines("$From\rows.txt")).Count - 1) tables have the same number of rows, and all triggers are there."
        Test-UirFiles $database
    } finally {
        Invoke-UirSql "DROP DATABASE IF EXISTS $database;" $login
    }
    'The backup works. The test database is deleted, and nothing else was changed.'
    return
}

if (Test-UirPort ([int]$s.BACKEND_PORT)) { throw 'The backend is running. Stop it first.' }
$tables = Invoke-UirSql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = '$($s.DB_NAME)';" $login
if ([int]$tables -ne 0) { throw "The database '$($s.DB_NAME)' is not empty. Nothing was changed. Save it first, then empty it with reset-demo-data.ps1 -Yes." }
$storage = Get-UirStorage $s
if ((Test-Path $storage) -and (Get-ChildItem $storage | Select-Object -First 1)) { throw "The folder $storage is not empty. Nothing was changed. Rename it first." }
Import-UirDump "$From\database.sql" $s.DB_NAME
Compare-UirRows $s.DB_NAME
Test-UirFiles $s.DB_NAME
if (Test-Path "$From\files.zip") {
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [IO.Compression.ZipFile]::ExtractToDirectory("$From\files.zip", $storage)
}
'The backup is back. Start UIR and look at it before people use it again.'
