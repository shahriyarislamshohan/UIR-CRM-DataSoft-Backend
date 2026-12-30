# Starts Spring Boot in this window, with Java 21. Stop it with Ctrl+C.
. "$PSScriptRoot\common.ps1"
. "$PSScriptRoot\use-tools.ps1"
$port = [int](Read-UirSettings).BACKEND_PORT
if (Test-UirPort $port) { throw "Port $port is already used. Nothing was started." }
Push-Location "$Root\backend"
try { & .\mvnw.cmd -q spring-boot:run "-Dspring-boot.run.profiles=dev" } finally { Pop-Location }
