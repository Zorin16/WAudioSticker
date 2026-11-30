# Arquitectura técnica de WAudioSticker (v17.0.0)

## Visión general de procesos

WAudioSticker utiliza una arquitectura Android multiproceso para mantener el motor de WhatsApp y el Bot público operativos incluso cuando el usuario cierra la aplicación desde Recientes:

1. **Proceso UI (`com.stiksound.studio`)**:
   - `MainActivity.kt`: host Jetpack Compose + Material 3, navegación con barra flotante personalizable y 5 transiciones GPU.
   - `ui/screens/EditorScreen.kt`: lienzo táctil (`TextureView` para video en tiempo real), recorte `VideoTrimTimeline.kt` (filmstrip + gestos `START`/`END`/`MOVE`), `ColorStudioSheet.kt` (HSV/HEX/RGB + degradados lineales y radiales), Undo/Redo ligero (`EditorHistory.kt`) y cancelación cooperativa (`StickerCancelController`).
   - `ui/screens/LibraryAndSettingsScreens.kt` + `PinterestRadialMenu.kt`: galería Masonry (`LazyVerticalStaggeredGrid`), portadas collage 3-en-1 para carpetas, menú radial Hold+Drag+Release, importación/exportación `.stks` y pantalla de Ajustes.
   - `ui/screens/AudioScreen.kt`: extracción lossless de audio y grabación directa.
   - `ui/screens/StudioLottie.kt` + `StickerProcessStatus.kt`: animaciones Lottie vectoriales con tinte dinámico y respeto a `ANIMATOR_DURATION_SCALE`.

2. **Proceso en segundo plano (`:node_engine`, `WhatsAppEngineService`)**:
   - Servicio `Foreground` (`foregroundServiceType="dataSync"`, `stopWithTask="false"`, `START_STICKY` + `onTaskRemoved`).
   - Ejecuta **Node.js embebido** (`nodejs-mobile` vía JNI `native-lib.cpp`) corriendo `node_engine/main.js` (`@whiskeysockets/baileys` + `coelho_sound_sticker.mjs`) en `127.0.0.1:8787`.
   - Ejecuta **exclusivamente** `LocalBotMediaServer` en `127.0.0.1:8788` dentro del mismo proceso Foreground con `PARTIAL_WAKE_LOCK` y `WifiLock` bajo demanda.
   - Sincroniza logs (`bot_worker.log`) y estado del bot (`bot_process_state.json`) con la UI a través de `filesDir`.

## Motores de conversión WebP y Audio

- **Motor v1 (`FFmpegMediaConverter.kt`)**:
  - Fast-path `crop=512:512` sin re-render para videos simples.
  - Selección adaptativa ponderada por movimiento, búsqueda binaria de calidad por muestras y codificación ANMF delta paralela.
  - Sincronización de audio Opus vía FFmpegKit (`dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9`).
- **Motor v2 (`SimpleStickerNativeEncoder.kt` + `webp_anim_jni.cpp`)**:
  - Port completo del pipeline de `racconrad/Simple-Sticker`: decodificación secuencial por lotes (`MediaMetadataRetriever.getFramesAtIndex`), codificación nativa `libwebp` C++ (`WebPAnimEncoder`), codificación Opus por hardware (`MediaCodec` + muxer `SimpleStickerOggOpus.kt`), inyección EXIF `sound-sha256` (`SimpleStickerWebpExif.kt`) y límite estricto de 500 KiB.
- **Cancelación cooperativa (`StickerCancelController`)**:
  - Actúa únicamente sobre trabajos interactivos de la App (`!isBot`), deteniendo `FFmpegKit.cancel()`, cancelando el `Job` de corrutinas y limpiando directorios temporales en `cacheDir`.
