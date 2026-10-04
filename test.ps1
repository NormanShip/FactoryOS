param([string]$PendingStage)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
Push-Location $PSScriptRoot
try {
    & (Join-Path $PSScriptRoot 'mvnw.cmd') -B verify
    if ($LASTEXITCODE -ne 0) { throw "Maven verify failed: $LASTEXITCODE" }
} finally {
    Pop-Location
}
$classes = Join-Path $PSScriptRoot 'target/classes'
& python (Join-Path $PSScriptRoot 'tools/verify_cli.py') --classes $classes
if ($LASTEXITCODE -ne 0) { throw "CLI contract failed: $LASTEXITCODE" }
$bookArguments = @()
if ($PendingStage) { $bookArguments = @('--pending', $PendingStage) }
& python (Join-Path $PSScriptRoot 'tools/verify_book.py') @bookArguments
if ($LASTEXITCODE -ne 0) { throw "Teaching references failed: $LASTEXITCODE" }
