param([switch]$ReuseExisting)
. (Join-Path $PSScriptRoot 'governance-common.ps1')
Protect-GovernanceDirectory
$accountsPath = Join-Path $script:GovernanceDirectory 'accounts.json'
$schema = 'factoryos_teaching_test'
Assert-KnownSchema $schema
if (Test-Path -LiteralPath $accountsPath) {
    if (!$ReuseExisting) { throw 'Owned credentials already exist; use -ReuseExisting to reuse them without regeneration.' }
    $existing = Get-OwnedAccounts
    foreach ($role in @('runtime', 'migration', 'backup')) {
        foreach ($extension in @('-client.cnf', '-env.ps1')) {
            if (!(Test-Path -LiteralPath (Join-Path $script:GovernanceDirectory ($role + $extension)))) {
                throw 'Existing credential set is incomplete; inspect private ownership metadata, do not regenerate passwords.'
            }
        }
        $name = $existing.accounts.$role.user
        $count = (Invoke-RootSql "SELECT COUNT(*) FROM mysql.user WHERE User='$name' AND Host='127.0.0.1';").Trim()
        if ($count -ne '1') { throw 'An owned account is missing; initialization does not silently replace credentials.' }
    }
    Write-Output 'REUSED owned governance accounts for factoryos_teaching_test; credentials were not changed.'
    exit 0
}
$configuration = [ordered]@{
    ownership = 'factoryos-governance-v1'; schema = $schema; host = '127.0.0.1'; port = 13306
    accounts = [ordered]@{
        runtime = (New-OwnedAccount 'fos_runtime_')
        migration = (New-OwnedAccount 'fos_migration_')
        backup = (New-OwnedAccount 'fos_backup_')
    }
}
# 私有元数据先保存，DDL故障后仍能准确识别本次账号；不重设未知账号的口令。
Write-NewOwnedText $accountsPath (($configuration | ConvertTo-Json -Depth 5) + "`n")
Write-AccountFiles 'runtime' $configuration.accounts.runtime $schema
Write-AccountFiles 'migration' $configuration.accounts.migration $schema -Migration
Write-AccountFiles 'backup' $configuration.accounts.backup $schema
$statements = @()
foreach ($role in @('runtime', 'migration', 'backup')) {
    $account = $configuration.accounts.$role
    $count = (Invoke-RootSql "SELECT COUNT(*) FROM mysql.user WHERE User='$($account.user)';").Trim()
    if ($count -ne '0') { throw 'Generated account identity already exists; refusing to change any existing account.' }
    $statements += "CREATE USER '$($account.user)'@'127.0.0.1' IDENTIFIED BY '$($account.password)';"
}
$statements += Get-RuntimeGrants $schema $configuration.accounts.runtime.user
$statements += "GRANT CREATE,ALTER,INDEX,REFERENCES,SELECT,INSERT,UPDATE,DELETE ON $schema.* TO '$($configuration.accounts.migration.user)'@'127.0.0.1';"
$statements += "GRANT SELECT ON $schema.* TO '$($configuration.accounts.backup.user)'@'127.0.0.1';"
Invoke-RootSql ($statements -join "`n") | Out-Null
Write-Output 'CREATED loopback-only runtime, migration and backup accounts for factoryos_teaching_test.'
Write-Output 'Private files: .tools/governance/runtime-env.ps1, migration-env.ps1 and backup-client.cnf.'
