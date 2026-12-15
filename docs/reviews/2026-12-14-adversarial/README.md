# Revisión adversarial de Aurora 0.21.0 — 2026-12-14

Cuatro asientos de solo lectura atacaron el código, cada uno desde un lente: hub (Opus), Android (Sonnet), contrato de
Eureka (Sonnet; el primer intento con Fable se cortó por falta de créditos) y contrario/producto (Haiku). La moderadora
verificó cada acusación contra el código antes de tocar nada. Brief: `brief.md`. Contrato: `eureka-contrato.md`.
Informe condensado del asiento D: `r1/`. Los demás quedan resumidos en la tabla.

## Verificado y arreglado (0.21.1)

| # | Gravedad | Hallazgo | Cómo se verificó | Arreglo |
|---|---|---|---|---|
| 1 | FATAL | La app se cerraba al abrir: `confirm` (lateinit) se usaba antes de crearse | lectura de `onCreate` | se crea antes de la página del chat (publicado aparte, 828be6a) |
| 2 | FATAL | «anótalo» de una oferta del banco confirmaba OTRA pregunta pendiente | demo del asiento A + prueba nueva | sin ofertas mientras hay una pregunta esperando «sí» |
| 3 | SERIA | El resumen automático corría con todas las herramientas sin nadie oyendo | prueba nueva (agregaba un pendiente) | solo herramientas de lectura (`READ_ONLY`, impuesto en el código) |
| 4 | SERIA | Correo/Teams/Slack ponían frases de terceros en boca de Aurora; phishing como tarea | prueba nueva | fuera apps de mensajería; filtro de phishing; redacción neutra |
| 5 | SERIA | Promos («gana $500 de regalo») y pagos de tarjeta contaban como cargo | prueba nueva | más exclusiones en `bank.py` |
| 6 | SERIA | Cuerpos enormes se leían antes de pedir la contraseña | prueba nueva (413 sin token) | tope de 2 MB por `content-length` antes de todo |
| 7 | SERIA | Notas: clave con el índice → todo se veía agregado y borrado | prueba nueva | clave por texto + ocurrencia |
| 8 | SERIA | La ventana saltaba mientras escribías, o desde el modo coche | lectura | no se mueve con borrador, en modo coche ni recién tocada |
| 9 | SERIA | RECOVER de Eureka nunca encontraba nada (respuestas por instancia del servicio) | lectura | respuestas y pedidos en curso a nivel de proceso; reintentos y RECOVER esperan la misma llamada |
| 10 | SERIA | La captura a Eureka no verificaba firma ni dueño del proveedor | lectura | `EurekaIdentity`: paquete + dueño del proveedor + huella del firmante actual |
| 11 | SERIA | Se confirmaba un texto recortado (120) y se guardaba otro (500) | prueba nueva | se pregunta y se guarda exactamente lo mismo (≤200) |
| 12 | SERIA | Tiempos: hub hasta ~80 s y app 120 s, Eureka se rinde a los 45 s | lectura | hub 25 s sin reintento; puente 35 s |
| 13 | SERIA | La letra: cadenas simultáneas, abreviaturas partidas («p. m.»), sin saltar, texto sin estilos | lectura + pruebas | una canción a la vez, tocar la completa, ritmo de lectura al escribir, abreviaturas, `BufferType.SPANNABLE` (hallado por la moderadora) |
| 14 | SERIA | Copiar el chat leía 20 MB en el hilo de la pantalla y un fallo decía «no hay nada» | lectura | en segundo plano; el fallo se dice; portapapeles marcado sensible |
| 15 | SERIA | El chat guardado no se podía borrar | grep (sin llamadores) | fila «Borrar el chat guardado» con confirmación |
| 16 | SERIA | Se publicaba un APK de depuración | lectura del workflow | se publica `release` (misma firma: se instala encima) |
| 17 | SERIA | Sin forma de apagar las ofertas | grep | herramienta de voz `avisos_proactivos` |
| 18 | SERIA | Pruebas que no probaban lo que decían (códigos, nodo hostil, «sí» pendiente) | lectura | reescritas para fallar si el control desaparece |
| 19 | TOLERABLE | Ráfagas de ofertas, mensaje en blanco heredaba ventana, surrogates tumbaban Eureka, `</mapa>` cerraba el delimitador, aristas sueltas/duplicadas, errores de herramientas sin registro, fuga del «Pensando», TalkBack no cambiaba de ventana, gesto rápido corto, recorte del archivo no atómico, giro perdía el borrador | lectura/pruebas | arreglados uno por uno |

## Sin arreglar (decisión o dato pendiente)

- ~~Firma con llave pública~~ → **decidido por el usuario (2026-12-14): llave propia ahora.** Hecho en 0.21.2: llave en secretos de GitHub, `debug.keystore` fuera del repo (sigue en el historial, pero Eureka y Ábaco fijan la nueva). Pregunta cerrada.
- **`parentTextHash` sobre texto recortado a 200**: depende de cómo hashea Eureka. → preguntar a Eureka.
- **Recordatorios dados por entregados al salir de la cola**, no al acuse (diseño previo; la alarma del teléfono cubre casi todo).
- Tolerables: Mercado Libre puede mezclar chat con envíos; reintentar una idea a mano crea otra; acciones de CI por etiqueta y no por SHA; servicio exportado sin barrera previa al chequeo.
