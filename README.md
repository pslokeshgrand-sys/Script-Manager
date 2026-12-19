# Advanced Root Script Manager

A modern **Kotlin + XML** Material 3 Android application for importing, editing, securing, deploying, and executing shell (`.sh`) scripts with root (`su`) and standard shell (`sh`) modes, live output streaming, permission management, and an integrated terminal.

## Features

### 1. Core Script Management
- Import any `.sh` file via Android Storage Access Framework (no broad storage permission required on Android 8–15).
- Create & edit scripts in-app with line numbers, **shell syntax highlighting**, 6 starter templates, and unsaved-changes guard.
- Search scripts by name, category, or description; filter (`All`, `Pinned`, `Trusted`, `Root`, `Untrusted`) and sort (`Recent`, `Name`, `Last run`, `Highest risk`).
- Automatic root detection (**Magisk**, **KernelSU**, **APatch**, **SuperSU**, generic `su`), `su` version, **BusyBox** path, and **SELinux** status.
- Real-time `stdout` / `stderr` / `stdin` execution console with exit codes, durations, timeout support, and stop button.

### 2. Root Script & Permission Management (`PermissionManagerActivity`)
- Managed by [RootCommandManager.kt](app/src/main/java/com/example/scriptmanager/data/RootCommandManager.kt) with single-quoted path escaping and directory safety checks.
- Copy / re-sync selected scripts into `/data/local/tmp/` (configurable in Settings).
- Configurable default permission (**`700`** owner-only default for security, or **`755`** when needed).
- Displays current octal & symbolic permissions (`700` / `-rwx------`), file owner:group, and exact paths for both app storage and `/data/local/tmp/`.
- One-tap **Reset to `700`**, **`755`**, **Remove tmp copy**, and safe delete (**App only** or **Delete both**), all gated by confirmation dialogs.
- No undeletable files, anti-removal mechanisms, or owner lockouts.

### 3. Script Protection & History
- **Trusted Scripts**: Imported scripts always start *Untrusted* and are never executed silently.
- **SHA-256 Integrity Check**: Detects unexpected external modifications, auto-revokes trust, and blocks execution until reviewed.
- **Static Risk Analyzer**: Flags **High / Medium / Low** risk patterns (`rm -rf /`, `dd of=/dev/`, `mkfs`, `fastboot`, `curl|sh`, `setenforce 0`, `chmod 777`, `reboot`, etc.) with line numbers before running.
- **Execution History** (`ExecutionHistoryActivity`): Persists up to 100 runs with exit codes, durations, args, and viewable/shareable logs.
- **Backup & Restore**: Export/import script library as JSON (restored scripts always default to *Untrusted*).

### 4. Integrated Terminal (`TerminalActivity`)
- Switch between **Standard Shell (`sh`)** and **Root Shell (`su`)** modes.
- Live streaming output with color-coded `stdout`, `stderr`, command, and system lines.
- Persistent **command history** picker & clear action, **Stop** button, copy & share output.

### 5. Settings (`SettingsActivity`) & Material 3 UI
- Modern dashboard with root status banner, quick-access tiles (**Terminal**, **Permissions**, **Logs**, **Settings**), Light / Dark / Follow System themes, edge-to-edge layout, and `sw600dp` tablet spacing.
- Configure default permission (`700` / `755`), default deploy directory (`/data/local/tmp`), default timeout, and default `--mount-master` flag.

## Build Instructions (Android Studio or GitHub Actions)
- **Requirements**: JDK `17`, Android SDK `35`, Gradle `8.10.2`, AGP `8.7.3`, Kotlin `2.0.21`.
- **SDK Levels**: `minSdk = 26` (Android 8.0) • `compileSdk / targetSdk = 35`.
- **Android Studio**: Open this folder, sync Gradle, and run or build `app-debug.apk`.
- **GitHub Actions CI**: Push to `main` to trigger [.github/workflows/build-apk.yml](.github/workflows/build-apk.yml) (`gradle testDebugUnitTest assembleDebug`), then download the **`script-manager-debug-apk`** artifact from the **Actions** tab.
