param(
    [string]$OutputFile = 'reports/E08/query-measurements.json'
)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
. (Join-Path $projectRoot 'tools/java-env.ps1') | Out-Null

$classes = Join-Path $projectRoot 'target/classes'
$dependencyFile = Join-Path $projectRoot 'target/classpath.txt'
if (!(Test-Path -LiteralPath (Join-Path $classes 'factoryos/FactoryOS.class')) -or
    !(Test-Path -LiteralPath $dependencyFile)) {
    throw 'Build the current project and dependency classpath first; this experiment does not run Maven or modify target.'
}
if (!$env:FACTORYOS_TEST_JDBC_URL -or !$env:FACTORYOS_JDBC_USER -or !$env:FACTORYOS_JDBC_PASSWORD) {
    throw 'Load the explicit local teaching test database environment before running the experiment.'
}
$compileOutput = Join-Path $projectRoot '.tools/e08-experiment'
New-Item -ItemType Directory -Path $compileOutput -Force | Out-Null
$dependencies = (Get-Content -LiteralPath $dependencyFile -Raw).Trim()
$compileClasspath = $classes + [IO.Path]::PathSeparator + $dependencies
$source = Join-Path $PSScriptRoot 'HistoryQueryExperiment.java'
& javac --release 21 -encoding UTF-8 -Xlint:all -Werror -cp $compileClasspath -d $compileOutput $source
if ($LASTEXITCODE -ne 0) { throw 'The history experiment failed strict Java 21 compilation.' }

$report = if ([IO.Path]::IsPathRooted($OutputFile)) { $OutputFile } else { Join-Path $projectRoot $OutputFile }
if (Test-Path -LiteralPath $report) {
    throw 'The output already exists. Choose a new -OutputFile to preserve the earlier real evidence.'
}
$runtimeClasspath = $compileOutput + [IO.Path]::PathSeparator + $compileClasspath
& java -cp $runtimeClasspath factoryos.experiments.history.HistoryQueryExperiment $report
if ($LASTEXITCODE -ne 0) { throw 'The isolated history experiment failed; inspect its retained JSON evidence.' }
