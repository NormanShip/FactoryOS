param([string]$InputFile, [string]$StateFile, [switch]$MySql)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
Push-Location $PSScriptRoot
try {
    & ./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $classPath = "target/classes;$((Get-Content target/classpath.txt -Raw).Trim())"
    $factoryArgs = @()
    if ($StateFile -and $MySql) { throw 'Choose StateFile or MySql.' }
    if ($StateFile) { $factoryArgs = @('--file', $StateFile) }
    if ($MySql) { $factoryArgs = @('--mysql') }
    if ($InputFile) {
        Get-Content -LiteralPath $InputFile -Encoding UTF8 | & java -cp $classPath factoryos.FactoryOS @factoryArgs
    } else {
        & java -cp $classPath factoryos.FactoryOS @factoryArgs
    }
    exit $LASTEXITCODE
} finally { Pop-Location }
