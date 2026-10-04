Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$root = $PSScriptRoot
$build = Join-Path ([System.IO.Path]::GetTempPath()) ('factoryos-style-' + [guid]::NewGuid())
$classes = Join-Path $build 'classes'
$sources = @(
    (Join-Path $root 'src/factoryos/example/Inventory.java'),
    (Join-Path $root 'src/factoryos/example/InsufficientStockException.java'),
    (Join-Path $root 'src/factoryos/example/InventoryDemo.java'),
    (Join-Path $root 'test/factoryos/example/InventoryTest.java')
)

try {
    New-Item -ItemType Directory -Path $classes -Force | Out-Null
    & javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d $classes @sources
    if ($LASTEXITCODE -ne 0) { throw "Compilation failed: exit $LASTEXITCODE" }

    & java -cp $classes factoryos.example.InventoryTest
    if ($LASTEXITCODE -ne 0) { throw "Tests failed: exit $LASTEXITCODE" }

    $actualLines = @(& java -cp $classes factoryos.example.InventoryDemo)
    if ($LASTEXITCODE -ne 0) { throw "Demo failed: exit $LASTEXITCODE" }
    $actual = ($actualLines -join "`n") + "`n"
    $expectedPath = Join-Path $root 'expected-output.txt'
    $expected = [System.IO.File]::ReadAllText($expectedPath).Replace("`r`n", "`n")
    if ($actual -cne $expected) { throw 'Golden output mismatch' }
    $actualLines | Write-Output
    Write-Output 'PASS golden output'
}
finally {
    if (Test-Path -LiteralPath $build) {
        Remove-Item -LiteralPath $build -Recurse -Force
    }
}
