[CmdletBinding()]
param(
    [switch]$NoBrowser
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

$projectRoot = (Resolve-Path -LiteralPath $PSScriptRoot).Path
$backendDirectory = Join-Path $projectRoot 'backend'
$frontendDirectory = Join-Path $projectRoot 'frontend'
$localDirectory = Join-Path $projectRoot '.local'
$gradleWrapper = Join-Path $backendDirectory 'gradlew.bat'
$packageLock = Join-Path $frontendDirectory 'package-lock.json'
$nodeModulesDirectory = Join-Path $frontendDirectory 'node_modules'
$frontendLockHashFile = Join-Path $localDirectory 'frontend-package-lock.sha256'
$backendStdoutLog = Join-Path $localDirectory 'backend.stdout.log'
$backendStderrLog = Join-Path $localDirectory 'backend.stderr.log'

$backendPort = 8080
$frontendPort = 4200
$backendUrl = "http://127.0.0.1:$backendPort"
$apiUrl = "$backendUrl/api/transactions"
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

    $output = & $Path @Arguments 2>&1 |
        ForEach-Object { $_.ToString() } |
        Out-String
    $exitCode = $LASTEXITCODE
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
        & $script:NodePath $script:NpmCliPath ls --all --silent *> $null
        return $LASTEXITCODE -ne 0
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
    $script:BackendProcess = Start-Process -FilePath $env:ComSpec `
        -ArgumentList @('/d', '/c', $wrapperCommand) `
        -WorkingDirectory $backendDirectory `
        -WindowStyle Hidden `
        -RedirectStandardOutput $backendStdoutLog `
        -RedirectStandardError $backendStderrLog `
        -PassThru `
        -ErrorAction Stop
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

function Stop-Backend {
    if ($null -eq $script:BackendProcess -or $null -eq $script:BackendProcessId) {
        return
    }

    $runningProcess = Get-Process -Id $script:BackendProcessId -ErrorAction SilentlyContinue
    if ($null -eq $runningProcess) {
        return
    }

    if ($null -ne $script:BackendStartMarker) {
        try {
            $runningMarker = $runningProcess.StartTime.ToFileTimeUtc()
            if ($runningMarker -ne $script:BackendStartMarker) {
                Write-Warning "The original backend PID $script:BackendProcessId has been reused; leaving the current process untouched."
                return
            }
        }
        catch {
            Write-Warning "Could not verify the backend process start time; leaving PID $script:BackendProcessId untouched."
            return
        }
    }

    Write-Host "Stopping the backend process tree (PID $script:BackendProcessId)..."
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

    $remainingProcess = Get-Process -Id $script:BackendProcessId -ErrorAction SilentlyContinue
    if ($null -ne $remainingProcess) {
        try {
            Stop-Process -Id $script:BackendProcessId -Force -ErrorAction Stop
        }
        catch {
            # Do not broaden cleanup beyond the process ID started above.
        }
    }
}

$scriptExitCode = 0
try {
    if (-not (Test-Path -LiteralPath $backendDirectory -PathType Container) -or
        -not (Test-Path -LiteralPath $frontendDirectory -PathType Container)) {
        throw "Run this launcher from a complete finance-manager checkout containing backend and frontend folders."
    }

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

    Start-Backend
    Wait-ForBackend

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
catch {
    $scriptExitCode = 1
    Write-Host "`nFinance Manager could not start: $($_.Exception.Message)" -ForegroundColor Red
}
finally {
    Stop-Backend
}

if ($scriptExitCode -ne 0) {
    exit $scriptExitCode
}
