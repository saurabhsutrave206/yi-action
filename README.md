# YI Connect

Android companion app for the original YI 4K (Z16) camera.

## Current features
- Connect to the camera control service at 192.168.42.1:7878 and obtain a session token.
- Start/stop the camera viewfinder and play the RTSP live feed using AndroidX Media3.
- Trigger photo capture (camera command 769).
- Start/stop video recording (camera commands 513/514).
- Query battery percentage and SD-card free space.
- Open the camera's HTTP root in an in-app media browser; file links can be downloaded to the Android Downloads folder.

## Build
GitHub Actions builds a debug APK on every push to main.
Open Actions → Build YI Connect APK → latest successful run → Artifacts → yi-connect-apk.

## Use
1. Power on the YI 4K and wait for its Wi-Fi to become available.
2. Connect the Android phone to the camera Wi-Fi. If Android says there is no internet, choose to stay connected.
3. Open YI Connect and tap CONNECT & LIVE VIEW.
4. Use PHOTO / RECORD for capture. Use BATTERY / SD CARD to query camera status.
5. MEDIA opens the camera's HTTP directory listing. Open DCIM and tap a media file to download it.

## Protocol notes
The camera control JSON protocol is reverse-engineered. The app uses the observed Z16 token response (msg_id 257), viewfinder commands (259/260), photo capture (769), video record (513/514), battery query (13), and free-space query (5). Camera firmware behavior can vary; inspect the in-app log if a command is rejected.
The RTSP endpoint is taken from the token response; Media3 handles RTSP playback. Media3 RTSP supports H.264/AAC/AC3 and RTP over UDP or interleaved TCP: https://developer.android.com/media/media3/exoplayer/rtsp

## Important
This is a community-built, unofficial app. It does not flash firmware or modify camera firmware. Camera settings editing is not included yet; it will be added only after reading the exact settings schema returned by the user's firmware.
