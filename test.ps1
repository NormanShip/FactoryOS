Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
$classes = Join-Path $PSScriptRoot 'out/classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src') -Filter '*.java' -Recurse |
    ForEach-Object { $_.FullName })
& javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw "Compilation failed: $LASTEXITCODE" }
& python (Join-Path $PSScriptRoot 'tools/verify_cli.py') --classes $classes
if ($LASTEXITCODE -ne 0) { throw "CLI contract failed: $LASTEXITCODE" }
