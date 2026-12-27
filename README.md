# Call by ALY BASSEM

An Android application prototype for nearby, router-free communication using Google Play Services Nearby Connections (`P2P_STAR`). The app has no Internet permission and does not use a server or mobile data for peer communication. Nearby Connections and Google Play Services must be available on both phones.

## Current implementation

- First-launch display-name and avatar-color setup, with an English/Arabic layout toggle.
- Runtime nearby permissions for Android 10–15 and a discovery/advertising screen that shows the peer's display name and model.
- Incoming connection acceptance/rejection and direct peer connections.
- Text messages, local Room history, timestamps, send status, and typing indicators.
- Hold-to-record AAC voice notes, file-payload transfer, and local playback.
- Voice calls with 16 kHz mono PCM `AudioRecord`/`AudioTrack` streams, echo cancellation when supported, mute and speakerphone controls.
- Video calls using CameraX, low-resolution JPEG frame payloads, audio streams, camera switching, and a draggable local preview.
- A GitHub Actions workflow that builds a temporarily signed release APK and uploads it as `Call-by-ALY-BASSEM-APK`.

## Build

Use JDK 17 and Android SDK Platform 35 / Build Tools 35.0.0:

```bash
./gradlew --no-daemon assembleDebug
```

The CI release APK is signed with an ephemeral key that is intentionally discarded after the workflow. It is suitable for testing, not as a stable signing identity for future app upgrades.

## Device verification

This source tree is an initial implementation and has not been validated on physical Android devices. Nearby radio negotiation, audio latency/echo, CameraX frame transfer, and OEM-specific permission behavior must be tested on multiple real Android 10–15 devices before production release. The video mode sends bounded 320×240 JPEG frames as Nearby byte payloads; it is a low-bandwidth prototype, not a production video codec or adaptive media transport.