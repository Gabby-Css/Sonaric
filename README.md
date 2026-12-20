# Sonaric

A voice recorder for Android with real noise removal and a built-in music mixer. Built and tuned for the Samsung Galaxy A06. Works on any phone with Android 10 or newer.

![Sonaric logo](docs/logo.png)

## What it does

**Recording**
- Five quality levels: Low (AAC 64 kbps, 22 kHz), Medium (AAC 128 kbps), High (AAC 192 kbps), Very high (AAC 256 kbps, 48 kHz) and Ultra high (lossless 16-bit WAV, 48 kHz).
- Keeps recording with the screen off. A notification gives you Pause, Marker and Stop.
- Pause and resume inside one file. Add markers while you record and jump to them later.
- Four profiles: Voice, Lecture (far-away speaker, extra gain), Studio and Music (raw, nothing added).
- Choose the microphone: phone, wired headset or USB.
- Stops safely when storage is nearly full and keeps what was recorded.

**Music while recording**
- Pick songs from your phone and play them while you record.
- Volume, loudness boost (up to +12 dB), loop, previous, next and seek.
- Music can start by itself when recording starts.
- Tells you when to use headphones, and offers Echo cancel if you use the speaker.

**Noise removal**
- Live: a spectral denoiser with adaptive noise tracking runs while you record. Strength goes from light to strong.
- Rumble filter (90 Hz high-pass), automatic volume leveling, input boost and a limiter that stops clipping.
- Clean a file: remove noise from any audio file on your phone, normalise the loudness, trim the start and end. A new copy is saved and the original is never touched.

**Library**
- Waveform player with 0.75x to 2x speed, share, rename and delete.
- Recordings are saved in `Recordings/Sonaric`, so Files, Gallery and other apps can open them. No storage permission is needed.

Everything runs on the phone. There is no account, no internet permission and no analytics.

## Install

Download `Sonaric-vX.Y.Z.apk` from the [Releases](../../releases) page on your phone, open it, allow installs from your browser or Files app if Android asks, and tap Install.

## Release (GitHub Actions)

1. Push this repository to GitHub.
2. Add the signing secrets (see below). Without them the build still works, but it uses a one-off key.
3. Create the release in one of two ways:
   - Push a tag: `git tag v1.0.0 && git push origin v1.0.0`
   - Or open **Actions > Release APK > Run workflow** and enter a version like `1.0.0`.

The workflow runs the unit tests, builds the signed release APK, checks the signature with `apksigner`, and publishes `Sonaric-vX.Y.Z.apk` plus a `.sha256` file to a GitHub release.

The version code is `major * 10000 + minor * 100 + patch`, so each part must be 0 to 99.

### Signing secrets

Add these in **Settings > Secrets and variables > Actions**:

| Secret | Value |
| --- | --- |
| `SONARIC_KEYSTORE_B64` | The keystore file, base64 encoded |
| `SONARIC_KEYSTORE_PASSWORD` | Keystore password |
| `SONARIC_KEY_ALIAS` | Key alias |
| `SONARIC_KEY_PASSWORD` | Key password (same as the keystore password for a `.p12` file) |

Make a keystore and encode it:

```bash
keytool -genkeypair -v -storetype PKCS12 -keystore sonaric-release.p12 -alias sonaric \
  -keyalg RSA -keysize 2048 -validity 36500 -dname "CN=Sonaric, O=Sonaric, C=GH"
base64 -w0 sonaric-release.p12
```

Keep the keystore and its password somewhere safe. If you lose them, you can still release, but phones that have the old version must uninstall before installing the new one. Keystores are git-ignored and never committed.

## Build on your own computer

You need JDK 17 and the Android SDK (platform 35).

```bash
./gradlew testDebugUnitTest      # DSP unit tests
./gradlew assembleDebug          # app/build/outputs/apk/debug/
SONARIC_KEYSTORE_FILE=/path/sonaric-release.p12 \
SONARIC_KEYSTORE_PASSWORD=... SONARIC_KEY_ALIAS=sonaric SONARIC_KEY_PASSWORD=... \
./gradlew assembleRelease -PappVersionName=3.3.0 -PappVersionCode=30300
```

## How it is built

| Part | Where |
| --- | --- |
| Recording engine (AudioRecord, pause, markers, level meter) | `audio/RecorderEngine.kt` |
| Foreground service, notification, wake lock | `service/RecordingService.kt` |
| AAC (.m4a) and WAV writers | `audio/Sinks.kt` |
| Music mixer | `audio/MusicController.kt` |
| Noise removal (pure Java, no Android classes) | `dsp/` |
| Offline clean-up | `audio/Enhancer.kt`, `audio/AudioDecoder.kt` |
| Screens (Jetpack Compose) | `ui/` |

The noise remover is a 512-point spectral Wiener filter with minimum-statistics noise tracking, decision-directed smoothing and a gain floor set by the strength control. On a desktop JVM it runs about 200 times faster than real time, so it keeps up easily on the A06.

## Tips for the A06

- Turn on **Keep the screen on** if you want to watch the level meter. Recording continues with the screen off either way.
- Samsung may stop background apps to save battery. If a long recording ever stops, open the Battery settings (Background usage limits on recent One UI versions) and make sure Sonaric is not in the sleeping or deep sleeping apps.
- Ultra high is lossless WAV and uses about 330 MB per hour. High is a good balance for most uses.
- Recording with music through the loudspeaker lets the music leak into the microphone. Use headphones, or turn on Echo cancel.

## License

Add a license of your choice before sharing the code publicly.
