param([string]$PendingStage, [switch]$MySql)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
Push-Location $PSScriptRoot
try {
    $profile = @()
    if ($MySql) { $profile = @('-Pmysql') }
    & (Join-Path $PSScriptRoot 'mvnw.cmd') -B @profile verify
    if ($LASTEXITCODE -ne 0) { throw "Maven verify failed: $LASTEXITCODE" }
} finally {
    Pop-Location
}
$classes = Join-Path $PSScriptRoot 'target/classes'
& python (Join-Path $PSScriptRoot 'tools/verify_architecture.py') --classes $classes --report (Join-Path $PSScriptRoot 'target/architecture.json')
if ($LASTEXITCODE -ne 0) { throw "Architecture boundaries failed: $LASTEXITCODE" }
& python (Join-Path $PSScriptRoot 'tools/verify_cli.py') --classes $classes
if ($LASTEXITCODE -ne 0) { throw "CLI contract failed: $LASTEXITCODE" }
$bookArguments = @()
if ($PendingStage) { $bookArguments = @('--pending', $PendingStage) }
& python (Join-Path $PSScriptRoot 'tools/verify_book.py') @bookArguments
if ($LASTEXITCODE -ne 0) { throw "Teaching references failed: $LASTEXITCODE" }
