Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$localJdk = Join-Path $projectRoot '.tools/jdk21'
if ((Test-Path -LiteralPath $localJdk) -and
    !(Test-Path -LiteralPath (Join-Path $localJdk 'bin/javac.exe'))) {
    $candidate = Get-ChildItem -LiteralPath $localJdk -Directory | Where-Object {
        Test-Path -LiteralPath (Join-Path $_.FullName 'bin/javac.exe')
    } | Select-Object -First 1
    if ($candidate) { $localJdk = $candidate.FullName }
}
if (Test-Path -LiteralPath (Join-Path $localJdk 'bin/javac.exe')) {
    $env:JAVA_HOME = $localJdk
    $env:PATH = (Join-Path $localJdk 'bin') + [IO.Path]::PathSeparator + $env:PATH
}
& javac --version
if ($LASTEXITCODE -ne 0) { throw 'A JDK 21 is required. Set JAVA_HOME and PATH for this session.' }
$localMavenHome = Join-Path $projectRoot '.tools/maven-user'
if (-not $env:MAVEN_USER_HOME -and (Test-Path -LiteralPath $localMavenHome)) {
    $env:MAVEN_USER_HOME = $localMavenHome
}
