param([switch]$Live)
. "$PSScriptRoot/env.ps1"
Import-LocalEnvironment
if (-not $env:MYSQL_TEST_URL -or $env:MYSQL_TEST_URL -notmatch '^jdbc:mysql://[^/]+/after_sales_agent_test_[A-Za-z0-9_]+(?:\?.*)?$') {
    throw 'Set MYSQL_TEST_URL to an isolated after_sales_agent_test_* database. Never use the application database.'
}
foreach ($name in @('MYSQL_PASSWORD','AI_DASHSCOPE_API_KEY','AI_DASHSCOPE_BASE_URL')) {
    if (-not [Environment]::GetEnvironmentVariable($name)) { throw "Missing environment variable: $name" }
}
$previousRun=$env:RUN_AI_EVAL
$previousLive=$env:AI_EVAL_LIVE
try {
    $env:RUN_AI_EVAL='true'
    $env:AI_EVAL_LIVE=if ($Live) {'true'} else {'false'}
    Push-Location (Join-Path $PSScriptRoot '..')
    try { Invoke-ProjectMaven -Arguments @('-B','test','-Dtest=AiEvaluationTest'); $result=0 } finally { Pop-Location }
} finally {
    $env:RUN_AI_EVAL=$previousRun
    $env:AI_EVAL_LIVE=$previousLive
}
exit $result

