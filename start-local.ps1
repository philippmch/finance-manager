[CmdletBinding()]
param(
    [switch]$NoBrowser,
    [switch]$PreflightOnly
)

# Starts the local-only backend and frontend, and tears down the backend when
# the frontend exits. This script intentionally owns only the process it
# starts; it never stops processes by a shared image name or port.
Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$script:BackendProcess = $null
$script:BackendProcessId = $null
$script:BackendStartMarker = $null
$script:NodePath = $null
$script:NpmCliPath = $null
$script:BackendSchemaHash = $null
$script:BackendReady = $false
$script:BackendShutdownToken = $null
$script:BackendShutdownAckPath = $null
$script:BackendStoppedGracefully = $false

$projectRoot = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$backendDirectory = Join-Path $projectRoot 'backend'
$frontendDirectory = Join-Path $projectRoot 'frontend'
$localDirectory = Join-Path $projectRoot '.local'
$gradleWrapper = Join-Path $backendDirectory 'gradlew.bat'
$packageLock = Join-Path $frontendDirectory 'package-lock.json'
$nodeModulesDirectory = Join-Path $frontendDirectory 'node_modules'
$frontendLockHashFile = Join-Path $localDirectory 'frontend-package-lock.sha256'
$backendSchemaHashFile = Join-Path $localDirectory 'backend-schema.sha256'
$backendStdoutLog = Join-Path $localDirectory 'backend.stdout.log'
$backendStderrLog = Join-Path $localDirectory 'backend.stderr.log'
$migrationDirectory = Join-Path $backendDirectory 'src\main\resources\db\migration'
$backupDirectory = Join-Path $projectRoot 'backups'

$backendPort = 8080
$frontendPort = 4200
$backendUrl = "http://127.0.0.1:$backendPort"
$apiUrl = "$backendUrl/api/transactions/query?page=0&size=1"
$frontendUrl = "http://127.0.0.1:$frontendPort"

function Resolve-ApplicationPath {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Name
    )

    $command = Get-Command -Name $Name -CommandType Application -ErrorAction SilentlyContinue |
        Select-Object -First 1
    if ($null -eq $command) {
        return $null
    }

    if ($command.PSObject.Properties.Name -contains 'Path') {
        return $command.Path
    }

    return $command.Source
}

function Invoke-VersionCommand {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Path,

        [Parameter(Mandatory = $true)]
        [string[]]$Arguments
    )

    # Windows PowerShell 5.1 wraps redirected native stderr as an ErrorRecord.
    # Java intentionally writes `-version` to stderr, so a script-wide Stop
    # preference would otherwise abort even though Java exits successfully.
    $previousErrorActionPreference = $ErrorActionPreference
    try {
        $ErrorActionPreference = 'Continue'
        $output = & $Path @Arguments 2>&1 |
            ForEach-Object { $_.ToString() } |
            Out-String
        $exitCode = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorActionPreference
    }
    if ($exitCode -ne 0) {
        throw "The command '$Path $($Arguments -join ' ')' failed with exit code $exitCode."
    }

    return $output.Trim()
}

function Get-JavaMajorVersion {
    param(
        [Parameter(Mandatory = $true)]
        [string]$VersionText
    )

    $match = [regex]::Match($VersionText, 'version\s+"(?<major>\d+)(?:\.(?<minor>\d+))?')
    if (-not $match.Success) {
        throw "Could not read the Java version from: $VersionText"
    }

    $major = [int]$match.Groups['major'].Value
    if ($major -eq 1 -and $match.Groups['minor'].Success) {
        $major = [int]$match.Groups['minor'].Value
    }

    return $major
}

function Get-JavacMajorVersion {
    param(
        [Parameter(Mandatory = $true)]
        [string]$VersionText
    )

    $match = [regex]::Match($VersionText, '(?:javac\s+|version\s+")(?<major>\d+)')
    if (-not $match.Success) {
        throw "Could not read the javac version from: $VersionText"
    }

    return [int]$match.Groups['major'].Value
}

function Assert-JavaToolchain {
    $javaHomeValue = $env:JAVA_HOME
    $javaHome = $null

    if (-not [string]::IsNullOrWhiteSpace($javaHomeValue)) {
        $javaHome = $javaHomeValue.Trim().Trim([char]0x22)
    }
    else {
        $javacOnPath = Resolve-ApplicationPath 'javac.exe'
        if ($null -eq $javacOnPath) {
            throw "A JDK compiler (javac) was not found. Install JDK 21, set JAVA_HOME to its folder, and open a new PowerShell window."
        }

        $javaHome = Split-Path -Path (Split-Path -Path $javacOnPath -Parent) -Parent
    }

    $javaPath = Join-Path $javaHome 'bin\java.exe'
    $javacPath = Join-Path $javaHome 'bin\javac.exe'
    if (-not (Test-Path -LiteralPath $javaPath -PathType Leaf) -or
        -not (Test-Path -LiteralPath $javacPath -PathType Leaf)) {
        throw "'$javaHome' is not a complete JDK. Install JDK 21 and set JAVA_HOME to the JDK folder containing both bin\java.exe and bin\javac.exe."
    }

    $javaVersionText = Invoke-VersionCommand -Path $javaPath -Arguments @('-version')
    $javaMajor = Get-JavaMajorVersion -VersionText $javaVersionText
    if ($javaMajor -ne 21) {
        throw "JDK 21 is required by the Gradle build, but '$javaPath' reports Java $javaMajor. Install a JDK 21 and update JAVA_HOME/PATH."
    }

    $javacVersionText = Invoke-VersionCommand -Path $javacPath -Arguments @('-version')
    $javacMajor = Get-JavacMajorVersion -VersionText $javacVersionText
    if ($javacMajor -ne 21) {
        throw "JDK 21 is required by the Gradle build, but '$javacPath' reports javac $javacMajor. Update JAVA_HOME/PATH to a JDK 21."
    }

    # Gradle now receives the same JDK whose java and javac were validated.
    $env:JAVA_HOME = $javaHome

    Write-Host "Java $javaMajor and javac $javacMajor found."
}

function Assert-NodeToolchain {
    $nodePath = Resolve-ApplicationPath 'node.exe'
    if ($null -eq $nodePath) {
        $nodePath = Resolve-ApplicationPath 'node'
    }
    if ($null -eq $nodePath) {
        throw "Node.js was not found. Install the current Node.js LTS release (which includes npm), then open a new PowerShell window."
    }

    $npmPath = Resolve-ApplicationPath 'npm.cmd'
    if ($null -eq $npmPath) {
        $npmPath = Resolve-ApplicationPath 'npm.exe'
    }
    if ($null -eq $npmPath) {
        $npmPath = Resolve-ApplicationPath 'npm'
    }
    if ($null -eq $npmPath) {
        throw "npm was not found. Reinstall Node.js LTS with npm, then open a new PowerShell window."
    }

    $nodeVersion = Invoke-VersionCommand -Path $nodePath -Arguments @('--version')
    $npmCliPath = Join-Path (Split-Path -Path $npmPath -Parent) 'node_modules\npm\bin\npm-cli.js'
    if (-not (Test-Path -LiteralPath $npmCliPath -PathType Leaf)) {
        throw "npm's CLI entry point was not found beside '$npmPath'. Reinstall Node.js with npm and open a new PowerShell window."
    }

    $npmVersion = Invoke-VersionCommand -Path $nodePath -Arguments @($npmCliPath, '--version')
    $nodeVersionMatch = [regex]::Match($nodeVersion, '^v?(?<major>\d+)\.(?<minor>\d+)\.(?<patch>\d+)')
    if (-not $nodeVersionMatch.Success) {
        throw "Could not read the Node.js version from '$nodeVersion'. Install a current Node.js LTS release."
    }

    $nodeVersionNumber = [version]::new(
        [int]$nodeVersionMatch.Groups['major'].Value,
        [int]$nodeVersionMatch.Groups['minor'].Value,
        [int]$nodeVersionMatch.Groups['patch'].Value
    )
    $supportedNode = ($nodeVersionNumber -ge [version]'22.22.3' -and $nodeVersionNumber.Major -eq 22) -or
        ($nodeVersionNumber -ge [version]'24.15.0' -and $nodeVersionNumber.Major -eq 24) -or
        $nodeVersionNumber.Major -ge 26
    if (-not $supportedNode) {
        throw "This Angular toolchain requires Node.js 22.22.3+, 24.15+, or 26+. Found Node.js $nodeVersion. Install a supported Node.js LTS release and open a new PowerShell window."
    }

    Write-Host "Node.js $nodeVersion and npm $npmVersion found."

    # Invoke npm through Node directly. This avoids cmd.exe's extra
    # "Terminate batch job?" prompt when the user stops the app with Ctrl+C.
    $script:NodePath = $nodePath
    $script:NpmCliPath = $npmCliPath
}

function Assert-PortAvailable {
    param(
        [Parameter(Mandatory = $true)]
        [int]$Port,

        [Parameter(Mandatory = $true)]
        [string]$ServiceName
    )

    $listener = $null
    try {
        $listener = [System.Net.Sockets.TcpListener]::new([System.Net.IPAddress]::Loopback, $Port)
        $listener.Start()
    }
    catch {
        throw "$ServiceName cannot use localhost port $Port because it is already in use. Stop the app using that port and try again."
    }
    finally {
        if ($null -ne $listener) {
            $listener.Stop()
        }
    }
}

function Test-FrontendDependenciesNeeded {
    if (-not (Test-Path -LiteralPath $packageLock -PathType Leaf)) {
        throw "The frontend package-lock.json is missing at '$packageLock'. Restore it before starting the app."
    }

    $angularCliEntryPoint = Join-Path $nodeModulesDirectory '@angular\cli\bin\ng.js'
    if (-not (Test-Path -LiteralPath $angularCliEntryPoint -PathType Leaf)) {
        return $true
    }
    if (-not (Test-Path -LiteralPath $frontendLockHashFile -PathType Leaf)) {
        return $true
    }

    $expectedHash = (Get-FileHash -LiteralPath $packageLock -Algorithm SHA256).Hash
    $installedHash = (Get-Content -LiteralPath $frontendLockHashFile -Raw).Trim()
    if ($expectedHash -ne $installedHash) {
        return $true
    }

    Push-Location -LiteralPath $frontendDirectory
    try {
        $previousErrorActionPreference = $ErrorActionPreference
        try {
            $ErrorActionPreference = 'Continue'
            & $script:NodePath $script:NpmCliPath ls --all --silent *> $null
            $dependencyExitCode = $LASTEXITCODE
        }
        finally {
            $ErrorActionPreference = $previousErrorActionPreference
        }
        return $dependencyExitCode -ne 0
    }
    finally {
        Pop-Location
    }
}

function Install-FrontendDependencies {
    Write-Host "Installing frontend dependencies with npm ci..."
    Push-Location -LiteralPath $frontendDirectory
    try {
        & $script:NodePath $script:NpmCliPath ci
        $exitCode = $LASTEXITCODE
        if ($exitCode -ne 0) {
            throw "npm ci failed with exit code $exitCode. Check the npm output above and try again."
        }

        New-Item -ItemType Directory -Path $localDirectory -Force | Out-Null
        $lockHash = (Get-FileHash -LiteralPath $packageLock -Algorithm SHA256).Hash
        Set-Content -LiteralPath $frontendLockHashFile -Value $lockHash -Encoding ASCII
    }
    finally {
        Pop-Location
    }
}

function Get-BackendSchemaHash {
    param(
        [string]$MigrationPath = $migrationDirectory
    )

    if (-not (Test-Path -LiteralPath $MigrationPath -PathType Container)) {
        throw "The backend migration directory is missing at '$MigrationPath'."
    }

    $migrationRoot = [System.IO.Path]::GetFullPath($MigrationPath).TrimEnd(
        [System.IO.Path]::DirectorySeparatorChar,
        [System.IO.Path]::AltDirectorySeparatorChar)
    $migrationPrefix = $migrationRoot + [System.IO.Path]::DirectorySeparatorChar
    $migrationFiles = @(Get-ChildItem -LiteralPath $migrationRoot -File -Recurse |
        ForEach-Object {
            $relativePath = $_.FullName.Substring($migrationPrefix.Length).Replace('\', '/')
            [pscustomobject]@{
                File = $_
                RelativePath = $relativePath
            }
        } |
        Sort-Object -Property RelativePath)
    if ($migrationFiles.Count -eq 0) {
        throw "No backend database migrations were found in '$MigrationPath'."
    }

    $manifest = ($migrationFiles | ForEach-Object {
        $fileHash = (Get-FileHash -LiteralPath $_.File.FullName -Algorithm SHA256).Hash
        "$($_.RelativePath):$fileHash"
    }) -join "`n"

    $sha256 = [System.Security.Cryptography.SHA256]::Create()
    try {
        $bytes = [System.Text.Encoding]::UTF8.GetBytes($manifest)
        return ([System.BitConverter]::ToString($sha256.ComputeHash($bytes))).Replace('-', '')
    }
    finally {
        $sha256.Dispose()
    }
}

function Get-DatabaseIdentity {
    param(
        [string]$DatabaseDirectory = $backendDirectory
    )

    $databasePath = Join-Path $DatabaseDirectory 'finance_manager.mv.db'
    if (-not (Test-Path -LiteralPath $databasePath -PathType Leaf)) {
        return $null
    }

    $stream = $null
    $hasher = [System.Security.Cryptography.SHA256]::Create()
    try {
        try {
            # The identity is the exact content of a closed ledger, rather than
            # preservable file metadata such as timestamps. Requiring an
            # exclusive handle also prevents publishing a marker for a live or
            # partially written H2 store.
            $stream = [System.IO.File]::Open(
                $databasePath,
                [System.IO.FileMode]::Open,
                [System.IO.FileAccess]::Read,
                [System.IO.FileShare]::None
            )
        }
        catch {
            throw "Could not fingerprint '$databasePath' with exclusive access. Close every process using the database before startup. $($_.Exception.Message)"
        }

        return ([System.BitConverter]::ToString($hasher.ComputeHash($stream))).Replace('-', '')
    }
    finally {
        if ($null -ne $stream) {
            $stream.Dispose()
        }
        $hasher.Dispose()
    }
}

function Get-BackendSchemaMarker {
    param(
        [Parameter(Mandatory = $true)]
        [string]$SchemaHash,

        [string]$DatabaseDirectory = $backendDirectory
    )

    $databaseIdentity = Get-DatabaseIdentity -DatabaseDirectory $DatabaseDirectory
    if ([string]::IsNullOrWhiteSpace($databaseIdentity)) {
        return $null
    }

    return "$SchemaHash|$databaseIdentity"
}

function New-BackendShutdownToken {
    $bytes = New-Object byte[] 32
    $generator = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try {
        $generator.GetBytes($bytes)
    }
    finally {
        $generator.Dispose()
    }

    return [Convert]::ToBase64String($bytes).TrimEnd('=').Replace('+', '-').Replace('/', '_')
}

function Test-BackendShutdownAcknowledgement {
    param(
        [string]$AcknowledgementPath = $script:BackendShutdownAckPath,
        [string]$ExpectedToken = $script:BackendShutdownToken
    )

    if ([string]::IsNullOrWhiteSpace($AcknowledgementPath) -or
        [string]::IsNullOrWhiteSpace($ExpectedToken) -or
        -not (Test-Path -LiteralPath $AcknowledgementPath -PathType Leaf)) {
        return $false
    }

    try {
        return (Get-Content -LiteralPath $AcknowledgementPath -Raw -ErrorAction Stop) -ceq $ExpectedToken
    }
    catch {
        return $false
    }
}

function Remove-BackendShutdownAcknowledgement {
    param(
        [string]$AcknowledgementPath = $script:BackendShutdownAckPath,
        [string]$AllowedDirectory = $localDirectory
    )

    if ([string]::IsNullOrWhiteSpace($AcknowledgementPath)) {
        return
    }

    $allowedRoot = [System.IO.Path]::GetFullPath($AllowedDirectory).TrimEnd(
        [System.IO.Path]::DirectorySeparatorChar,
        [System.IO.Path]::AltDirectorySeparatorChar)
    $candidate = [System.IO.Path]::GetFullPath($AcknowledgementPath)
    $expectedPrefix = $allowedRoot + [System.IO.Path]::DirectorySeparatorChar
    if ($candidate.StartsWith($expectedPrefix, [System.StringComparison]::OrdinalIgnoreCase) -and
        (Split-Path -Leaf $candidate) -like 'backend-shutdown-*.ack' -and
        (Test-Path -LiteralPath $candidate -PathType Leaf)) {
        Remove-Item -LiteralPath $candidate -Force
    }
}

function Backup-DatabaseBeforeSchemaChange {
    param(
        [string]$DatabaseDirectory = $backendDirectory,
        [string]$DestinationRoot = $backupDirectory,
        [string]$SchemaHashPath = $backendSchemaHashFile,
        [string]$MigrationPath = $migrationDirectory
    )

    $script:BackendSchemaHash = Get-BackendSchemaHash -MigrationPath $MigrationPath

    $databasePath = Join-Path $DatabaseDirectory 'finance_manager.mv.db'
    if (-not (Test-Path -LiteralPath $databasePath -PathType Leaf)) {
        return
    }

    $runtimeFiles = @()
    foreach ($pattern in @('finance_manager*.lock.db', 'finance_manager*.temp.db', 'finance_manager*.newFile', 'finance_manager*.tempFile')) {
        $runtimeFiles += @(Get-ChildItem -LiteralPath $DatabaseDirectory -Filter $pattern -File -ErrorAction SilentlyContinue)
    }
    if ($runtimeFiles.Count -gt 0) {
        $runtimeNames = ($runtimeFiles | Select-Object -ExpandProperty Name -Unique) -join ', '
        throw "The local database appears to be open or was not shut down cleanly ($runtimeNames). Close every Finance Manager/H2 process before migration. If no process is running, preserve the database and investigate the stale runtime file before retrying."
    }

    $currentSchemaMarker = Get-BackendSchemaMarker `
        -SchemaHash $script:BackendSchemaHash `
        -DatabaseDirectory $DatabaseDirectory

    if (Test-Path -LiteralPath $SchemaHashPath -PathType Leaf) {
        $installedSchemaMarker = (Get-Content -LiteralPath $SchemaHashPath -Raw).Trim()
        if ($installedSchemaMarker -eq $currentSchemaMarker) {
            return
        }
    }

    $destinationRootPath = [System.IO.Path]::GetFullPath($DestinationRoot)
    New-Item -ItemType Directory -Path $destinationRootPath -Force | Out-Null
    $timestamp = Get-Date -Format 'yyyyMMdd-HHmmss-fff'
    $schemaBackup = Join-Path $destinationRootPath "auto-before-schema-$timestamp"
    $partialBackup = Join-Path $destinationRootPath (".auto-before-schema-$timestamp-" + [guid]::NewGuid().ToString('N') + '.partial')
    $destination = Join-Path $partialBackup 'finance_manager.mv.db'
    $sourceStream = $null
    $destinationStream = $null
    $completed = $false

    New-Item -ItemType Directory -Path $partialBackup | Out-Null
    try {
        try {
            # Refuse a live H2 store and keep exclusive ownership of the source
            # handle for the complete copy-and-hash operation.
            $sourceStream = [System.IO.File]::Open(
                $databasePath,
                [System.IO.FileMode]::Open,
                [System.IO.FileAccess]::Read,
                [System.IO.FileShare]::None
            )
        }
        catch {
            throw "Could not acquire exclusive access to '$databasePath'. Close every process using the database before a schema migration. $($_.Exception.Message)"
        }

        $destinationStream = [System.IO.File]::Open(
            $destination,
            [System.IO.FileMode]::CreateNew,
            [System.IO.FileAccess]::ReadWrite,
            [System.IO.FileShare]::None
        )
        $sourceStream.CopyTo($destinationStream)
        $destinationStream.Flush($true)

        $sourceHasher = [System.Security.Cryptography.SHA256]::Create()
        $backupHasher = [System.Security.Cryptography.SHA256]::Create()
        try {
            $sourceStream.Position = 0
            $destinationStream.Position = 0
            $sourceHash = ([System.BitConverter]::ToString($sourceHasher.ComputeHash($sourceStream))).Replace('-', '')
            $backupHash = ([System.BitConverter]::ToString($backupHasher.ComputeHash($destinationStream))).Replace('-', '')
        }
        finally {
            $sourceHasher.Dispose()
            $backupHasher.Dispose()
        }

        if ($sourceHash -ne $backupHash) {
            throw "The automatic database backup failed checksum verification. The backend was not started."
        }

        $destinationStream.Dispose()
        $destinationStream = $null
        $sourceStream.Dispose()
        $sourceStream = $null

        Set-Content -LiteralPath (Join-Path $partialBackup 'SHA256SUMS.txt') `
            -Value "$sourceHash  finance_manager.mv.db" -Encoding ASCII
        Move-Item -LiteralPath $partialBackup -Destination $schemaBackup
        $completed = $true
    }
    finally {
        if ($null -ne $destinationStream) {
            $destinationStream.Dispose()
        }
        if ($null -ne $sourceStream) {
            $sourceStream.Dispose()
        }
        if (-not $completed -and (Test-Path -LiteralPath $partialBackup -PathType Container)) {
            $expectedPrefix = $destinationRootPath.TrimEnd([System.IO.Path]::DirectorySeparatorChar, [System.IO.Path]::AltDirectorySeparatorChar) + [System.IO.Path]::DirectorySeparatorChar
            $partialFullPath = [System.IO.Path]::GetFullPath($partialBackup)
            if ($partialFullPath.StartsWith($expectedPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
                Remove-Item -LiteralPath $partialFullPath -Recurse -Force
            }
        }
    }

    Write-Host "Existing database backed up before migration: $schemaBackup"
}

function Save-BackendSchemaHash {
    param(
        [string]$DatabaseDirectory = $backendDirectory,
        [string]$SchemaHashPath = $backendSchemaHashFile
    )

    if ([string]::IsNullOrWhiteSpace($script:BackendSchemaHash)) {
        return
    }

    $schemaHashDirectory = Split-Path -Parent $SchemaHashPath
    if (-not [string]::IsNullOrWhiteSpace($schemaHashDirectory)) {
        New-Item -ItemType Directory -Path $schemaHashDirectory -Force | Out-Null
    }
    $schemaMarker = Get-BackendSchemaMarker `
        -SchemaHash $script:BackendSchemaHash `
        -DatabaseDirectory $DatabaseDirectory
    if ([string]::IsNullOrWhiteSpace($schemaMarker)) {
        throw "The backend became ready without creating '$DatabaseDirectory\finance_manager.mv.db'; the migration marker was not saved."
    }

    Set-Content -LiteralPath $SchemaHashPath -Value $schemaMarker -Encoding ASCII
}

function Complete-BackendSchemaMarker {
    param(
        [bool]$BackendReady = $script:BackendReady,
        [bool]$BackendStoppedGracefully = $script:BackendStoppedGracefully,
        [string]$DatabaseDirectory = $backendDirectory,
        [string]$SchemaHashPath = $backendSchemaHashFile
    )

    if (-not $BackendReady -or -not $BackendStoppedGracefully) {
        return $false
    }

    Save-BackendSchemaHash `
        -DatabaseDirectory $DatabaseDirectory `
        -SchemaHashPath $SchemaHashPath
    return $true
}

function Get-BackendLogTail {
    $sections = @()
    foreach ($logPath in @($backendStdoutLog, $backendStderrLog)) {
        if (Test-Path -LiteralPath $logPath -PathType Leaf) {
            $lines = @(Get-Content -LiteralPath $logPath -Tail 30 -ErrorAction SilentlyContinue)
            if ($lines.Count -gt 0) {
                $sections += "--- $logPath ---"
                $sections += $lines
            }
        }
    }

    if ($sections.Count -eq 0) {
        return '(backend produced no log output)'
    }

    return ($sections -join [Environment]::NewLine)
}

function Start-Backend {
    if (-not (Test-Path -LiteralPath $gradleWrapper -PathType Leaf)) {
        throw "The Gradle wrapper was not found at '$gradleWrapper'."
    }

    New-Item -ItemType Directory -Path $localDirectory -Force | Out-Null
    Set-Content -LiteralPath $backendStdoutLog -Value '' -Encoding UTF8
    Set-Content -LiteralPath $backendStderrLog -Value '' -Encoding UTF8

    # WorkingDirectory lets cmd invoke the wrapper relatively, which remains
    # reliable even when the checkout's absolute path contains spaces. The
    # child-only environment values enforce the launcher's local safety
    # boundary even if application.properties is changed later.
    $wrapperCommand = 'set SERVER_ADDRESS=127.0.0.1&&set SERVER_PORT=8080&&gradlew.bat --no-daemon bootRun'
    $script:BackendShutdownToken = New-BackendShutdownToken
    $script:BackendShutdownAckPath = Join-Path $localDirectory ("backend-shutdown-" + [guid]::NewGuid().ToString('N') + '.ack')
    $shutdownEnvironmentName = 'FINANCE_LAUNCHER_SHUTDOWN_TOKEN'
    $shutdownAckEnvironmentName = 'FINANCE_LAUNCHER_SHUTDOWN_ACK_FILE'
    $previousShutdownToken = [Environment]::GetEnvironmentVariable($shutdownEnvironmentName, 'Process')
    $previousShutdownAckPath = [Environment]::GetEnvironmentVariable($shutdownAckEnvironmentName, 'Process')
    try {
        # Start-Process inherits the process environment. Restore the parent
        # value immediately so the one-time token exists only in the child
        # process tree and never appears in the command line or logs.
        [Environment]::SetEnvironmentVariable(
            $shutdownEnvironmentName,
            $script:BackendShutdownToken,
            'Process')
        [Environment]::SetEnvironmentVariable(
            $shutdownAckEnvironmentName,
            $script:BackendShutdownAckPath,
            'Process')
        $script:BackendProcess = Start-Process -FilePath $env:ComSpec `
            -ArgumentList @('/d', '/c', $wrapperCommand) `
            -WorkingDirectory $backendDirectory `
            -WindowStyle Hidden `
            -RedirectStandardOutput $backendStdoutLog `
            -RedirectStandardError $backendStderrLog `
            -PassThru `
            -ErrorAction Stop
    }
    finally {
        [Environment]::SetEnvironmentVariable(
            $shutdownEnvironmentName,
            $previousShutdownToken,
            'Process')
        [Environment]::SetEnvironmentVariable(
            $shutdownAckEnvironmentName,
            $previousShutdownAckPath,
            'Process')
    }
    $script:BackendProcessId = $script:BackendProcess.Id
    try {
        $script:BackendStartMarker = $script:BackendProcess.StartTime.ToFileTimeUtc()
    }
    catch {
        $script:BackendStartMarker = $null
    }

    Write-Host "Backend is starting on $backendUrl. Logs: $backendStdoutLog and $backendStderrLog"
}

function Wait-ForBackend {
    param(
        [int]$TimeoutSeconds = 120
    )

    $deadline = [DateTime]::UtcNow.AddSeconds($TimeoutSeconds)
    while ([DateTime]::UtcNow -lt $deadline) {
        try {
            $response = Invoke-WebRequest -Uri $apiUrl -UseBasicParsing -TimeoutSec 2
            if ($response.StatusCode -ge 200 -and $response.StatusCode -lt 300) {
                Write-Host "Backend is ready."
                return
            }
        }
        catch {
            # The server may still be starting. Its process and logs are
            # checked below so a real startup failure is reported promptly.
        }

        if ($null -ne $script:BackendProcess) {
            try {
                $script:BackendProcess.Refresh()
                if ($script:BackendProcess.HasExited) {
                    throw "The backend stopped before its API became ready. Review the logs below.`n$(Get-BackendLogTail)"
                }
            }
            catch [System.InvalidOperationException] {
                throw "The backend process ended before its API became ready. Review the logs below.`n$(Get-BackendLogTail)"
            }
        }

        Start-Sleep -Seconds 1
    }

    throw "The backend did not respond at $apiUrl within $TimeoutSeconds seconds. Review the logs below.`n$(Get-BackendLogTail)"
}

function Get-VerifiedProcessByIdentity {
    param(
        [Parameter(Mandatory = $true)]
        [int]$TargetProcessId,

        [object]$ExpectedStartMarker,

        [switch]$Quiet
    )

    if ($null -eq $ExpectedStartMarker) {
        if (-not $Quiet) {
            Write-Warning "The start time for PID $TargetProcessId was not recorded; leaving that process untouched."
        }
        return $null
    }

    $candidate = Get-Process -Id $TargetProcessId -ErrorAction SilentlyContinue
    if ($null -eq $candidate) {
        return $null
    }

    try {
        if ($candidate.StartTime.ToFileTimeUtc() -ne [long]$ExpectedStartMarker) {
            if (-not $Quiet) {
                Write-Warning "The original backend PID $TargetProcessId has been reused; leaving the current process untouched."
            }
            return $null
        }
    }
    catch {
        if (-not $Quiet) {
            Write-Warning "Could not verify the backend process start time; leaving PID $TargetProcessId untouched."
        }
        return $null
    }

    return $candidate
}

function Get-VerifiedBackendProcess {
    param([switch]$Quiet)

    if ($null -eq $script:BackendProcess -or $null -eq $script:BackendProcessId) {
        return $null
    }

    return Get-VerifiedProcessByIdentity `
        -TargetProcessId $script:BackendProcessId `
        -ExpectedStartMarker $script:BackendStartMarker `
        -Quiet:$Quiet
}

function Stop-Backend {
    $runningProcess = Get-VerifiedBackendProcess
    if ($null -eq $runningProcess) {
        Remove-BackendShutdownAcknowledgement
        return $false
    }

    if ($script:BackendReady -and -not [string]::IsNullOrWhiteSpace($script:BackendShutdownToken)) {
        try {
            Write-Host "Stopping the backend gracefully (PID $script:BackendProcessId)..."
            $shutdownResponse = Invoke-WebRequest `
                -Method Post `
                -Uri "$backendUrl/api/launcher/shutdown" `
                -Headers @{ 'X-Finance-Launcher-Token' = $script:BackendShutdownToken } `
                -UseBasicParsing `
                -TimeoutSec 5
            if ($shutdownResponse.StatusCode -eq 202 -and $script:BackendProcess.WaitForExit(20000)) {
                $script:BackendProcess.Refresh()
                # Ctrl+C can make a Windows wrapper's exit code unreliable.
                # Trust only the one-time token acknowledgement written after
                # Spring context.close() (including JPA/H2 cleanup) returns.
                if ($script:BackendProcess.HasExited -and (Test-BackendShutdownAcknowledgement)) {
                    Remove-BackendShutdownAcknowledgement
                    return $true
                }
            }
            Write-Warning 'The backend did not confirm a clean shutdown in time; using forced cleanup and leaving the schema marker pending.'
        }
        catch {
            Write-Warning "Graceful backend shutdown failed; using forced cleanup and leaving the schema marker pending. $($_.Exception.Message)"
        }
    }

    # The graceful request and wait above can take up to 25 seconds. Resolve
    # and compare the process start time again immediately before taskkill so
    # a wrapper that exited—and whose PID was reused—cannot target a stranger.
    $runningProcess = Get-VerifiedBackendProcess
    if ($null -eq $runningProcess) {
        Remove-BackendShutdownAcknowledgement
        return $false
    }

    Write-Host "Forcing the backend process tree to stop (PID $script:BackendProcessId)..."
    $taskKillPath = Resolve-ApplicationPath 'taskkill.exe'
    if ($null -ne $taskKillPath) {
        & $taskKillPath /PID ([string]$script:BackendProcessId) /T /F *> $null
    }

    try {
        $script:BackendProcess.WaitForExit(5000) | Out-Null
    }
    catch {
        # The process may already have exited after taskkill.
    }

    # Revalidate once more after taskkill's wait before using the PID in a
    # fallback Stop-Process call. A missing or reused PID is never killed.
    $remainingProcess = Get-VerifiedBackendProcess
    if ($null -ne $remainingProcess) {
        try {
            Stop-Process -InputObject $remainingProcess -Force -ErrorAction Stop
        }
        catch {
            # Do not broaden cleanup beyond the process ID started above.
        }
    }

    Remove-BackendShutdownAcknowledgement
    return $false
}

# Dot-sourcing is reserved for the isolated launcher tests. Normal invocation
# continues into the application startup path below.
if ($MyInvocation.InvocationName -eq '.') {
    return
}

$scriptExitCode = 0
try {
    if (-not (Test-Path -LiteralPath $backendDirectory -PathType Container) -or
        -not (Test-Path -LiteralPath $frontendDirectory -PathType Container)) {
        throw "Run this launcher from a complete finance-manager checkout containing backend and frontend folders."
    }

    if ($PreflightOnly) {
        Backup-DatabaseBeforeSchemaChange
        Write-Host 'Schema preflight completed. No application process was started and the migration marker remains pending.'
    }
    else {
        Assert-JavaToolchain
        Assert-NodeToolchain
        Assert-PortAvailable -Port $backendPort -ServiceName 'The backend'
        Assert-PortAvailable -Port $frontendPort -ServiceName 'The frontend'

        if (Test-FrontendDependenciesNeeded) {
            Install-FrontendDependencies
        }
        else {
            Write-Host 'Frontend dependencies are already installed and match package-lock.json.'
        }

        Backup-DatabaseBeforeSchemaChange
        Start-Backend
        Wait-ForBackend
        $script:BackendReady = $true

        $frontendArguments = @('start', '--', '--host', '127.0.0.1', '--port', ([string]$frontendPort))
        if (-not $NoBrowser) {
            $frontendArguments += '--open'
        }

        Write-Host "Starting the frontend at $frontendUrl. Keep this window open; Ctrl+C stops the app."
        Push-Location -LiteralPath $frontendDirectory
        try {
            & $script:NodePath $script:NpmCliPath @frontendArguments
            $frontendExitCode = $LASTEXITCODE
        }
        finally {
            Pop-Location
        }

        if ($frontendExitCode -ne 0) {
            throw "The frontend stopped with exit code $frontendExitCode."
        }
    }
}
catch {
    $scriptExitCode = 1
    Write-Host "`nFinance Manager could not start: $($_.Exception.Message)" -ForegroundColor Red
}
finally {
    $script:BackendStoppedGracefully = Stop-Backend
    if ($script:BackendReady -and $script:BackendStoppedGracefully) {
        try {
            # Save the content-aware marker only after H2 is closed. If the
            # launcher is terminated before this point, the next startup takes
            # another safe pre-migration backup instead of trusting stale state.
            Complete-BackendSchemaMarker | Out-Null
        }
        catch {
            $scriptExitCode = 1
            Write-Host "`nFinance Manager stopped, but its schema marker could not be saved: $($_.Exception.Message)" -ForegroundColor Red
        }
    }
}

if ($scriptExitCode -ne 0) {
    exit $scriptExitCode
}
