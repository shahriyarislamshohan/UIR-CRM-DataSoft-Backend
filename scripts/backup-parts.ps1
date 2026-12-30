# Shared by backup.ps1 and restore.ps1. Load common.ps1 first.

# One line for each table: name and number of rows. Sessions change all the time and are not compared.
function Get-UirRows([string]$Database) {
    $login = @("--defaults-file=$RootCnf")
    $tables = Invoke-UirSql "SELECT table_name FROM information_schema.tables WHERE table_schema = '$Database' AND table_type = 'BASE TABLE' AND table_name NOT LIKE 'SPRING_SESSION%' ORDER BY table_name;" $login
    if (-not $tables) { return @() }
    $parts = $tables | ForEach-Object { "SELECT CONCAT('$_ ', COUNT(*)) FROM ``$Database``.``$_``" }
    $rows = @(Invoke-UirSql (($parts -join ' UNION ALL ') + ';') $login)
    $rows += 'triggers ' + (Invoke-UirSql "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema = '$Database';" $login)
    return $rows
}

function Import-UirDump([string]$File, [string]$Database) {
    # "source" reads the file as it is. A PowerShell pipe would break letters like the Bangla ones.
    & "$MysqlBin\mysql.exe" "--defaults-file=$RootCnf" --protocol=TCP --default-character-set=utf8mb4 $Database -e "source $($File -replace '\\', '/')"
    if ($LASTEXITCODE -ne 0) { throw 'MySQL could not load the backup. See the message above.' }
}

# A relative folder starts at backend, where the program runs.
function Get-UirStorage($Settings) {
    if ([IO.Path]::IsPathRooted($Settings.UIR_STORAGE_DIR)) { return $Settings.UIR_STORAGE_DIR }
    return [IO.Path]::GetFullPath("$Root\backend\$($Settings.UIR_STORAGE_DIR)")
}
