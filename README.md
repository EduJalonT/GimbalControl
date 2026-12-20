# Gimbal Control for Baseus BC01 / BC02

**La app para seguir usando tu gimbal Baseus BC01 o BC02, rediseñada y al día.**

Baseus dejó de ofrecer la app de sus gimbals para smartphone y descatalogó estos modelos. Sin
app no se puede usar el visor, los modos de seguimiento, el timelapse ni el control desde el
teléfono, así que el gimbal se quedaba en un simple estabilizador. **Gimbal Control** recupera la
app original, la adapta a los Android actuales y la rediseña con **Material 3 Expressive**. Solo
se retiró un modo pensado para dos apps chinas (ver [Elementos retirados](#elementos-retirados)).

> Versión **2.2**. Probada en un Galaxy A34 5G con **Android 17**. El diseño de tablet se ha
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

## Elementos retirados

| Elemento | Desde | Motivo |
|---|---|---|
| Servicio de accesibilidad | 2.2 | Lo declaraba la app original para pulsar los botones de otras apps. Es un permiso que también usan los troyanos bancarios: el teléfono podía bloquear la instalación y algunas apps de banco no dejaban entrar |
| Seguimiento en segundo plano para **Douyin** y **Kuaishou** | 2.2 | Era la única función que usaba ese servicio. Se quitó su opción de los ajustes del visor y su captura de pantalla |
| Inicio de sesión y estadísticas | 2.1 | No hacen falta para usar el gimbal |

El seguimiento dentro de la app, el espejado, las posiciones y los asistentes no usan accesibilidad
y siguen igual. Compartir en Douyin y Kuaishou desde la galería también se mantiene.

## Instalar

Descarga `GimbalControl.apk` de la última [release](../../releases) e instálalo en el teléfono
(Android pedirá permitir instalar apps de esa fuente). Después, la propia app te avisa de las
versiones nuevas. Si vas a espejar, instálalo también en la tablet.

Es una app nueva (`com.baseus.gimbalcontrol`), así que se instala junto a la original sin
reemplazarla. Ver [docs/GETTING-STARTED.md](docs/GETTING-STARTED.md).

## Qué hay en este repositorio

El repositorio contiene el código propio de Gimbal Control y los **cambios** sobre la app
original en forma de parche. El código de Baseus no se publica aquí: el script lo toma del APK
original, que cada uno descarga por su cuenta (ver *Compilar*).

| Carpeta | Contenido |
|---|---|
| `src/com/baseus/gimbalcontrol/GcUpdater.java` | Actualizador desde las releases de GitHub |
| `src/com/baseus/gimbalcontrol/mirror/` | Espejado (`GcMirror*`, `GcProto`), asistentes del visor (`GcAssist`) y posiciones del gimbal (`GcPositions`) |
| `patches/gimbalcontrol.patch` | Todos los cambios sobre la app original: diseños, iconos, textos, manifest y smali |
| `res/` | Iconos y fondos nuevos (`gc_*`), también incluidos en el parche |
| `build.ps1` | Compilación completa a partir del APK original |
| `tools/build-module.ps1` | Compila el módulo Java a smali |
| `tools/render-icons.ps1` | Genera los iconos PNG a partir de Material Symbols |
| `docs/` | Documentación |

## Compilar

### 1. El APK original

Hace falta **BaseusControl 1.3.1** (`com.dy.baseus`, versionCode 20211015), la última versión
que publicó Baseus. Ya no está en Google Play, pero se conserva en APKPure:

**[BaseusControl 1.3.1 en APKPure](https://apkpure.com/baseuscontrol/com.dy.baseus/download/1.3.1)**

`build.ps1` comprueba que el APK sea el original antes de tocarlo: certificado de Baseus
(SHA-1 `a5d5b2d6d471df6a0c5675b505d888dd7dbfcce3`) y las huellas SHA-256 de `classes.dex`,
`classes2.dex` y `resources.arsc`. Si no coinciden, se detiene sin compilar nada.

### 2. Requisitos

- JDK 17 o superior;
- *build-tools* del SDK de Android (`zipalign`, `apksigner`, `d8`);
- el `android.jar` de la plataforma 33;
- [Apktool](https://apktool.org) 3.x (`apktool.jar`);
- Git (para aplicar el parche).

### 3. Compilar

```powershell
.\build.ps1 -Apk <BaseusControl 1.3.1.apk> -Jdk <carpeta del JDK> -BuildTools <carpeta de build-tools> `
            -AndroidJar <ruta a android.jar> -Apktool <ruta a apktool.jar> -Git <ruta a git.exe>
```

El APK queda en `build\GimbalControl.apk`. Su contenido es idéntico al de la release; solo
cambia la firma.

La clave de firma vive en `keystore\`. Si no existe, `build.ps1` la crea con una contraseña
aleatoria. **Esa carpeta no se sube nunca al repositorio** (está en `.gitignore`). Un APK
firmado con otra clave no se instala encima del de las releases: desinstala antes la versión
anterior.

### Cómo funciona

`build.ps1` descompila el APK original con Apktool, aplica `patches/gimbalcontrol.patch` con
`git apply`, compila el módulo Java (Java 8 contra `android.jar` API 33, `d8 --min-api 31`), lo
copia en `smali_classes2/com/baseus/gimbalcontrol/`, recompila, alinea y firma. La app llama a
`GcMirror.install()` desde `Application.onCreate()`; a partir de ahí los visores reciben los
iconos de espejado, asistentes y posiciones por identificador (`gc_mirror_btn`,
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
