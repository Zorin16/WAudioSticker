# Changelog

Todos los cambios relevantes de **WAudioSticker** se documentan en este archivo.

El formato se basa en [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/).

## [16.0.0] - 2026-11-29

### Agregado
- **Biblioteca y Carpetas estilo galería**: cuadrícula Masonry (`LazyVerticalStaggeredGrid`), barra de búsqueda, filtros rápidos (*Todos*, *Con audio*, *Animados*), alternador de densidad `2 col / 3 col`, portadas collage 3-en-1 para carpetas y menú radial interactivo Hold + Drag + Release (`PinterestRadialMenu.kt`).
- **Selector reutilizable de color y degradados (`ColorStudioSheet.kt`)**: panel 2D HSV (saturación × luminosidad), barra Hue, opacidad, códigos HEX, sliders RGB, paleta curada, colores recientes/favoritos y degradados multipunto (2 a 5 puntos) lineales y radiales compartidos entre Fondo, Degradados, Borde y Texto.
- **Deshacer / Rehacer reales (`EditorHistory.kt`)**: historial ligero de hasta 40 estados inmutables sin duplicar bitmaps ni videos en RAM.
- **Cancelación cooperativa del procesamiento (`StickerCancelController`)**: botón **Cancelar** en la tarjeta de progreso del Editor que detiene procesos FFmpeg (`FFmpegKit.cancel()`), cancela corrutinas en curso y elimina temporales incompletos tanto en Motor v1 como en Motor v2.
- **Animaciones Lottie (`StudioLottie.kt`)**: integración de `com.airbnb.android:lottie-compose:6.6.7` con 4 animaciones vectoriales en `res/raw/`, tinte dinámico adaptado al tema activo y respeto a `ANIMATOR_DURATION_SCALE`.

### Cambiado
- **Ajustes**: el selector de **Idioma** (Español / Inglés) ahora aparece primero arriba de todo.
- **Iconos de la aplicación**: el launcher utiliza la variante `rounded` (`@mipmap/ic_launcher` sin máscara `roundIcon` forzada), conservando intacto el ícono adaptativo Material You (incluyendo capa monocromática) y el ícono de notificaciones.
- **Recorte de video (`VideoTrimTimeline.kt`)**: línea de tiempo táctil con tira de fotogramas reales (*filmstrip*), cabezal en vivo y gestos independientes para inicio, fin y desplazamiento de ventana.
- **Bot en segundo plano**: `LocalBotMediaServer` (`127.0.0.1:8788`) se ejecuta exclusivamente dentro del Foreground Service `:node_engine` con `stopWithTask="false"`, `PARTIAL_WAKE_LOCK` y `WifiLock` bajo demanda.
