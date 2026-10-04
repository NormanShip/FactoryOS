param([ValidateRange(1, 65535)][int]$Port = 8080, [switch]$Boot)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
Push-Location $PSScriptRoot
try {
    & ./mvnw.cmd -q compile dependency:build-classpath '-Dmdep.outputFile=target/classpath.txt'
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    $classPath = "target/classes;$((Get-Content target/classpath.txt -Raw).Trim())"
    if ($Boot) {
        & java -cp $classPath factoryos.web.FactoryWeb "--server.port=$Port"
    } else {
        & java -cp $classPath factoryos.http.ServletServer "$Port"
    }
    exit $LASTEXITCODE
} finally { Pop-Location }
