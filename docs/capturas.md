# Capturas de la interfaz

Cada vez que cambia algo en `android/` (en `main` o en una rama `actualizacion-*`), GitHub dibuja todas las ventanas de
Aurora y las deja en la rama **`capturas`**, en una carpeta con el nombre de la rama:

- Ver en el navegador: https://github.com/jeanixxx/aurora/tree/capturas/main (el README muestra todas las fotos).
- Una imagen suelta: `https://raw.githubusercontent.com/jeanixxx/aurora/capturas/main/noche/hoy.png`
- La lista completa (archivo, sección y título, una por línea): `capturas/main/lista.txt`.
- También quedan como artefactos «capturas» y «emulador» de la corrida «Android APK» en Actions (para bajarlos a mano;
  una sesión de Claude usa la rama, porque la descarga de artefactos puede estar bloqueada en su red).

## Para una sesión de Claude

```bash
git fetch --depth 1 origin capturas:refs/remotes/origin/capturas   # también en un clon de una sola rama
git show origin/capturas:main/lista.txt                       # qué hay
git show origin/capturas:main/noche/agenda-calendario-dia.png > /tmp/dia.png   # y luego abrir /tmp/dia.png con Read
```

Para ver los cambios de una rama antes de unirla a main, usa su carpeta (`actualizacion-…`) en lugar de `main`.
Las capturas tardan unos minutos más que el APK; el commit dibujado viene en el README de la carpeta.

## Qué se dibuja

`noche/` es la apariencia «Aurora boreal» (la de siempre) y `dia/` es «Como el teléfono» con el teléfono en modo claro.
Hay capturas de: Chat (al abrir, pensando, conversación con Sí/Cambiar/No, escuchando), Modo coche (apagado y encendido),
Hoy, Agenda (Calendario día, semana y mes, Recordatorios, Pendientes lista y tablero, Compras, Notas), hojas y tarjetas
(nuevo recordatorio, pendiente y nota, agregar a compras, nota abierta, «Mover a…», tarjeta de detalle, acciones de una
fila), avisos («Deshacer», aviso corto, pregunta de borrar), Lo que sé de ti, el panel de conexiones y la app sin conexión.
Las que no caben en la pantalla tienen además una versión `-completa` con la lista entera (desde 0.27, de la ventana que
está a la vista: antes `hoy-completa` salía con el chat).

## Hora fija en el emulador (0.28)

Lo que sale en Recordatorios y Hoy depende de la hora. Para que cada corrida vea lo mismo, el flujo pone `AHORA` (hoy a
las 9:00, hora de México) una sola vez: los datos de muestra se hacen con esa hora (`-PcapturasAhora`, `Muestra.kt`) y
`android/capturas/reloj.sh` pone esa zona y esa hora en el emulador (apaga la hora y la zona automáticas, que la red del
emulador regresaba a UTC). Lo usan `navegacion.sh` y `maestro.sh`; el registro del trabajo dice la hora que quedó.

## Pruebas de pantalla con Maestro (0.27)

`android/maestro/*.yaml` son recorridos escritos como una lista de pasos («desliza a Hoy, revisa que diga “De un vistazo”,
toca Compras…»). El job `maestro` de «Android APK» los corre en el emulador contra el hub falso con
`android/capturas/maestro.sh` y deja en `capturas/<rama>/maestro/` el resultado (`maestro.xml`, formato JUnit) y una captura
por paso con `takeScreenshot`. Para agregar una revisión, agrega pasos a un `.yaml` (los textos son expresiones regulares:
`?` y `+` van con `\\`). No reemplaza probar en el teléfono: atrapa antes lo que una pantalla deja de decir.

`animaciones/` tiene GIF (y una tira de 8 cuadros) de: enviar un mensaje y la respuesta línea por línea, los
estados de la esfera, deslizar entre ventanas, cambiar de pestaña en la Agenda, abrir y cerrar una hoja, y el aviso.
La entrada («Jean Environment» → «Aurora Assistant») sale en el emulador, no aquí: Robolectric no la dibuja.

`emulador/` tiene lo mismo pero de la app de verdad: el APK de prueba (debug) instalado en un emulador Android 14 de
GitHub a 1220 × 2712 y 440 dpi, contra el mismo hub de mentira. Trae capturas (entrada, chat, escribir, pensando,
respuesta, Hoy, Agenda, Lo que sé de ti, Modo coche) y `aurora.mp4` / `aurora.gif` con el recorrido completo. Ahí se ven
las fuentes, las sombras y los tiempos reales; es más lento que un teléfono (dibuja por software).

## Cómo se hacen

`android/app/src/test/java/capturas/`: pruebas de Robolectric con el dibujo real de Android (`GraphicsMode.NATIVE`).
Abren `MainActivity` de verdad contra un hub de mentira en `127.0.0.1` (`HubFalso.kt`) que contesta con datos de muestra
inventados (`Muestra.kt`, con fechas alrededor de hoy), la recorren como una persona y guardan cada pantalla en PNG.
El reloj de la pantalla es de la prueba, así las animaciones se fotografían cuadro por cuadro; `android/capturas/gifs.sh`
las junta en GIF con ffmpeg y `android/capturas/indice.py` arma el README.

El emulador: `android/capturas/emulador.sh` (lo corre el trabajo «emulador» del flujo) instala el APK de prueba, deja en la
app la dirección del hub de mentira (`hub_falso.py`, con los datos que escribe `-Pcapturas=datos`) y la recorre con
`adb` (deslizar, escribir y enviar), grabando con `screenrecord`.

En tu PC (con el SDK de Android): `cd android && gradle testDebugUnitTest -Pcapturas` deja todo en
`android/app/build/capturas/`. Sin `-Pcapturas` estas pruebas no corren, y las de siempre no cambian.

Para agregar una ventana nueva: un `step(...)` con `shot(...)` en `Capturas.kt` y, si necesita datos, su ruta en
`HubFalso.kt`.

## En qué se distinguen del teléfono

- Pantalla de 1220 × 2712 px (Motorola Edge 70 Fusion). La densidad se supone de 440 dpi (unos 443 × 986 dp); si el
  teléfono usa otra (Ajustes › Pantalla › Tamaño de visualización), cambia cuánto cabe a lo ancho.
- Sin sombras de elevación (el dibujo es por software), sin barra de estado ni de navegación.
- Fuentes estándar de Android (Roboto y Noto Serif), no las que trae el teléfono.
- Sin eventos del calendario del teléfono ni saldo de Ábaco en «Hoy» (vienen del teléfono, no del hub).
- Los GIF van a 20 cuadros por segundo y a menor tamaño; en el teléfono las animaciones corren más fluidas.
