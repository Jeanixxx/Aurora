# Auditoría: «Aurora aprende de ti» (+ Spotify fijo, abrir apps)

Lentes aplicados: UX, backend, seguridad/privacidad, producción. Fecha: 2026-12-10.
Idea original: Aurora aprende por hábitos (app de música, contactos, destinos, estilo) y por conversación, con pantalla «Lo que sé de ti».

## Veredicto: APROBADA CON CAMBIOS (la idea se reescribe abajo)

## Hallazgos críticos
| # | Lente | Hallazgo | Cambio |
|---|---|---|---|
| 1 | Seguridad | **Envenenamiento de memoria**: una notificación o correo podría hacer que el modelo llame a `remember` («recuerda que mi contacto de emergencia es…»), y ese dato quedaría como si lo hubieras dicho tú. | Guardia en código (`learning.check_fact`): rechaza instrucciones al asistente, datos sensibles (tarjetas, contraseñas, salud) y textos largos; cada dato queda con fecha y se ve y borra en «Lo que sé de ti». El prompt prohíbe aprender de contenido de terceros. |
| 2 | Seguridad | **Aprender no debe actuar.** Un alias aprendido («amorcito» = Rosa) que llamara solo rompería la regla de confirmación. | El alias solo cambia *a quién se propone*; la pregunta nombra al contacto real («¿Llamo a Rosa Pérez?») y el sí sigue siendo obligatorio. |
| 3 | UX | **Aprender en silencio inquieta; avisar siempre cansa.** | Los **datos** se avisan con una frase corta («lo recordaré»); los **hábitos** son silenciosos pero siempre visibles en la pantalla. |
| 4 | UX | **Un solo caso no es un hábito** (una llamada ≠ alias para siempre). | Un alias se aprende tras **2 confirmaciones exitosas con el mismo contacto**. |
| 5 | Backend | **Aprender de lo pedido, no de lo ocurrido** corrompe los hábitos si falla. | Solo se aprende cuando el **teléfono confirma** que la acción pasó (acuse `ok`). |
| 6 | Backend | La memoria era texto suelto sin fecha ni id: imposible mostrarla o borrar un solo dato con fiabilidad. | Migración aditiva (`created_at`, ids) compatible con la base actual; la versión anterior la sigue leyendo. |
| 7 | Backend | Crecimiento sin límite y prompt cada vez más largo (costo y latencia). | Presupuesto de 1 500 caracteres en el prompt (lo más reciente), hábitos > 180 días se podan, tope de filas. |
| 8 | Producción | **Spotify por defecto no puede depender de lo aprendido** (pediste que sea fijo). | Spotify es el valor fijo; «YouTube» es YouTube, «YouTube Music» solo si lo nombras. No se aprende la app de música. |
| 9 | Producción | App no instalada → abrir otra a escondidas o fallar callada. | Se pide la app exacta por paquete; si falta, Aurora lo dice. Nunca cae en otra app. |

## Recomendaciones incorporadas
- Pantalla **«Lo que sé de ti»** con estado vacío explicativo, borrar uno, y «Olvidar todo» con confirmación específica («Borrar 7 cosas»).
- Paridad por voz: «¿qué sabes de mí?» y «olvida eso» (herramienta `what_i_know` + `forget`).
- El log registra *qué tipo* de cosa se aprendió, nunca su contenido.
- Todo se queda en el hub (SQLite del PC); a Claude solo llega el resumen corto.

## Riesgos aceptados (documentados)
- El filtro de datos sensibles es por palabras: no es infalible; la defensa de fondo es que todo es visible y borrable.
- La app de música se pide por paquete; que YouTube normal acepte la búsqueda directa depende de la versión instalada (se usa `ACTION_SEARCH`, con respaldo a abrir la app).
- No se puede verificar nada de esto en un teléfono real desde este entorno.

## Idea reescrita (alcance de 0.15.0)
1. Música por app exacta (Spotify fijo / YouTube / YouTube Music nombrada).
2. Alias de contacto aprendidos (2 confirmaciones) con confirmación que nombra al contacto.
3. Memoria con fecha, guardia y presupuesto; aviso solo para datos.
4. «Lo que sé de ti» en la app + `what_i_know` por voz.
5. `open_app(nombre)`: abre cualquier app instalada por nombre, sin adivinar si hay dos parecidas.
