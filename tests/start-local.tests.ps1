$ErrorActionPreference = 'Stop'
Set-StrictMode -Version Latest

$repositoryRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
. (Join-Path $repositoryRoot 'start-local.ps1')

function Assert-True {
    param([bool]$Condition, [string]$Message)
    if (-not $Condition) {
        throw "Launcher test failed: $Message"
    }
}

function New-CaseDirectory {
    param([string]$Root, [string]$Name)

    $caseRoot = Join-Path $Root $Name
    $databaseDirectory = Join-Path $caseRoot 'backend'
    $migrationPath = Join-Path $caseRoot 'migrations'
    $destinationRoot = Join-Path $caseRoot 'backups'
    New-Item -ItemType Directory -Path $databaseDirectory, $migrationPath | Out-Null
    Set-Content -LiteralPath (Join-Path $migrationPath 'V1__test.sql') -Value 'SELECT 1;' -Encoding ASCII
    Set-Content -LiteralPath (Join-Path $databaseDirectory 'finance_manager.mv.db') -Value "test-ledger-$Name" -Encoding UTF8

    return [pscustomobject]@{
        DatabaseDirectory = $databaseDirectory
        MigrationPath = $migrationPath
        DestinationRoot = $destinationRoot
        SchemaHashPath = Join-Path $caseRoot 'schema.sha256'
    }
}

function Invoke-Backup {
    param($Case)

    Backup-DatabaseBeforeSchemaChange `
        -DatabaseDirectory $Case.DatabaseDirectory `
        -DestinationRoot $Case.DestinationRoot `
        -SchemaHashPath $Case.SchemaHashPath `
        -MigrationPath $Case.MigrationPath
}

$testRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("finance-manager-launcher-" + [guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $testRoot | Out-Null

try {
    $firstShutdownToken = New-BackendShutdownToken
    $secondShutdownToken = New-BackendShutdownToken
    Assert-True ($firstShutdownToken.Length -ge 40 -and $firstShutdownToken -match '^[A-Za-z0-9_-]+$') `
        'launcher shutdown tokens must be high-entropy and header-safe'
    Assert-True ($firstShutdownToken -ne $secondShutdownToken) `
        'launcher shutdown tokens must be unique per process start'

    $ackDirectory = Join-Path $testRoot 'acknowledgements'
    New-Item -ItemType Directory -Path $ackDirectory | Out-Null
    $ackPath = Join-Path $ackDirectory 'backend-shutdown-test.ack'
    [System.IO.File]::WriteAllText($ackPath, $firstShutdownToken, [System.Text.Encoding]::ASCII)
    Assert-True (Test-BackendShutdownAcknowledgement `
            -AcknowledgementPath $ackPath `
            -ExpectedToken $firstShutdownToken) `
        'the launcher must accept an exact post-shutdown token acknowledgement'
    Assert-True (-not (Test-BackendShutdownAcknowledgement `
            -AcknowledgementPath $ackPath `
            -ExpectedToken $secondShutdownToken)) `
        'the launcher must reject a stale or forged shutdown acknowledgement'
    Remove-BackendShutdownAcknowledgement `
        -AcknowledgementPath $ackPath `
        -AllowedDirectory $ackDirectory
    Assert-True (-not (Test-Path -LiteralPath $ackPath)) `
        'a consumed shutdown acknowledgement must be removed'

    $currentProcess = Get-Process -Id $PID
    $currentStartMarker = $currentProcess.StartTime.ToFileTimeUtc()
    $verifiedCurrentProcess = Get-VerifiedProcessByIdentity `
        -TargetProcessId $PID `
        -ExpectedStartMarker $currentStartMarker `
        -Quiet
    Assert-True ($null -ne $verifiedCurrentProcess -and $verifiedCurrentProcess.Id -eq $PID) `
        'the launcher must recognize the process instance whose PID and start time both match'
    $reusedProcess = Get-VerifiedProcessByIdentity `
        -TargetProcessId $PID `
        -ExpectedStartMarker ($currentStartMarker + 1) `
        -Quiet
    Assert-True ($null -eq $reusedProcess) `
        'a reused PID with a different start time must never be treated as the owned backend'
    $exitedProcess = Get-VerifiedProcessByIdentity `
        -TargetProcessId ([int]::MaxValue) `
        -ExpectedStartMarker $currentStartMarker `
        -Quiet
    Assert-True ($null -eq $exitedProcess) `
        'an exited backend PID must resolve to no destructive cleanup target'

    if (-not [string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
        $javaPath = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (Test-Path -LiteralPath $javaPath -PathType Leaf) {
            $javaVersion = Invoke-VersionCommand -Path $javaPath -Arguments @('-version')
            Assert-True ((Get-JavaMajorVersion -VersionText $javaVersion) -eq 21) `
                'Java stderr version output must be captured under Windows PowerShell 5.1'
        }
    }

    $closed = New-CaseDirectory -Root $testRoot -Name 'closed'
    Invoke-Backup -Case $closed
    $backups = @(Get-ChildItem -LiteralPath $closed.DestinationRoot -Directory -Filter 'auto-before-schema-*')
    Assert-True ($backups.Count -eq 1) 'a closed database should create one published backup'
    $sourceHash = (Get-FileHash -LiteralPath (Join-Path $closed.DatabaseDirectory 'finance_manager.mv.db') -Algorithm SHA256).Hash
    $copyHash = (Get-FileHash -LiteralPath (Join-Path $backups[0].FullName 'finance_manager.mv.db') -Algorithm SHA256).Hash
    Assert-True ($sourceHash -eq $copyHash) 'the published database copy must match its source'
    $manifest = (Get-Content -LiteralPath (Join-Path $backups[0].FullName 'SHA256SUMS.txt') -Raw).Trim()
    Assert-True ($manifest -eq "$sourceHash  finance_manager.mv.db") 'the backup checksum manifest must match the database'

    $replacement = New-CaseDirectory -Root $testRoot -Name 'replacement'
    $replacementSchemaHash = Get-BackendSchemaHash -MigrationPath $replacement.MigrationPath
    $replacementMarker = Get-BackendSchemaMarker `
        -SchemaHash $replacementSchemaHash `
        -DatabaseDirectory $replacement.DatabaseDirectory
    Set-Content -LiteralPath $replacement.SchemaHashPath -Value $replacementMarker -Encoding ASCII
    Invoke-Backup -Case $replacement
    Assert-True (-not (Test-Path -LiteralPath $replacement.DestinationRoot)) `
        'an unchanged database instance with the current schema marker should skip backup'

    $replacementDatabase = Join-Path $replacement.DatabaseDirectory 'finance_manager.mv.db'
    $originalCreationTime = (Get-Item -LiteralPath $replacementDatabase).CreationTimeUtc
    $restoreStage = Join-Path $replacement.DatabaseDirectory 'restore-stage.mv.db'
    $beforeRestore = Join-Path $replacement.DatabaseDirectory 'before-restore.mv.db'
    Set-Content -LiteralPath $restoreStage -Value 'restored-ledger' -Encoding UTF8
    [System.IO.File]::SetCreationTimeUtc($restoreStage, $originalCreationTime)
    Move-Item -LiteralPath $replacementDatabase -Destination $beforeRestore
    Move-Item -LiteralPath $restoreStage -Destination $replacementDatabase
    [System.IO.File]::SetCreationTimeUtc($replacementDatabase, $originalCreationTime)
    Assert-True ((Get-Item -LiteralPath $replacementDatabase).CreationTimeUtc -eq $originalCreationTime) `
        'the replacement test must preserve creation metadata'
    $restoredMarker = Get-BackendSchemaMarker `
        -SchemaHash $replacementSchemaHash `
        -DatabaseDirectory $replacement.DatabaseDirectory
    Assert-True ($restoredMarker -ne $replacementMarker) `
        'a restored database file must have a different database-aware schema marker'
    Invoke-Backup -Case $replacement
    $replacementBackups = @(Get-ChildItem -LiteralPath $replacement.DestinationRoot -Directory -Filter 'auto-before-schema-*')
    Assert-True ($replacementBackups.Count -eq 1) `
        'a replaced database must be backed up even when migration sources are unchanged'

    $nested = New-CaseDirectory -Root $testRoot -Name 'nested-migration'
    $nestedSchemaHash = Get-BackendSchemaHash -MigrationPath $nested.MigrationPath
    $nestedMarker = Get-BackendSchemaMarker `
        -SchemaHash $nestedSchemaHash `
        -DatabaseDirectory $nested.DatabaseDirectory
    Set-Content -LiteralPath $nested.SchemaHashPath -Value $nestedMarker -Encoding ASCII
    $nestedDirectory = Join-Path $nested.MigrationPath 'future'
    New-Item -ItemType Directory -Path $nestedDirectory | Out-Null
    Set-Content -LiteralPath (Join-Path $nestedDirectory 'V2__nested.sql') -Value 'SELECT 2;' -Encoding ASCII
    Invoke-Backup -Case $nested
    $nestedBackups = @(Get-ChildItem -LiteralPath $nested.DestinationRoot -Directory -Filter 'auto-before-schema-*')
    Assert-True ($nestedBackups.Count -eq 1) `
        'adding a nested migration must invalidate the marker and create a backup'

    $sentinel = New-CaseDirectory -Root $testRoot -Name 'sentinel'
    $sentinelSchemaHash = Get-BackendSchemaHash -MigrationPath $sentinel.MigrationPath
    $sentinelMarker = Get-BackendSchemaMarker `
        -SchemaHash $sentinelSchemaHash `
        -DatabaseDirectory $sentinel.DatabaseDirectory
    Set-Content -LiteralPath $sentinel.SchemaHashPath -Value $sentinelMarker -Encoding ASCII
    Set-Content -LiteralPath (Join-Path $sentinel.DatabaseDirectory 'finance_manager.lock.db') -Value 'locked' -Encoding ASCII
    $sentinelRejected = $false
    try {
        Invoke-Backup -Case $sentinel
    }
    catch {
        $sentinelRejected = $_.Exception.Message -like '*appears to be open*'
    }
    Assert-True $sentinelRejected 'an H2 runtime lock sentinel must abort backup'
    Assert-True (-not (Test-Path -LiteralPath $sentinel.DestinationRoot)) 'a rejected lock sentinel must not publish a backup'

    $lifecycle = New-CaseDirectory -Root $testRoot -Name 'lifecycle'
    $script:BackendSchemaHash = Get-BackendSchemaHash -MigrationPath $lifecycle.MigrationPath
    $savedAfterStartupFailure = Complete-BackendSchemaMarker `
        -BackendReady $false `
        -BackendStoppedGracefully $false `
        -DatabaseDirectory $lifecycle.DatabaseDirectory `
        -SchemaHashPath $lifecycle.SchemaHashPath
    Assert-True (-not $savedAfterStartupFailure -and -not (Test-Path -LiteralPath $lifecycle.SchemaHashPath)) `
        'a startup failure must leave the schema marker pending'
    $savedAfterForcedStop = Complete-BackendSchemaMarker `
        -BackendReady $true `
        -BackendStoppedGracefully $false `
        -DatabaseDirectory $lifecycle.DatabaseDirectory `
        -SchemaHashPath $lifecycle.SchemaHashPath
    Assert-True (-not $savedAfterForcedStop -and -not (Test-Path -LiteralPath $lifecycle.SchemaHashPath)) `
        'an interrupted or forced stop must leave the schema marker pending'
    $savedAfterGracefulStop = Complete-BackendSchemaMarker `
        -BackendReady $true `
        -BackendStoppedGracefully $true `
        -DatabaseDirectory $lifecycle.DatabaseDirectory `
        -SchemaHashPath $lifecycle.SchemaHashPath
    $expectedLifecycleMarker = Get-BackendSchemaMarker `
        -SchemaHash $script:BackendSchemaHash `
        -DatabaseDirectory $lifecycle.DatabaseDirectory
    Assert-True ($savedAfterGracefulStop -and (Test-Path -LiteralPath $lifecycle.SchemaHashPath)) `
        'a confirmed graceful stop must publish the schema marker'
    Assert-True (((Get-Content -LiteralPath $lifecycle.SchemaHashPath -Raw).Trim()) -eq $expectedLifecycleMarker) `
        'a graceful-stop marker must fingerprint the closed database and migration set'

    $exclusive = New-CaseDirectory -Root $testRoot -Name 'exclusive'
    $databasePath = Join-Path $exclusive.DatabaseDirectory 'finance_manager.mv.db'
    $heldStream = [System.IO.File]::Open($databasePath, [System.IO.FileMode]::Open, [System.IO.FileAccess]::ReadWrite, [System.IO.FileShare]::None)
    try {
        $exclusiveRejected = $false
        try {
            Invoke-Backup -Case $exclusive
        }
        catch {
            $exclusiveRejected = $_.Exception.Message -like '*exclusive access*'
        }
        Assert-True $exclusiveRejected 'an exclusively held database must abort backup'
        $published = @(if (Test-Path -LiteralPath $exclusive.DestinationRoot) {
            Get-ChildItem -LiteralPath $exclusive.DestinationRoot -Directory -Filter 'auto-before-schema-*'
        })
        Assert-True ($published.Count -eq 0) 'a failed exclusive-lock check must not publish a backup'
    }
    finally {
        $heldStream.Dispose()
    }

    Write-Output 'Launcher backup tests passed.'
}
finally {
    $testRootPath = [System.IO.Path]::GetFullPath($testRoot)
    $tempRootPath = [System.IO.Path]::GetFullPath([System.IO.Path]::GetTempPath())
    if ($testRootPath.StartsWith($tempRootPath, [System.StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path -Leaf $testRootPath) -like 'finance-manager-launcher-*') {
        Remove-Item -LiteralPath $testRootPath -Recurse -Force -ErrorAction SilentlyContinue
    }
}
