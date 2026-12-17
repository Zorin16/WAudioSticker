# Changelog

Notable changes to WAudioSticker are documented here. The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [17.0.5] - 2026-12-17

### Added
- **OTA updates**: the app checks GitHub Releases on launch and prompts when a newer version exists; Settings → UPDATES has a manual check. The update APK downloads and installs in-app. Builds are now signed with a stable release key and published as GitHub Releases by GitHub Actions, so every future update installs over the previous one. (First signed install may require uninstalling the old debug build once.)

### Fixed
- Bot `!hd` Dolby Vision conversion now uses libx264 (High profile, level 4.2) via the GPL FFmpegKit variant. The v17.0.4 `h264_mediacodec` output was rejected by WhatsApp ("something is wrong with the video file"); x264 output is the most compatible H.264. Audio is re-encoded to AAC during conversion to avoid copied-timestamp issues.

## [17.0.4] - 2026-12-16

### Fixed
- Bot `!hd` Dolby Vision conversion failed in v17.0.3 with "Unknown encoder 'libx264'": the LGPL `ffmpeg-kit-full` build does not include libx264 (GPL-only). The conversion now tries the encoders this build actually ships — `h264_mediacodec` hardware encoding first (high bitrate, ~2x the source HEVC bitrate, 6-16 Mbps), then `libopenh264`, then `libx264` — each with tone-mapping filter fallbacks. FFmpeg's last error line is now included in the bot's failure message for easier diagnosis.

## [17.0.3] - 2026-12-16

### Fixed
- Bot `!hd` / `!video` for iPhone Dolby Vision videos now converts to high-quality H.264 SDR (tone-mapped from HLG, CRF 18, original FPS, up to 1920px) instead of a lossless HEVC remux. The v17.0.2 remux sent successfully but WhatsApp could not decode the 10-bit HEVC/HLG picture on many phones (audio over a placeholder); H.264 8-bit plays everywhere. Thumbnail is now taken from the converted video instead of the grey Dolby Vision frame.

## [17.0.2] - 2026-12-16

### Fixed
- Bot `!hd` / `!video` no longer rejects iPhone Dolby Vision videos (`video/dolby-vision`). They are now remuxed losslessly to MP4 as plain HEVC (`hvc1`), stripping the Dolby Vision RPU metadata WhatsApp cannot play while keeping the original HDR base layer, resolution, FPS and bitrate without re-encoding.

## [17.0.0] - 2026-11-30

### Added
- WhatsApp bot support for image, video, GIF and audio files sent as documents, using MIME type and filename-extension detection.
- Bilingual `!help` / `!ayuda` output, including a tip to send choppy or low-FPS source videos as documents to avoid WhatsApp's pre-processing compression.
- A WhatsApp **Unlink number** action with a confirmation dialog.

### Improved
- Baileys keep-alive configuration and automatic reconnection with progressive backoff and a single pending reconnect timer.
- Signal-session refresh with per-chat caching, success TTL and retry cooldown before media delivery.
- App-to-bot language synchronization.
- GIF document routing so the Kotlin media worker passes the GIF flag to both conversion engines.
- Colab patch recovery and safe re-execution checks for the v17 build pipeline.

## [16.0.0] - 2026-11-29

### Added
- Masonry-style sticker library with search, quick filters, density controls, folder collage covers and a radial action menu.
- Reusable color and gradient studio with HSV, HEX and RGB controls, recent/favorite colors, and multi-stop linear and radial gradients.
- Lightweight Undo / Redo history and cooperative cancellation for interactive sticker processing.
- Lottie Compose animations with theme-aware tinting and system animation-scale support.

### Changed
- Moved the language selector to the top of Settings.
- Updated launcher icon selection while preserving adaptive and monochrome icon assets.
- Improved the video trim timeline with a filmstrip, live playhead and independent start/end/range gestures.
- Moved the bot media worker into the dedicated foreground service process and added on-demand background locks.

---

[17.0.0]: https://github.com/t6mas/WAudioSticker/releases/tag/v17.0.0
[16.0.0]: https://github.com/t6mas/WAudioSticker/releases/tag/v16.0.0
