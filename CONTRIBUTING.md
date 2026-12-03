# Cómo contribuir

Gracias por el interés. Gimbal Control es un proyecto pequeño y personal, pero las mejoras son
bienvenidas.

## Antes de empezar

- Abre un *issue* para contar el fallo o la idea antes de dedicarle mucho trabajo.
- Si es un fallo, indica el modelo del gimbal (BC01 o BC02), el teléfono, la versión de Android y,
  si estabas espejando, el modelo de la tablet.

## Código

- Java 8 contra `android.jar` de la API 33; la versión mínima de Android es 12 (API 31).
- Sin dependencias: compila con `build.ps1` (ver el README).
- Los cambios sobre la app original van en `patches/gimbalcontrol.patch`. Para regenerarlo,
  compara con `git diff --no-index --binary` una descompilación limpia del APK original con la
  tuya, sin la carpeta `smali_classes2/com/baseus/gimbalcontrol` (eso es el módulo de `src/`).
  Conserva los finales de línea CRLF de Apktool para que el parche solo lleve las líneas cambiadas.
- Textos de la interfaz en español, con tildes y signos de apertura.
- Diseño Material 3 Expressive: iconos Material Symbols Rounded; inactivo en contorno blanco,
  activo en contenedor amarillo `#FFF000` con el icono `#1E1C00`.
- Nada sale del teléfono sin que el usuario lo pida. Ver [docs/PRIVACY.md](docs/PRIVACY.md).

## Lo que nunca se sube

- La clave de firma (`*.keystore`, `*.jks`) y su contraseña.
- Contraseñas, claves de API o tokens.
- Código o recursos de la app original de Baseus, ni el APK original (solo el parche).
- Capturas con fotos o vídeos personales.

## Pull requests

1. Una rama por cambio, con un nombre que lo describa.
2. Prueba en un dispositivo real con el gimbal. Di qué probaste y qué no.
3. Si cambias algo visible, adjunta una captura.
