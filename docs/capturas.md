# Capturas y pruebas de la interfaz

Cada vez que cambia algo en `android/` (en `main` o en una rama `actualizacion-*`), GitHub retrata todas las ventanas de
Aurora y las deja en la rama **`capturas`**, en una carpeta con el nombre de la rama:

- Ver en el navegador: https://github.com/jeanixxx/aurora/tree/capturas/main (el README muestra todas las fotos).
- Una imagen suelta: `https://raw.githubusercontent.com/jeanixxx/aurora/capturas/main/hoy.png`
- La lista completa (archivo, sección y título, una por línea): `capturas/main/lista.txt`.

## Para una sesión de Claude

```bash
git fetch --depth 1 origin capturas:refs/remotes/origin/capturas   # también en un clon de una sola rama
git show origin/capturas:main/lista.txt                            # qué hay
git show origin/capturas:main/hoy.png > /tmp/hoy.png               # y luego abrir /tmp/hoy.png con Read
git show origin/capturas:main/telefono/resultado.txt               # qué pasó en el teléfono virtual
```

Para ver los cambios de una rama antes de unirla a main, usa su carpeta (`actualizacion-…`) en lugar de `main`.

## 1. La interfaz en Chrome (trabajo «interfaz», 0.32)

`android/pruebas-interfaz/` abre los mismos archivos que lleva la app con un teléfono de mentira (`nativo.js`: contesta como
`Puente.kt`, con datos inventados del martes 22 de diciembre de 2026) y un dedo de verdad (eventos táctiles).

- `acciones.py`: toca cada botón, arrastra, escribe y habla; revisa qué le pide al teléfono, con qué datos, y que «Deshacer» regrese.
  Con el nombre de una parte corre solo esa: `python3 acciones.py calendario`.
- `ordenar.py` (mover y estirar el bloque, la rueda, los choques, los gestos), `limpiar.py` (notas una por una; compara «parece hecha» con
  `hub/aurora/similar.py`), `proactiva.py` (fecha sugerida, siguiente paso, cuánto gastar) y `ventanas.py` (cambia una cosa y lee, sin
  recargar, que Hoy, Calendario, Recordatorios y Pendientes digan lo mismo).
- `capturas.py <carpeta>`: cada ventana de noche, de día, sin datos y en una pantalla chica (360 × 640), más hojas, voz y la entrada cuadro por cuadro.

En tu PC: `pip install playwright` y Google Chrome (`CHROME=<ruta>` si no está en `/usr/bin/google-chrome`).

Para agregar una ventana: una línea `toma(...)` en `capturas.py` y, si necesita datos, en `nativo.js`.

## 2. La app en un teléfono virtual (trabajo «telefono», 0.32)

`android/capturas/recorrido.py` instala el APK de prueba (debug) en Android 14 con una pantalla de 443 × 986 puntos (la del Motorola), contra **el hub de verdad**
(`hub/`) con una base inventada y un modelo de mentira (`hub_de_prueba.py`: nada llama a Claude). Encuentra las cosas por dentro
del WebView y las toca por fuera con `adb` (`telefono.py`). Revisa, preguntándole al hub:

- que Hoy abra con lo del hub y se llegue a cada ventana; que deslizar en Agenda recorra sus cinco ventanas y fuera de ella, las principales;
- que marcar hecho y «Deshacer» lleguen; que lo dicho a Aurora quede anotado; que borrar espere el «sí»;
- que lo agregado con el hub apagado se quede en el teléfono, sobreviva a cerrar la app y llegue cuando el hub vuelve;
- que no haya cierres inesperados ni errores en la interfaz.

`telefono/resultado.txt` dice cuántas salieron bien y cuáles no.

## En qué se distinguen del teléfono de Jean

- El WebView del teléfono virtual es viejo (113); el de un teléfono al día es el de Chrome actual. Sirve para probar los dos extremos.
- El teléfono virtual dibuja sin tarjeta gráfica: las animaciones van más lentas. No oye ni vibra: la voz y la vibración solo se prueban en el teléfono.
- Las capturas de Chrome no llevan la barra de estado ni la de gestos.

Hasta 0.31 las capturas se hacían con Robolectric y los recorridos con Maestro; se fueron con las ventanas que probaban.
