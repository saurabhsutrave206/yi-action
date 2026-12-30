# YI Connect

Unofficial Android companion app for the original YI 4K (Z16), tested by the owner with firmware 1.10.9 build 2748r and a Pixel 9a.

## App sections
- **Photo:** live view, photo size/quality controls, capture button.
- **Video:** live view, resolution/quality/standard controls, start/stop recording.
- **Gallery:** scans the camera HTTP DCIM folders, displays photo thumbnails and video poster frames when the camera serves a readable MP4, opens photo/video previews, and downloads originals to the phone's Pictures or Movies folder under YI Connect.
- **Settings:** reads the camera's configuration and available setting choices from the camera itself, then sends selected values back to the camera.
- **Status:** battery percentage is shown in the header.

## Build
GitHub Actions builds a debug APK on pushes to main.
Open Actions → Build YI Connect APK → latest successful run → Artifacts → yi-connect-apk.

## Use
1. Power on the YI 4K and wait for its Wi-Fi.
2. Connect the Android phone to the camera Wi-Fi. If Android says there is no internet, choose to stay connected.
3. Tap CONNECT CAMERA / LIVE VIEW.
4. Use PHOTO and VIDEO tabs for capture. The photo command waits for the camera's photo_taken event rather than expecting a msg_id 769 acknowledgement.
5. Use GALLERY → REFRESH to scan DCIM. Tap an item to preview or download it.
6. Use SETTINGS to load firmware-exposed values and options. Not every setting is supported in every camera mode.

## Protocol
The app uses the camera's JSON control service at 192.168.42.1:7878. Commands include token 257, viewfinder 259, photo 769, record start/stop 513/514, get settings 3, get setting choices 9, set setting 2, and battery 13. The photo capture workflow switches system_mode to capture and waits for the asynchronous photo_taken event, which includes the saved camera path.
The RTSP URL is read from the token response; AndroidX Media3 handles the live feed and MP4 preview.

## Limitations
This is an unofficial community app. Camera firmware may expose different settings and media directory layouts. The app does not flash or modify camera firmware. Some video poster thumbnails may not be available until the camera's HTTP server can provide the MP4 frame; the video itself can still be opened in the preview player.
