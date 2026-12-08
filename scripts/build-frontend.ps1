. "$PSScriptRoot/env.ps1"
Push-Location (Join-Path $ProjectRoot 'frontend')
try {
    & npm.cmd ci --ignore-scripts
    if ($LASTEXITCODE -ne 0) { throw 'npm ci failed' }
    & npm.cmd run test:unit -- --run
    if ($LASTEXITCODE -ne 0) { throw 'Frontend tests failed' }
    & npm.cmd run build
    if ($LASTEXITCODE -ne 0) { throw 'Frontend build failed' }
    $static=Join-Path $ProjectRoot 'src/main/resources/static'
    # Only replace the generated assets inside this project; leave other resources alone.
    $assets=[IO.Path]::GetFullPath((Join-Path $static 'assets'))
    if (-not $assets.StartsWith($ProjectRoot+[IO.Path]::DirectorySeparatorChar,[StringComparison]::OrdinalIgnoreCase)) { throw 'Unsafe output directory' }
    if (Test-Path -LiteralPath $assets) { Remove-Item -LiteralPath $assets -Recurse -Force }
    Copy-Item -LiteralPath 'dist/assets' -Destination $assets -Recurse
    Copy-Item -LiteralPath 'dist/index.html' -Destination (Join-Path $ProjectRoot 'src/main/resources/templates/index.html')
} finally { Pop-Location }
