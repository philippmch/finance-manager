# Personal Finance Manager

A private, single-user finance workspace for running locally on Windows. It combines day-to-day bookkeeping, planning, recurring entries, savings goals, and reports in a responsive browser UI, with all records stored in a local H2 database.

This is a local utility, not a hosted service. It has no user accounts or multi-user isolation. Keep it on your own computer; do not bind it to `0.0.0.0`, forward its ports, or expose it to a network without adding authentication and a security review.

## What it includes

- A monthly overview with net worth, income, expenses, cash flow, account balances, spending categories, budget progress, upcoming recurring entries, and recent activity.
- Accounts for cash, checking, savings, credit, investment, and loan balances, including opening balances, colors, zero-balance archive safeguards, and recovery.
- Income and expense transactions with accounts, categories, payees, notes, tags, cleared/pending/reconciled status, date ranges, search, sorting, pagination, soft deletion, and restore.
- Atomic account-to-account transfers that stay out of income and expense reporting.
- Reusable income and expense categories with safe archive and restore workflows.
- Monthly category budgets with optional rollover and live progress.
- Daily, weekly, monthly, and yearly recurring rules with idempotent posting.
- Savings goals with target dates and progress.
- Period reports with prior-period comparison, cash-flow trends, category breakdowns, and account balances.
- JSON backup and validated replacement restore with a durable automatic pre-restore snapshot.
- CSV transaction export and all-or-nothing import with dry-run previews, row-level errors, duplicate detection, transfer validation, and spreadsheet-formula neutralisation.
- Locale, base-currency, week-start, and theme preferences.

All monetary records use one ledger currency. The setting can be changed atomically only while the ledger is empty/zero; the app deliberately does not add unlike currencies or pretend to perform foreign-exchange conversion.

The application intentionally does not provide bank synchronization, exchange-rate conversion, tax filing, hosted access, or multi-user authentication. Those need external services and a different security model; this project is designed for private manual bookkeeping on one computer.

## Quick start

Install the prerequisites below, open PowerShell in the repository root, and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1
```

The launcher will:

1. Check for JDK 21 (`java` and `javac` from the same installation) and Node.js/npm.
2. Run `npm ci` in `frontend` when dependencies are missing or invalid, or when the lockfile hash has changed.
3. Detect a changed database-migration set and, when a closed local database already exists, acquire exclusive access and create a checksum-verified, atomically published backup before starting the backend.
4. Start the backend on loopback port 8080 with Gradle in no-daemon mode.
5. Wait until the transaction API responds, then start the Angular dev server on loopback port 4200 in the foreground.
6. Open the app in the default browser. Use `-NoBrowser` to skip that last step.

Keep the PowerShell window open while using the app. Press Ctrl+C to stop the frontend and the backend process tree. Backend output is written to `.local\backend.stdout.log` and `.local\backend.stderr.log`; `.local` is intentionally ignored by Git.

Open the app at <http://127.0.0.1:4200> (or <http://localhost:4200>). The API is at <http://127.0.0.1:8080>.

## Prerequisites

- Windows PowerShell 5.1 or PowerShell 7+
- JDK 21, including `javac` (a JRE alone is not enough; the Gradle build targets Java 21)
- Node.js 22.22.3+, 24.15+, or 26+ (the supported versions for the current Angular toolchain), which includes npm
- Internet access the first time Gradle or npm downloads dependencies
- A modern browser

If Java is installed in more than one location, set `JAVA_HOME` to the JDK folder, for example:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
java -version
javac -version
```

The launcher validates both tools and prints an actionable error before starting anything if a prerequisite is missing.

## Manual start

The one-command launcher is recommended. To run the two processes yourself, use two PowerShell windows from the repository root.

Manual backend startup bypasses the launcher's automatic migration workflow. Before the first manual start after pulling or changing migrations, stop every Finance Manager/H2 process and run the schema preflight:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1 -PreflightOnly
```

The preflight starts no process and deliberately leaves the migration marker pending. Then start the backend:

```powershell
cd backend
.\gradlew.bat --no-daemon bootRun --args="--server.address=127.0.0.1 --server.port=8080"
```

Frontend (second window):

```powershell
cd frontend
npm ci
npm start -- --host 127.0.0.1 --port 4200 --open
```

After the first install, `npm ci` is only needed again when dependencies need to be recreated or `package-lock.json` changes.

## Local data and backups

The backend runs from the `backend` directory, so H2 stores the database beside it:

- `backend\finance_manager.mv.db` — transaction data
- `backend\finance_manager.trace.db` — optional H2 diagnostic output (not ledger data)

These files are ignored by Git and remain on the machine between app runs. Do not copy, restore, or otherwise modify them while either process is running; H2 may have the files locked and a copy can be inconsistent.

When the launcher sees new or changed Flyway migrations—or a replaced database file—it refuses H2 lock/temp files, acquires exclusive access to the durable `finance_manager.mv.db`, copies it through a private partial directory, forces and checksum-verifies the copy, writes `SHA256SUMS.txt`, and only then publishes `backups\auto-before-schema-YYYYMMDD-HHMMSS-fff`. The marker fingerprints every migration resource recursively and the exact closed database content. It is saved only after the API has become ready and the backend writes a one-time, token-authenticated acknowledgement after graceful Spring/JPA/H2 shutdown completes. If graceful shutdown cannot be confirmed, the launcher still cleans up its own process tree but deliberately leaves the marker pending, so the next start takes another safety backup. If the database is open, a runtime sentinel remains, or any check fails, startup stops without migration. This protects schema upgrades, but it is not a substitute for regular backups.

The Settings & Data screen can export a portable JSON backup while the app is running. JSON restore validates the complete document first, then durably writes an automatic `backups\pre-restore-*.json` snapshot before replacing any records. A snapshot failure aborts the restore without changing the ledger. CSV is intended for transaction exchange; commit is all-or-nothing, so resolve every dry-run error first.

To make a private backup, stop the app first (Ctrl+C), then run this from the repository root:

```powershell
$source = (Resolve-Path -LiteralPath '.\backend\finance_manager.mv.db').Path
$backup = Join-Path (Get-Location) ("backups\finance-manager-" + (Get-Date -Format yyyyMMdd-HHmmss))
New-Item -ItemType Directory -Path $backup | Out-Null
$copy = Join-Path $backup 'finance_manager.mv.db'
Copy-Item -LiteralPath $source -Destination $copy
$sourceHash = (Get-FileHash -LiteralPath $source -Algorithm SHA256).Hash
$copyHash = (Get-FileHash -LiteralPath $copy -Algorithm SHA256).Hash
if ($sourceHash -ne $copyHash) { throw 'Backup checksum verification failed.' }
Set-Content -LiteralPath (Join-Path $backup 'SHA256SUMS.txt') -Value "$sourceHash  finance_manager.mv.db" -Encoding ASCII
```

The `backups` folder is ignored by Git. Store an additional copy outside the repository for important records.

To restore an H2-file backup, stop the app first. Set the first path to an existing backup directory. This recipe validates and stages the requested database before moving the current ledger aside, then installs the staged file on the same volume:

```powershell
$sourceDirectory = (Resolve-Path -LiteralPath '.\backups\finance-manager-YYYYMMDD-HHMMSS').Path
$sourceDb = Join-Path $sourceDirectory 'finance_manager.mv.db'
if (-not (Test-Path -LiteralPath $sourceDb -PathType Leaf)) { throw "Backup database is missing: $sourceDb" }

$stamp = Get-Date -Format yyyyMMdd-HHmmss
$stage = Join-Path (Get-Location) "backups\restore-stage-$stamp"
$beforeRestore = Join-Path (Get-Location) "backups\before-restore-$stamp"
New-Item -ItemType Directory -Path $stage, $beforeRestore | Out-Null
$stagedDb = Join-Path $stage 'finance_manager.mv.db'
Copy-Item -LiteralPath $sourceDb -Destination $stagedDb
if ((Get-FileHash -LiteralPath $sourceDb -Algorithm SHA256).Hash -ne (Get-FileHash -LiteralPath $stagedDb -Algorithm SHA256).Hash) {
    throw 'Restore staging checksum verification failed; the current database is untouched.'
}

$currentDb = Join-Path (Get-Location) 'backend\finance_manager.mv.db'
$currentTrace = Join-Path (Get-Location) 'backend\finance_manager.trace.db'
if (Test-Path -LiteralPath $currentDb -PathType Leaf) { Move-Item -LiteralPath $currentDb -Destination $beforeRestore }
if (Test-Path -LiteralPath $currentTrace -PathType Leaf) { Move-Item -LiteralPath $currentTrace -Destination $beforeRestore }
Move-Item -LiteralPath $stagedDb -Destination $currentDb
$schemaMarker = Join-Path (Get-Location) '.local\backend-schema.sha256'
Remove-Item -LiteralPath $schemaMarker -Force -ErrorAction SilentlyContinue
```

Replace `YYYYMMDD-HHMMSS` with the backup folder you want to restore. Restore a backup made by a compatible version of the app, and start the app only after the move completes. Removing the exact local schema marker forces the next launch to create a fresh pre-migration backup of the restored database. If the final move fails, the prior ledger remains in the printed/assigned `$beforeRestore` directory and can be moved back while the app is stopped.

## Verification

Run the same checks used by CI from the repository root:

```powershell
.\tests\start-local.tests.ps1

cd backend
.\gradlew.bat clean test --no-daemon

cd ..\frontend
npm ci
npm run build
npm test -- --watch=false --browsers=ChromeHeadless
npm audit
```

CI runs the backend and frontend suites on Linux, plus the Windows Gradle wrapper and launcher backup safeguards under both Windows PowerShell 5.1 and PowerShell 7.

## Troubleshooting

- **Java was not found / `JAVA_HOME` is invalid:** Install JDK 21, not only a JRE. Set `JAVA_HOME` to the JDK directory and open a new PowerShell window. Verify both `java -version` and `javac -version`.
- **Node.js or npm was not found / Node.js is unsupported:** Install Node.js 22.22.3+, 24.15+, or 26+ with npm, then open a new PowerShell window so PATH is refreshed.
- **`npm ci` fails:** Check the npm error for a network, proxy, or permissions problem. Re-run the launcher after fixing it; it does not use an unpinned `npm install`.
- **Port 8080 or 4200 is already in use:** Close a previous launcher or the known application using the port, then retry. You can inspect the owner with `Get-NetTCPConnection -LocalPort 8080` or `Get-NetTCPConnection -LocalPort 4200`.
- **The backend does not become ready:** Read `.local\backend.stderr.log` and `.local\backend.stdout.log`. Common causes are an unavailable Java toolchain, a port conflict, or a database left locked by another running instance.
- **The schema preflight reports a lock/runtime file:** Close every app, IDE, or H2 process using this ledger. Do not delete a lock/temp file until you have preserved the database and confirmed no process is running; an unclean shutdown may need investigation.
- **The browser did not open:** Browse manually to <http://127.0.0.1:4200>, or run `powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1 -NoBrowser`.
- **PowerShell blocks the script:** Use the exact quick-start command above, which bypasses the policy for that invocation only. It does not change the machine or user execution policy.

## Technology

- Frontend: Angular 22, TypeScript, and SCSS
- Backend: Spring Boot 4.1, Java 21, JPA, H2, and Flyway
- Build and automation: Gradle wrapper, npm lockfile, PowerShell launcher, and GitHub Actions
