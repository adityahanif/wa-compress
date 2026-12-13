# WA Compress

Small Android app that re-encodes a video into the format WhatsApp uses for status updates, so WhatsApp doesn't have to compress it again.

WhatsApp re-compresses every video you upload to a status. That second pass is where the quality drop happens. If the video already matches WhatsApp's target format, the result stays much closer to the original.

## What it does

- Scales the short side down to 720p (never upscales)
- Drops frames to 30fps
- Encodes H.264 video at ~8 Mbps with AAC audio
- Tone-maps HDR to SDR, since HDR statuses look washed out in WhatsApp
- Saves the result to `Movies/WA Compress/` in the gallery

## Requirements

- Android 10 (API 29) or newer — the app writes to the gallery through MediaStore, so no storage permission is needed
- Build: JDK 17, Android SDK 35, Gradle 8.10.2

## Usage

1. Open the app and tap **Pick video**, or share a video to it from the Gallery's share sheet.
2. Wait for the progress bar to finish.
3. Tap **Share to WhatsApp**.

When posting the status inside WhatsApp, make sure the **HD** button is on — otherwise WhatsApp still scales the video down.

The compressed file is also available directly from `Movies/WA Compress/` in your gallery.

## Build

The repository has no Gradle wrapper, so use a local Gradle install:

```sh
gradle assembleRelease
```

The APK is written to `build/outputs/apk/release/`. The release build is signed with the debug keystore so it can be installed straight away; it is not suitable for the Play Store.

The GitHub Actions workflow in `.github/workflows/build.yml` runs the same command on every push and uploads the APK as a build artifact.

## Technical notes

| Item | Value |
| --- | --- |
| Package / applicationId | `id.compress.wa` |
| Min / target / compile SDK | 29 / 35 / 35 |
| Video | H.264, ~8 Mbps, 720p short side, 30fps |
| Audio | AAC |
| Encoding engine | AndroidX Media3 Transformer 1.6.1 |

## Project layout

```
build.gradle                          Android app module config
settings.gradle                       Project name and repositories
src/main/AndroidManifest.xml          App entry point, launcher and SEND intent
src/main/java/id/compress/wa/MainActivity.java   All app logic
src/main/res/drawable/ic_launcher.xml Adaptive icon
.github/workflows/build.yml           CI: build release APK
```
