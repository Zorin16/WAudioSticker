<div align="center">

![WAudioSticker Banner](docs/assets/banner.png)

# WAudioSticker

**Android studio for creating sound stickers, automatic 10-second video series, grids, and an on-device WhatsApp Bot.**

[Versión en Español (README.md)](README.md) · [Technical Architecture](docs/ARCHITECTURE.md) · [Changelog](CHANGELOG.md) · [Downloads (Releases)](#12-downloads--releases)

</div>

## 1. Overview

**WAudioSticker** (`com.stiksound.studio`, version **16.0.0** / `versionCode = 71`) is an Android application built with **Kotlin + Jetpack Compose (Material 3)** featuring an embedded **Node.js + Baileys** (`nodejs-mobile`) engine running locally on the device. It supports static, animated, and **sound-synced WhatsApp stickers**, plus a background public bot without external servers.

## 2. Key Features

- **Touch-First Sticker Editor**:
  - Live video preview (`TextureView`), filmstrip trim timeline with live playhead and independent start/end/move gestures (`VideoTrimTimeline.kt`).
  - **Reusable Color & Gradient Studio (`ColorStudioSheet.kt`)**: 2D HSV picker, Hue bar, optional opacity, HEX input, RGB sliders, recent/favorite colors, and multi-stop (2–5 stops) linear & radial gradients shared across Background, Gradients, Outline, and Text.
  - **Undo / Redo (`EditorHistory.kt`)**: lightweight 40-step immutable snapshot history without duplicating bitmaps or video buffers.
  - **Cooperative Processing Cancellation (`StickerCancelController`)**: stops active FFmpeg processes and coroutines and cleans up incomplete temporary files.
  - **Automatic 10s Video Series**, 2×2 / 3×3 grids, curved text with custom `.ttf` fonts, and Tenor GIF search.
- **Dual WebP + Audio Engine (selectable in Settings)**:
  - **Motor v1 (`FFmpegMediaConverter.kt`)**: `crop=512:512` fast path, motion-weighted frame selection, binary quality estimation, and parallel ANMF delta encoding.
  - **Motor v2 (`SimpleStickerNativeEncoder.kt` + `webp_anim_jni.cpp`)**: native C++ `libwebp` (`WebPAnimEncoder`) pipeline, hardware `MediaCodec` Opus encoding, `sound-sha256` EXIF injection, and strict 500 KiB enforcement.
- **Gallery-Style Library & Folders**:
  - Masonry grid (`LazyVerticalStaggeredGrid`) with search, filters (*All*, *With audio*, *Animated*), `2 col / 3 col` density toggle, and a **Hold + Drag + Release radial action menu** (`PinterestRadialMenu.kt`).
  - Folders with 3-in-1 collage covers, multi-select, batch sending, and `.stks` pack import/export.
- **Background On-Device WhatsApp Bot**:
  - Dedicated `:node_engine` Foreground Service (`WhatsAppEngineService` + `LocalBotMediaServer` on `127.0.0.1:8788`), `stopWithTask="false"`, and on-demand `PARTIAL_WAKE_LOCK` + `WifiLock`.
  - Commands: `!s`, `!sp`, `!sa`, `!mudo`, `!sc`, `!ayuda`, `!ping`.
- **Theming & Lottie Animations**:
  - Language selector (Spanish / English) at the top of Settings, Light / Dark / AMOLED / Material You themes, customizable floating navigation bar with 5 GPU transitions, and theme-tinted **Lottie Compose** animations respecting `ANIMATOR_DURATION_SCALE`.

## 3. Screenshots

> Add real device screenshots under [`docs/screenshots/`](docs/screenshots/README.md). No fabricated screenshots are included.

| Editor & Trim Timeline | Color & Gradient Studio | Library & Radial Menu |
| :---: | :---: | :---: |
| ![Editor and Trim Timeline](docs/screenshots/01_editor.png) | ![Color and Gradient Studio](docs/screenshots/02_color_studio.png) | ![Library and Radial Menu](docs/screenshots/03_library_pinterest.png) |

| 3-in-1 Collage Folders | WhatsApp & Bot | Settings |
| :---: | :---: | :---: |
| ![3-in-1 Collage Folders](docs/screenshots/04_folders_collage.png) | ![WhatsApp and Bot](docs/screenshots/05_whatsapp_bot.png) | ![Settings](docs/screenshots/06_settings.png) |

## 4. Tech Stack

- **Android / UI**: Kotlin `2.0.21`, AGP `8.7.3`, Gradle `8.11.1`, Jetpack Compose BOM `2025.02.00`, Material 3 `1.4.0`, `core-splashscreen:1.0.1`, DataStore `1.1.2`.
- **Animations**: `com.airbnb.android:lottie-compose:6.6.7`.
- **Media & Native**: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9`, Android NDK `27.2.12479018`, CMake `3.22.1`, `libwebp` (C++ JNI), `MediaCodec` Opus.
- **Embedded WhatsApp Engine**: `nodejs-mobile` (`arm64-v8a`), `@whiskeysockets/baileys`, `pino`, `coelho_sound_sticker.mjs`, OkHttp `4.12.0`.

## 5. Architecture

WAudioSticker isolates the UI process (`com.stiksound.studio`) from the WhatsApp engine and bot media worker (`:node_engine`), allowing the bot to process and send stickers even when the app is closed. See [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) for full details.

## 6. Directory Structure

```text
WAudioSticker/
├── .github/workflows/android-build.yml   # Optional GitHub Actions CI workflow
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── cpp/                          # CMakeLists.txt, native-lib.cpp, webp_anim_jni.cpp
│       ├── java/com/stiksound/studio/    # Kotlin source code (27 files)
│       └── res/                          # App icons (rounded + Material You + Splash) & Lottie JSONs
├── docs/
│   ├── ARCHITECTURE.md
│   ├── assets/                           # Banner & official icons
│   └── screenshots/                      # Guide for adding real device screenshots
├── gradle/wrapper/                       # Complete Gradle Wrapper (8.11.1)
├── node_engine/                          # Baileys engine source (main.js, package.json)
├── scripts/
│   ├── prepare_native_deps.sh            # Native dependency bootstrap (Linux / macOS)
│   └── prepare_native_deps.ps1           # Native dependency bootstrap (Windows PowerShell)
├── CHANGELOG.md
├── gradlew / gradlew.bat
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## 7. Developer Requirements

- **JDK**: Java 17
- **Android SDK**: `platforms;android-35` and `build-tools;35.0.0` (`minSdk = 26`, `targetSdk = 35`, `arm64-v8a`)
- **Android NDK & CMake**: `ndk;27.2.12479018` and `cmake;3.22.1`
- **Node.js**: 20+ (`npm` and `npx`)
- **CLI tools**: `git`, `curl`, `unzip` (Linux/macOS) or PowerShell 5.1+ (Windows)

## 8. Preparing Native Dependencies

Exact pinned versions for `nodejs-mobile` (`v18.20.4`), `libwebp` (`v1.6.0`), and `esbuild` (`0.28.2`) are configured in [`scripts/deps-versions.env`](scripts/deps-versions.env) (see [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md)). Fetch them before building:

**Linux / macOS:**
```bash
chmod +x scripts/prepare_native_deps.sh
./scripts/prepare_native_deps.sh
```

**Windows (PowerShell):**
```powershell
.\scripts\prepare_native_deps.ps1
```

## 9. Building with Android Studio

1. Clone or download the repository:
   ```bash
   git clone https://github.com/<GITHUB_OWNER>/<GITHUB_REPO>.git WAudioSticker
   cd WAudioSticker
   ```
2. Run the native dependency script (`./scripts/prepare_native_deps.sh` on Linux/macOS or `.\scripts\prepare_native_deps.ps1` on Windows).
3. Open the `WAudioSticker` folder in **Android Studio**.
4. Ensure **Android 15 (API 35)**, **NDK 27.2.12479018**, and **CMake 3.22.1** are installed in **SDK Manager**.
5. Wait for **Gradle Sync** to finish using the bundled Gradle Wrapper (`8.11.1`).
6. Run **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
7. The generated APK will be at `app/build/outputs/apk/debug/app-debug.apk`.

## 10. Building from the Command Line

After preparing native dependencies (step 8):

**Windows (CMD / PowerShell):**
```bat
gradlew.bat assembleDebug
```

**Linux / macOS:**
```bash
chmod +x gradlew
./gradlew assembleDebug
```

Output APK: `app/build/outputs/apk/debug/app-debug.apk`.

> Optionally, `.github/workflows/android-build.yml` can build Debug APKs automatically in GitHub Actions on `push`, `pull_request`, or manual `workflow_dispatch`.

## 11. End-User Installation

End users do not need to compile the app:

1. Open the **Releases** page on GitHub.
2. Download the latest `.apk` file (`arm64-v8a`, Android 8.0+).
3. Open the `.apk` on your Android device and allow installation from unknown sources if prompted.
4. Install and launch **WAudioSticker**.

## 12. Downloads & Releases

- **Releases page**: `https://github.com/<GITHUB_OWNER>/<GITHUB_REPO>/releases` *(replace with your repository URL upon publishing)*.
- **Version history**: see [`CHANGELOG.md`](CHANGELOG.md).

### Publishing a Release with a prebuilt APK (Maintainers)
1. Go to **Releases → Draft a new release** on GitHub.
2. Create a version tag (e.g. `v16.0.0`) and paste the release notes from `CHANGELOG.md`.
3. Upload your compiled `.apk` under **Attach binaries**.
4. Publish the release so end users can download it directly.

## 13. Credits & Third-Party Dependencies

| Project / Library | Role in WAudioSticker | License |
| --- | --- | --- |
| [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) | Embedded Node.js runtime (`arm64-v8a`) | MIT |
| [WhiskeySockets/Baileys](https://github.com/WhiskeySockets/Baileys) | WhatsApp Web client in Node.js | MIT |
| [coelhobugado/whatsapp-figurinhas-com-som](https://github.com/coelhobugado/whatsapp-figurinhas-com-som) | Sound sticker module for Baileys | MIT |
| [racconrad/Simple-Sticker](https://github.com/racconrad/Simple-Sticker) | Motor v2 native pipeline & trim timeline reference | Verify upstream repository license before redistributing |
| [webmproject/libwebp](https://github.com/webmproject/libwebp) | Native C++ animated WebP encoder | BSD-3-Clause |
| [airbnb/lottie-android](https://github.com/airbnb/lottie-android) | Native Lottie animations for Jetpack Compose | Apache-2.0 |
| `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` | Media processing & Opus audio encoding | **LGPL-3.0 / GPL** (depending on enabled codecs in the `full` artifact; review redistribution obligations when shipping binaries) |

## 14. License

No public license has been selected yet (**All Rights Reserved** by default until the author adds a `LICENSE` file). See [`docs/LICENSING_GUIDE.md`](docs/LICENSING_GUIDE.md) and [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md) before publishing.

## 15. Contributing

Issues, suggestions, and Pull Requests are welcome. Before opening a PR, please verify that `./gradlew assembleDebug` (or `gradlew.bat assembleDebug`) succeeds cleanly and follow `.editorconfig` formatting rules.
