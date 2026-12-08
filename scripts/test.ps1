. "$PSScriptRoot/env.ps1"
Import-LocalEnvironment
Require-Environment @('MYSQL_PASSWORD','MYSQL_TEST_URL')
if ($env:MYSQL_TEST_URL -notmatch '^jdbc:mysql://[^/]+/after_sales_agent_test_[A-Za-z0-9_]+(?:\?.*)?$') { throw 'Use a dedicated after_sales_agent_test_* database. Tests delete business rows.' }
$previousRun=$env:RUN_AI_EVAL
Push-Location $ProjectRoot
try { $env:RUN_AI_EVAL='false'; Invoke-ProjectMaven -Arguments @('-B','test') }
finally { $env:RUN_AI_EVAL=$previousRun; Pop-Location }

