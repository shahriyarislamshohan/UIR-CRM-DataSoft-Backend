# Brings back a backup made with backup.ps1.
#   restore.ps1 -From <folder> -Test   loads it into a separate test database, compares everything, and deletes that database again
#   restore.ps1 -From <folder> -Yes    loads it into the real database. This one must be empty, and the backend stopped
param([Parameter(Mandatory)][string]$From, [switch]$Test, [switch]$Yes)
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\backup-parts.ps1"
if ($Test -eq $Yes) { throw 'Choose one: -Test tries the backup, -Yes brings it back.' }
$s = Read-UirSettings
$From = (Resolve-Path $From).Path
foreach ($name in 'database.sql', 'sessions.sql', 'rows.txt') { if (-not (Test-Path "$From\$name")) { throw "$name is missing in $From. This is not a complete backup." } }
if (-not (Get-UirProcess ([int]$s.DB_PORT) "$MysqlBin\mysqld.exe")) { throw 'MySQL of UIR is not running. Run start-db.ps1 first.' }

if ($Test) {
    $problems = @(Use-UirTestCopy $From $s.DB_NAME { param($copy) Compare-UirRows $From $copy; Test-UirFiles $From $copy })
    if ($problems) {
        $problems
        throw "This backup is not right: $($problems.Count) problems."
    }
    'The backup works: all tables, triggers and files are as they were saved. The test database is deleted, and nothing else was changed.'
    return
}

# Everything that can stop the work is checked before the first change.
if (Test-UirPort ([int]$s.BACKEND_PORT)) { throw 'The backend is running. Stop it first.' }
$tables = Invoke-UirSql "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = '$($s.DB_NAME)';" @("--defaults-file=$RootCnf")
if ([int]$tables -ne 0) { throw "The database '$($s.DB_NAME)' is not empty. Nothing was changed. Save it first, then empty it with reset-demo-data.ps1 -Yes." }
$storage = Get-UirStorage $s
if ((Test-Path $storage) -and (Get-ChildItem $storage | Select-Object -First 1)) { throw "The folder $storage is not empty. Nothing was changed. Rename it first." }
if (Test-Path "$From\files.zip") { [IO.Compression.ZipFile]::OpenRead("$From\files.zip").Dispose() }

Import-UirBackup $From $s.DB_NAME
if (Test-Path "$From\files.zip") { [IO.Compression.ZipFile]::ExtractToDirectory("$From\files.zip", $storage) }
$problems = @(Compare-UirRows $From $s.DB_NAME; Test-UirFiles $From $s.DB_NAME)
if ($problems) {
    'Everything in the backup is back, but some parts are not as they should be:'
    $problems
} else {
    'The backup is back and complete. Start UIR and look at it before people use it again.'
}
