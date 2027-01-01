# Run UIR on a new computer

This guide is for a person who gets UIR for the first time and wants to run it on their own computer, for example an Ubuntu laptop. It uses the two `@sifat` branches, not `main`.

UIR starts here with example people and an empty ticket list. This is only for trying and developing. For a real server, read "Real use" in `README.md`.

| Your computer | Read |
|---|---|
| Ubuntu | Part 1, 2 and 4 |
| Windows 10 or 11 | Part 1, 3 and 4 |

Every step was tried on 1 January 2027 on a clean Ubuntu 24.04, a clean Ubuntu 26.04 (both in WSL) and on Windows 10. macOS and computers with an ARM processor were not tried.

## Part 1. What you need

### What you get from the team

| Thing | Needed? |
|---|---|
| Access to the **frontend** repository on GitHub | **Yes.** It is private. The owner of the repository adds your GitHub name: Settings, Collaborators, Add people. You must accept the invitation |
| Access to the **backend** repository on GitHub | Yes, when it is private too |
| This guide | Yes |
| The `.env` file of another person | **No.** Your computer makes its own, with its own random passwords |
| Passwords or GitHub tokens of another person | **No.** Use your own GitHub account |
| The database of another person | **No.** UIR makes the tables and the example people at the first start |

Every computer has its own database. A ticket on one computer is not on the other ones.

### The folders

Both repositories must be next to each other, with exactly these names. `.env` is in the folder above them, so Git never sees it.

```text
uir/
  .env          made on your computer, never share it
  backend/      branch UIR-backend@sifat
  frontend/     branch URI-frontend@sifat
  storage/      uploaded files, made by UIR
```

### Free ports

These ports must be free: 33917, 18480, 14270, 18925 and 11925. They are all written in `.env`.

## Part 2. Ubuntu

You need about 3 GB of free disk space and an internet connection. Copy each block into the terminal, in this order.

### 2.1 Check the computer

```bash
uname -m
```

It must say `x86_64`. With another answer, for example `aarch64`, the downloads in 2.3 are the wrong ones.

### 2.2 Install the small helpers

```bash
sudo apt update
sudo apt install -y git gh curl xz-utils openssl libnuma1 libncurses6
sudo apt install -y libaio1t64 || sudo apt install -y libaio1
```

### 2.3 Get Java, Node, MySQL and Mailpit

Do not use `apt` for these four. Ubuntu can have other versions, and UIR does not start with them. They go into the folder `uir-tools` in your home folder. Other Java, Node or MySQL programs on the computer stay as they are.

```bash
mkdir -p ~/uir-tools/downloads ~/uir-tools/logs
cd ~/uir-tools/downloads
curl -fL -o jdk.tar.gz "https://api.adoptium.net/v3/binary/latest/21/ga/linux/x64/jdk/hotspot/normal/eclipse"
curl -fL -o node.tar.xz "https://nodejs.org/dist/v22.24.0/node-v22.24.0-linux-x64.tar.xz"
curl -fL -o mysql.tar.xz "https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.13.1-linux-glibc2.28-x86_64-minimal.tar.xz"
curl -fL -o mailpit.tar.gz "https://github.com/axllent/mailpit/releases/latest/download/mailpit-linux-amd64.tar.gz"

cd ~/uir-tools
mkdir -p jdk-21 node-22 mysql mailpit
tar -xzf downloads/jdk.tar.gz -C jdk-21 --strip-components=1
tar -xJf downloads/node.tar.xz -C node-22 --strip-components=1
tar -xJf downloads/mysql.tar.xz -C mysql --strip-components=1
tar -xzf downloads/mailpit.tar.gz -C mailpit mailpit
```

MySQL looks for a file with the name `libaio.so.1`. New Ubuntu versions have it under another name, so make a link inside `uir-tools`:

```bash
ln -sf "$(ldconfig -p | awk '/libaio\.so\.1/ {print $NF; exit}')" ~/uir-tools/mysql/lib/private/libaio.so.1
```

Make a small file that turns these programs on for one terminal:

```bash
cat > ~/uir-tools/use-tools.sh <<'EOF'
export JAVA_HOME="$HOME/uir-tools/jdk-21"
export PATH="$JAVA_HOME/bin:$HOME/uir-tools/node-22/bin:$HOME/uir-tools/mysql/bin:$HOME/uir-tools/mailpit:$PATH"
EOF
. ~/uir-tools/use-tools.sh
java -version
node -v
mysqld --version
mailpit version
```

You must see Java `21.0.13` or newer 21, Node `v22.24.0`, MySQL `8.4.13` and a Mailpit version.

### 2.4 Get the code

Log in with your own GitHub account. Choose GitHub.com, HTTPS, and Yes for "Authenticate Git":

```text
gh auth login
```

Then get both branches:

```bash
mkdir -p ~/uir
cd ~/uir
git clone -b 'UIR-backend@sifat' https://github.com/shahriyarislamshohan/UIR-CRM-DataSoft-Backend.git backend
git clone -b 'URI-frontend@sifat' https://github.com/shahriyarislamshohan/UIR-CRM-DataSoft-Frontend.git frontend
git -C backend branch --show-current
git -C frontend branch --show-current
```

The last two lines must say `UIR-backend@sifat` and `URI-frontend@sifat`.

"Repository not found" means that your GitHub account has no access yet. See part 1.

### 2.5 Make your .env

This copies `.env.example` and puts a new random password at every `<random>`. An `.env` that is already there is not changed.

```bash
cd ~/uir
if [ -e .env ]; then
  echo "There is already a .env. Nothing was changed."
else
  (umask 077
  while IFS= read -r line; do
    case "$line" in
      *'=<random>') echo "${line%'<random>'}$(openssl rand -hex 24)" ;;
      *) echo "$line" ;;
    esac
  done < backend/.env.example > .env)
  echo "Made .env with random passwords."
fi
```

You do not need to change anything in it. Keep this file: without it you cannot open your database any more. Never send it to anyone and never put it in Git.

### 2.6 Make the database

Only once. First the settings and the empty data folder:

```bash
cd ~/uir
. ~/uir-tools/use-tools.sh
. ./.env
cat > ~/uir-tools/my.cnf <<EOF
[mysqld]
port=$DB_PORT
bind-address=127.0.0.1
mysqlx=0
basedir=$HOME/uir-tools/mysql
datadir=$HOME/uir-tools/data
socket=$HOME/uir-tools/mysql.sock
pid-file=$HOME/uir-tools/mysql.pid
log-error=$HOME/uir-tools/logs/mysql.log
character-set-server=utf8mb4
collation-server=utf8mb4_0900_ai_ci
default-time-zone=+00:00
log_bin_trust_function_creators=1
EOF
mysqld --defaults-file="$HOME/uir-tools/my.cnf" --initialize-insecure
mysqld --defaults-file="$HOME/uir-tools/my.cnf" --daemonize
```

Then the two databases and the two users, with the passwords from your `.env`:

```bash
mysql --no-defaults --socket="$HOME/uir-tools/mysql.sock" --user=root <<EOF
CREATE DATABASE $DB_NAME CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE DATABASE $DB_TEST_NAME CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
CREATE USER '$DB_OWNER_USER'@'localhost' IDENTIFIED BY '$DB_OWNER_PASSWORD';
CREATE USER '$DB_APP_USER'@'localhost' IDENTIFIED BY '$DB_APP_PASSWORD';
GRANT ALL ON $DB_NAME.* TO '$DB_OWNER_USER'@'localhost';
GRANT ALL ON $DB_TEST_NAME.* TO '$DB_OWNER_USER'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON $DB_NAME.* TO '$DB_APP_USER'@'localhost';
GRANT SELECT, INSERT, UPDATE, DELETE ON $DB_TEST_NAME.* TO '$DB_APP_USER'@'localhost';
ALTER USER 'root'@'localhost' IDENTIFIED BY '$DB_ROOT_PASSWORD';
EOF
(umask 077; printf '[client]\nsocket=%s\nuser=root\npassword=%s\n' "$HOME/uir-tools/mysql.sock" "$DB_ROOT_PASSWORD" > ~/uir-tools/root.cnf)
mysql --defaults-file="$HOME/uir-tools/root.cnf" -e 'SHOW DATABASES'
```

The list must have `uir` and `uir_test`. MySQL is running now.

### 2.7 Get the parts of the frontend

Only once, and again when `package-lock.json` changed:

```bash
cd ~/uir/frontend
. ~/uir-tools/use-tools.sh
npm ci
npm run build
```

### 2.8 Start UIR

**Terminal 1: database, emails and backend.** The second line starts MySQL only when it is not running yet. On a normal day it first says `connect to server at 'localhost' failed`. This is right: MySQL starts after it.

```bash
. ~/uir-tools/use-tools.sh
mysqladmin --defaults-file="$HOME/uir-tools/root.cnf" ping || mysqld --defaults-file="$HOME/uir-tools/my.cnf" --daemonize
nohup mailpit --listen 127.0.0.1:18925 --smtp 127.0.0.1:11925 --disable-version-check > ~/uir-tools/logs/mailpit.log 2>&1 &
cd ~/uir/backend
sh mvnw -q spring-boot:run -Dspring-boot.run.profiles=dev
```

The first start takes some minutes, because it downloads the Java libraries. Wait for the line `Started UirApplication`. Leave this terminal open.

**Terminal 2: the pages.**

```bash
. ~/uir-tools/use-tools.sh
cd ~/uir/frontend
npm run serve
```

Leave it open too. Now go to part 4.

### 2.9 Stop UIR

Press Ctrl+C in both terminals. Then:

```bash
. ~/uir-tools/use-tools.sh
pkill -f 'mailpit --listen 127.0.0.1:18925'
mysqladmin --defaults-file="$HOME/uir-tools/root.cnf" shutdown
```

Next time you need only 2.8.

### 2.10 Get new code

Stop UIR first.

```bash
. ~/uir-tools/use-tools.sh
git -C ~/uir/backend pull --ff-only
git -C ~/uir/frontend pull --ff-only
cd ~/uir/frontend
npm ci
npm run build
```

Compare `backend/.env.example` with your `.env`. Copy new lines into your `.env` by hand.

## Part 3. Windows 10 or 11

You need about 4 GB of free disk space. Use PowerShell and copy each block, in this order.

### 3.1 Install Git and the Visual C++ files

```powershell
winget install --id Git.Git -e
winget install --id Microsoft.VCRedist.2015+.x64 -e
```

Close PowerShell and open it again.

### 3.2 Get Java, Node, MySQL and Mailpit

They go into `uir-tools` in your user folder. Nothing else on the computer changes.

```powershell
$t = "$env:USERPROFILE\uir-tools"
foreach ($name in 'downloads', 'jdk-21', 'node-22', 'mysql', 'mailpit') { New-Item -ItemType Directory -Force "$t\$name" | Out-Null }
curl.exe -fL -o "$t\downloads\jdk.zip" "https://api.adoptium.net/v3/binary/latest/21/ga/windows/x64/jdk/hotspot/normal/eclipse"
curl.exe -fL -o "$t\downloads\node.zip" "https://nodejs.org/dist/v22.24.0/node-v22.24.0-win-x64.zip"
curl.exe -fL -o "$t\downloads\mysql.zip" "https://cdn.mysql.com/Downloads/MySQL-8.4/mysql-8.4.13.1-winx64.zip"
curl.exe -fL -o "$t\downloads\mailpit.zip" "https://github.com/axllent/mailpit/releases/latest/download/mailpit-windows-amd64.zip"
$tar = "$env:SystemRoot\System32\tar.exe"
& $tar -xf "$t\downloads\jdk.zip" -C "$t\jdk-21" --strip-components=1
& $tar -xf "$t\downloads\node.zip" -C "$t\node-22" --strip-components=1
& $tar -xf "$t\downloads\mysql.zip" -C "$t\mysql" --strip-components=1
& $tar -xf "$t\downloads\mailpit.zip" -C "$t\mailpit"
```

### 3.3 Get the code

Git opens a window where you log in with your own GitHub account.

```powershell
New-Item -ItemType Directory -Force "$env:USERPROFILE\uir" | Out-Null
Set-Location "$env:USERPROFILE\uir"
git clone -b "UIR-backend@sifat" https://github.com/shahriyarislamshohan/UIR-CRM-DataSoft-Backend.git backend
git clone -b "URI-frontend@sifat" https://github.com/shahriyarislamshohan/UIR-CRM-DataSoft-Frontend.git frontend
```

### 3.4 Make .env and the database

Only once. The script makes `.env` with random passwords, both databases and their users.

```powershell
Set-Location "$env:USERPROFILE\uir"
Set-ExecutionPolicy -Scope Process Bypass -Force
Copy-Item backend\.env.example .env.example
.\backend\scripts\setup-db.ps1
```

### 3.5 Get the parts of the frontend

```powershell
Set-Location "$env:USERPROFILE\uir"
Set-ExecutionPolicy -Scope Process Bypass -Force
. .\backend\scripts\use-tools.ps1
Set-Location frontend
npm ci
npm run build
```

### 3.6 Start UIR

**Window 1: database, emails and backend.** The first start takes some minutes. Wait for `Started UirApplication`.

```powershell
Set-Location "$env:USERPROFILE\uir"
Set-ExecutionPolicy -Scope Process Bypass -Force
.\backend\scripts\start-db.ps1
.\backend\scripts\start-mail.ps1
.\backend\scripts\start-backend.ps1
```

**Window 2: the pages.**

```powershell
Set-Location "$env:USERPROFILE\uir"
Set-ExecutionPolicy -Scope Process Bypass -Force
. .\backend\scripts\use-tools.ps1
Set-Location frontend
npm run serve
```

### 3.7 Stop UIR

Press Ctrl+C in both windows. Then, in window 1:

```powershell
.\backend\scripts\stop-mail.ps1
.\backend\scripts\stop-db.ps1
```

Next time you need only 3.6. To get new code, stop UIR, write `git pull --ff-only` in both folders, and do 3.4 and 3.5 again. Your `.env` and your database stay.

## Part 4. Log in and check that it works

1. Open http://localhost:14270 in Chrome, Edge or another new browser. Always write `localhost`, not `127.0.0.1`.
2. Write an email from the table and the password of the example people. All of them have the same one. It is in `backend/src/main/resources/application-dev.yml`, at `demo-password`.
3. Open http://localhost:18925. All emails of UIR land there, nothing is really sent. Take the newest code and write it on the login page.

| Email | Role |
|---|---|
| `farhan@example.com` | Root User |
| `nusrat@example.com` | Client Supervisor |
| `imran@example.com` | Internal Solver |
| `tahmina@example.com` | Client Administrator |
| `sadia@example.com` | Issue Analyzer |
| `arif@example.com` | Project Manager |
| `rakib@example.com` | Developer |
| `kamrul@example.com` | Datasoft Administrator |
| `shamima@example.com` | Overall Administrator |

**A quick test:** log in as `farhan@example.com` and report a problem. Then log in as `nusrat@example.com` in a private window. The new ticket is in the list.

How to use UIR, with pictures: `frontend/user-guide/README.md`.

### When something does not work

| You see | Do this |
|---|---|
| `Repository not found` or `Authentication failed` at `git clone` | Your GitHub account has no access yet, or you are not logged in. See part 1 |
| `RequireJavaVersion` or `Unsupported engine` | The wrong Java or Node is used. Run the line with `use-tools` again in this terminal |
| `Communications link failure` in the backend | MySQL is not running. Start it (2.8 or 3.6). On Ubuntu, the reason is in `~/uir-tools/logs/mysql.log` |
| `Access denied for user` | `.env` was changed or made again after the database was made. Put the old `.env` back |
| `already in use` or `already used`, with a port number | UIR is already running in another window, or another program uses this port |
| The page opens, but logging in gives an error | The backend is not ready yet. Wait for `Started UirApplication` |
| No code arrives | Look at http://localhost:18925. If this page does not open, start Mailpit again |
| "Too many tries" at the login | Wait 15 minutes |

### Never do this

- Never put `.env`, a password or a GitHub token in Git, in a chat or in an email.
- Never use these steps for real data. They start example people with a known password.
- Do not push to `main`.
