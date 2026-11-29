<div align="center">

![WAudioSticker Banner](docs/assets/banner.png)

# WAudioSticker

**Estudio Android para crear stickers con sonido, series automáticas de video, cuadrículas y bot público de WhatsApp ejecutándose localmente en el dispositivo.**

[English Version (README_EN.md)](README_EN.md) · [Arquitectura técnica](docs/ARCHITECTURE.md) · [Changelog](CHANGELOG.md) · [Descargas (Releases)](#descargas-y-releases)

</div>

## 1. Descripción

**WAudioSticker** (`com.stiksound.studio`, versión **16.0.0** / `versionCode = 71`) es una aplicación Android escrita en **Kotlin + Jetpack Compose (Material 3)** que integra un motor autónomo de **Node.js + Baileys** (`nodejs-mobile`) directamente en el dispositivo. Permite crear, editar, organizar y enviar stickers estáticos, animados y **stickers con audio sincronizado** a WhatsApp, además de operar un bot público en segundo plano sin depender de servidores externos.

## 2. Características principales

- **Editor táctil avanzado**:
  - Previsualización de video en tiempo real (`TextureView`), recorte con línea de tiempo de fotogramas (*filmstrip*), cabezal en vivo y gestos independientes para inicio, fin y desplazamiento de ventana (`VideoTrimTimeline.kt`).
  - **Selector reutilizable de color y degradados (`ColorStudioSheet.kt`)**: panel 2D HSV (saturación × luminosidad), barra Hue, opacidad opcional, entrada HEX, sliders RGB, colores recientes/favoritos y degradados multipunto (2 a 5 puntos) lineales y radiales compartidos en Fondo, Degradados, Borde y Texto.
  - **Deshacer / Rehacer (`EditorHistory.kt`)**: historial ligero de hasta 40 estados sin duplicar bitmaps ni videos en memoria.
  - **Cancelación cooperativa real (`StickerCancelController`)**: detiene procesos FFmpeg y corrutinas en curso y elimina archivos temporales incompletos.
  - **Series automáticas de 10 s** para videos largos, cuadrículas 2×2 / 3×3, texto curvo con fuentes `.ttf` personalizadas y búsqueda de GIFs en Tenor.
- **Doble motor de conversión WebP + Audio (configurable en Ajustes)**:
  - **Motor v1 (`FFmpegMediaConverter.kt`)**: ruta rápida `crop=512:512`, selección adaptativa ponderada por movimiento, búsqueda binaria de calidad y codificación ANMF delta paralela.
  - **Motor v2 (`SimpleStickerNativeEncoder.kt` + `webp_anim_jni.cpp`)**: pipeline nativo C++ `libwebp` (`WebPAnimEncoder`), codificación Opus por hardware (`MediaCodec`), EXIF `sound-sha256` y límite estricto de 500 KiB.
- **Biblioteca y Carpetas estilo galería**:
  - Cuadrícula Masonry (`LazyVerticalStaggeredGrid`) con búsqueda, filtros (*Todos*, *Con audio*, *Animados*), densidad `2 col / 3 col` y **menú radial interactivo Hold + Drag + Release** (`PinterestRadialMenu.kt`).
  - Carpetas con portadas collage 3-en-1, selección múltiple, envío de packs y exportación/importación `.stks`.
- **Bot público autónomo en segundo plano**:
  - Servicio `Foreground` dedicado en `:node_engine` (`WhatsAppEngineService` + `LocalBotMediaServer` en `127.0.0.1:8788`), `stopWithTask="false"`, `PARTIAL_WAKE_LOCK` y `WifiLock` bajo demanda.
  - Comandos soportados: `!s`, `!sp`, `!sa`, `!mudo`, `!sc`, `!ayuda`, `!ping`.
- **Personalización y animaciones**:
  - Idioma (Español / Inglés) en el primer lugar de Ajustes, temas Claro / Oscuro / AMOLED / Material You, barra flotante personalizable con 5 transiciones GPU y animaciones vectoriales **Lottie Compose** con tinte dinámico y respeto a `ANIMATOR_DURATION_SCALE`.

## 3. Capturas de pantalla

> Las capturas reales tomadas desde tu dispositivo deben colocarse en [`docs/screenshots/`](docs/screenshots/README.md). No se incluyen capturas simuladas.

| Editor y Timeline | Selector de Color y Degradados | Biblioteca y Menú Radial |
| :---: | :---: | :---: |
| ![Editor y Timeline](docs/screenshots/01_editor.png) | ![Selector de Color y Degradados](docs/screenshots/02_color_studio.png) | ![Biblioteca y Menú Radial](docs/screenshots/03_library_pinterest.png) |

| Carpetas Collage 3-en-1 | Bot y WhatsApp | Ajustes |
| :---: | :---: | :---: |
| ![Carpetas Collage 3-en-1](docs/screenshots/04_folders_collage.png) | ![Bot y WhatsApp](docs/screenshots/05_whatsapp_bot.png) | ![Ajustes](docs/screenshots/06_settings.png) |

## 4. Tecnologías utilizadas

- **Android / UI**: Kotlin `2.0.21`, Android Gradle Plugin `8.7.3`, Gradle `8.11.1`, Jetpack Compose BOM `2025.02.00`, Material 3 `1.4.0`, `androidx.core:core-splashscreen:1.0.1`, DataStore Preferences `1.1.2`.
- **Animaciones**: `com.airbnb.android:lottie-compose:6.6.7`.
- **Multimedia y nativo**: `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9`, Android NDK `27.2.12479018`, CMake `3.22.1`, `libwebp` (C++ JNI), `MediaCodec` Opus.
- **Motor WhatsApp embebido**: `nodejs-mobile` (`arm64-v8a`), `@whiskeysockets/baileys`, `pino`, `coelho_sound_sticker.mjs`, OkHttp `4.12.0`.

## 5. Arquitectura del proyecto

WAudioSticker separa la interfaz de usuario (`com.stiksound.studio`) del motor de WhatsApp y el worker multimedia del bot (`:node_engine`), asegurando que el bot continúe procesando y enviando stickers incluso cuando la aplicación está cerrada. Consultá los detalles completos en [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## 6. Estructura de directorios

```text
WAudioSticker/
├── .github/workflows/android-build.yml   # Workflow opcional de CI en GitHub Actions
├── app/
│   ├── build.gradle.kts
│   ├── proguard-rules.pro
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── cpp/                          # CMakeLists.txt, native-lib.cpp, webp_anim_jni.cpp
│       ├── java/com/stiksound/studio/    # Código fuente Kotlin (27 archivos)
│       └── res/                          # Iconos (rounded + Material You + Splash) y JSONs Lottie
├── docs/
│   ├── ARCHITECTURE.md
│   ├── assets/                           # Banner e iconos oficiales
│   └── screenshots/                      # Guía para agregar capturas reales
├── gradle/wrapper/                       # Gradle Wrapper completo (8.11.1)
├── node_engine/                          # Código fuente del motor Baileys (main.js, package.json)
├── scripts/
│   ├── prepare_native_deps.sh            # Preparación de dependencias nativas (Linux / macOS)
│   └── prepare_native_deps.ps1           # Preparación de dependencias nativas (Windows PowerShell)
├── CHANGELOG.md
├── gradlew / gradlew.bat
├── build.gradle.kts
├── settings.gradle.kts
└── gradle.properties
```

## 7. Requisitos para desarrolladores

- **JDK**: Java 17
- **Android SDK**: `platforms;android-35` y `build-tools;35.0.0` (`minSdk = 26`, `targetSdk = 35`, ABI `arm64-v8a`)
- **Android NDK & CMake**: `ndk;27.2.12479018` y `cmake;3.22.1`
- **Node.js**: 20+ (`npm` y `npx`)
- **Herramientas CLI**: `git`, `curl` y `unzip` (en Linux/macOS) o PowerShell 5.1+ (en Windows)

## 8. Preparación de dependencias nativas

Las versiones exactas de `nodejs-mobile` (`v18.20.4`), `libwebp` (`v1.6.0`) y `esbuild` (`0.28.2`) están fijadas en [`scripts/deps-versions.env`](scripts/deps-versions.env) (ver [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md)). Preparalas antes de compilar:

**Linux / macOS:**
```bash
chmod +x scripts/prepare_native_deps.sh
./scripts/prepare_native_deps.sh
```

**Windows (PowerShell):**
```powershell
.\scripts\prepare_native_deps.ps1
```

## 9. Compilar con Android Studio

1. Cloná o descargá el repositorio:
   ```bash
   git clone https://github.com/<GITHUB_OWNER>/<GITHUB_REPO>.git WAudioSticker
   cd WAudioSticker
   ```
2. Ejecutá el script de dependencias nativas (`./scripts/prepare_native_deps.sh` en Linux/macOS o `.\scripts\prepare_native_deps.ps1` en Windows).
3. Abrí la carpeta `WAudioSticker` en **Android Studio**.
4. Verificá en **SDK Manager** que estén instalados **Android 15 (API 35)**, **NDK 27.2.12479018** y **CMake 3.22.1**.
5. Esperá a que finalice **Gradle Sync** (usará automáticamente el Gradle Wrapper `8.11.1` incluido).
6. Compilá desde **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
7. El APK generado se encontrará en:
   `app/build/outputs/apk/debug/app-debug.apk`

## 10. Compilar por terminal

Una vez preparadas las dependencias nativas (paso 8):

**Windows (CMD / PowerShell):**
```bat
gradlew.bat assembleDebug
```

**Linux / macOS:**
```bash
chmod +x gradlew
./gradlew assembleDebug
```

El APK generado quedará en `app/build/outputs/apk/debug/app-debug.apk`.

> De manera opcional, el repositorio incluye `.github/workflows/android-build.yml` para compilar APKs Debug desde GitHub Actions en `push`, `pull_request` o ejecución manual (`workflow_dispatch`).

## 11. Instalación para usuarios finales

No necesitás compilar el proyecto para usar WAudioSticker:

1. Ingresá a la sección **Releases** del repositorio en GitHub.
2. Descargá el archivo `.apk` de la versión más reciente (`arm64-v8a`, Android 8.0 o superior).
3. Abrí el archivo `.apk` en tu dispositivo Android y habilitá la instalación desde orígenes desconocidos si el sistema lo solicita.
4. Instalá y abrí **WAudioSticker**.

## 12. Descargas y Releases

- **Página de Releases**: `https://github.com/<GITHUB_OWNER>/<GITHUB_REPO>/releases` *(reemplazar con la URL real de tu repositorio al publicarlo)*.
- **Historial de cambios**: consultá [`CHANGELOG.md`](CHANGELOG.md).

### Cómo publicar una Release con tu APK compilado (para el mantenedor)
1. En GitHub, abrí **Releases → Draft a new release**.
2. Creá un tag semántico (por ejemplo `v16.0.0`) y agregá las notas correspondientes desde `CHANGELOG.md`.
3. Arrastrá y adjuntá tu archivo `.apk` compilado en la sección **Attach binaries**.
4. Publicá la Release para que cualquier usuario pueda descargar e instalar la app directamente.

## 13. Créditos y dependencias de terceros

| Proyecto / Librería | Uso en WAudioSticker | Licencia |
| --- | --- | --- |
| [nodejs-mobile](https://github.com/nodejs-mobile/nodejs-mobile) | Runtime Node.js embebido (`arm64-v8a`) | MIT |
| [WhiskeySockets/Baileys](https://github.com/WhiskeySockets/Baileys) | Cliente WhatsApp Web en Node.js | MIT |
| [coelhobugado/whatsapp-figurinhas-com-som](https://github.com/coelhobugado/whatsapp-figurinhas-com-som) | Envío de stickers con sonido en Baileys | MIT |
| [racconrad/Simple-Sticker](https://github.com/racconrad/Simple-Sticker) | Referencia del pipeline nativo Motor v2 y línea de tiempo | Verificar licencia en el repositorio original antes de redistribuir |
| [webmproject/libwebp](https://github.com/webmproject/libwebp) | Codificador nativo C++ WebP animado | BSD-3-Clause |
| [airbnb/lottie-android](https://github.com/airbnb/lottie-android) | Animaciones vectoriales Lottie en Jetpack Compose | Apache-2.0 |
| `dev.ffmpegkit-maintained:ffmpeg-kit-full:8.1.9` | Procesamiento multimedia y audio Opus | **LGPL-3.0 / GPL** (según los codecs habilitados en el paquete `full`; revisar obligaciones de atribución/código fuente al redistribuir binarios) |

## 14. Licencia

Este repositorio aún no define una licencia pública (**todos los derechos reservados** por defecto hasta que el autor agregue un archivo `LICENSE`). Consultá [`docs/LICENSING_GUIDE.md`](docs/LICENSING_GUIDE.md) y [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md) antes de publicar.

## 15. Contribuciones

Las sugerencias, reportes de errores y Pull Requests son bienvenidos. Antes de abrir un PR, asegurate de que el proyecto compile limpiamente con `./gradlew assembleDebug` (o `gradlew.bat assembleDebug`) y respetá el formato definido en `.editorconfig`.
