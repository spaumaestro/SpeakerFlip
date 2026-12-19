# SpeakerFlip

A tiny, power-efficient Android app that adds a **Quick Settings tile** to switch media
audio between your Bluetooth/wired device and the **phone speaker** - without turning
Bluetooth off. Made for HyperOS/MIUI, works on any Android 8.0+ device.

## How it works

Tapping the tile disconnects the **A2DP profile** of connected Bluetooth audio devices
(Bluetooth itself stays on, so watches/keyboard/mouse keep working). Android then
automatically routes media audio to the phone speaker. Tap again to reconnect.

No background services, no polling, no wake locks. It only does something when you tap.

## Permissions

**No ADB commands or special permissions required.** The app only uses the standard
`BLUETOOTH_CONNECT` runtime permission, which it requests via the normal Android dialog
on first launch.

## Build

1. Upload the contents of this folder to a GitHub repository.
2. The **Build APK** GitHub Action (`.github/workflows/build.yml`) runs automatically on
   push. Open the workflow run and download the `SpeakerFlip-debug` artifact.
3. Install the APK on your phone (allow "install unknown apps") or run
   `adb install app-debug.apk`.

## Usage

1. Open the app once and grant the Bluetooth permission.
2. Pull down the Quick Settings shade twice -> edit tiles -> add **"Speaker audio"**.
3. Tap the tile to force the phone speaker; tap again to return to Bluetooth/wired.

## Known limitations

- **Wired headsets**: forcing audio away from a *plugged-in* wired headset requires the
  signature-level `MODIFY_AUDIO_ROUTING` permission, which cannot be granted via
  `adb pm grant`. That part is best-effort (works with root/Shizuku only).
- Bluetooth switching works fully on a normal install.
- If a playing app keeps audio on the old route, pause/resume it once.
