param([Parameter(Mandatory = $true)][string]$BackupDirectory)
. (Join-Path $PSScriptRoot 'governance-common.ps1')
Protect-GovernanceDirectory
$directory = Assert-OwnedPath $BackupDirectory (Join-Path $script:GovernanceDirectory 'backups')
$manifestPath = Assert-OwnedPath (Join-Path $directory 'manifest.json')
if (!(Test-Path -LiteralPath $manifestPath)) { throw 'A completed owned backup manifest is required.' }
$manifest = Get-Content -Raw -LiteralPath $manifestPath | ConvertFrom-Json
if ($manifest.ownership -ne 'factoryos-governance-backup-v1' -or $manifest.schema -ne 'factoryos_teaching_test' `
        -or $manifest.dump_file -ne 'database.sql' -or $manifest.before_file -ne 'source-before.json' `
        -or $manifest.after_file -ne 'source-after.json') {
    throw 'Restore accepts only an owned exact-test-schema backup with fixed artifact names.'
}
foreach ($kind in @('dump', 'before', 'after')) {
    $file = Assert-OwnedPath (Join-Path $directory $manifest.($kind + '_file'))
    if (!(Test-Path -LiteralPath $file)) { throw 'A backup artifact is missing.' }
    $expected = $manifest.($kind + '_sha256')
    $actual = (Get-FileHash -LiteralPath $file -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($expected -notmatch '^[a-f0-9]{64}$' -or $actual -ne $expected) {
        throw 'Backup artifact SHA-256 does not match its manifest; restore refused.'
    }
}
$before = Get-Content -Raw -LiteralPath (Join-Path $directory 'source-before.json') | ConvertFrom-Json
$after = Get-Content -Raw -LiteralPath (Join-Path $directory 'source-after.json') | ConvertFrom-Json
if ($before.schema -ne 'factoryos_teaching_test' -or $after.schema -ne 'factoryos_teaching_test' `
        -or ($before.tables.name -join ',') -ne ($script:GovernanceTables -join ',')) {
    throw 'Canonical source snapshots must contain exactly the six owned test-schema tables.'
}
Assert-SameSnapshots $before $after
$dumpPath = Assert-OwnedPath (Join-Path $directory 'database.sql')
$dump = [IO.File]::ReadAllText($dumpPath, [Text.UTF8Encoding]::new($false))
if ($dump -match '(?im)^\s*(?:USE\s|(?:CREATE|DROP)\s+(?:DATABASE|SCHEMA)\b)' `
        -or $dump -match '(?im)^\s*(?:CREATE\s+TABLE|INSERT\s+INTO|ALTER\s+TABLE)\s+`[^`]+`\s*\.') {
    throw 'Backup contains cross-schema directives; restore refused.'
}
$schema = 'factoryos_restore_test'
$exists = (Invoke-RootSql "SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='$schema';").Trim()
if ($exists -ne '0') {
    throw 'factoryos_restore_test already exists; it has been preserved. This restore never drops or overwrites a schema.'
}
$accountsPath = Join-Path $script:GovernanceDirectory 'restore-accounts.json'
if (Test-Path -LiteralPath $accountsPath) {
    throw 'Restore ownership metadata already exists; inspect the earlier attempt, do not regenerate credentials.'
}
$configuration = [ordered]@{
    ownership = 'factoryos-governance-v1'; schema = $schema; host = '127.0.0.1'; port = 13306
    accounts = [ordered]@{
        runtime = (New-OwnedAccount 'fos_restorer_')
        migration = (New-OwnedAccount 'fos_restorem_')
    }
}
Write-NewOwnedText $accountsPath (($configuration | ConvertTo-Json -Depth 5) + "`n")
Write-AccountFiles 'restore-runtime' $configuration.accounts.runtime $schema
Write-AccountFiles 'restore-migration' $configuration.accounts.migration $schema -Migration
$statements = @("CREATE DATABASE $schema CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;")
foreach ($role in @('runtime', 'migration')) {
    $account = $configuration.accounts.$role
    $count = (Invoke-RootSql "SELECT COUNT(*) FROM mysql.user WHERE User='$($account.user)';").Trim()
    if ($count -ne '0') { throw 'Generated restore account exists; refusing to modify any existing account.' }
    $statements += "CREATE USER '$($account.user)'@'127.0.0.1' IDENTIFIED BY '$($account.password)';"
}
$statements += "GRANT CREATE,ALTER,INDEX,REFERENCES,SELECT,INSERT,UPDATE,DELETE ON $schema.* TO '$($configuration.accounts.migration.user)'@'127.0.0.1';"
Invoke-RootSql ($statements -join "`n") | Out-Null
# 导入只用新恢复库的账号；root只负责建库与授予明确范围的权限。
$programs = Get-ClientPrograms
$restoreClient = Join-Path $script:GovernanceDirectory 'restore-migration-client.cnf'
Invoke-PrivateClient $programs.mysql $restoreClient @('--default-character-set=utf8mb4', ('--database=' + $schema)) -InputFile $dumpPath | Out-Null
Assert-KnownSchema $schema
Invoke-RootSql (Get-RuntimeGrants $schema $configuration.accounts.runtime.user) | Out-Null
$previousEnvironment = @{}
foreach ($name in @('FACTORYOS_JDBC_URL', 'FACTORYOS_JDBC_USER', 'FACTORYOS_JDBC_PASSWORD')) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
    Set-SnapshotEnvironment $configuration 'runtime'
    $restoredPath = Join-Path $directory 'restored.json'
    $restored = Invoke-Snapshot $restoredPath
    Assert-SameSnapshots $before $restored
    $result = [ordered]@{
        ownership = 'factoryos-governance-restore-v1'; source_schema = 'factoryos_teaching_test'
        restored_schema = $schema; restored_utc = [DateTime]::UtcNow.ToString('o')
        server_version = $restored.serverVersion; dump_sha256 = $manifest.dump_sha256
        source_snapshot_sha256 = $manifest.before_sha256
        restored_snapshot_sha256 = (Get-FileHash -LiteralPath $restoredPath -Algorithm SHA256).Hash.ToLowerInvariant()
        tables = @($restored.tables | ForEach-Object { [ordered]@{ name = $_.name; rows = $_.rowCount; sha256 = $_.sha256 } })
        validation = 'all six tables: columns, primary key, auto increment and every value equal'
    }
    Write-NewOwnedText (Join-Path $directory 'restore-manifest.json') (($result | ConvertTo-Json -Depth 6) + "`n")
    Write-Output ('RESTORE_OK schema=' + $schema + ' tables=6 canonical=equal directory=' + $directory)
} finally {
    foreach ($name in $previousEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
}
