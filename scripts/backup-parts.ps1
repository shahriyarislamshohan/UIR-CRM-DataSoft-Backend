# Shared by backup.ps1 and restore.ps1. Load common.ps1 first.
Add-Type -AssemblyName System.IO.Compression.FileSystem

# One line for each table: name and number of rows. Sessions are never saved and not compared.
function Get-UirRows([string]$Database) {
    $login = @("--defaults-file=$RootCnf")
    $tables = Invoke-UirSql "SELECT table_name FROM information_schema.tables WHERE table_schema = '$Database' AND table_type = 'BASE TABLE' AND table_name NOT LIKE 'SPRING_SESSION%' ORDER BY table_name;" $login
    if (-not $tables) { throw "The database $Database has no tables." }
    $parts = $tables | ForEach-Object { "SELECT CONCAT('$_ ', COUNT(*)) FROM ``$Database``.``$_``" }
    $rows = @(Invoke-UirSql (($parts -join ' UNION ALL ') + ';') $login)
    $rows += 'triggers ' + (Invoke-UirSql "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema = '$Database';" $login)
    return $rows
}

function Import-UirBackup([string]$Folder, [string]$Database) {
    foreach ($name in 'database.sql', 'sessions.sql') {
        # "source" reads the file as it is. A PowerShell pipe would break letters like the Bangla ones.
        & "$MysqlBin\mysql.exe" "--defaults-file=$RootCnf" --protocol=TCP --default-character-set=utf8mb4 $Database -e "source $("$Folder\$name" -replace '\\', '/')"
        if ($LASTEXITCODE -ne 0) { throw "MySQL could not load $name. See the message above." }
    }
}

# Loads the backup into a database of its own, runs the work with its name, and always deletes it again.
function Use-UirTestCopy([string]$Folder, [string]$Name, [scriptblock]$Work) {
    $login = @("--defaults-file=$RootCnf")
    $copy = "${Name}_restore_test"
    Invoke-UirSql "DROP DATABASE IF EXISTS $copy; CREATE DATABASE $copy CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;" $login
    try {
        Import-UirBackup $Folder $copy
        & $Work $copy
    } finally {
        Invoke-UirSql "DROP DATABASE IF EXISTS $copy;" $login
    }
}

# Every line is one table that is not as it was saved. Nothing: all is right.
function Compare-UirRows([string]$Folder, [string]$Database) {
    Compare-Object ([IO.File]::ReadAllLines("$Folder\rows.txt")) @(Get-UirRows $Database) |
        ForEach-Object { "$(if ($_.SideIndicator -eq '<=') { 'saved:   ' } else { 'restored:' }) $($_.InputObject)" }
}

# Compares the content of every file in files.zip with its checksum in the database. Every line is one problem.
# A file that was uploaded but never used may be gone, because UIR deletes those.
function Test-UirFiles([string]$Folder, [string]$Database) {
    $needed = @(Invoke-UirSql "SELECT CONCAT(storage_key, ' ', LOWER(sha256)) FROM ``$Database``.attachment WHERE owner_type IS NOT NULL;" @("--defaults-file=$RootCnf"))
    if (-not $needed) { return }
    if (-not (Test-Path "$Folder\files.zip")) { return "files.zip is missing, but $($needed.Count) files are needed." }
    $sha = [Security.Cryptography.SHA256]::Create()
    $zip = [IO.Compression.ZipFile]::OpenRead("$Folder\files.zip")
    try {
        $entries = @{}
        foreach ($entry in $zip.Entries) { $entries[$entry.Name] = $entry }
        foreach ($line in $needed) {
            $key, $expected = $line -split ' '
            if (-not $entries.ContainsKey($key)) { "The file $key is missing."; continue }
            try {
                $stream = $entries[$key].Open()
                try { $found = -join ($sha.ComputeHash($stream) | ForEach-Object { $_.ToString('x2') }) } finally { $stream.Dispose() }
            } catch { $found = '' }
            if ($found -ne $expected) { "The file $key is damaged." }
        }
    } finally {
        $zip.Dispose()
        $sha.Dispose()
    }
}

# A relative folder starts at backend, where the program runs.
function Get-UirStorage($Settings) {
    if ([IO.Path]::IsPathRooted($Settings.UIR_STORAGE_DIR)) { return $Settings.UIR_STORAGE_DIR }
    return [IO.Path]::GetFullPath("$Root\backend\$($Settings.UIR_STORAGE_DIR)")
}
