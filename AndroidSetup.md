# How to Set Up an Android Development Environment

If you'd like to contribute to the Android project, but do not currently have a development environment setup, follow the instructions in this guide.

## Prerequisites

* [Android Studio](https://developer.android.com/studio/)

Install Android Studio with the default options if you do not already have it.

## Setting Up Android Studio

1. Open the `Source/Android` project in Android Studio, let any background tasks finish, and Android Studio will automatically download the required SDK components and tooling.
2. Use the hammer icon or **Build > Assemble 'app' Run Configuration** to compile the `:app` module, then choose **Build > Generate App Bundles or APKs > Generate APKs** to produce the APK in `Source/Android/app/build/outputs/apk`.

## Import the Dolphin code style

The project maintains a custom IntelliJ/Android Studio style file to keep Java and Kotlin formatting consistent.

* Go to **File > Settings > Editor > Code Style** (or **Android Studio > Settings > Editor > Code Style** on macOS).
* Click the gear icon and choose **Import Scheme**.
* Select `Source/Android/code-style-java.xml` from the repository.
* Ensure that Dolphin-Java is selected.

## Format code before opening a pull request

Before committing or submitting a pull request, reformat any Java or Kotlin files you modified:

* Use **Code > Reformat Code** (or press `Ctrl+Alt+L`/`⌥⌘L` on macOS) with the Dolphin code style selected.
* Re-run formatting after edits to keep spacing, imports, and wrapping consistent with the rest of the project.

## Compiling from the Command-Line

For command-line users, any task may be executed with `cd Source/Android` followed by `gradlew <task-name>`. In particular, `gradlew assemble` builds debug and release versions of the application (which are placed in `Source/Android/app/build/outputs/apk`).

This fork's supported TPUI companion target is a 64-bit ARM release build:

```powershell
cd Source/Android
./gradlew :app:assembleRelease `
  "-Pteknodolphin.applicationId=com.teknogods.teknodolphin" `
  "-Pteknodolphin.versionCode=1" `
  "-Pteknodolphin.versionName=1.0.0.1"
```

The APK is written to `Source/Android/app/build/outputs/apk/release`. The build requires JDK 17, Android platform/build-tools 37, NDK `30.0.15729638`, CMake `3.31.6` or newer, and recursively initialized Git submodules. Only `arm64-v8a` is packaged.

For a production-signed build, create the ignored `Source/Android/teknodolphin_keystore.properties` file:

```properties
storeFile=C:/secure/teknoparrot-release.keystore
storePassword=...
keyAlias=...
keyPassword=...
```

Without it, a local release uses Android's debug signer and is suitable only for static/local validation. Canonical GitHub releases require the shared TeknoParrot signing secrets and verify the expected certificate digest before publication.

## TeknoParrotUI companion contract

The release package is `com.teknogods.teknodolphin`. It intentionally has no launcher entry. TPUI explicitly starts `org.dolphinemu.dolphinemu.activities.EmulationActivity` using action `com.teknoparrot.dolphin.action.LAUNCH_GAME`; the activity and session-control receiver require the signature permission `com.teknoparrot.permission.BIND_BRIDGE`.

Launch extras use the `com.teknoparrot.dolphin.extra.*` namespace: `GAME_PATH`, `GAME_ID`, `PROFILE_NAME`, `INPUT_PAGE_PATH`, `CALLBACK_PACKAGE`, and `SESSION_TOKEN`. Query/stop actions are `QUERY_SESSION` and `STOP_GAME`; status broadcasts use `SESSION_STATUS`. `GAME_PATH` remains a canonical companion-owned identity path and is validated together with `GAME_ID` against the exact five-title allowlist. The companion resolves that identity to either a persisted Storage Access Framework document selected by the user or a legacy non-empty image under `files/TeknoParrot/games`. Persisted documents can remain on removable SD storage and are opened directly by Dolphin's Android content-URI file-descriptor backend; image bytes are not copied. Existing internal-copy users can select or change the document from TPUI Game Settings without deleting the legacy image. The legacy 4096-byte `TeknoParrot_JvsState.page` bridge remains under `files/TeknoParrot/bridge`.

The rolling updater release tag is `teknodolphin-android`; assets are named `teknodolphin-<numeric-version>-android-arm64.apk` with a matching `.sha256` sidecar.
