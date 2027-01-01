# UIR (Universal Issue Register)

Issue tracking between client companies and Datasoft. `backend/` is Java 21 with Spring Boot 4.2. `frontend/` is Angular 22, served by Express.

How to use the system, with pictures for each role: `frontend/user-guide/README.md`, also as a PDF to print or send.

**New computer, for example an Ubuntu laptop?** Follow [RUN-ON-A-NEW-COMPUTER.md](RUN-ON-A-NEW-COMPUTER.md) step by step.

## Programs

UIR uses its own programs in `%USERPROFILE%\uir-tools`. They are ZIP files, so nothing is installed and no Windows setting changes. Other versions of Java and Node on the computer stay as they are.

| Program | Official page | This file must exist |
|---|---|---|
| Java JDK 21.0.13.1 or newer 21 | https://adoptium.net/temurin/releases/?version=21 | `uir-tools\jdk-21\bin\java.exe` |
| Node.js 22.23.1 or newer 22 | https://nodejs.org/en/download | `uir-tools\node-22\node.exe` |
| MySQL 8.4.13.1 or newer 8.4 | https://dev.mysql.com/downloads/mysql/8.4.html | `uir-tools\mysql\bin\mysqld.exe` |
| Mailpit | https://github.com/axllent/mailpit/releases/latest | `uir-tools\mailpit\mailpit.exe` |

Microsoft Edge is used for the browser tests.

## First time

In PowerShell, in the project folder:

```powershell
.\backend\scripts\setup-db.ps1          # makes .env, the databases and the users. Safe to run twice
. .\backend\scripts\use-tools.ps1       # the dot in front is needed: Java 21 and Node 22 for this window only
cd frontend; npm ci; cd ..
```

## Every day

Window 1:

```powershell
.\backend\scripts\start-db.ps1
.\backend\scripts\start-mail.ps1
.\backend\scripts\start-backend.ps1
```

Window 2:

```powershell
. .\backend\scripts\use-tools.ps1
cd frontend; npm start
```

Open http://localhost:14260 in Edge or Chrome. Always write `localhost`, not `127.0.0.1`.

For the built version, use `npm run build` and `npm run serve`, then open http://localhost:14270.

Stop: Ctrl+C in both windows, then `stop-mail.ps1` and `stop-db.ps1`.

## Test from other computers in the same network

Only for tests with the demo people, never for real data. Start MySQL and Mailpit as above and stop the normal backend and page server. Then:

```powershell
. .\backend\scripts\use-tools.ps1
cd frontend; npm run build; cd ..
.\backend\scripts\start-lan-test.ps1
```

The window shows two addresses: UIR (port 14271) and the emails with the login codes (port 14272). Each browser shows a warning once, because the certificate is made on this computer. Computers outside your own network are refused. Everybody inside it can read the test emails and log in as any demo person, so stop it with Ctrl+C after the test.

## Checks

Run `. .\backend\scripts\use-tools.ps1` first in each new window. The database must be running.

| Check | Command |
|---|---|
| Backend, all tests | `cd backend; .\mvnw.cmd verify` |
| Frontend: types, lint, unit tests, build | `cd frontend; npm run check` |
| Browser tests (the backend must be running) | `cd frontend; npm run e2e` |
| Security scan of the libraries | `cd backend; .\mvnw.cmd dependency-check:check` |

The first security scan downloads a large list and is slow. A free key makes it faster: https://nvd.nist.gov/developers/request-an-api-key. Set it as `$env:NVD_API_KEY` in the window. Never save it in the project.

## Backup

| Step | Command |
|---|---|
| Save the database and the uploaded files, and check them. UIR may run meanwhile | `.\backend\scripts\backup.ps1` |
| Try an older backup again in a separate test database. Nothing else changes | `.\backend\scripts\restore.ps1 -From <folder> -Test` |
| Bring it back. The database must be empty and the backend stopped | `.\backend\scripts\restore.ps1 -From <folder> -Yes` |

Each backup is a new folder in `%USERPROFILE%\uir-tools\backups`. It has private data of the clients: keep a copy on another computer, in a safe place. `.env` is not in it. Save `.env` separately and just as safely.

The script loads each new backup into a separate test database, compares every file with its checksum, and says when something is wrong. Open sessions are not saved, so after a restore everyone logs in again. In real use, make one each night, for example with the Windows Task Scheduler.

## Real use

- Do not use `start-backend.ps1`. It starts the profile `dev`, with demo people and a known password. Make the program and start it without a profile, always in the folder `backend`:

  ```powershell
  . .\backend\scripts\use-tools.ps1
  cd backend; .\mvnw.cmd package
  & "$env:JAVA_HOME\bin\java.exe" -jar (Get-Item target\uir-*.jar).FullName
  ```

- The mail server: set `MAIL_HOST`, `MAIL_SMTP_PORT`, `MAIL_USER`, `MAIL_PASSWORD`, `MAIL_AUTH=true` and `MAIL_TLS=true` in `.env`. Without `MAIL_TLS=true`, login codes go out without encryption.
- Put a web server with a certificate (https) in front of Express, on the same computer. It must add the address of the user at the end of `X-Forwarded-For` and pass on `Host` and the live connection (`/ws`).
- That web server must not write the addresses `/set-password/...` and `/api/v1/auth/tokens/...` in its log. They have the secret part of a password link.
- Write the https address in `UIR_BASE_URL`. Then UIR also tells browsers to stay on https (HSTS).
- Every answer has `X-Request-Id`. The same number is in the log lines of that request.
- The web server must allow uploads of 25 MB. One file may have 20 MB.
- On the server, use new passwords and a new `UIR_SECRET_KEY`, never the ones of a developer computer. `openssl rand -hex 32` makes a good key.
- Give MySQL more memory: set `innodb_buffer_pool_size` in `my.ini` to about half of the memory of the server. The normal value is only 128 MB.
- Run only one copy of the backend. The live updates and the limits against guessing a password are in the memory of that copy.
- Each month: run the security scan above, and try a backup with `restore.ps1 -Test`.

## Ports

All ports are in `.env` (made from `.env.example`). All programs listen only on this computer.

| Port | Program |
|---|---|
| 33917 | MySQL |
| 18480 | Spring Boot |
| 14260 | Angular, development |
| 14270 | Express |
| 18925 | Mailpit, web page |
| 11925 | Mailpit, incoming mail |

To change a port, change it in `.env.example` and `.env`, then run `setup-db.ps1` again.
