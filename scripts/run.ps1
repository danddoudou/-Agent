param([string]$Jar='')
. "$PSScriptRoot/env.ps1"
Import-LocalEnvironment
Require-Environment @('MYSQL_PASSWORD','AI_DASHSCOPE_API_KEY','AI_DASHSCOPE_BASE_URL')
foreach ($name in @('APP_ALICE_PASSWORD','APP_BOB_PASSWORD','APP_SUPPORT_PASSWORD')) {
    $value=[Environment]::GetEnvironmentVariable($name,'Process')
    if ($value -and $value.Contains('REPLACE_WITH')) { throw "Replace demo-account password placeholder: $name" }
}
if (-not $Jar) { $Jar=Join-Path $ProjectRoot 'target/after-sales-agent-1.1.0.jar' }
if (-not (Test-Path -LiteralPath $Jar)) { throw 'JAR not found. Run scripts/build.ps1 or pass -Jar path.' }
$java=if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin/java.exe' } else { 'java' }
& $java -jar $Jar
exit $LASTEXITCODE
