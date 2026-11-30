# Contributing

Thanks for helping improve WAudioSticker. Please keep changes focused and avoid mixing unrelated refactors with behavior changes.

## Before opening an issue

- Search existing issues for duplicates.
- Include the app version, Android version, device ABI and Motor v1/v2 selection when relevant.
- For bot issues, include whether the engine is running, whether WhatsApp is connected, the command used and whether the media was sent as a document.
- Remove phone numbers, JIDs, pairing codes, credentials and personal media from logs or screenshots.

## Pull request workflow

1. Fork the repository and create a feature branch.
2. Make a focused change and update documentation or `CHANGELOG.md` when behavior changes.
3. Run the native dependency preparation script for your platform.
4. Run `./gradlew assembleDebug` (or `gradlew.bat assembleDebug` on Windows).
5. Run `node --check node_engine/main.js` when changing the bot engine.
6. Explain what changed, how it was tested and any limitations in the PR description.

## Project conventions

- Keep Kotlin formatting consistent with the existing source and `.editorconfig`.
- Do not commit generated native libraries, APKs, local properties, WhatsApp session data or debug logs.
- Do not introduce hard-coded account credentials or API tokens.
- Preserve third-party license notices and document any new dependency.
- Keep the app's two Motor v2 settings independent: one for the app and one for the bot.

The project license has not yet been declared in a root `LICENSE` file. Please discuss licensing before contributing code intended for redistribution under a particular license.
