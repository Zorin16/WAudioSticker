<div align="center">

<img src="docs/assets/banner.png" alt="WAudioSticker — Stickers con sonido, series de video y bot de WhatsApp" width="100%" />

[![Android Build](https://github.com/t6mas/WAudioSticker/actions/workflows/android-build.yml/badge.svg)](https://github.com/t6mas/WAudioSticker/actions/workflows/android-build.yml)
![Versión](https://img.shields.io/badge/versi%C3%B3n-17.0.0-8B7CFF)
![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84)
![ABI](https://img.shields.io/badge/ABI-arm64--v8a-6574CD)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0.21-7F52FF)

**Crea stickers animados para WhatsApp con audio sincronizado, directamente desde tu dispositivo Android.**

[Guía de uso](docs/USER_GUIDE.md) · [Arquitectura](docs/ARCHITECTURE.md) · [Registro de cambios](CHANGELOG.md) · [Versiones](https://github.com/t6mas/WAudioSticker/releases)

[English](README.md)

</div>

---

## Descripción general

**WAudioSticker** es un estudio de stickers para Android desarrollado con Kotlin y Jetpack Compose. Combina un editor táctil, una biblioteca de stickers con búsqueda, dos motores de conversión WebP y un bot opcional de WhatsApp impulsado por un entorno integrado de Node.js/Baileys.

La aplicación está diseñada para procesar los archivos multimedia directamente en el dispositivo. El motor de WhatsApp y el trabajador del bot se ejecutan localmente mediante un servicio Android en primer plano; no se necesita un servidor externo alojado por WAudioSticker.

> **Versión actual del código fuente:** `17.0.0` · `versionCode 72` · solo `arm64-v8a` · Android 8.0 o superior (`minSdk 26`).

## Características principales

<table>
<tr>
<td width="50%">

### 🎬 Editor de stickers
- Vista previa de videos y línea de tiempo para recortar por fotogramas.
- Stickers animados con audio sincronizado.
- Texto, filtros, modos de recorte y fuentes personalizadas.
- Cuadrículas 2×2 / 3×3 y series automáticas de videos de 10 segundos.
- Cancelación cooperativa del procesamiento y funciones Deshacer / Rehacer.

</td>
<td width="50%">

### 🎨 Herramientas creativas
- Selector de color HSV, HEX y RGB.
- Degradados lineales y radiales con varios puntos de color.
- Estilos de texto y contorno.
- Búsqueda de GIFs mediante Tenor.
- Animaciones de respuesta con Lottie.

</td>
</tr>
<tr>
<td width="50%">

### 🗂️ Biblioteca de stickers
- Galería tipo masonry con búsqueda y filtros.
- Carpetas con portadas de collage.
- Selección múltiple y acciones por lote.
- Importación y exportación de paquetes `.stks`.
- Acciones mediante menú radial y diseños compacto/lista.

</td>
<td width="50%">

### 🤖 Bot de WhatsApp integrado
- Flujos para stickers estáticos, animados y con sonido.
- Acepta archivos multimedia enviados como documentos de WhatsApp.
- Respuestas bilingües para `!help` / `!ayuda`.
- Keep-alive, reconexión progresiva y actualización de sesiones Signal.
- Controles para vincular y desvincular WhatsApp desde la aplicación.

</td>
</tr>
</table>

## Capturas de pantalla

| Editor y línea de tiempo | Estudio de color y degradados | Biblioteca y menú radial |
|:---:|:---:|:---:|
| ![Editor](docs/screenshots/01_editor.png) | ![Estudio de color](docs/screenshots/02_color_studio.png) | ![Biblioteca](docs/screenshots/03_library_pinterest.png) |

| Collages de carpetas | Bot de WhatsApp | Ajustes |
|:---:|:---:|:---:|
| ![Carpetas](docs/screenshots/04_folders_collage.png) | ![Bot de WhatsApp](docs/screenshots/05_whatsapp_bot.png) | ![Ajustes](docs/screenshots/06_settings.png) |

## Primeros pasos

### Instalar la aplicación

1. Entrá a la página de [GitHub Releases](https://github.com/t6mas/WAudioSticker/releases).
2. Descargá el APK más reciente para `arm64-v8a`.
3. Instalalo en un dispositivo con Android 8.0 o superior. Es posible que Android te pida habilitar la instalación desde el navegador o el administrador de archivos.
4. Abrí WAudioSticker y concedé los permisos que requieran las funciones que vayas a utilizar.

El workflow de GitHub Actions del repositorio genera un artefacto **APK Debug**. El APK de producción, firmado y listo para distribuir, debe generarse y firmarse por separado por la persona que mantiene el proyecto.

### Crear tu primer sticker

1. Abrí la pestaña **Editor** e importá una foto o un video.
2. Si usás un video, elegí el fragmento con los controles de la línea de tiempo. Los stickers animados están sujetos a las limitaciones de WhatsApp; el codificador de la aplicación apunta a una salida WebP de 512 × 512 y a un límite de tamaño de 500 KiB por sticker.
3. Personalizá el recorte, el fondo, el texto, los colores, los degradados y los demás efectos disponibles.
4. Activá el audio cuando el archivo de origen y el flujo elegido sean compatibles; después, creá el sticker.
5. Guardalo en tu biblioteca o envialo a tu chat personal o al destino de WhatsApp que elijas.

La pestaña **Audio** contiene las herramientas de audio de la aplicación. En **Biblioteca** podés buscar, organizar, seleccionar varios stickers, importar y exportar paquetes.

## Tutorial del bot de WhatsApp

El bot se ejecuta en el propio dispositivo Android. Mantené activo el motor de WhatsApp de la aplicación mientras quieras que el bot responda.

### 1. Vincular WhatsApp

1. Abrí la pestaña **WhatsApp**.
2. Tocá **Start engine**.
3. Ingresá tu número de teléfono con el código de país, solo con dígitos y sin incluir `+`.
4. Tocá **Pair** y esperá a que aparezca el código de vinculación.
5. En tu teléfono, abrí WhatsApp → **Dispositivos vinculados** → **Vincular un dispositivo** → elegí la opción de vinculación mediante número de teléfono (el nombre exacto puede variar según la versión de WhatsApp) e ingresá el código.
6. Volvé a WAudioSticker y comprobá que el estado muestre **WhatsApp Connected**.

### 2. Activar el bot

Activá el interruptor **Bot** en la pestaña WhatsApp. A partir de ese momento, los mensajes recibidos por la cuenta vinculada podrán activar los comandos que aparecen a continuación. El bot y el ajuste personal **Self Chat** son controles independientes.

### 3. Usar un comando

Podés escribir el comando en el texto/caption del archivo multimedia o responder directamente a un mensaje multimedia con el comando.

| Comando | Función | Entrada aceptada |
|:--|:--|:--|
| `!s` / `!sticker` | Crea un sticker. Los videos pueden conservar el audio sincronizado cuando el flujo lo permite. | Foto, video o GIF; como multimedia normal o documento |
| `!sp` / `!partes` | Divide un video largo en stickers consecutivos de hasta 10 segundos cada uno. | Video normal o documento MP4 |
| `!sa` | Combina una imagen fija con un clip de audio independiente. Enviá la imagen con `!sa` y después enviá el audio cuando el bot lo solicite. | Imagen/documento, seguido de audio, nota de voz o documento de audio (hasta 10 segundos) |
| `!mudo` | Crea un sticker animado sin audio. | Video o contenido animado compatible |
| `!sc` | Crea un sticker circular. | Foto, video o GIF |
| `!ping` | Comprueba si el bot está respondiendo. | Comando de texto |
| `!ayuda` / `!help` | Muestra la lista de comandos y el consejo sobre archivos multimedia en el idioma seleccionado en la aplicación. | Comando de texto |

### Enviar videos como documentos para evitar la compresión de WhatsApp

Si un sticker de video generado se ve trabado o tiene pocos FPS, enviá el **video original como Documento** en lugar de usar el selector habitual de videos de WhatsApp. Esto ayuda a evitar que WhatsApp vuelva a comprimir el archivo antes de que WAudioSticker lo reciba. El bot también reconoce documentos compatibles de imagen, GIF y audio.

**Importante:** enviar un archivo como documento no recupera la calidad que ya se haya perdido durante una exportación anterior. Siempre que sea posible, utilizá el archivo original.

### Desvincular un número

En la pestaña WhatsApp, tocá **Unlink number** y confirmá la acción. WAudioSticker elimina las credenciales de vinculación locales e intenta cerrar la sesión vinculada de WhatsApp. Si WhatsApp no confirma el cierre de sesión remoto, abrí WhatsApp → **Dispositivos vinculados** desde tu teléfono y quitá el dispositivo manualmente.

Para solucionar problemas y consultar más detalles, revisá la [guía de uso completa](docs/USER_GUIDE.md).

## Compilar desde el código fuente

### Requisitos

| Herramienta | Versión / paquete |
|:--|:--|
| JDK | 17 |
| Android SDK | Platform 35, Build Tools 35.0.0 |
| Android NDK | 27.2.12479018 |
| CMake | 3.22.1 |
| Gradle | 8.11.1 (incluido mediante el wrapper) |
| Node.js | 20 o superior, con npm / npx |
| Git | Necesario para los scripts de preparación de dependencias |

### 1. Clonar el repositorio

```bash
git clone https://github.com/t6mas/WAudioSticker.git
cd WAudioSticker
```

### 2. Preparar las dependencias nativas y de Node.js

**Linux / macOS:**

```bash
chmod +x gradlew scripts/prepare_native_deps.sh
./scripts/prepare_native_deps.sh
```

**Windows PowerShell:**

```powershell
.\scripts\prepare_native_deps.ps1
```

El script descarga las fuentes fijadas de `nodejs-mobile` y `libwebp`, instala las dependencias de Node.js y crea el archivo comprimido del proyecto Node que utiliza la aplicación Android. `coelho_sound_sticker.mjs` es opcional; el motor Node incluye una implementación alternativa para stickers con sonido. Usá `--require-coelho` (Linux/macOS) o `-RequireCoelho` (PowerShell) únicamente si querés que la compilación falle cuando no se pueda preparar ese módulo opcional.

Las bibliotecas nativas y los archivos comprimidos generados se excluyen intencionalmente de Git. No agregues al repositorio `app/libnode/`, `app/src/main/cpp/libwebp/` ni `app/src/main/assets/nodejs-project.zip`.

### 3. Generar el APK Debug

**Linux / macOS:**

```bash
./gradlew assembleDebug
```

**Windows:**

```powershell
.\gradlew.bat assembleDebug
```

El APK se genera en:

```text
app/build/outputs/apk/debug/app-debug.apk
```

También podés abrir la carpeta raíz del repositorio con Android Studio después de ejecutar el script de preparación de dependencias.

### GitHub Actions

El workflow de [`.github/workflows/android-build.yml`](.github/workflows/android-build.yml) compila el APK Debug para arm64 cuando se hacen pushes, se crean Pull Requests o se ejecuta manualmente. Podés descargar el artefacto desde la ejecución correspondiente en Actions. El workflow no firma un APK de producción para Play Store.

## Estructura del proyecto

```text
WAudioSticker/
├── .github/                 # Workflow de CI, formularios de Issues y plantilla de PR
├── app/src/main/            # Manifest Android, Kotlin, interfaz Compose, recursos y JNI
├── docs/                    # Guía de uso, arquitectura, dependencias y capturas
├── node_engine/             # Código fuente del motor Baileys (main.js y package.json)
├── scripts/                 # Preparación de dependencias nativas para Linux/macOS y Windows
├── gradle/wrapper/          # Gradle Wrapper
├── CHANGELOG.md
├── CONTRIBUTING.md
├── SECURITY.md
├── README.md
├── README_ES.md
└── gradlew / gradlew.bat
```

## Privacidad, seguridad y limitaciones

- El procesamiento multimedia se realiza localmente en la aplicación Android. El bot de WhatsApp se conecta mediante el cliente Baileys integrado; no es un producto oficial de WhatsApp ni de Meta.
- Las credenciales de vinculación de WhatsApp se guardan en el almacenamiento privado de la aplicación. **Nunca compartas `wa_auth`, logs, códigos de vinculación ni copias de seguridad del dispositivo que incluyan los datos de la aplicación.** Estos archivos no forman parte de este repositorio.
- Actualmente, la aplicación apunta únicamente a la ABI `arm64-v8a`.
- La ejecución en segundo plano está sujeta a la administración de batería de Android y a las restricciones de cada fabricante. Si tu dispositivo detiene agresivamente el servicio, permití la actividad en segundo plano o desactivá la optimización de batería para WAudioSticker.
- WhatsApp puede cambiar su protocolo en cualquier momento. La compatibilidad del bot y la reproducción de stickers con sonido pueden variar según la versión de WhatsApp y la aplicación del destinatario.
- Baileys es un cliente no oficial de WhatsApp Web. Utilizalo bajo tu propia responsabilidad y revisá las condiciones aplicables de WhatsApp.

## Dependencias y licencias

Las versiones de las dependencias de terceros, sus avisos de licencia y las consideraciones sobre redistribución están documentadas en [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md).

La licencia del código fuente original de WAudioSticker está definida en el archivo raíz [`LICENSE`](LICENSE). Los componentes de terceros siguen sujetos a sus propias licencias. Antes de redistribuir componentes incluidos en el proyecto, revisá [`docs/DEPENDENCIES_AND_LICENSES.md`](docs/DEPENDENCIES_AND_LICENSES.md).

## Cómo contribuir

Son bienvenidos los reportes de errores, las sugerencias de funciones y los Pull Requests. Antes de enviar cambios, leé [`CONTRIBUTING.md`](CONTRIBUTING.md). Para informar problemas relacionados con la seguridad, seguí las indicaciones de [`SECURITY.md`](SECURITY.md).

---

<div align="center">

**WAudioSticker · v17.0.0**  
Creado para flujos creativos de stickers en Android.

</div>
