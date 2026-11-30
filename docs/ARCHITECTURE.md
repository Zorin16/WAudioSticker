# WAudioSticker Architecture (v17.0.0)

## Runtime overview

WAudioSticker separates its Android UI from the embedded WhatsApp engine and bot media worker.

### Android UI process — `com.stiksound.studio`

- `MainActivity.kt` hosts the Jetpack Compose application, navigation and editor workflows.
- `engine/FFmpegMediaConverter.kt` performs media conversion and audio extraction.
- `engine/SimpleStickerNativeEncoder.kt` hosts the native WebP/Opus conversion path.
- `engine/StickerImageProcessor.kt` handles still-image rendering and visual effects.
- `engine/LocalWhatsAppClient.kt` communicates with the local Node.js engine over loopback HTTP.
- `ui/screens/LibraryAndSettingsScreens.kt` contains the library, WhatsApp controls and settings UI.

### Foreground service process — `:node_engine`

`WhatsAppEngineService` runs as an Android foreground service with `stopWithTask="false"`. It starts:

1. The embedded Node.js runtime (`nodejs-mobile`) through JNI (`native-lib.cpp`).
2. `node_engine/main.js`, which runs Baileys and hosts the local HTTP API on `127.0.0.1:8787`.
3. `LocalBotMediaServer`, which exposes the media conversion worker on `127.0.0.1:8788`.

The service uses on-demand partial WakeLock and Wi-Fi lock behavior so background processing can continue while a conversion is active. Android and device-vendor background restrictions may still apply.

## Local HTTP endpoints

### Node.js engine — `127.0.0.1:8787`

The local client and engine use endpoints for status, logs, pairing, bot mode, bot language, Signal session reset, sound-sticker sending, shutdown and unlinking. The `/unlink` endpoint attempts a remote WhatsApp logout, clears local credentials, disables the bot and blocks automatic reconnection until a new pairing request is made.

### Bot media worker — `127.0.0.1:8788`

The Node process forwards media paths and conversion options to the Kotlin worker. The worker handles image conversion, video/GIF conversion, probing, and image-plus-audio workflows. Temporary media outputs are removed by the Node bot handler after sending.

## WhatsApp connection lifecycle

- Baileys is initialized with a persisted multi-file auth state in the app-private data directory.
- The socket is configured with explicit keep-alive and connection/query timeouts.
- Reconnection is scheduled through a single timer with progressive delays to prevent duplicate sockets and retry storms.
- Manual unlinking sets a disconnect guard so stale credentials cannot trigger automatic reconnection.
- Signal session refresh is cached per destination with a success TTL and retry cooldown; media send paths share the same helper.
- The bot language is synchronized from the app language setting and drives the `!help` / `!ayuda` message.

## Document-aware bot media pipeline

The bot unwraps common WhatsApp message wrappers and classifies normal media messages or `documentMessage` payloads by MIME type and file extension. It keeps the original extension when creating temporary files and routes supported images, videos, GIFs and audios to the appropriate worker operation.

For GIF documents, the Node request includes an `isGif` flag and the Kotlin worker passes it into both the FFmpeg and native conversion functions. `!sp` is intended for videos; GIFs should use `!s` or `!sc`.

## Conversion engines

- **Motor v1:** FFmpeg-based WebP animation creation, adaptive frame sampling and audio extraction.
- **Motor v2:** native `libwebp` C++ `WebPAnimEncoder` via JNI plus Android `MediaCodec` audio encoding.
- The settings page stores independent Motor v2 preferences for app-created and bot-created stickers.

## Data and privacy boundaries

- WhatsApp auth files are stored in app-private storage and are not part of this repository.
- Node and Kotlin communicate over loopback addresses only; the project does not require a WAudioSticker-hosted backend.
- Media processing occurs locally, while WhatsApp communication and optional third-party media lookup still require network access.
- Generated native libraries, cloned dependency trees and Node build archives are produced by the preparation scripts and ignored by Git.
