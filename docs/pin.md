# Desbloquear con mis audífonos (app 0.35)

«Desbloquea, hace lo que pediste y vuelve a bloquear, solo con los FreeBuds conectados.» Es como prestarle la llave de la casa a alguien que solo
entra si trae tu gafete, hace un mandado y cierra al salir. Está **apagado** hasta que Jean lo enciende en Conexiones.

## Qué hace
Con el teléfono bloqueado y sus audífonos conectados, si pide **poner música, abrir una app, navegar o llamar** (la llamada ya pasó por su «sí»):
1. Deja puesto un **centinela**: un aviso fuera de Aurora que apaga la pantalla a los 35 s, por si a Aurora la cierran a medias. Sin él no se abre nada.
2. Enciende la pantalla, quita el velo y comprueba que las teclas le llegan a la pantalla de bloqueo, no a una app.
3. Escribe el PIN **una sola vez**, comprueba que abrió y hace la orden.
4. Espera a ver que se hizo (suena, se abrió, hay llamada) y **vuelve a bloquear siempre**, aunque la orden falle. Abierto, a lo mucho 20 s.

Cualquier otra orden no toca el bloqueo. Si el teléfono ya estaba desbloqueado, no hace nada: tampoco lo bloquea.

| Si pasa esto | Hace esto |
|---|---|
| No están sus audífonos, o hay otros | La orden sigue como siempre, sin desbloquear |
| Shizuku apagado o sin permiso | No desbloquea ni hace la orden, y lo dice |
| Suena o hay una llamada | No desbloquea: lo escrito caería en esa pantalla |
| No se ve la pantalla del PIN al frente | No escribe nada, apaga la pantalla y lo dice |
| Se escribió y no abrió | Bloquea, **borra el PIN, se apaga** y avisa con una notificación. Nunca reintenta |
| No logra volver a bloquear (3 intentos) | Lo dice, avisa «Bloquea tu teléfono», se apaga; el centinela lo intenta otra vez |
| Se quitó o se restableció la seguridad del teléfono | Se borra el PIN y avisa |
| Cambió el PIN por otro | El viejo se escribe una vez, no abre, y se borra. Hay que escribir el nuevo en Conexiones |

**Navegar:** también se vuelve a bloquear, a los 6 a 9 s, cuando Maps ya arrancó. La voz de Maps sigue en los audífonos. Dejar el teléfono abierto
todo el camino sería el riesgo más grande de todos. Si en la prueba Maps se calla al bloquear, se cambia en `PinDecide.hecho`.
**Llamar:** se bloquea en cuanto empieza la llamada, y la llamada sigue. Por eso se usa la tecla SLEEP y no la de encendido, que puede colgar.

## Dónde está el PIN
- Se escribe en una ventana de Android, no en la interfaz web, y no sale en capturas ni grabaciones (`FLAG_SECURE`).
- Se guarda cifrado con una llave del Keystore que no se puede sacar del teléfono. No va al hub, ni a registros, ni a mensajes de error.
- Solo sirve un PIN de 4 a 16 números; no patrón ni contraseña con letras.
- Para escribirlo viaja por la entrada de `sh`, no como argumento (Shizuku apunta los argumentos en su registro).

## Qué riesgos quedan
- **Quien tenga tus audífonos conectados y tu teléfono cerca puede pedirlo.** Vería el teléfono abierto hasta 20 s. Aurora no reconoce tu voz.
- Una orden que llegue del hub por otro lado (escrita en la PC, por ejemplo) también cuenta, si tus audífonos están conectados.
- Durante la fracción de segundo que `input` tarda en escribirlo, el PIN está en los argumentos de ese proceso. `input` no lo acepta de otra forma.
  Solo lo ven adb, otra app con permiso en Shizuku, o root.
- Entre comprobar que la pantalla del PIN está al frente y escribirlo pasa un instante. Si justo ahí se abriera otra ventana, podría caer en ella.
- La llave que cifra el PIN debe servir con el teléfono bloqueado. Quien ya controle el sistema (root) podría usarla.
- Al bloquear, Android obedece el ajuste «El botón de encendido bloquea al instante». Si está apagado puede tardar; entonces Aurora avisa y apaga la función.

## Cómo probarlo la primera vez (con el teléfono en la mano, en casa)
1. Asegúrate de recordar tu PIN y de que en Seguridad > Bloqueo de pantalla (engrane) esté encendido «El botón de encendido bloquea al instante».
2. Enciende Shizuku. Conecta **solo** tus audífonos, sin bocina ni coche.
3. En Conexiones, «Desbloquear con mis audífonos» > «Escribir mi PIN». Revisa que diga el nombre de tus audífonos.
4. Bloquea el teléfono, déjalo a la vista y pide: «abre la calculadora». Debe encender, abrir, mostrarla y bloquearse solo.
5. Toca la pantalla: debe pedirte el PIN. **Si no lo pide, apaga la función** y dilo.
6. Repite con música, con una ruta y con una llamada a alguien que sepa que es prueba. Fíjate si la voz de Maps y la llamada siguen tras bloquear.
7. Guarda los audífonos en su estuche y pide otra vez: **no** debe desbloquear.
8. Ya que todo eso salga bien, úsalo con el teléfono en la bolsa.

Si se apagó sola, no la vuelvas a encender sin haber desbloqueado antes con tu PIN: así Android olvida el intento malo.
Para quitarla: Conexiones > «Desbloquear con mis audífonos» > «Apagar y borrar el PIN».

## Piezas (app)
- `PinDecide.kt`: las reglas, sin Android (`PinDecideTest` recorre todas las combinaciones).
- `PinGuardian.kt`: abrir, hacer y volver a bloquear, sin Android (`PinGuardianTest` hace fallar cada paso de un teléfono falso).
- `Desbloqueo.kt`: envuelve la orden (lo llama `Ordenes.kt`) y es el teléfono de verdad, por Shizuku (`ShizukuPuente.guion`).
- `PinGuardado.kt`: el PIN cifrado y la llave testigo que Android invalida si cambia la seguridad. `PinHoja.kt`: donde se escribe.

**Sin probar en un teléfono.** Lo que solo ahí se sabe: que Motorola llame `NotificationShade` a la pantalla de bloqueo, que `wm dismiss-keyguard`
suba el PIN encima de la pantalla del coche, y los tiempos.
