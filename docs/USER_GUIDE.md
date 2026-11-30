# WAudioSticker User Guide

This guide covers the main app workflow and the on-device WhatsApp bot in v17.0.0.

## Install

1. Download the arm64-v8a APK from the [Releases page](https://github.com/t6mas/WAudioSticker/releases).
2. Install it on Android 8.0 or later.
3. Open WAudioSticker and grant permissions when the related feature requests them.
4. Choose the app language at the top of Settings. The bot help message follows this language while the engine is running.

## Create a sticker

1. Open **Editor** and import an image or video.
2. For videos, set the start and end points using the trim timeline. You can drag the start handle, end handle or selected range.
3. Apply the available crop, text, color, gradient and visual effects.
4. Choose the desired output options and run the conversion.
5. Save the result in your library or send it to WhatsApp.

The app includes two conversion engines. The settings page exposes separate Motor v2 switches for app-created stickers and bot-generated stickers. When the native engine is unavailable on a device, the app uses its available fallback path or reports the relevant error.

## Organize your library

- Use the search field and filters to find stickers.
- Create folders and use multi-select actions to organize several items.
- Use the radial action menu for quick item actions.
- Export and import supported `.stks` packs when moving collections.

## Connect the WhatsApp bot

1. Open the **WhatsApp** tab and tap **Start engine**.
2. Enter your phone number using country code and digits only. Do not type a leading `+`.
3. Tap **Pair** and wait for the pairing code.
4. In WhatsApp on your phone, open **Linked devices** → **Link a device** → the option to link with a phone number. Menu wording may vary by WhatsApp version.
5. Enter the pairing code and wait for the in-app status to show **WhatsApp Connected**.
6. Turn on the **Bot** switch.

Keep the engine running while the bot is in use. The engine is hosted by an Android foreground service and may still be affected by the device's battery manager.

## Bot commands

| Command | Usage |
|:--|:--|
| `!s` / `!sticker` | Reply to a photo, video or GIF, or put the command in the media caption. Creates a sticker. |
| `!sp` / `!partes` | Reply to a video or caption an MP4 document. Splits the clip into stickers of up to 10 seconds. |
| `!sa` | Send an image with `!sa`. When prompted, send an audio clip or voice note (up to 10 seconds). Audio files can be sent as documents. |
| `!mudo` | Converts video to an animated sticker without sound. |
| `!sc` | Creates a circular sticker from a photo, video or GIF. |
| `!ping` | Returns a bot status message. |
| `!ayuda` / `!help` | Shows the available commands and the document-upload tip. |

### Document uploads

WhatsApp may compress videos when they are sent as regular video messages. To preserve the original upload quality for the bot, choose **Document** in WhatsApp's attachment picker and select the source file. The bot classifies supported document files by MIME type and, when MIME information is generic, by their filename extension.

If an animated sticker appears choppy or has low FPS, send the original video as a document and try again. This avoids WhatsApp's pre-processing of a regular video message; it cannot reverse compression that happened before the upload.

Supported document families include common image, video and audio formats. Actual convertibility still depends on the Android media decoders and the file's codec/container.

### `!sa` two-step flow

1. Send a still image with `!sa` in the caption, or reply to the image with `!sa`.
2. The bot asks for audio.
3. Send an audio file or voice note. A supported audio document is accepted too.
4. The bot combines the image and audio and sends the result as a sound sticker.

The pending image is temporary and expires after 90 seconds if no audio arrives.

## Signal recovery and unlinking

- The Node.js engine uses Baileys keep-alive and automatic reconnection with progressive delays.
- Before sending media, it refreshes Signal sessions with a per-chat cache to avoid unnecessary repeated session checks.
- Use the **Signal** button in the WhatsApp tab only when you need to reset/rebuild Signal session files.
- To unlink, tap **Unlink number**, confirm, and let WAudioSticker clear its local credentials. If the remote logout was not confirmed, remove the linked device from WhatsApp on your phone as well.

## Troubleshooting

### Bot does not answer

- Confirm that the engine is running and WhatsApp shows **Connected**.
- Confirm that the **Bot** switch is enabled.
- Try `!ping` and `!help`.
- Refresh the connection status. If the session was logged out, pair the number again.

### Stickers look choppy

- Send the original video as a WhatsApp document, not as a regular video.
- Use a shorter clip and avoid highly complex/high-motion source video when size is a concern.
- Test the other Motor v2 switch independently for app-created stickers or bot-created stickers.

### Bot stops after the screen is off

- Keep the WAudioSticker engine running.
- Check Android battery settings and allow background operation for the app if the device's power manager restricts it.
- Some device vendors impose additional background limits.

### The number appears linked after unlinking

The app clears its local credentials and asks WhatsApp to log out. If that remote action is not confirmed, manually remove WAudioSticker from **WhatsApp → Linked devices**.

### Where are logs?

Use the app's diagnostics/log view where available. Never post logs publicly without reviewing them for phone numbers, JIDs or other private account data.

## Important notes

- WAudioSticker is not affiliated with WhatsApp or Meta.
- Baileys is an unofficial WhatsApp Web client; protocol changes may break bot behavior.
- Sound-sticker presentation may vary across WhatsApp versions and recipient clients.
- Never share WhatsApp pairing credentials or app-private data backups.
