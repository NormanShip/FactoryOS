Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'
$script:GovernanceWorkspace = [IO.Path]::GetFullPath((Split-Path $PSScriptRoot -Parent))
$script:GovernanceDirectory = Join-Path $script:GovernanceWorkspace '.tools/governance'
$script:GovernanceTables = @('command_journal', 'flyway_schema_history', 'production_completion_receipt', 'production_outbox', 'request_audit', 'request_result')

function Assert-OwnedPath([string]$Path, [string]$Within = $script:GovernanceDirectory) {
    $absolute = [IO.Path]::GetFullPath($Path)
    $boundary = [IO.Path]::GetFullPath($Within).TrimEnd([IO.Path]::DirectorySeparatorChar)
    if (!$absolute.StartsWith($boundary + [IO.Path]::DirectorySeparatorChar, [StringComparison]::OrdinalIgnoreCase)) {
        throw 'Path must be a child of the explicitly owned governance directory.'
    }
    $cursor = $absolute
    while ($cursor -and $cursor.Length -ge $script:GovernanceWorkspace.Length) {
        if (Test-Path -LiteralPath $cursor) {
            $item = Get-Item -LiteralPath $cursor -Force
            if (($item.Attributes -band [IO.FileAttributes]::ReparsePoint) -ne 0) {
                throw 'Owned governance paths must not traverse a reparse point.'
            }
        }
        if ($cursor -eq $script:GovernanceWorkspace) { break }
        $cursor = Split-Path $cursor -Parent
    }
    return $absolute
}

function Protect-GovernanceDirectory {
    if ([Environment]::OSVersion.Platform -ne [PlatformID]::Win32NT -or $PSVersionTable.PSVersion.Major -lt 7) {
        throw 'These native MySQL governance scripts require PowerShell 7 (pwsh) on Windows.'
    }
    if (!(Test-Path -LiteralPath $script:GovernanceDirectory)) {
        New-Item -ItemType Directory -Path $script:GovernanceDirectory | Out-Null
    }
    Assert-OwnedPath (Join-Path $script:GovernanceDirectory 'ownership-check') | Out-Null
    $directory = [IO.DirectoryInfo]::new($script:GovernanceDirectory)
    $identity = [Security.Principal.WindowsIdentity]::GetCurrent().User
    # 只载入和修改DACL；不读取、重建或写回SACL、owner/group，不需要SeSecurityPrivilege。
    $permissions = [IO.FileSystemAclExtensions]::GetAccessControl($directory,
        [Security.AccessControl.AccessControlSections]::Access)
    $permissions.SetAccessRuleProtection($true, $false)
    foreach ($existing in $permissions.GetAccessRules($true, $false, [Security.Principal.SecurityIdentifier])) {
        $permissions.RemoveAccessRuleSpecific($existing)
    }
    $rule = [Security.AccessControl.FileSystemAccessRule]::new($identity,
        [Security.AccessControl.FileSystemRights]::FullControl,
        ([Security.AccessControl.InheritanceFlags]::ContainerInherit -bor [Security.AccessControl.InheritanceFlags]::ObjectInherit),
        [Security.AccessControl.PropagationFlags]::None, [Security.AccessControl.AccessControlType]::Allow)
    $permissions.AddAccessRule($rule)
    [IO.FileSystemAclExtensions]::SetAccessControl($directory, $permissions)
}

function Write-NewOwnedText([string]$Path, [string]$Text) {
    $absolute = Assert-OwnedPath $Path
    $parent = Split-Path $absolute -Parent
    if (!(Test-Path -LiteralPath $parent)) { New-Item -ItemType Directory -Path $parent | Out-Null }
    $stream = [IO.FileStream]::new($absolute, [IO.FileMode]::CreateNew, [IO.FileAccess]::Write, [IO.FileShare]::None)
    try {
        $writer = [IO.StreamWriter]::new($stream, [Text.UTF8Encoding]::new($false))
        try { $writer.Write($Text.Replace([string][char]13 + [char]10, [string][char]10)) }
        finally { $writer.Dispose() }
    } finally { $stream.Dispose() }
}

function New-PrivateSecret {
    $bytes = [byte[]]::new(32)
    $random = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $random.GetBytes($bytes) } finally { $random.Dispose() }
    return [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

function New-OwnedAccount([string]$Prefix) {
    return [pscustomobject]@{ user = ($Prefix + [Guid]::NewGuid().ToString('N').Substring(0, 12)); password = (New-PrivateSecret) }
}

function Get-ClientPrograms {
    $bin = Join-Path $script:GovernanceWorkspace '.tools/mysql-8.4.11-winx64/bin'
    $mysql = Join-Path $bin 'mysql.exe'
    $dump = Join-Path $bin 'mysqldump.exe'
    if (!(Test-Path -LiteralPath $mysql) -or !(Test-Path -LiteralPath $dump)) {
        throw 'The owned MySQL 8.4.11 portable clients are missing; see reports/runtime/SETUP.md.'
    }
    return @{ mysql = $mysql; dump = $dump }
}

function ConvertTo-NativeArgument([string]$Value) {
    if ($Value.IndexOf('"') -ge 0 -or $Value.IndexOf([char]13) -ge 0 -or $Value.IndexOf([char]10) -ge 0) {
        throw 'Native client arguments must not contain quotes or line breaks.'
    }
    return '"' + $Value + '"'
}

function Invoke-PrivateClient([string]$Program, [string]$Configuration, [string[]]$Arguments,
        [string]$Sql = '', [string]$InputFile = '', [int]$TimeoutSeconds = 60) {
    if (!(Test-Path -LiteralPath $Configuration)) { throw 'Private client configuration is missing.' }
    $operation = Join-Path $script:GovernanceDirectory ('operation-' + [Guid]::NewGuid().ToString('N'))
    $stdin = $InputFile
    $ownedInput = $false
    if (!$stdin) {
        $stdin = $operation + '.sql'
        Write-NewOwnedText $stdin $Sql
        $ownedInput = $true
    }
    $stdout = Assert-OwnedPath ($operation + '.stdout')
    $stderr = Assert-OwnedPath ($operation + '.stderr')
    $allArguments = @('--defaults-extra-file=' + [IO.Path]::GetFullPath($Configuration)) + $Arguments
    $argumentLine = ($allArguments | ForEach-Object { ConvertTo-NativeArgument $_ }) -join ' '
    $process = $null
    try {
        $process = Start-Process -FilePath $Program -ArgumentList $argumentLine -WindowStyle Hidden -PassThru `
            -RedirectStandardInput $stdin -RedirectStandardOutput $stdout -RedirectStandardError $stderr
        if (!$process.WaitForExit($TimeoutSeconds * 1000)) {
            $process.Kill()
            throw "MySQL client exceeded the bounded timeout; inspect private file $stderr."
        }
        if ($process.ExitCode -ne 0) {
            throw "MySQL client failed with exit code $($process.ExitCode); inspect private file $stderr."
        }
        return [IO.File]::ReadAllText($stdout, [Text.UTF8Encoding]::new($false))
    } finally {
        if ($process) { $process.Dispose() }
        if ($ownedInput -and (Test-Path -LiteralPath $stdin)) {
            $checked = Assert-OwnedPath $stdin
            Remove-Item -LiteralPath $checked
        }
    }
}

function Invoke-RootSql([string]$Sql) {
    $programs = Get-ClientPrograms
    $rootClient = Join-Path $script:GovernanceWorkspace '.tools/mysql-runtime/root-client.cnf'
    return Invoke-PrivateClient $programs.mysql $rootClient @('--batch', '--raw', '--skip-column-names', '--default-character-set=utf8mb4') $Sql
}

function Assert-KnownSchema([string]$Schema) {
    if ($Schema -notin @('factoryos_teaching_test', 'factoryos_restore_test')) {
        throw 'Only factoryos_teaching_test and factoryos_restore_test are authorized.'
    }
    $sql = "SELECT TABLE_NAME,TABLE_TYPE FROM information_schema.TABLES WHERE TABLE_SCHEMA='$Schema' ORDER BY TABLE_NAME;"
    $rows = (Invoke-RootSql $sql).Trim() -split '\r?\n'
    $names = @()
    foreach ($row in $rows) {
        $parts = $row -split "`t"
        if ($parts.Length -ne 2 -or $parts[1] -ne 'BASE TABLE') { throw 'Backup refuses unknown table/view types.' }
        $names += $parts[0]
    }
    if (($names -join ',') -ne ($script:GovernanceTables -join ',')) {
        throw 'Schema must contain exactly the six current FactoryOS tables.'
    }
    $counts = Invoke-RootSql "SELECT 'triggers',COUNT(*) FROM information_schema.TRIGGERS WHERE TRIGGER_SCHEMA='$Schema' UNION ALL SELECT 'views',COUNT(*) FROM information_schema.VIEWS WHERE TABLE_SCHEMA='$Schema' UNION ALL SELECT 'routines',COUNT(*) FROM information_schema.ROUTINES WHERE ROUTINE_SCHEMA='$Schema' UNION ALL SELECT 'events',COUNT(*) FROM information_schema.EVENTS WHERE EVENT_SCHEMA='$Schema';"
    foreach ($row in $counts.Trim() -split '\r?\n') {
        $parts = $row -split "`t"
        if ($parts.Length -ne 2 -or $parts[1] -ne '0') {
            throw 'Backup refuses triggers, views, routines or events; skip-triggers is unsafe for this schema.'
        }
    }
}

function Get-OwnedAccounts([string]$Path = (Join-Path $script:GovernanceDirectory 'accounts.json'), [string]$Schema = 'factoryos_teaching_test') {
    $absolute = Assert-OwnedPath $Path
    if (!(Test-Path -LiteralPath $absolute)) { throw 'Run initialize-governance.ps1 before using governance credentials.' }
    $configuration = Get-Content -Raw -LiteralPath $absolute | ConvertFrom-Json
    if ($configuration.ownership -ne 'factoryos-governance-v1' -or $configuration.schema -ne $Schema `
            -or $configuration.host -ne '127.0.0.1' -or $configuration.port -ne 13306) {
        throw 'Credential metadata does not identify the explicitly owned teaching scope.'
    }
    foreach ($role in @('runtime', 'migration', 'backup')) {
        if ($role -eq 'backup' -and $Schema -eq 'factoryos_restore_test') { continue }
        $account = $configuration.accounts.$role
        if ($account.user -notmatch '^fos_[a-z]+_[a-f0-9]{12}$' -or $account.password -notmatch '^[A-Za-z0-9_-]{43}$') {
            throw 'Owned account metadata is malformed.'
        }
    }
    return $configuration
}

function Write-AccountFiles([string]$Prefix, [object]$Account, [string]$Schema, [switch]$Migration) {
    $cnf = "[client]`nhost=127.0.0.1`nport=13306`nprotocol=TCP`nuser=$($Account.user)`npassword=$($Account.password)`ndefault-character-set=utf8mb4`n"
    Write-NewOwnedText (Join-Path $script:GovernanceDirectory ($Prefix + '-client.cnf')) $cnf
    $environmentPrefix = if ($Migration) { 'FACTORYOS_MIGRATION_JDBC_' } elseif ($Prefix -in @('runtime', 'restore-runtime')) { 'FACTORYOS_RUNTIME_JDBC_' } else { 'FACTORYOS_JDBC_' }
    $url = "jdbc:mysql://127.0.0.1:13306/$Schema`?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC"
    $environment = @(
        ('$env:' + $environmentPrefix + "URL = '$url'"),
        ('$env:' + $environmentPrefix + "USER = '$($Account.user)'"),
        ('$env:' + $environmentPrefix + "PASSWORD = '$($Account.password)'")) -join "`n"
    Write-NewOwnedText (Join-Path $script:GovernanceDirectory ($Prefix + '-env.ps1')) ($environment + "`n")
}

function Get-RuntimeGrants([string]$Schema, [string]$User) {
    $identity = "'$User'@'127.0.0.1'"
    $statements = @()
    foreach ($table in @('command_journal', 'request_result', 'request_audit', 'production_completion_receipt')) {
        $statements += "GRANT SELECT,INSERT ON $Schema.$table TO $identity;"
    }
    $statements += "GRANT SELECT,INSERT ON $Schema.production_outbox TO $identity;"
    $statements += "GRANT UPDATE(delivered_at) ON $Schema.production_outbox TO $identity;"
    $statements += "GRANT SELECT ON $Schema.flyway_schema_history TO $identity;"
    return $statements -join "`n"
}

function Set-SnapshotEnvironment([object]$Configuration, [string]$Role) {
    $account = $Configuration.accounts.$Role
    $env:FACTORYOS_JDBC_URL = "jdbc:mysql://127.0.0.1:13306/$($Configuration.schema)?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectionTimeZone=UTC"
    $env:FACTORYOS_JDBC_USER = $account.user
    $env:FACTORYOS_JDBC_PASSWORD = $account.password
}

function Invoke-Snapshot([string]$OutputPath) {
    $output = Assert-OwnedPath $OutputPath
    $classes = Join-Path $script:GovernanceWorkspace 'target/classes'
    if (!(Test-Path -LiteralPath (Join-Path $classes 'factoryos/governance/DatabaseSnapshotCli.class'))) {
        throw 'Compile the current snapshot helper before backup; this tool does not run Maven.'
    }
    $classpathFile = Join-Path $script:GovernanceWorkspace 'target/classpath.txt'
    if (Test-Path -LiteralPath $classpathFile) {
        $resolvedDependencies = [IO.File]::ReadAllText($classpathFile).Trim()
        if (!$resolvedDependencies -or $resolvedDependencies.Contains("`n") -or $resolvedDependencies.Contains("`r")) {
            throw 'target/classpath.txt must contain one nonempty Maven-resolved classpath.'
        }
        foreach ($dependency in $resolvedDependencies.Split([IO.Path]::PathSeparator)) {
            if (!(Test-Path -LiteralPath $dependency -PathType Leaf)) {
                throw 'A dependency in target/classpath.txt is missing; resolve the current Maven classpath again.'
            }
        }
    } else {
        $dependencyDirectory = Join-Path $script:GovernanceWorkspace 'target/dependency'
        if (!(Test-Path -LiteralPath $dependencyDirectory -PathType Container) -or
                @(Get-ChildItem -LiteralPath $dependencyDirectory -Filter '*.jar' -File).Count -eq 0) {
            throw 'Resolve target/classpath.txt or copy target/dependency jars before snapshot; this is a build prerequisite.'
        }
        $resolvedDependencies = Join-Path $dependencyDirectory '*'
    }
    $classpath = $classes + [IO.Path]::PathSeparator + $resolvedDependencies
    $summary = & java '-Dfile.encoding=UTF-8' -cp $classpath factoryos.governance.DatabaseSnapshotCli $output
    if ($LASTEXITCODE -ne 0) { throw 'Canonical database snapshot failed.' }
    Write-Host ($summary -join [Environment]::NewLine)
    return Get-Content -Raw -LiteralPath $output | ConvertFrom-Json
}

function Assert-SameSnapshots([object]$Before, [object]$After) {
    if (($Before.tables.name -join ',') -ne ($After.tables.name -join ',')) { throw 'Restored table set differs.' }
    for ($index = 0; $index -lt $Before.tables.Count; $index++) {
        $left = $Before.tables[$index]
        $right = $After.tables[$index]
        if ($left.rowCount -ne $right.rowCount -or $left.sha256 -ne $right.sha256) {
            throw "Canonical table values differ: $($left.name)."
        }
    }
}
