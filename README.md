# Personal Finance Manager

A small, single-user finance tracker for running locally on Windows. It stores transactions in a local H2 database and provides a browser UI for viewing and editing them.

This is a local utility, not a hosted service. It has no user accounts or multi-user isolation. Keep it on your own computer; do not bind it to `0.0.0.0`, forward its ports, or expose it to a network without adding authentication and a security review.

It supports recording income and expenses, filtering transactions, and viewing daily, weekly, monthly, and yearly summaries.

## Quick start

Install the prerequisites below, open PowerShell in the repository root, and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1
```

The launcher will:

1. Check for JDK 21 (`java` and `javac` from the same installation) and Node.js/npm.
2. Run `npm ci` in `frontend` when dependencies are missing or invalid, or when the lockfile hash has changed.
3. Start the backend on loopback port 8080 with Gradle in no-daemon mode.
4. Wait until the transaction API responds, then start the Angular dev server on loopback port 4200 in the foreground.
5. Open the app in the default browser. Use `-NoBrowser` to skip that last step.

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

Backend:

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
- `backend\finance_manager.trace.db` — optional H2 trace output

These files are ignored by Git and remain on the machine between app runs. Do not copy, restore, or otherwise modify them while either process is running; H2 may have the files locked and a copy can be inconsistent.

To make a private backup, stop the app first (Ctrl+C), then run this from the repository root:

```powershell
$backup = Join-Path (Get-Location) ("backups\finance-manager-" + (Get-Date -Format yyyyMMdd-HHmmss))
New-Item -ItemType Directory -Path $backup -Force | Out-Null
Copy-Item -Path .\backend\finance_manager* -Destination $backup -Force
```

The `backups` folder is ignored by Git. Store an additional copy outside the repository for important records.

To restore a backup, stop the app first. The following preserves the current database in a timestamped folder before copying the saved H2 files back:

```powershell
$beforeRestore = Join-Path (Get-Location) ("backups\before-restore-" + (Get-Date -Format yyyyMMdd-HHmmss))
New-Item -ItemType Directory -Path $beforeRestore -Force | Out-Null
Get-ChildItem -LiteralPath .\backend -Filter 'finance_manager*' -File | Move-Item -Destination $beforeRestore -Force
Copy-Item -Path .\backups\finance-manager-YYYYMMDD-HHMMSS\finance_manager* -Destination .\backend -Force
```

Replace `YYYYMMDD-HHMMSS` with the backup folder you want to restore. Restore a backup made by a compatible version of the app, and start the app only after the copy is complete.

## Troubleshooting

- **Java was not found / `JAVA_HOME` is invalid:** Install JDK 21, not only a JRE. Set `JAVA_HOME` to the JDK directory and open a new PowerShell window. Verify both `java -version` and `javac -version`.
- **Node.js or npm was not found / Node.js is unsupported:** Install Node.js 22.22.3+, 24.15+, or 26+ with npm, then open a new PowerShell window so PATH is refreshed.
- **`npm ci` fails:** Check the npm error for a network, proxy, or permissions problem. Re-run the launcher after fixing it; it does not use an unpinned `npm install`.
- **Port 8080 or 4200 is already in use:** Close a previous launcher or the known application using the port, then retry. You can inspect the owner with `Get-NetTCPConnection -LocalPort 8080` or `Get-NetTCPConnection -LocalPort 4200`.
- **The backend does not become ready:** Read `.local\backend.stderr.log` and `.local\backend.stdout.log`. Common causes are an unavailable Java toolchain, a port conflict, or a database left locked by another running instance.
- **The browser did not open:** Browse manually to <http://127.0.0.1:4200>, or run `powershell -NoProfile -ExecutionPolicy Bypass -File .\start-local.ps1 -NoBrowser`.
- **PowerShell blocks the script:** Use the exact quick-start command above, which bypasses the policy for that invocation only. It does not change the machine or user execution policy.

## Technology

- Frontend: Angular, TypeScript, and SCSS
- Backend: Spring Boot, JPA, and H2
