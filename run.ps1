param([string]$InputFile, [string]$StateFile, [switch]$MySql, [switch]$ReliableMySql)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
Push-Location $PSScriptRoot
try {
    & ./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $classPath = "target/classes;$((Get-Content target/classpath.txt -Raw).Trim())"
    $factoryArgs = @()
    if (([int][bool]$StateFile + [int][bool]$MySql + [int][bool]$ReliableMySql) -gt 1) {
        throw 'Choose StateFile, MySql or ReliableMySql.'
    }
    if ($StateFile) { $factoryArgs = @('--file', $StateFile) }
    if ($MySql) { $factoryArgs = @('--mysql') }
    if ($ReliableMySql) { $factoryArgs = @('--requests-mysql') }
    if ($InputFile) {
        Get-Content -LiteralPath $InputFile -Encoding UTF8 | & java -cp $classPath factoryos.FactoryOS @factoryArgs
    } else {
        & java -cp $classPath factoryos.FactoryOS @factoryArgs
    }
    exit $LASTEXITCODE
} finally { Pop-Location }
