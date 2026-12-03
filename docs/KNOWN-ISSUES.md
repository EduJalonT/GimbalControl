# Problemas conocidos

Lo que se ha probado y lo que todavía no, para la versión 2.1.

## Probado

- Visor BC01 en horizontal y vertical en un Galaxy A34 5G con Android 17: iconos, estados en
  amarillo, aviso de Bluetooth centrado, ventana de búsqueda de Bluetooth.
- Diseño en tamaño de tablet (simulando una Galaxy Tab S6 Lite en el mismo teléfono).
- Galería, pantalla **Más** y traducción al español.

## Sin probar todavía

- **Espejado real entre dos dispositivos.** Se probó la interfaz en el teléfono, pero no una
  sesión completa con la tablet (latencia, calidad y control táctil).
- **Actualizador.** Esta es la primera release; la actualización desde la app se probará con la
  siguiente.
- **Posiciones del gimbal.** Usan los comandos de puntos del timelapse en movimiento. Falta
  confirmar con el gimbal conectado que el recorrido funciona fuera del modo timelapse y que la
  duración se interpreta en segundos.
- **Grabar mientras recorre** necesita el visor en modo Video; en modo Foto tomaría una foto.
- **Batería del gimbal** se lee del indicador que muestra el visor (cinco niveles); si el
  indicador no está en pantalla, no hay alerta del gimbal.
- Visor BC02 en tamaño de tablet.
- **Compilar con la copia de APKPure.** `build.ps1` se probó con la copia original del APK. La de
  APKPure es la misma versión y tiene el mismo certificado de Baseus, pero pesa 187 bytes menos
  (probablemente por los metadatos del ZIP). Si su contenido no coincidiera, `build.ps1` se
  detiene en la verificación sin compilar nada.
