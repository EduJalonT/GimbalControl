# Gimbal Control for Baseus BC01 / BC02

**La app para seguir usando tu gimbal Baseus BC01 o BC02, rediseñada y al día.**

Baseus dejó de ofrecer la app de sus gimbals para smartphone y descatalogó estos modelos. Sin
app no se puede usar el visor, los modos de seguimiento, el timelapse ni el control desde el
teléfono, así que el gimbal se quedaba en un simple estabilizador. **Gimbal Control** recupera la
app original, la adapta a los Android actuales y la rediseña con **Material 3 Expressive**, sin
perder ninguna función del gimbal.

> Versión **2.1**. Probada en un Galaxy A34 5G con **Android 17**. El diseño de tablet se ha
> probado simulando la pantalla de una Galaxy Tab S6 Lite en el mismo teléfono. Consulta
> [docs/KNOWN-ISSUES.md](docs/KNOWN-ISSUES.md) antes de instalarla.
>
> Requiere **Android 12 o superior**.

## Qué cambia respecto a la app original

| Cambio | Detalle |
|---|---|
| Funciona en Android actual | Modernizada para Android 12 o superior; probada en Android 17 |
| Sin cuenta ni telemetría | Se quitaron el inicio de sesión y el envío de estadísticas. La app no manda nada a ningún servidor salvo la consulta de actualizaciones a este repositorio |
| Diseño Material 3 Expressive | Paneles redondeados, tipografía Roboto Flex e iconos Material Symbols Rounded. Inactivo: contorno blanco. Activo: contenedor amarillo con el icono oscuro |
| Estado siempre visible | Todo ajuste aplicado (resolución, temporizador, panorámica, timelapse, modo, asistentes, espejado, posiciones) se ve en amarillo |
| En español | Toda la interfaz traducida, incluido el tutorial de gestos |
| Galería nueva | Galería con barra superior, miniaturas redondeadas y selección clara |
| Ventana de Bluetooth nueva | Búsqueda y conexión del gimbal con el mismo diseño que el resto |
| Actualizaciones | **Más → Buscar actualizaciones**. La app consulta las [releases](../../releases) de este repositorio una vez al día y avisa si hay una versión nueva |

## Funciones nuevas

| Función | Cómo se usa |
|---|---|
| Espejado en tablet | Icono **Mobile Cast** del visor. En el teléfono elige **Transmitir este visor**; en la tablet, **Ver y controlar otro teléfono**. Se emparejan con un código de 6 caracteres y la tablet ve y controla el visor por la misma Wi-Fi o un punto de acceso. Pensado para dejar el gimbal en un soporte de piso. Ver [docs/MIRRORING.md](docs/MIRRORING.md) |
| Posiciones del gimbal | Icono de ubicación del visor. **Guardar posición actual** (hasta 5), **Recorrer posiciones** en 10 s a 5 min y **Grabar video mientras recorre**. Usa los puntos que el firmware ya trae para el timelapse en movimiento. También desde la tablet |
| Disparador remoto | Las teclas de volumen del teléfono, de la tablet espejada o de un control Bluetooth de selfie disparan la foto o inician y detienen el video |
| Cuadrícula de tercios | Icono de cuadrícula del visor → **Asistentes del visor** |
| Nivel del horizonte | Línea del horizonte real con los grados de inclinación. Se pone amarilla al estar nivelado (menos de 0,8°) |
| Histograma | Luminosidad de la imagen, actualizada dos veces por segundo |
| Alertas | Batería del teléfono (15 % y 5 %), batería del gimbal (baja y agotada) y almacenamiento (2 GB y 500 MB libres). Salen en el visor y, si estás espejando, en la tablet con un aviso sonoro |

## Instalar

Descarga `GimbalControl.apk` de la última [release](../../releases) e instálalo en el teléfono
(Android pedirá permitir instalar apps de esa fuente). Después, la propia app te avisa de las
versiones nuevas. Si vas a espejar, instálalo también en la tablet.

Es una app nueva (`com.baseus.gimbalcontrol`), así que se instala junto a la original sin
reemplazarla. Ver [docs/GETTING-STARTED.md](docs/GETTING-STARTED.md).

## Qué hay en este repositorio

Este repositorio contiene **solo el código y los recursos propios** de Gimbal Control. La app
original es de Baseus y su código no se publica aquí; el APK de la release ya incluye todo.

| Carpeta | Contenido |
|---|---|
| `src/com/baseus/gimbalcontrol/GcUpdater.java` | Actualizador desde las releases de GitHub |
| `src/com/baseus/gimbalcontrol/mirror/` | Espejado (`GcMirror*`, `GcProto`), asistentes del visor (`GcAssist`) y posiciones del gimbal (`GcPositions`) |
| `res/` | Iconos y fondos nuevos (`gc_*`) |
| `tools/build-module.ps1` | Compila el módulo Java a smali para integrarlo en la app |
| `tools/render-icons.ps1` | Genera los iconos PNG a partir de Material Symbols |
| `docs/` | Documentación |

### Cómo se integra

El módulo es Java 8 sin dependencias, compilado contra `android.jar` (API 33) y convertido a
`.dex` con `d8 --min-api 31`. `tools/build-module.ps1` deja el smali en `out\smali`, listo para
copiarlo en `smali_classes2/com/baseus/gimbalcontrol/` de la app descompilada con Apktool. La app
llama a `GcMirror.install()` desde `Application.onCreate()`; a partir de ahí los visores reciben
los iconos de espejado, asistentes y posiciones por identificador (`gc_mirror_btn`,
`gc_assist_btn`, `gc_pos_btn`). Los comandos de posiciones se envían por las clases de Bluetooth
de la app mediante reflexión.

## Documentación

- [Primeros pasos](docs/GETTING-STARTED.md)
- [Espejado en tablet](docs/MIRRORING.md)
- [Problemas conocidos](docs/KNOWN-ISSUES.md)
- [Privacidad](docs/PRIVACY.md)
- [Cómo contribuir](CONTRIBUTING.md)

## Licencia y créditos

El código y los recursos de este repositorio son MIT. Ver [LICENSE](LICENSE) y
[NOTICE.md](NOTICE.md).
La app original, su nombre y sus marcas pertenecen a Baseus (Shenzhen Baseus Technology Co., Ltd.).
Gimbal Control es un proyecto personal, sin afiliación con Baseus, hecho para que los dueños de
un BC01 o BC02 puedan seguir usándolo.
