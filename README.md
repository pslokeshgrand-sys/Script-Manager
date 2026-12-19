# Script Manager

A lightweight **Kotlin + XML** Material 3 Android application for safely importing, reviewing, trusting, and executing local `.sh` shell scripts with live stdout/stderr logging and optional root (`su`) detection.

## Features
- **Modern Material 3 UI** with edge-to-edge system bar handling and responsive spacing (`sw600dp` tablet support).
- **Light, Dark & Follow System themes** switchable from the toolbar.
- **Root permission detection** — passively checks standard `su` binary paths and lets you explicitly verify superuser access (`su -c id`).
- **Import & manage `.sh` files** via Android's Storage Access Framework (no broad storage permissions required). Imported files are normalized to Unix line endings (`\n`) and stored in private app storage.
- **Content preview before execution** — line-numbered, copyable monospace viewer.
- **Trust & confirmation gate** — imported scripts start as *Untrusted*. Execution requires both marking the script as trusted and confirming an execution dialog showing the shell mode (`sh` vs `su`).
- **Live output & error logs** — concurrent `stdout` and `stderr` streaming, color-coded entries, exit codes, duration, clear & copy actions.
- **Stop running scripts** at any time with graceful termination and forced fallback.

## Project Architecture
Single-module lightweight MVVM:
- `data/model/` — `ScriptItem`, `RootStatus`, `LogEntry`, `ExecutionState`
- `data/` — `RootDetector`, `ScriptRepository`, `ScriptRunner`
- `viewmodel/` — `MainViewModel`, `ScriptDetailViewModel`
- `ui/` — `ScriptDetailActivity`, `ScriptAdapter`, `ThemeDialogHelper`, `MainUiState`
- `util/` — `Formatters`, `ThemePreferences`

## Build APK with GitHub Actions CI
This project includes [.github/workflows/build-apk.yml](.github/workflows/build-apk.yml) so you can build APKs without installing Android Studio or Gradle locally (ideal for Termux on Android).

1. Initialize Git and push this folder to a GitHub repository:
   ```bash
   cd ~/MyProject
   git init
   git add .
   git commit -m "Initial Script Manager Android project"
   git branch -M main
   git remote add origin https://github.com/<your-username>/<your-repo>.git
   git push -u origin main
   ```
2. Open your repository on GitHub → **Actions** tab → select the **Build Android APK** workflow run.
3. Once it finishes, download the **`script-manager-debug-apk`** artifact, extract `app-debug.apk`, and install it on your Android device.

## Tech Stack
- **Kotlin** `2.0.21` • **AGP** `8.7.3` • **Gradle** `8.10.2` • **JDK** `17`
- **minSdk** `24` (Android 7.0) • **targetSdk / compileSdk** `35`
- **ViewBinding**, **Material 3**, **AndroidX Core/AppCompat/Activity/Lifecycle/RecyclerView/ConstraintLayout**, **Coroutines**
