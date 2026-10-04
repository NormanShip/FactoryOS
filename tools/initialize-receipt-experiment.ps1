param([switch]$ReuseExisting)
. (Join-Path $PSScriptRoot 'governance-common.ps1')
Protect-GovernanceDirectory
Assert-KnownSchema 'factoryos_teaching_test'
$metadataPath = Join-Path $script:GovernanceDirectory 'receipt-experiment-accounts.json'
$environmentPath = Join-Path $script:GovernanceDirectory 'receipt-env.ps1'
if (Test-Path -LiteralPath $metadataPath) {
    if (!$ReuseExisting) { throw 'Experiment identity exists; use -ReuseExisting without rotating credentials.' }
    $configuration = Get-Content -Raw -LiteralPath $metadataPath | ConvertFrom-Json
    if ($configuration.ownership -ne 'factoryos-receipt-experiment-v1' -or $configuration.schema -ne 'factoryos_teaching_test' -or
            $configuration.account.user -notmatch '^fos_receipt_[a-f0-9]{12}$' -or !(Test-Path -LiteralPath $environmentPath)) {
        throw 'Existing private receipt identity is not the owned complete configuration.'
    }
    Write-Output 'REUSED independent receipt-only identity; credentials preserved'
    exit 0
}
if (Test-Path -LiteralPath $environmentPath) { throw 'Private environment already exists; it will not be overwritten.' }
$account = New-OwnedAccount 'fos_receipt_'
$count = (Invoke-RootSql "SELECT COUNT(*) FROM mysql.user WHERE User='$($account.user)';").Trim()
if ($count -ne '0') { throw 'Generated identity already exists; refusing to change another account.' }
$configuration = [ordered]@{
    ownership = 'factoryos-receipt-experiment-v1'; schema = 'factoryos_teaching_test'
    account = $account; token = (New-PrivateSecret)
}
Write-NewOwnedText $metadataPath (($configuration | ConvertTo-Json -Depth 5) + "`n")
Invoke-RootSql @"
CREATE USER '$($account.user)'@'127.0.0.1' IDENTIFIED BY '$($account.password)';
GRANT SELECT,INSERT ON factoryos_teaching_test.production_completion_receipt TO '$($account.user)'@'127.0.0.1';
GRANT SELECT ON factoryos_teaching_test.flyway_schema_history TO '$($account.user)'@'127.0.0.1';
"@ | Out-Null
$url = 'jdbc:mysql://127.0.0.1:13306/factoryos_teaching_test?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC'
Write-NewOwnedText $environmentPath @"
`$env:FACTORYOS_RECEIPT_JDBC_URL = '$url'
`$env:FACTORYOS_RECEIPT_JDBC_USER = '$($account.user)'
`$env:FACTORYOS_RECEIPT_JDBC_PASSWORD = '$($account.password)'
`$env:FACTORYOS_RECEIPT_TOKEN = '$($configuration.token)'
"@
Write-Output 'CREATED loopback-only independent receipt SELECT/INSERT and Flyway SELECT identity; private token, no global/schema-wide grants'
