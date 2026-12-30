# Saves the database and the uploaded files in a new folder: %USERPROFILE%\uir-tools\backups\<day-time>.
# UIR may run meanwhile. The folder has private data of the clients, so keep it in a safe place.
# .env is not in it. Save .env separately: without UIR_SECRET_KEY, open codes and links stop working.
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\backup-parts.ps1"
$s = Read-UirSettings
if (-not (Get-UirProcess ([int]$s.DB_PORT) "$MysqlBin\mysqld.exe")) { throw 'MySQL of UIR is not running. Run start-db.ps1 first.' }

$folder = "$Tools\backups\$(Get-Date -Format 'yyyy-MM-dd-HHmmss')"
New-Item -ItemType Directory $folder | Out-Null
# The database first: every file that it names is already saved, and only files that nobody uses are ever deleted.
& "$MysqlBin\mysqldump.exe" "--defaults-file=$RootCnf" --protocol=TCP --single-transaction --triggers --routines --hex-blob --no-tablespaces --set-gtid-purged=OFF `
    --default-character-set=utf8mb4 "--result-file=$folder\database.sql" $s.DB_NAME
if ($LASTEXITCODE -ne 0) { throw 'The database could not be saved. This backup is not complete.' }
[IO.File]::WriteAllLines("$folder\rows.txt", [string[]](Get-UirRows $s.DB_NAME), $Utf8)

$storage = Get-UirStorage $s
Add-Type -AssemblyName System.IO.Compression.FileSystem
if (Test-Path $storage) { [IO.Compression.ZipFile]::CreateFromDirectory($storage, "$folder\files.zip") }
"Saved in $folder"
"Try it once: restore.ps1 -From '$folder' -Test"
