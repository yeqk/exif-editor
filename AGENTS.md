# AGENTS.md

This file gives coding agents and contributors the minimum repo-specific context needed to work safely in this project.

## Project Snapshot

- Android app project rooted at `EXIFEditor/`
- Single app module: `app`
- UI stack: Kotlin + Jetpack Compose + Material 3
- Current state: Android starter template with no EXIF editing implementation yet

## Important Paths

- App module config: `app/build.gradle.kts`
- Main activity: `app/src/main/java/io/github/yeqk/exifeditor/MainActivity.kt`
- Theme files: `app/src/main/java/io/github/yeqk/exifeditor/ui/theme/`
- App manifest: `app/src/main/AndroidManifest.xml`
- Resources: `app/src/main/res/`
- Version catalog: `gradle/libs.versions.toml`

## Build And Test

Run from the repository root.

- Windows: `.\gradlew.bat assembleDebug`
- Windows unit tests: `.\gradlew.bat testDebugUnitTest`
- Windows instrumentation tests: `.\gradlew.bat connectedDebugAndroidTest`

If Gradle wrapper commands fail because dependencies are missing, prefer fixing the environment or dependency configuration before changing app code.

## Editing Guidance

- Keep changes inside the existing Gradle multi-module structure unless there is a clear reason to add modules.
- Prefer Kotlin and Compose-first solutions for new UI.
- Keep package names under `io.github.yeqk.exifeditor`.
- Add strings to `app/src/main/res/values/strings.xml` instead of hardcoding user-facing text when the text becomes part of the real app UI.
- Treat EXIF metadata as user data: preserve original files unless the feature explicitly performs an in-place write and the UI makes that clear.
- For future EXIF logic, prefer small testable units outside of `MainActivity` rather than placing business logic directly in composables or activities.

## Files To Avoid Editing Unless Needed

- `local.properties`: machine-specific
- `.gradle/`, `build/`, `app/build/`: generated outputs
- Gradle wrapper files: change only when intentionally upgrading wrapper/runtime behavior

## Before Finishing Work

- Run the smallest relevant Gradle verification task for the change.
- Keep the working tree free of generated artifacts that should stay ignored.
- Update `README.md` if the project gains real setup steps or product behavior that contributors need to understand.
