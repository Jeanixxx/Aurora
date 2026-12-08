# Aurora — app Android (etapa 1)

Sin compilar ni probar todavía. Para abrirla:
1. Instala Android Studio y abre la carpeta `android/` (File > Open). Acepta que sincronice Gradle; si pide actualizar versiones del plugin, acepta.
2. Conecta el teléfono con depuración USB y pulsa Run.
3. En la app: escribe la dirección del hub (http://IP-de-tu-PC:8765) y la contraseña (AURORA_TOKEN) > Guardar.
4. "Dar acceso a notificaciones" > activa Aurora.
5. Escríbele a Aurora en el cuadro de texto.

## Usar con datos móviles (Tailscale)
1. Instala Tailscale en la computadora del hub y en el teléfono; inicia sesión con la misma cuenta.
2. Copia la dirección Tailscale de la computadora (empieza con `100.`).
3. En la app, cambia la URL a `http://100.x.x.x:8765` y pulsa Guardar.
4. La computadora debe estar encendida y sin suspensión.
