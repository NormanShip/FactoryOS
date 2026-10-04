param(
    [switch] $MySql,
    [ValidatePattern('^E(0[0-9]|1[0-2])$')] [string] $PendingStage
)
$ErrorActionPreference = 'Stop'
$projectDirectory = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $projectDirectory
try {
    . ./tools/java-env.ps1 | Out-Null
    $arguments = @('-B', 'verify')
    if ($MySql) { $arguments = @('-B', '-Pmysql', 'verify') }
    if ($IsWindows) { & ./mvnw.cmd @arguments } else { & bash ./mvnw @arguments }
    if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed' }
    & python tools/verify_architecture.py --report target/architecture.json
    if ($LASTEXITCODE -ne 0) { throw 'Architecture boundaries failed' }
    & python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
    if ($LASTEXITCODE -ne 0) { throw 'CLI contract failed' }
    $bookArguments = @('tools/verify_book.py')
    if ($PendingStage) { $bookArguments += @('--pending', $PendingStage) }
    & python @bookArguments
    if ($LASTEXITCODE -ne 0) { throw 'Publication references failed' }
    Write-Output 'PASS local CI entry: real build, tests, architecture, CLI and publication references'
    if (-not $MySql) { Write-Output 'NOT_RUN MySQL integration profile; use -MySql with explicit test credentials' }
}
finally { Pop-Location }
