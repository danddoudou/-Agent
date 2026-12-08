$ErrorActionPreference = 'Stop'
$ProjectRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
function Import-LocalEnvironment {
    $file = Join-Path $ProjectRoot '.env'
    if (-not (Test-Path -LiteralPath $file)) { return }
    foreach ($line in [IO.File]::ReadAllLines($file)) {
        if ($line -match '^\s*(#|$)') { continue }
        if ($line -notmatch '^\s*([A-Za-z_][A-Za-z0-9_]*)=(.*)$') { throw 'Invalid .env line; expected NAME=value.' }
        $name=$Matches[1]; $value=$Matches[2].Trim()
        if ($value.Length -ge 2 -and (($value.StartsWith('"') -and $value.EndsWith('"')) -or ($value.StartsWith("'") -and $value.EndsWith("'")))) { $value=$value.Substring(1,$value.Length-2) }
        # Explicit process environment takes precedence. Never execute file contents.
        if ($null -eq [Environment]::GetEnvironmentVariable($name,'Process')) { [Environment]::SetEnvironmentVariable($name,$value,'Process') }
    }
}
function Require-Environment([string[]]$Names) {
    foreach ($name in $Names) {
        $value=[Environment]::GetEnvironmentVariable($name,'Process')
        if ([string]::IsNullOrWhiteSpace($value) -or $value.Contains('REPLACE_WITH')) { throw "Configure environment variable: $name" }
    }
}
function Invoke-ProjectMaven([string[]]$Arguments) {
    $command=Get-Command mvn -ErrorAction SilentlyContinue
    if ($command) { & $command.Source @Arguments } else { & (Join-Path $ProjectRoot 'mvnw.cmd') @Arguments }
    if ($LASTEXITCODE -ne 0) { throw "Maven failed with exit code $LASTEXITCODE" }
}
