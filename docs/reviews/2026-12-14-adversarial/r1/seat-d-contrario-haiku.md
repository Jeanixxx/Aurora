> Copia condensada por la moderadora (las acusaciones en palabras cortas; el informe original vino como respuesta del revisor).

# Asiento D — contrario / producto y operación (Haiku)

1. FATAL — APK instalado sin verificar desde release «ultima» y firmado con `android/debug.keystore` público (contraseña «android»): quien empuje a la rama publica un APK que se instala encima con los permisos y datos de Aurora.
2. SERIA — `ChatArchive.clear()` sin llamadores; «Olvidar todo» no toca el chat guardado; copiar va al portapapeles sin marca de sensible.
3. SERIA — Se publica la variante debug (`debuggable=true`): `run-as` lee el chat.
4. SERIA — `showWindow` cambia de ventana mientras escribes, oculta el teclado; regresa a los 5,5 s aunque sigas leyendo; también desde modo coche.
5. SERIA — Clave de notas `"n$i:$t"`: al agregar una nota todas se ven agregadas y quitadas.
6. SERIA — `offered.get(key) == text` con text None bloquea ofertas.
7. SERIA — Ofertas cada 10 min por tipo, sin tope diario.
8. SERIA — «Compra hoy y gana $500 de regalo» cuenta como cargo; `proactive_offers` no apaga el banco.
9. SERIA — Phishing de correo («tu cuenta vence…») se ofrece como tarea; Mercado Libre trae chat de compradores.
10. SERIA — No hay forma de cambiar `proactive_offers` salvo tocar la base.
11. SERIA — Pruebas flojas: «never_for_codes» sin códigos; nodo hostil con ops=[]; sin pruebas de Pager/ListPage/Bridge.
12. SERIA — `-ConEureka` instala cualquier URL; si la huella no coincide el puente calla.
13. TOLERABLE — CI publica por workflow_dispatch desde cualquier ref; acciones por etiqueta.
14. TOLERABLE — `ChatArchive.entries()` lee hasta 20 MB en el hilo de UI.
15. TOLERABLE — EurekaWriter no verifica que el proveedor sea del paquete Eureka.
