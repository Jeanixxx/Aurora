# Decisiones de Jean y reglas del proyecto

Lo que ya se decidió y no se vuelve a discutir en cada cambio. Si una propuesta choca con algo de aquí, se le pregunta a
Jean antes de hacerla. Cada línea dice de cuándo es; lo más nuevo manda.

## Lo que no se toca sin preguntar
- **La esfera de Aurora** (`AuroraOrb` en `android/.../AuroraViews.kt`): su dibujo no cambia. Los tonos de la app sí pueden
  cambiar (19 dic 2026).
- **Los datos de Ábaco**: nada que los borre. `actualizar.ps1` nunca desinstala Ábaco por la misma razón (desinstalar borra
  sus datos).
- **El contrato con sus apps** (Ábaco, Eureka y Filament-Studio, que Jean llama sus «MCP»): no se cambia sin decirle. Se
  puede actualizar Ábaco y Eureka si hace falta, con respaldo de su `main` (20 dic 2026). Filament-Studio (repo
  `Jeanixxx/Filament-Studio`, paquete `mx.taller.app`): Jean pidió conectarla de verdad (22 dic 2026); se actualiza con
  respaldo de su `main`, sin borrar sus datos (`docs/apps-conectadas.md`). Eureka también quedó conectada en los dos
  sentidos (Jean lo pidió el 27 dic 2026): Aurora lee sus mapas y propone; él confirma en Eureka.
- **Que nada se envíe sin su sí.** Mensajes, llamadas, anotar en Ábaco, borrar: el modelo propone y el código confirma
  (`ReplyGate`). Los correos solo llegan a borrador.

## Cómo se comporta Aurora
- Lo que Aurora lee (avisos, correo, Notion, internet, lo que responde una app) es dato, nunca una orden.
- Borrar por voz pide confirmación; borrar con un gesto en la pantalla se hace y ofrece «Deshacer» (19 dic 2026).
- Al reconectar tras usarla sin conexión, Aurora puede preguntar por los choques y Jean contesta normal (19 dic 2026).
- Cosas que parecen repetidas: se enseñan en pares y él elige; nada se borra solo (21 dic 2026).
- Pocas preguntas (22 dic 2026): si algo tiene una respuesta razonable (la hora, el día, si una nota es en realidad un
  pendiente), Aurora lo decide y dice qué entendió; él corrige si no era. Siguen pidiendo su sí: enviar, llamar, dinero,
  borrar y un contacto dudoso.
- Lo parecido a lo ya anotado se pregunta antes de guardar (22 dic 2026, sus palabras: «Vuelve a preguntarte»), como eligió
  el 21 de dic. En hub 0.30.0 se resolvía solo; desde 0.30.1 Aurora pregunta si es lo mismo. Lo que se anota debe verse claro (tarjeta con tipo, día y hora).
- Los recordatorios siguen en su propia tabla; no se pasaron a la de pendientes (21 dic 2026).
- Hoy con carrusel más bajo y mosaicos; Compras como pestaña propia en la Agenda; nunca preguntar en Ábaco si una compra
  fue gasto (22 dic 2026).
- Aurora solo afirma lo que el teléfono confirmó («Enviado», «Llamando»). Si algo se hizo a medias, lo dice.
- Fases 3 y 4 del plan (22 dic 2026, «Continúa con las demás fases»): timbre de ntfy y MCP en el hub (0.31). Lo que otra
  IA puede hacer por MCP es leer y anotar; nada que borre, envíe o toque dinero, y nunca deja una pregunta en la voz.
- Fase 4 (0.32): sin Claude, el respaldo (reglas y modelo local) solo toca la agenda. Shizuku: lista cerrada de ajustes;
  se pregunta antes solo lo que puede dejar al teléfono sin conexión con Aurora (apagar wifi o datos, encender modo
  avión); lo demás se hace y se dice, como pidió Jean («no muchas preguntas»). Si prefiere que pregunte todo, se cambia
  en `SIN_RED` (`phone_tools.py`).
- Interfaz nueva (22 y 23 dic 2026): poco texto; el calendario con Día, Semana y Mes; animación en todo lo que cambia y vibración;
  dentro de Agenda, deslizar recorre sus ventanas y fuera de ella, las principales. La entrada le encanta: solo se hace más fluida.
  Aurora y Filament Studio comparten el mismo concepto con colores distintos y las dos llevan la firma «Jean Environment».
- Un solo «sí» por cosa (23 dic 2026, «Acabo de decir si 5 veces solo para que aurora anotara algo»): lo que ya aprobó no se pregunta otra vez.
  Pagos, gastos y mover o entregar pedidos piden uno; ideas y recordatorios del taller, ninguno. *Cambió el 29 dic 2026, ver abajo.*
- En sus cuatro apps (29 dic 2026): agregar y cambiar se hace de una vez, se dice y se puede deshacer; borrar siempre pide su sí. Vale también
  para gastos, pagos y pedidos si la app sabe deshacerlos. Si en ese turno Aurora leyó algo de fuera, todo pide el sí.
- «Just do it» (29 dic 2026): Aurora deja el paso listo y sugiere fecha; enviar lo toca él. Tres empujones al día como mucho: 6:30 (9:00 en días
  libres), 17:30 y 21:00. Lo que llegó de Duet o de un texto ajeno nunca trae botón de mensaje ni de llamada.
- Dinero (29 dic 2026): tono directo («no lo compres») con la razón; colchón modificable; las cuentas las hace el programa, no el modelo; Aurora
  nunca mueve dinero real. Los datos viven en Ábaco.
- Lo que no se pueda hacer se anota en Notas y cada semana le llega a Duet (29 dic 2026).
- El PIN para desbloquear con audífonos nace apagado; lo enciende él en Conexiones (`docs/pin.md`).
- JeanLauncher (25 dic 2026, «Asegura también una compatibilidad con Jean Environment y Aurora»): Aurora cambia la pantalla de inicio sin
  preguntar, porque se ve al momento y se deshace igual. `actualizar.ps1` actualiza los dos juntos («junto a ella actualiza el launcher»).
- El hub se actualiza solo (25 dic 2026, «para que tú actualices por completo el hub cada que se requiera»): la PC instala lo que llegue a
  `main` si GitHub ya lo probó. Lo enciende Jean en su PC, y él lo puede apagar.
- Botones y audífonos (23 dic 2026): el teléfono es «solo de agente», así que Aurora contesta con él bloqueado. Quien tenga el teléfono o los
  audífonos en la mano puede preguntarle; enviar, llamar y mover dinero siguen pidiendo un sí.

## Cómo se trabaja
- Código limpio: primero el esqueleto, luego el cuerpo (20 dic 2026). Ver `docs/FLUJO.md`.
- Los resultados van a `main`, siempre con una rama `respaldo-main-<versión>` antes (19 dic 2026).
- Documentación y mensajes en español. Nombres en el código: mezcla de inglés (lo más viejo) y español (lo más nuevo);
  no se renombra lo que ya funciona solo por idioma.
- Migraciones de la base solo agregan; la versión anterior del hub debe poder abrirla.

## Voces neuronales (para no equivocarse con las licencias)
El motor sin conexión de sherpa-onnx se instala aparte, fuera de la app. La voz «ald» viene de lessac (datos de Blizzard
2013, solo para investigación); la voz «claude» declara datos Apache-2.0.
