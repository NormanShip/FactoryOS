param([Parameter(Mandatory = $true)][string]$BackupDirectory)
. (Join-Path $PSScriptRoot 'governance-common.ps1')
. (Join-Path $script:GovernanceDirectory 'restore-runtime-env.ps1')
$env:FACTORYOS_JDBC_URL = $env:FACTORYOS_RUNTIME_JDBC_URL
$env:FACTORYOS_JDBC_USER = $env:FACTORYOS_RUNTIME_JDBC_USER
$env:FACTORYOS_JDBC_PASSWORD = $env:FACTORYOS_RUNTIME_JDBC_PASSWORD
$identifier = [Guid]::NewGuid().ToString('N')
$before = Invoke-Snapshot (Join-Path $script:GovernanceDirectory ($identifier + '-guard-before.json'))
$message = (& pwsh -NoProfile -File (Join-Path $PSScriptRoot 'restore-governance.ps1') -BackupDirectory $BackupDirectory 2>&1 | Out-String)
if ($LASTEXITCODE -eq 0 -or $message -notmatch 'already exists; it has been preserved') {
    throw 'Existing-schema restore must refuse explicitly.'
}
$after = Invoke-Snapshot (Join-Path $script:GovernanceDirectory ($identifier + '-guard-after.json'))
Assert-SameSnapshots $before $after
Write-Output 'PASS actual existing-schema refusal; all six restored tables preserved exactly'
