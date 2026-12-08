param([switch]$Frontend)
. "$PSScriptRoot/env.ps1"
Push-Location $ProjectRoot
try {
    if ($Frontend) { & "$PSScriptRoot/build-frontend.ps1" }
    # Packaging does not need MySQL or API access. Run test.ps1 separately.
    Invoke-ProjectMaven -Arguments @('-B','-DskipTests','package')
} finally { Pop-Location }

