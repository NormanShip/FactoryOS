param([string]$InputFile)
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'tools/java-env.ps1') | Out-Null
$classes = Join-Path $PSScriptRoot 'out/classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources = @(Get-ChildItem -LiteralPath (Join-Path $PSScriptRoot 'src/main/java') -Filter '*.java' -Recurse |
    ForEach-Object { $_.FullName })
& javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
if ($LASTEXITCODE -ne 0) { throw "Compilation failed: $LASTEXITCODE" }
if ($InputFile) {
    Get-Content -LiteralPath $InputFile -Encoding UTF8 | & java -cp $classes factoryos.FactoryOS
} else {
    & java -cp $classes factoryos.FactoryOS
}
exit $LASTEXITCODE
