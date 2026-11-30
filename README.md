<div align="center">

<img src="docs/assets/banner.png" alt="WAudioSticker — Sound stickers, video series and WhatsApp bot" width="100%" />

[![Android Build](https://github.com/t6mas/WAudioSticker/actions/workflows/android-build.yml/badge.svg)](https://github.com/t6mas/WAudioSticker/actions/workflows/android-build.yml)
![Version](https://img.shields.io/badge/version-17.0.0-8B7CFF)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-6574CD)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)

**Create animated WhatsApp stickers with synchronized audio — directly on your Android device.**

[User Guide](docs/USER_GUIDE.md) · [Architecture](docs/ARCHITECTURE.md) · [Changelog](CHANGELOG.md) · [Releases](https://github.com/t6mas/WAudioSticker/releases)

[Español](README_ES.md)

</div>

---

## Overview

**WAudioSticker** is an Android sticker studio built with Kotlin and Jetpack Compose. It combines a touch-first editor, a searchable sticker library, two WebP conversion engines, and an optional WhatsApp bot powered by an embedded Node.js/Baileys runtime.

The app is designed to keep media processing on-device. The WhatsApp engine and bot worker run locally in a dedicated Android foreground service; no WAudioSticker-hosted backend is required.

> **Current source release:** `17.0.0` · `versionCode 72` · `arm64-v8a` only · Android 8.0+ (`minSdk 26`).

## Highlights

<table>
<tr>
<td width="50%">

### 🎬 Sticker editor
- Video preview and frame-based trim timeline.
- Sound-synced animated stickers.
- Text, filters, crop modes and custom fonts.
- 2×2 / 3×3 grids and automatic 10-second video series.
- Cooperative processing cancellation and Undo / Redo.

</td>
<td width="50%">

### 🎨 Creative tools
- HSV, HEX and RGB color selection.
- Multi-stop linear and radial gradients.
- Text and outline styling.
- Tenor GIF search.
- Lottie feedback animations.

</td>
</tr>
<tr>
<td width="50%">

### 🗂️ Sticker library
- Masonry-style gallery with search and filters.
- Folders with collage covers.
- Multi-select and batch actions.
- `.stks` pack import and export.
- Radial actions and compact/list layouts.

</td>
<td width="50%">

### 🤖 On-device WhatsApp bot
- Static, animated and sound-sticker workflows.
- Accepts media sent as WhatsApp documents.
- Bilingual `!help` / `!ayuda` output.
- Keep-alive, reconnect backoff and Signal-session refresh.
- Pairing and unlink controls in the app.

</td>
</tr>
</table>

## Screenshots

| Editor & trim timeline | Color & gradient studio | Library & radial menu |
|:---:|:---:|:---:|
| ![Editor](docs/screenshots/01_editor.png) | ![Color Studio](docs/screenshots/02_color_studio.png) | ![Library](docs/screenshots/03_library_pinterest.png) |

| Folder collages | WhatsApp bot | Settings |
|:---:|:---:|:---:|
| ![Folders](docs/screenshots/04_folders_collage.png) | ![WhatsApp Bot](docs/screenshots/05_whatsapp_bot.png) | ![Settings](docs/screenshots/06_settings.png) |

## Getting started

### Install the app

1. Open the [GitHub Releases](https://github.com/t6mas/WAudioSticker/releases) page.
2. Download the latest `arm64-v8a` APK.
3. Install it on an Android 8.0+ device. Android may ask you to allow installation from your browser or file manager.
4. Open WAudioSticker and grant the permissions requested by the features you use.

The repository's GitHub Actions workflow builds a **Debug APK** artifact. A signed, production-ready release APK must be created and signed separately by the maintainer.

### Create your first sticker

1. Open the **Editor** tab and import a photo or video.
2. For a video, use the timeline handles to choose the segment. Animated stickers are limited by WhatsApp's sticker constraints; the app's encoder targets a 512 × 512 WebP output and a 500 KiB sticker size ceiling.
3. Customize the crop, background, text, colors, gradients or other available effects.
4. Enable audio when the source and workflow support it, then create the sticker.
5. Save it to your library or send it to your own chat / selected WhatsApp destination.

Use the **Audio** tab for the app's audio tools. The **Library** tab is where you can search, organize, batch-select, import and export sticker packs.

## WhatsApp bot tutorial

The bot runs on the Android device. Keep the app's WhatsApp engine running while you want the bot to respond.

### 1. Link WhatsApp

1. Open the **WhatsApp** tab.
2. Tap **Start engine**.
3. Enter your phone number with its country code, digits only (do not include `+`).
4. Tap **Pair** and wait for the pairing code.
5. On your phone, open WhatsApp → **Linked devices** → **Link a device** → choose the phone-number linking option (the exact wording can vary by WhatsApp version) and enter the code.
6. Return to WAudioSticker and confirm that the status shows **WhatsApp Connected**.

### 2. Enable the bot

Turn on the **Bot** switch in the WhatsApp tab. Messages sent to the linked WhatsApp account can now trigger the commands below. The bot and your personal **Self Chat** setting are separate controls.

### 3. Use a command

You can put a command in a media caption or reply to a media message with the command.

| Command | What it does | Accepted input |
|:--|:--|:--|
| `!s` / `!sticker` | Creates a sticker. Videos can retain synchronized audio where supported. | Photo, video or GIF; regular media or document |
| `!sp` / `!partes` | Splits a long video into consecutive stickers of up to 10 seconds each. | Video; regular media or MP4 document |
| `!sa` | Combines a still image with a separate audio clip. Send the image with `!sa`, then send the audio when prompted. | Image/document, followed by audio, voice note or audio document (up to 10 seconds) |
| `!mudo` | Creates an animated sticker without audio. | Video or supported animated media |
| `!sc` | Creates a circular sticker. | Photo, video or GIF |
| `!ping` | Checks whether the bot is responding. | Text command |
| `!ayuda` / `!help` | Shows the command list and media tip in the selected app language. | Text command |

### Send videos as documents to avoid WhatsApp compression

If a generated video sticker looks choppy or has a low frame rate, send the **original video as a Document** instead of sending it through WhatsApp's regular video picker. This helps prevent WhatsApp from recompressing the media before WAudioSticker receives it. The bot also recognizes supported image, GIF and audio documents.

**Important:** sending a file as a document does not restore quality already lost in an earlier export. Use the original source file whenever possible.

### Unlink a number

In the WhatsApp tab, tap **Unlink number** and confirm. WAudioSticker clears the local pairing credentials and attempts to log out the linked WhatsApp session. If WhatsApp does not confirm the remote logout, check WhatsApp → Linked devices on your phone and remove the device there as well.

For troubleshooting and additional details, see the [full user guide](docs/USER_GUIDE.md).

## Build from source

### Requirements

| Tool | Version / package |
|:--|:--|
| JDK | 17 |
| Android SDK | Platform 35, Build Tools 35.0.0 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 |
| Gradle | 8.11.1 (included wrapper) |
| Node.js | 20+ with npm / npx |
| Git | Required by the dependency setup scripts |

### 1. Clone the repository

```bash
git clone https://github.com/t6mas/WAudioSticker.git
cd WAudioSticker
```

### 2. Prepare native and Node dependencies

**Linux / macOS:**

```bash
chmod +x gradlew scripts/prepare_native_deps.sh
./scripts/prepare_native_deps.sh
```

**Windows PowerShell:**

```powershell
.\scripts\prepare_native_deps.ps1
```

The script downloads the pinned `nodejs-mobile` and `libwebp` sources, installs the Node.js dependencies and creates the Node project archive used by the Android app. `coelho_sound_sticker.mjs` is optional; the Node engine contains a fallback sound-sticker implementation. Use `--require-coelho` (Linux/macOS) or `-RequireCoelho` (PowerShell) only when you explicitly want the build to fail if that optional module cannot be prepared.

Generated native libraries and archives are intentionally excluded from Git. Do not commit `app/libnode/`, `app/src/main/cpp/libwebp/` or `app/src/main/assets/nodejs-project.zip`.

### 3. Build the Debug APK

**Linux / macOS:**

```bash
./gradlew assembleDebug
```

**Windows:**

```powershell
.\gradlew.bat assembleDebug
```

The APK is generated at:

```text
app/build/outputs/apk/debug/app-debug.apk
```

You can also open the repository root in Android Studio after running the dependency preparation script.

### GitHub Actions

The workflow at [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml) builds the arm64 Debug APK on pushes, pull requests and manual dispatch. Download the artifact from the relevant Actions run. The workflow does not sign a Play Store release APK.

## Project layout

```text
WAudioSticker/
├── .github/                 # CI workflow, issue forms and PR template
├── app/src/main/            # Android manifest, Kotlin, Compose UI, resources and JNI
├── docs/                    # User guide, architecture, dependency notes and screenshots
├── node_engine/             # Baileys engine source (main.js and package.json)
├── scripts/                 # Native dependency preparation for Linux/macOS and Windows
├── gradle/wrapper/          # Gradle Wrapper
├── CHANGELOG.md
├── CONTRIBUTING.md
├── SECURITY.md
├── README.md
├── README_ES.md
└── gradlew / gradlew.bat
```

## Privacy, safety and limitations

- Media processing is performed locally by the Android app. The WhatsApp bot connects to WhatsApp through the embedded Baileys client; it is not an official WhatsApp or Meta product.
- WhatsApp pairing credentials are stored in the app's private local storage. **Never share `wa_auth`, logs, pairing codes or a device backup containing app data.** They are not part of this source repository.
- The app currently targets the `arm64-v8a` ABI only.
- Background execution is subject to Android battery management and device-vendor restrictions. Allow background activity / disable battery optimization for WAudioSticker if your device aggressively stops the service.
- WhatsApp may change its protocol at any time. Bot compatibility and sound-sticker rendering can vary by WhatsApp version and recipient client.
- Baileys is an unofficial WhatsApp Web client. Use it at your own discretion and review WhatsApp's applicable terms.

## Dependencies and licensing

Third-party dependency versions, license notices and redistribution considerations are documented in [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md).

**Project license status:** this source package does not currently include a root `LICENSE` file. The maintainer should choose and add a license for the original WAudioSticker code before inviting reuse or accepting external contributions. Third-party component licenses remain separate and must be respected.

## Contributing

Bug reports, feature suggestions and pull requests are welcome. Please read [`CONTRIBUTING.md`](CONTRIBUTING.md) before submitting a change. For security-sensitive reports, follow [`SECURITY.md`](SECURITY.md).

---

<div align="center">

**WAudioSticker · v17.0.0**  
Made for creative sticker workflows on Android.

</div>
