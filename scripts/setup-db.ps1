# Makes .env, the data folder, the two databases and the two users. Safe to run twice.
. "$PSScriptRoot\common.ps1"
if (-not (Test-Path "$MysqlBin\mysqld.exe")) { throw "MySQL is missing. Unpack the ZIP so that $MysqlBin\mysqld.exe exists. See README.md." }

function New-Secret {
    $bytes = New-Object byte[] 24
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    $random.GetBytes($bytes)
    $random.Dispose()
    return -join ($bytes | ForEach-Object { $_.ToString('x2') })
}

if (-not (Test-Path "$Root\.env")) {
    if (Test-Path "$DataDir\mysql") {
        throw "The database already exists in $DataDir, but .env with its passwords is missing. Put .env back. Nothing was changed."
    }
    $lines = [IO.File]::ReadAllLines("$Root\.env.example") | ForEach-Object {
        if ($_.EndsWith('=<random>')) { $_.Replace('<random>', (New-Secret)) } else { $_ }
    }
    [IO.File]::WriteAllLines("$Root\.env", $lines, $Utf8)
    'Made .env with random passwords.'
} else {
    # Settings that are new in .env.example are added. Old values stay as they are.
    $have = Read-UirSettings
    foreach ($line in [IO.File]::ReadAllLines("$Root\.env.example")) {
        if ($line -match '^([A-Z_]+)=(.*)$' -and -not $have.ContainsKey($Matches[1])) {
            $name = $Matches[1]
            [IO.File]::AppendAllText("$Root\.env", $line.Replace('<random>', (New-Secret)) + "`r`n", $Utf8)
            "Added $name to .env."
        }
    }
}
$s = Read-UirSettings

$base = $Tools -replace '\\', '/'
New-Item -ItemType Directory -Force "$Tools\logs" | Out-Null
[IO.File]::WriteAllText($MyIni, @"
[mysqld]
port=$($s.DB_PORT)
bind-address=127.0.0.1
mysqlx=0
basedir=$base/mysql
datadir=$base/data
log-error=$base/logs/mysql.log
character-set-server=utf8mb4
collation-server=utf8mb4_0900_ai_ci
default-time-zone=+00:00
log_bin_trust_function_creators=1
"@, $Utf8)

if (-not (Test-Path "$DataDir\mysql")) {
    'Making the data folder. This takes a moment.'
    $init = Start-Process "$MysqlBin\mysqld.exe" -ArgumentList "--defaults-file=`"$MyIni`" --initialize-insecure" -WindowStyle Hidden -PassThru -Wait
    if ($init.ExitCode -ne 0) { throw "MySQL could not make the data folder. Look in $Tools\logs\mysql.log." }
}
& "$PSScriptRoot\start-db.ps1"

# Test the login first, so a setup that stopped half way can go on, and a good root.cnf is never overwritten by a wrong one.
$newCnf = "$RootCnf.new"
[IO.File]::WriteAllText($newCnf, "[client]`nhost=127.0.0.1`nport=$($s.DB_PORT)`nuser=root`npassword=$($s.DB_ROOT_PASSWORD)`n", $Utf8)
$empty = @('--no-defaults', '--host=127.0.0.1', "--port=$($s.DB_PORT)", '--user=root')
if (-not (Test-UirLogin @("--defaults-file=$newCnf"))) {
    if (-not (Test-UirLogin $empty)) {
        Remove-Item $newCnf
        throw 'The root password in .env does not work. Put the right .env back. Nothing was changed.'
    }
    Invoke-UirSql "ALTER USER 'root'@'localhost' IDENTIFIED BY '$($s.DB_ROOT_PASSWORD)';" $empty
}
Move-Item -Force $newCnf $RootCnf

$version = Invoke-UirSql @"
CREATE DATABASE IF NOT EXISTS $($s.DB_NAME)      CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE IF NOT EXISTS $($s.DB_TEST_NAME) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER IF NOT EXISTS '$($s.DB_OWNER_USER)'@'localhost';
CREATE USER IF NOT EXISTS '$($s.DB_APP_USER)'@'localhost';
ALTER USER '$($s.DB_OWNER_USER)'@'localhost' IDENTIFIED BY '$($s.DB_OWNER_PASSWORD)';
ALTER USER '$($s.DB_APP_USER)'@'localhost'   IDENTIFIED BY '$($s.DB_APP_PASSWORD)';
GRANT ALL ON $($s.DB_NAME).*      TO '$($s.DB_OWNER_USER)'@'localhost';
GRANT ALL ON $($s.DB_TEST_NAME).* TO '$($s.DB_OWNER_USER)'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON $($s.DB_NAME).*      TO '$($s.DB_APP_USER)'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON $($s.DB_TEST_NAME).* TO '$($s.DB_APP_USER)'@'localhost';
SELECT @@version_with_update;
"@ @("--defaults-file=$RootCnf")
if ([version]$version -lt [version]"8.4.13.1" -or -not $version.StartsWith("8.4.")) { throw "UIR needs MySQL 8.4.13.1 or newer 8.4, but found $version." }
"MySQL $version is ready."
