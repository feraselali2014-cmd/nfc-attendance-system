# Android Build and Installation

Target device: Samsung Galaxy S23 Ultra (Android 13 or later). Minimum supported Android version: 8.0 (API 26). The app requires an NFC reader.

## 1. Install the ready-made APK

The delivery contains `NfcAttendance-<version>-debug.apk`, built by the CI pipeline.

1. Copy the APK to the phone (USB, email or cloud drive).
2. Open it on the phone. Android asks to allow installing apps from this source: allow it for the file manager you used.
3. Open **NFC Attendance**.
4. Make sure NFC is on: **Settings > Connections > NFC and contactless payments**.

The debug APK is signed with a debug key. It is fully functional, but for long-term production use build a release APK signed with your own key (section 4), because Android will only install updates signed with the same key.

## 2. First start

1. **Backend Setup**: enter the Supabase Project URL and the anon (public) key (see `SUPABASE_SETUP.md`, section 8).
2. **Sign in** with the device account (role DEVICE) or an administrator account.
3. The app downloads employees, tags and settings. Tap **Start NFC Scanning**.

## 3. Build from source on Windows 11

Requirements: Android Studio (Ladybug 2024.2 or newer), which includes JDK 17+ and the Android SDK.

1. Unzip the project and open **Android Studio > Open** > select the `android` folder.
2. Android Studio creates `android/local.properties` with your SDK path. If you want, copy the lines from `local.properties.example` to pre-fill the backend URL and anon key.
3. Let Gradle sync finish (it downloads Gradle 8.11.1, AGP 8.7.3 and the libraries; internet required). If the IDE asks to install **Android SDK Platform 35**, accept.
4. Build: **Build > Build App Bundle(s) / APK(s) > Build APK(s)**. Output: `android/app/build/outputs/apk/debug/app-debug.apk`.
5. To install directly: enable **Developer options > USB debugging** on the phone, connect it, select it in the device list and click **Run**.

Command line (PowerShell in the `android` folder):

```powershell
.\gradlew.bat :core:test :app:testDebugUnitTest   # run the tests
.\gradlew.bat :app:assembleDebug                  # build the debug APK
```

## 4. Signed release APK

1. **Build > Generate Signed App Bundle / APK > APK > Create new...** keystore. Keep the keystore file and passwords safe and outside the project folder; losing them means future updates cannot be installed over the existing app.
2. Choose the **release** build variant and finish. Output: `android/app/build/outputs/apk/release/app-release.apk`.
3. Never commit the keystore (`*.jks` is in `.gitignore`).

## 5. Samsung-specific notes

- Battery: to keep background synchronisation reliable, set **Settings > Apps > NFC Attendance > Battery > Unrestricted**.
- Reader Mode is only active while the app is on screen and "Start NFC Scanning" or verification mode is selected. While the app is in the background the phone behaves normally.
- The NFC antenna of the S23 Ultra is in the middle of the back, slightly above the centre. Hold the 25 mm sticker there for about half a second.
- Phone cases thicker than about 3 mm or with metal parts can prevent reading.
- Keep automatic date and time on: attendance times come from the phone clock, and the server rejects timestamps more than 10 minutes in the future.

## 6. Project structure

```
android/
  settings.gradle.kts, build.gradle.kts, gradle/libs.versions.toml   (versions in one place)
  core/   Plain Kotlin: AttendanceRules, AttendanceStatusReport, SyncReconciler, TimeFormatting, TagUid + tests
  app/    Android app: ui/, nfc/, data/local (Room), data/remote (Supabase), data/repository, sync/ (WorkManager), feedback/
          src/test: Robolectric + MockWebServer integration tests of offline registration and synchronisation
```
