param([string]$OutputDirectory)
. (Join-Path $PSScriptRoot 'governance-common.ps1')
Protect-GovernanceDirectory
$configuration = Get-OwnedAccounts
Assert-KnownSchema 'factoryos_teaching_test'
if (!$OutputDirectory) {
    $name = 'e10-' + [DateTime]::UtcNow.ToString('yyyyMMddTHHmmssZ') + '-' + [Guid]::NewGuid().ToString('N')
    $OutputDirectory = Join-Path $script:GovernanceDirectory ('backups/' + $name)
}
$directory = Assert-OwnedPath $OutputDirectory (Join-Path $script:GovernanceDirectory 'backups')
if (Test-Path -LiteralPath $directory) { throw 'Backup output already exists; backups are never overwritten.' }
New-Item -ItemType Directory -Path $directory | Out-Null
$previousEnvironment = @{}
foreach ($name in @('FACTORYOS_JDBC_URL', 'FACTORYOS_JDBC_USER', 'FACTORYOS_JDBC_PASSWORD')) {
    $previousEnvironment[$name] = [Environment]::GetEnvironmentVariable($name, 'Process')
}
try {
    Set-SnapshotEnvironment $configuration 'backup'
    $beforePath = Join-Path $directory 'source-before.json'
    $before = Invoke-Snapshot $beforePath
    $dumpPath = Join-Path $directory 'database.sql'
    $programs = Get-ClientPrograms
    $backupClient = Join-Path $script:GovernanceDirectory 'backup-client.cnf'
    $arguments = @('--single-transaction', '--no-tablespaces', '--set-gtid-purged=OFF',
        '--skip-lock-tables', '--skip-add-locks', '--skip-add-drop-table', '--skip-triggers',
        '--skip-routines', '--skip-events', '--default-character-set=utf8mb4',
        ('--result-file=' + $dumpPath), 'factoryos_teaching_test')
    Invoke-PrivateClient $programs.dump $backupClient $arguments | Out-Null
    if (!(Test-Path -LiteralPath $dumpPath) -or (Get-Item -LiteralPath $dumpPath).Length -eq 0) {
        throw 'mysqldump did not produce a nonempty backup.'
    }
    $dump = [IO.File]::ReadAllText($dumpPath, [Text.UTF8Encoding]::new($false))
    if ($dump -match '(?im)^\s*(?:USE\s|(?:CREATE|DROP)\s+(?:DATABASE|SCHEMA)\b)' `
            -or $dump -match '(?im)^\s*(?:CREATE\s+TABLE|INSERT\s+INTO|ALTER\s+TABLE)\s+`[^`]+`\s*\.') {
        throw 'Backup contains cross-schema directives; it cannot be restored by this tool.'
    }
    Assert-KnownSchema 'factoryos_teaching_test'
    $afterPath = Join-Path $directory 'source-after.json'
    $after = Invoke-Snapshot $afterPath
    Assert-SameSnapshots $before $after
    $clientVersion = (& $programs.dump --no-defaults --version | Out-String).Trim()
    if ($LASTEXITCODE -ne 0) { throw 'Cannot record the actual mysqldump client version.' }
    $manifest = [ordered]@{
        ownership = 'factoryos-governance-backup-v1'; schema = 'factoryos_teaching_test'
        created_utc = [DateTime]::UtcNow.ToString('o'); server_version = $before.serverVersion
        client_version = $clientVersion; dump_file = 'database.sql'
        dump_sha256 = (Get-FileHash -LiteralPath $dumpPath -Algorithm SHA256).Hash.ToLowerInvariant()
        before_file = 'source-before.json'
        before_sha256 = (Get-FileHash -LiteralPath $beforePath -Algorithm SHA256).Hash.ToLowerInvariant()
        after_file = 'source-after.json'
        after_sha256 = (Get-FileHash -LiteralPath $afterPath -Algorithm SHA256).Hash.ToLowerInvariant()
        tables = @($before.tables | ForEach-Object { [ordered]@{ name = $_.name; rows = $_.rowCount; sha256 = $_.sha256 } })
        fault_boundary = 'quiescent owned schema; not online DDL or point-in-time recovery'
    }
    Write-NewOwnedText (Join-Path $directory 'manifest.json') (($manifest | ConvertTo-Json -Depth 6) + "`n")
    Write-Output ('BACKUP_OK directory=' + $directory + ' tables=6 dump_sha256=' + $manifest.dump_sha256)
} finally {
    foreach ($name in $previousEnvironment.Keys) {
        [Environment]::SetEnvironmentVariable($name, $previousEnvironment[$name], 'Process')
    }
}
