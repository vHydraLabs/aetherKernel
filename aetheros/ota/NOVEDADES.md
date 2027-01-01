# Novedades de aetherOS 27 Río de Janeiro

Lo que trae cada versión, de la más nueva a la más vieja. Se abre desde
**Ajustes → Actualizaciones → menú → Cambios recientes**, para ver qué trae una
versión antes de instalarla.

## Próxima versión

**Apariencia**
- Desenfoque real detrás de la cortina, Recientes y los diálogos. Se apaga solo con el ahorro de batería y se puede apagar en aetherSettings.
- Notificaciones como tarjetas separadas, todas redondeadas, con más aire entre ellas.
- Panel de volumen más ancho y más alto, en forma de píldora.
- Cortina AMOLED (opcional, en aetherSettings): en modo oscuro, la cortina es negra y opaca.
- Color de acento en aetherSettings: Blanco, Grafito, Azul Río, Verde mar, Arena o Automático (del fondo).
- Recovery con el logo y la animación de aetherOS.
- El verde azulado de LineageOS en Actualizaciones, el asistente inicial y Calendario ahora es el color de acento.
- Pantalla de bloqueo: accesos a la linterna y la cámara, que se pueden cambiar en Fondo y estilo.
- Vidrio esmerilado: los botones de la cortina y las notificaciones son de vidrio blanco translúcido, con un desenfoque más fuerte detrás.
- Ajustes: fondo gris claro neutro con tarjetas blancas de día; fondo negro con tarjetas gris oscuro de noche.
- Animación de inicio nueva: "aetherOS" se derrite en dos puntos blancos que giran mientras arranca el teléfono; al final se vuelven cuatro, se funden en un cuadrado que brilla y llena la pantalla de blanco, y aparece la pantalla de bloqueo. Animación de apagado nueva con los mismos puntos.
- Control de brillo de la cortina como píldora gruesa, al estilo ColorOS. Es un cambio en el código de SystemUI que viene como módulo de Magisk: se puede apagar desde la app de Magisk y se apaga solo si SystemUI se cuelga varias veces seguidas.
- Reloj grande y en negrita en la pantalla de bloqueo.
- Manteniendo apretada la pantalla de bloqueo se abre el editor nuevo: deslizá entre los fondos de aetherOS (o elegí una foto), tocá Personalizar, elegí la fuente del reloj y si el fondo va en la pantalla de bloqueo, en la de inicio o en las dos. La fuente del reloj cambia al instante, sin reiniciar (necesita root).
- Dos fuentes nuevas para el reloj: Outfit y Space Grotesk.
- Now Bar en la pantalla de bloqueo: una píldora de vidrio abajo con la música que suena (carátula, título y un botón de reproducir/pausa) o la carga de la batería mientras se carga.
- Reproductor de música de la cortina en vidrio: la carátula se ve desenfocada detrás.
- Vidrio líquido: la Now Bar, el reproductor de música y todo el vidrio de aetherSettings y Aether Kernel Manager refractan lo que tienen detrás en los bordes, con un borde de luz, como el vidrio de verdad. Las notificaciones tienen un borde de vidrio.
- Módulo nuevo de Magisk, instalado de fábrica: los diálogos y menús de Android son de vidrio en todas las apps que los usan. Se puede apagar desde la app de Magisk.
- Se sacó Lawnchair: el inicio vuelve a ser el launcher original, con las animaciones de aetherOS (abrir y cerrar apps con resorte, desenfoque del inicio detrás). Si tenías Lawnchair, se desinstala solo una vez.
- Arreglado: los módulos de aetherOS (SystemUI y vidrio líquido) y la app de Magisk no se instalaban si el recovery no podía leer los datos (después de formatear o con los datos cifrados). Ahora se instalan solos en el primer arranque.
- Reloj más grande arriba de la cortina desplegada.

**Sistema**
- Kernel: aetherOS ahora usa el kernel de LineageOS (open source, el mismo que trae LineageOS para el S20 FE) en vez de aetherKernel. Aether Kernel Manager sigue funcionando y muestra solo lo que ese kernel tiene.
- aetherOS firma todo el sistema con su propia clave en vez de la de LineageOS. Es la base para cambiar SystemUI y Ajustes más allá de los overlays. Debería actualizarse sin borrar datos; si no arranca, hay que formatear datos (Format Data) desde el recovery. Hacé una copia de seguridad antes.

**Aether Kernel Manager**
- Pestaña Apps: perfil del kernel y 60/120 Hz por app, modo juego y medidor de FPS.
- Botones en la cortina: perfil del kernel, modo juego, medidor de FPS y, en aetherSettings, límite de carga.
- Estadísticas: salud de la batería, historial de temperatura, qué mantiene despierto al teléfono y el tiempo en cada frecuencia de la CPU.

**Actualizaciones**
- Esta página, en el menú de Actualizaciones.
- La pantalla de actualización tiene la imagen de aetherOS arriba, con la versión abajo, y botones azules estilo iOS 26 para buscar, descargar e instalar y ver las novedades.

## 20261231-2205
- Íconos nuevos en las apps del sistema, Kernel Manager y aetherSettings.
- Apps ocultas: se abren marcando `*código#` y tocando llamar (antes `*#*#código#*#*`). Esa llamada no sale.

## 20261231-2027
- Botones redondos en la cortina.
- Fuentes nuevas: Manrope para el sistema y Doto para el reloj.
- Recovery de aetherOS, que acepta las actualizaciones de aetherOS.
