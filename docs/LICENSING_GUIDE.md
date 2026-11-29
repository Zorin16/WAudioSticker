# Guía para elegir y agregar una licencia antes de publicar

Este repositorio **no incluye todavía un archivo `LICENSE`** porque la elección de licencia corresponde exclusivamente al autor del proyecto.

## ¿Qué ocurre si publicás el repositorio sin licencia?

Según las leyes de derechos de autor y los términos de GitHub, publicar código fuente sin un archivo `LICENSE` significa **"Todos los derechos reservados"** por defecto:
- Otros usuarios pueden ver y hacer *fork* en GitHub, pero **no tienen permiso legal** para copiar, modificar, distribuir ni reutilizar el código en sus proyectos.
- Otros desarrolladores suelen evitar contribuir o integrar proyectos sin licencia explícita por incertidumbre legal.

## Opciones habituales a evaluar

1. **MIT**: muy permisiva; permite uso comercial, modificación y redistribución exigiendo solo conservar el aviso de copyright y la licencia. *(Ojo: revisá compatibilidad si distribuís binarios enlazados con componentes GPL).*
2. **Apache-2.0**: permisiva como MIT, pero añade concesión explícita de patentes y obligación de documentar cambios relevantes.
3. **GPL-3.0 (copyleft fuerte)**: exige que cualquier obra derivada o distribución binaria (como APKs) también se publique bajo GPL-3.0 con su código fuente completo. Es la opción más alineada si redistribuís el APK con `ffmpeg-kit-full` con codecs GPL.

## Qué hacer antes de publicar

1. Revisá [`docs/DEPENDENCIES_AND_LICENSES.md`](DEPENDENCIES_AND_LICENSES.md), especialmente las obligaciones de `ffmpeg-kit-full` y la licencia vigente de `racconrad/Simple-Sticker`.
2. Elegí la licencia que prefieras y creá el archivo `LICENSE` en la raíz del repositorio (`WAudioSticker/LICENSE`).
3. Actualizá la sección **Licencia** en `README.md` y `README_EN.md` con el nombre de la licencia elegida y el enlace a `LICENSE`.
