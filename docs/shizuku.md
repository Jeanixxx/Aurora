# Ajustes del teléfono con Shizuku (hub 0.32, app 0.31)

Shizuku es como un juego de llaves de mantenimiento: una app aparte que corre con los permisos de la depuración de
Android y le presta a Aurora el poder de cambiar algunos ajustes, sin root. Aurora solo usa una lista cerrada:

| Ajuste | Lo que dices | ¿Pregunta antes? |
|---|---|---|
| wifi | «apaga el wifi», «prende el wifi» | apagar sí (el teléfono podría quedarse sin conexión con Aurora) |
| datos móviles | «apaga los datos» | apagar sí |
| modo avión | «pon el modo avión» | encender sí |
| bluetooth | «prende el bluetooth» | no |
| no molestar | «activa no molestar» | no |
| girar la pantalla sola | «quita el giro de pantalla» | no |
| brillo | «baja el brillo al 30» | no |

Desde 0.35 Shizuku también sirve para «Desbloquear con mis audífonos», que viene apagado: `docs/pin.md`.

Lo que no está en la lista no corre, pida lo que pida el hub (`AjustesTelefono.kt`). Aurora dice «Listo» solo cuando el
teléfono confirma que el comando salió bien.

## Qué hace Jean (una vez, y tras cada reinicio del teléfono)
1. Instala **Shizuku** (Google Play, de RikkaApps; gratis y de código abierto).
2. En el Motorola: Ajustes > Sistema > Opciones para desarrolladores > **Depuración inalámbrica** encendida (si no ves
   las opciones de desarrollador, toca 7 veces «Número de compilación» en Acerca del teléfono).
3. Abre Shizuku y sigue «Iniciar mediante depuración inalámbrica»: te pide emparejar con un código la primera vez.
4. En Aurora, panel de conexiones, toca **«Ajustes del teléfono (Shizuku)»** y acepta el permiso que enseña Shizuku.
5. Shizuku se apaga al reiniciar el teléfono: después de reiniciar, ábrelo y toca iniciar otra vez (no hay que volver a
   emparejar). La fila del panel te avisa si está apagado.

Mientras Shizuku no esté listo, si pides un ajuste Aurora te dice qué falta, sin hacer nada.

## Piezas
- Hub: herramienta `ajuste_telefono` (`phone_tools.py`, `AJUSTES` y `SIN_RED`), orden `ajuste`.
- App: `AjustesTelefono.kt` (comandos y textos, sin Android), `ShizukuPuente.kt` (estado, permiso y correr el comando),
  proveedor `rikka.shizuku.ShizukuProvider` en el manifiesto. Librerías `dev.rikka.shizuku:api` y `provider` 13.1.5.
