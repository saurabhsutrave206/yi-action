# YI Connect — Diagnostic APK 0.1

A small Android diagnostic app for testing TCP reachability to an original YI 4K camera at `192.168.42.1:7878`.

## Important limitations
- This is a diagnostic prototype, not the finished camera app.
- The TCP test only checks whether the camera control port accepts a connection.
- The token request is experimental. The YI protocol may require binary framing or a different message terminator; a timeout does not prove the camera is incompatible.
- No recording, settings changes, or firmware modifications are performed.
- The RTSP URL has not been verified for this camera/firmware.

## Build using GitHub Actions
1. Create a new empty GitHub repository, e.g. `yi-connect-android`.
2. Extract this ZIP on your computer.
3. Upload all extracted files and folders to the repository root, including `.github/workflows/android.yml`.
4. Commit to the `main` branch.
5. In GitHub, open Actions → Build Android APK → Run workflow.
6. Wait for the successful run.
7. Open that run and download the `yi-connect-diagnostic-apk` artifact.
8. Extract the downloaded artifact ZIP. It contains `app-debug.apk`.
9. Transfer `app-debug.apk` to the Pixel 9a and install it. Allow installation from the file manager/browser if Android asks.

## Test
1. Connect Pixel to the YI camera Wi-Fi and choose to stay connected without internet.
2. Open YI Connect Diagnostic.
3. Tap Test camera control connection and note the result.
4. Only if that succeeds, tap Send token request (experimental).
5. Share the complete diagnostic log. Do not share Wi-Fi passwords.

## Build environment
GitHub Actions uses JDK 17, Android Gradle Plugin 8.7.3, Kotlin 2.0.21 and Android SDK 35.
