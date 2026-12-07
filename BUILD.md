# Building Wardrobe for Android

Wardrobe runs on Android 9 (API 28) and later. The application ID is `app.personalwardrobe`. For installation and in-place updates, see the [README](README.md).

## Android Studio

Open the project in Android Studio and allow the Gradle sync. The project uses Android Gradle Plugin 8.7.3, Gradle 8.9 and Android SDK 35. Run `.\gradlew.bat :app:assembleDebug` to build a debug APK. Use an emulator or a separate test device for debug builds.

## Build a signed release on Windows

Install a JDK 17 or 21 with `java`, `javac`, `jar` and `keytool` on PATH. Install **Android SDK Platform 35** and **Android SDK Build-Tools 35.0.0** using the Android Studio SDK Manager.

For the official app, use the signing identity from the previous release. Keep the keystore and its password file in a private local directory with a separate private backup.

```powershell
.\Build-Apk.ps1 -SdkRoot "$env:LOCALAPPDATA\Android\Sdk" -SigningDirectory "..\.wardrobe-signing-private"
```

The script reads the version and application ID from `app/build.gradle`, compiles, aligns and signs the APK, verifies the result and writes `Wardrobe.apk` at the project root. The public release certificate SHA-256 fingerprint is `247825e39952902f09099bb364cc48a91a1048be60b73a7610615f0235797ed1`.

For a new independent distribution, use `.\Build-Apk.ps1 -InitializeSigning` once and build with its newly created key. Android requires a compatible signing identity to update an installed app in place.

## Publish the next version

1. Increase `versionCode` in `app/build.gradle` and give `versionName` the new numeric major.minor.patch version.
2. Build and verify the signed APK. Check a fresh install with an empty closet and an in-place update with existing wardrobe data.
3. Commit the source for that build. On GitHub, create a **published, stable release** tagged `v<versionName>` at that commit. Add the release notes and attach the signed **Wardrobe.apk**. Make it the latest release.
4. Check **Settings → Updates** on the previous version that supports update checks. Verify that the displayed version, notes and download match the release.

The permanent first-install link is the [latest release](https://github.com/KonkalaSudheerReddy/wardrobe-android/releases/latest). The app reads its release details when the user taps **Check for updates**. It opens the official APK in the browser and the user confirms installation in Android. For update testing with a USB-connected test device, use `adb install -r Wardrobe.apk` to preserve app data.

App builds start with an empty closet. Existing items, including anything added in an older build, keep their stored photo references when the app updates.
