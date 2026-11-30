# Dependencies and Third-Party Licensing Notes

## Pinned build dependencies

The native and JavaScript dependency versions are centralized in [`../scripts/deps-versions.env`](../scripts/deps-versions.env).

| Component | Version / reference | Purpose | Required |
|:--|:--|:--|:--|
| `nodejs-mobile` | `v18.20.4` (`arm64-v8a`) | Embedded Node.js runtime and headers | Yes |
| `libwebp` | `v1.6.0` | Native animated WebP encoder for Motor v2 | Yes |
| `@whiskeysockets/baileys` | `6.7.8` | WhatsApp Web client | Yes |
| `pino` | `9.4.0` | Baileys logging | Yes |
| `esbuild` | `0.28.2` | Bundles the optional sound-sticker helper | Optional helper |
| `coelho_sound_sticker.mjs` | `coelhobugado/whatsapp-figurinhas-com-som` (`main`) | Optional sound-sticker send integration | Optional |

## Reproducibility

- The dependency setup scripts print the SHA-256 hash of the downloaded Android `nodejs-mobile` archive. Set `NODEJS_MOBILE_ANDROID_SHA256` in `scripts/deps-versions.env` to enforce a specific expected hash.
- If `node_engine/package-lock.json` is present, the preparation scripts use `npm ci --omit=dev`. The current source package does not include a lockfile, so the scripts use the direct versions in `package.json` with `npm install`.
- The `coelho_sound_sticker.mjs` helper is optional. `node_engine/main.js` includes a fallback sound-sticker implementation; `--require-coelho` / `-RequireCoelho` makes its preparation mandatory.

## Third-party licenses

| Dependency | License / status | Notes |
|:--|:--|:--|
| `nodejs-mobile` | MIT | Preserve the upstream copyright and license notice. |
| `@whiskeysockets/baileys` | MIT | Preserve the upstream copyright and license notice. |
| `pino` | MIT | Preserve the upstream copyright and license notice. |
| `coelhobugado/whatsapp-figurinhas-com-som` | MIT | Preserve the upstream copyright and license notice when bundled. |
| `webmproject/libwebp` | BSD-3-Clause | Preserve copyright and BSD conditions when redistributing source or binaries. |
| `airbnb/lottie-android` (`lottie-compose`) | Apache-2.0 | Preserve applicable license and NOTICE files. |
| `racconrad/Simple-Sticker` | **Verify before redistributing derived code** | Review the license in the exact upstream revision used by the Motor v2 port and retain required attribution. |
| `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` | LGPL / GPL components may apply | The `full` package may include GPL-enabled codecs. Review the exact artifact, enabled codecs and distribution obligations before publishing APKs. |

This table is a project-maintainer checklist, not legal advice. Verify license texts and obligations against the exact versions that are downloaded or shipped.

## Project license status

This repository currently has **no root `LICENSE` file**, so no open-source license should be inferred for the original WAudioSticker code. Add a project license only after the maintainer has chosen one. Third-party licenses remain independent of the project's own license.
