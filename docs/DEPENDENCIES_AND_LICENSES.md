# Dependencias fijadas y obligaciones de terceros

## 1. Versiones exactas fijadas

Las dependencias nativas y herramientas JS se centralizan en [`scripts/deps-versions.env`](../scripts/deps-versions.env):

| Componente | Versión / Tag fijado | Uso | Obligatorio |
| --- | --- | --- | --- |
| `nodejs-mobile` | `v18.20.4` (`arm64-v8a`) | Runtime Node.js embebido (`libnode.so` + headers JNI) | Sí |
| `libwebp` | `v1.6.0` | Codificador nativo C++ WebP animado (Motor v2 JNI) | Sí |
| `@whiskeysockets/baileys` | `6.7.8` | Cliente WhatsApp Web en `node_engine/` | Sí |
| `pino` | `9.4.0` | Logger requerido por Baileys | Sí |
| `esbuild` | `0.28.2` | Compilación a ESM de `coelho_sound_sticker.mjs` | Solo si se usa módulo opcional |
| `coelho_sound_sticker.mjs` | `coelhobugado/whatsapp-figurinhas-com-som` (`main`) | Envío de stickers con sonido (Caso 2A en `main.js`) | Opcional (ver sección 2) |

### Verificación SHA-256 y `package-lock.json`
- **SHA-256 de `nodejs-mobile`**: al ejecutar `prepare_native_deps.sh` / `.ps1`, el script calcula e imprime el SHA-256 real del ZIP descargado. Si completás `NODEJS_MOBILE_ANDROID_SHA256` en `scripts/deps-versions.env`, toda descarga futura se valida estrictamente y aborta si el hash no coincide.
- **`node_engine/package-lock.json`**: si existe en `node_engine/`, ambos scripts usan automáticamente `npm ci --omit=dev`. Para generarlo desde un equipo con conexión a internet y commitearlo en el repositorio:
  ```bash
  cd node_engine
  npm install --package-lock-only
  ```

## 2. Análisis de `coelho_sound_sticker.mjs` y fallback nativo en `node_engine/main.js`

Al inspeccionar `node_engine/main.js` (líneas 642–823), el envío de stickers con audio cuenta con dos rutas reales:
- **Ruta principal (Caso 2A)**: si `coelho_sound_sticker.mjs` está presente, lo importa dinámicamente y delega el envío a `sendSoundSticker` / `enviarFigurinhaComSom`.
- **Fallback nativo completo (Caso 2B, `wire_v3_1_sound`)**: si `coelho_sound_sticker.mjs` no existe o falla, `main.js` sube ambos archivos vía `prepareWAMessageMedia`, calcula `streamingSidecar`, construye el mensaje Protobuf exacto (`Message.134 -> FutureProofMessage.1 -> Message.26 -> StickerMessage.26 + AudioMessage`) y lo envía mediante `sock.relayMessage` preservando `messageContextInfo`.

Por este motivo `coelho_sound_sticker.mjs` es **opcional**: los scripts nunca ocultan errores en silencio (imprimen un aviso explícito si falla y continúan usando el fallback nativo), y ofrecen la bandera `--require-coelho` / `-RequireCoelho` si deseás exigir que el build falle cuando no esté disponible.

## 3. Licencias y obligaciones de redistribución de terceros

| Dependencia | Licencia | Obligaciones principales al redistribuir el APK / código |
| --- | --- | --- |
| `nodejs-mobile` | MIT | Conservar aviso de copyright y texto de licencia MIT. |
| `@whiskeysockets/baileys` | MIT | Conservar aviso de copyright y texto de licencia MIT. |
| `pino` | MIT | Conservar aviso de copyright y texto de licencia MIT. |
| `coelhobugado/whatsapp-figurinhas-com-som` | MIT | Conservar aviso de copyright y texto de licencia MIT. |
| `webmproject/libwebp` | BSD-3-Clause | Conservar copyright y condiciones BSD-3-Clause en documentación/distribución binaria. |
| `airbnb/lottie-android` (`lottie-compose`) | Apache-2.0 | Conservar aviso de copyright, licencia Apache-2.0 y archivo NOTICE si aplica. |
| `racconrad/Simple-Sticker` (referencia Motor v2 y timeline) | Verificar en el repo original | Confirmar licencia vigente antes de redistribuir código derivado públicamente. |
| `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` | **LGPL-3.0 / GPL** (según codecs habilitados en el build `full`) | **Importante**: si el binario `full` incluye codecs GPL (como `x264`/`x265`), la distribución pública del APK puede requerir cumplimiento de GPL-3.0 (publicar código fuente correspondiente y avisos de licencia). Verificá los codecs usados y los requisitos de LGPL/GPL antes de distribuir binarios públicos. |
