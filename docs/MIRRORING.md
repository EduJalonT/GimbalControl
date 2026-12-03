# Espejado en tablet

Sirve para dejar el gimbal con el teléfono en un soporte de piso y manejarlo desde una tablet u
otro teléfono: ver el visor, tocarlo, disparar, grabar y guardar o recorrer posiciones.

## Requisitos

- Gimbal Control instalado en los dos dispositivos.
- Los dos en la **misma Wi-Fi**, o la tablet conectada al punto de acceso del teléfono.

## Paso a paso

1. **Teléfono**: en el visor toca el icono **Mobile Cast** → **Transmitir este visor** y acepta
   la captura de pantalla. El icono pasa a contorno amarillo (esperando). Tócalo otra vez para ver
   el código de emparejamiento de 6 caracteres y la IP del teléfono.
2. **Tablet**: abre el visor, toca **Mobile Cast** → **Ver y controlar otro teléfono**, elige el
   teléfono de la lista (o escribe su IP) e introduce el código.
3. Al conectarse, el icono del teléfono se pone en amarillo relleno.

La tablet recuerda el código y se reconecta sola. Mantén pulsada la ✕ para olvidar los
teléfonos emparejados. En el teléfono, **Nuevo código** expulsa a la tablet y obliga a
emparejar de nuevo.

## En la tablet

- Toca la imagen como si fuera el teléfono.
- **Posiciones n/5** (arriba a la izquierda): guardar, recorrer, grabar recorriendo y detener.
- Etiqueta de estado (arriba a la derecha): batería del teléfono, del gimbal y espacio libre.
- Las teclas de volumen o un control Bluetooth conectado a la tablet disparan en el teléfono.
- Las alertas de batería y almacenamiento aparecen en amarillo con un aviso sonoro.

## Seguridad

La conexión se autentica con el código (HMAC-SHA256 sobre un reto aleatorio) y todo el tráfico
va cifrado con AES-GCM. Tras 5 códigos erróneos en un minuto se bloquean los intentos. El vídeo
no sale de la red local.
