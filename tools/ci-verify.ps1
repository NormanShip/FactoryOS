param(
    [switch] $MySql,
    [switch] $Distributed,
    [ValidatePattern('^E(0[0-9]|1[0-2])$')] [string] $PendingStage
)
$ErrorActionPreference = 'Stop'
if ($Distributed -and -not $MySql) { throw '-Distributed requires -MySql and explicit isolated experiment credentials' }
$projectDirectory = Split-Path -Parent $PSScriptRoot
Push-Location -LiteralPath $projectDirectory
try {
    . ./tools/java-env.ps1 | Out-Null
    $arguments = @('-B', 'verify')
    if ($MySql) { $arguments = @('-B', '-Pmysql', 'verify') }
    if ($IsWindows) { & ./mvnw.cmd @arguments } else { & bash ./mvnw @arguments }
    if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed' }
    if ($Distributed) {
        $classpathArguments = @('-B', 'dependency:build-classpath', '-Dmdep.outputFile=target/classpath.txt')
        if ($IsWindows) { & ./mvnw.cmd @classpathArguments } else { & bash ./mvnw @classpathArguments }
        if ($LASTEXITCODE -ne 0) { throw 'Experiment dependency classpath failed' }
        & python tools/verify_distributed.py --report-dir target/distributed-evidence
        if ($LASTEXITCODE -ne 0) { throw 'Isolated distributed experiment failed' }
    }
    & python tools/verify_architecture.py --report target/architecture.json
    if ($LASTEXITCODE -ne 0) { throw 'Architecture boundaries failed' }
    & python tools/verify_architecture_mutation.py
    if ($LASTEXITCODE -ne 0) { throw 'Architecture mutation check failed' }
    & python tools/verify_cli.py --jar target/factoryos-0.1.0.jar --workflow
    if ($LASTEXITCODE -ne 0) { throw 'CLI contract failed' }
    $bookArguments = @('tools/verify_book.py')
    if ($PendingStage) { $bookArguments += @('--pending', $PendingStage) }
    & python @bookArguments
    if ($LASTEXITCODE -ne 0) { throw 'Publication references failed' }
    if (-not $PendingStage) {
        & python tools/verify_releases.py
        if ($LASTEXITCODE -ne 0) { throw 'Release tag verification failed' }
    }
    & python -m unittest discover -s tools -p 'test_*.py'
    if ($LASTEXITCODE -ne 0) { throw 'Verification tool tests failed' }
    Write-Output 'PASS local CI entry: build, tests, architecture, CLI, publication references and tool tests'
    if (-not $MySql) { Write-Output 'NOT_RUN MySQL integration profile; use -MySql with explicit test credentials' }
}
finally { Pop-Location }
