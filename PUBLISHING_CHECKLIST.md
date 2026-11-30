# GitHub Publishing Checklist

Use this checklist before replacing the currently published older version with v17.0.0.

## Repository content

- [ ] Review the English `README.md` and Spanish `README_ES.md`.
- [ ] Confirm screenshots are current and do not show personal account information.
- [ ] Choose and add a root project `LICENSE` if you intend to grant reuse rights for original WAudioSticker code.
- [ ] Review `docs/DEPENDENCIES_AND_LICENSES.md`, especially the Simple-Sticker-derived code and FFmpegKit `full` artifact.
- [ ] Ensure no WhatsApp session files, phone numbers, JIDs, keystores, APKs, logs or local build outputs are staged.
- [ ] Confirm the Android `versionName` / `versionCode` and Node package version match the intended release.

## Before pushing

Run the dependency preparation script first. It downloads the native libraries and builds the Node.js asset archive that are intentionally excluded from Git.

**Linux / macOS:**

```bash
chmod +x gradlew scripts/prepare_native_deps.sh
./scripts/prepare_native_deps.sh
node --check node_engine/main.js
./gradlew assembleDebug
```

**Windows PowerShell:**

```powershell
.\scripts\prepare_native_deps.ps1
node --check .\node_engine\main.js
.\gradlew.bat assembleDebug
```

## Suggested Git commands

```bash
git status --short
git add -A
git commit -m "Release v17.0.0"
git push origin main
```

For a version tag after the source is pushed:

```bash
git tag v17.0.0
git push origin v17.0.0
```

The included GitHub Actions workflow creates an arm64-v8a Debug APK artifact. It does not create a signed production release automatically.
