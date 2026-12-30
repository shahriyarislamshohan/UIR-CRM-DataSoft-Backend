# Saves the database and the uploaded files in a new folder: %USERPROFILE%\uir-tools\backups\<day-time>, and checks it at once.
# UIR may run meanwhile. The folder has private data of the clients, so keep it in a safe place.
# .env is not in it. Save .env separately: without UIR_SECRET_KEY, open codes and links stop working.
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\backup-parts.ps1"
$s = Read-UirSettings
if (-not (Get-UirProcess ([int]$s.DB_PORT) "$MysqlBin\mysqld.exe")) { throw 'MySQL of UIR is not running. Run start-db.ps1 first.' }

$folder = "$Tools\backups\$(Get-Date -Format 'yyyy-MM-dd-HHmmss')"
New-Item -ItemType Directory $folder | Out-Null
$dump = @("--defaults-file=$RootCnf", '--protocol=TCP', '--single-transaction', '--hex-blob', '--no-tablespaces', '--set-gtid-purged=OFF', '--default-character-set=utf8mb4')
# The database first: every file that it names is already saved, and only files that nobody uses are ever deleted.
# Open sessions are left out, so nobody can use them with a stolen backup. Only their empty tables are saved.
& "$MysqlBin\mysqldump.exe" @dump --triggers --routines "--ignore-table=$($s.DB_NAME).SPRING_SESSION" "--ignore-table=$($s.DB_NAME).SPRING_SESSION_ATTRIBUTES" "--result-file=$folder\database.sql" $s.DB_NAME
if ($LASTEXITCODE -ne 0) { throw "The database could not be saved. Do not use $folder." }
& "$MysqlBin\mysqldump.exe" @dump --no-data "--result-file=$folder\sessions.sql" $s.DB_NAME SPRING_SESSION SPRING_SESSION_ATTRIBUTES
if ($LASTEXITCODE -ne 0) { throw "The database could not be saved. Do not use $folder." }
$storage = Get-UirStorage $s
if (Test-Path $storage) { [IO.Compression.ZipFile]::CreateFromDirectory($storage, "$folder\files.zip") }

# The numbers come from the backup itself. UIR may have changed its own database meanwhile.
$problems = @(Use-UirTestCopy $folder $s.DB_NAME {
    param($copy)
    $rows = [string[]](Get-UirRows $copy)
    [IO.File]::WriteAllLines("$folder\rows.txt", $rows, $Utf8)
    Test-UirFiles $folder $copy
})
"Saved in $folder"
if ($problems) {
    $problems
    throw "$($problems.Count) uploaded files are not right. The database and all other files are saved. Look at the folder $storage."
}
'It was loaded into a test database once and is complete.'
