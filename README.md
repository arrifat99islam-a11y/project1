# Call

A two-way video call app for Android. Both people must agree before a call starts,
and both people always see whether the camera is on.

## Consent rules built in
- A call starts only when the other person taps **Accept**.
- Video is sent only while both sides are in the call.
- The camera stops when the app goes to the background or the call ends.
- The other person always sees "Camera on" or "Camera off".
- There is no one-way or hidden viewing mode.

## Layout
- `server/`: Ktor WebSocket relay (a room holds two people). Deploy with the root `Dockerfile`.
- `app/`: Android app (Kotlin + Jetpack Compose + CameraX + OkHttp).
- `.github/workflows/build.yml`: builds the debug APK on every push to `main`.

## Setup
1. Deploy the server. Set the environment variable `RELAY_TOKEN` to a long random string.
2. In GitHub repo settings, add secrets:
   - `RELAY_URL`: for example `wss://your-server.example.com`
   - `RELAY_TOKEN`: the same token as the server
3. Push to `main`. Download `call-debug-apk` from the Actions tab and install it on both phones.
4. Both people enter the same room code (8+ characters) and press Connect.

## Customising
- Button and label text: `app/src/main/java/com/arrifat/call/MainActivity.kt` (`CallScreen`).
- Colours: the `lightColorScheme` call in `MainActivity.onCreate`.
- App name: `app/src/main/res/values/strings.xml`.
- Icon: `app/src/main/res/drawable/ic_launcher.xml` (replace with the mascot logo).

## Not yet included
- Screen sharing (planned as the next step; it needs a foreground service on Android 14+).
- Automatic reconnection after a network drop.
