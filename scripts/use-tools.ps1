# Use Java 21 and Node 22 of UIR in this window only. Start it with a dot in front:
#   . .\backend\scripts\use-tools.ps1
$uirTools = "$env:USERPROFILE\uir-tools"
$env:JAVA_HOME = "$uirTools\jdk-21"
$env:Path = "$uirTools\jdk-21\bin;$uirTools\node-22;$env:Path"
$env:MAVEN_USER_HOME = "$uirTools\maven"
$env:MAVEN_ARGS = "`"-Dmaven.repo.local=$($uirTools -replace '\\', '/')/maven/repository`""
$env:npm_config_cache = "$uirTools\npm-cache"
# Stop at once when the versions are wrong. (cmd is used because java writes its version as an error text.)
$uirJava = (cmd /c 'java -version 2>&1') -join ' '
$uirNode = (& node -v)
if ($uirJava -notmatch 'version "21\.') { throw "UIR needs Java 21, but found: $uirJava" }
if ($uirNode -notmatch '^v22\.(2[3-9]|[3-9]\d)\.') { throw "UIR needs Node 22.23.1 or newer 22, but found: $uirNode" }
"Java 21 and Node $uirNode are ready in this window."
