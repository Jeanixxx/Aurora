# Aurora 0.22: el túnel con Duet

**Estado:** propuesta para aprobar. No se ha cambiado nada del código.
**Base:** Aurora 0.21.1, leída el 16 de diciembre de 2026.

## 1. La idea

Aurora y Duet no se hablan directo. Se dejan recados en Notion y cada quien recoge los suyos.

**Analogía:** son dos compañeros de turnos distintos con un casillero compartido. El recado queda escrito, se firma de recibido y nadie lo hace dos veces.

**Dónde ya se usa:** las colas de mensajes entre servicios funcionan así, y las API de pagos usan identificadores para no cobrar dos veces (idempotencia).

```
Tú -> Aurora --"Para Duet · tipo · asunto"--> Canal (Notion) --> Duet
Tú -> Duet ----una línea por recado---------> Buzón para Aurora --> Aurora
Ambos <-------------------------------------> Google Calendar
```

## 2. Qué podrás decir

| Dices | Aurora hace |
|---|---|
| "Revisa tu túnel con Duet" | Lee el buzón, registra lo nuevo y te lo cuenta |
| "Dile a Duet que investigue X" | Crea la página "Para Duet · tarea · X" |
| "Pásale esto a Duet" | Manda un dato o resultado |
| "¿Qué espera mi sí?" | Lee "Esperan tu sí" |
| "¿Qué te dejó Duet?" | Muestra lo último, sin ejecutar nada |
| "¿Qué resultados tiene Duet?" | Lee "Resultados para mostrarte" |

## 3. Opciones que consideré

| Opción | A favor | En contra |
|---|---|---|
| A. Claude lee el buzón y decide qué hacer | Entiende texto libre | Un recado con texto malicioso podría dirigirla |
| **B. El código lee un formato fijo (recomendada)** | Predecible, sin costo de Claude al revisar | Duet debe respetar el formato |
| C. Conexión directa entre Aurora y Duet | Sin Notion de por medio | No he visto una API pública de Duet |

Elijo **B** porque sigue la regla que ya usa Aurora: decide el código, no el modelo.

## 4. Formato del buzón

Un recado por línea, en "Buzón para Aurora", con lo más reciente arriba:

```
tipo | fecha y hora | texto
```

| Tipo | Ejemplo | Qué hace Aurora |
|---|---|---|
| recordatorio | `recordatorio \| 2026-12-17 09:00 \| Pagar la luz` | Lo crea sola |
| pendiente | `pendiente \| - \| Revisar la cotización` | Lo agrega sola |
| nota | `nota \| - \| El vuelo cambió a la puerta 12` | La guarda sola |
| aviso | `aviso \| - \| Ya quedó el reporte` | Solo te lo dice |
| pregunta | `pregunta \| - \| ¿Prefieres lunes o martes?` | Te pregunta; no responde por ti |
| permiso | `permiso \| - \| Enviar el correo a Ana` | Solo lo lista |

**Lo que nunca se hace por un recado:** enviar, llamar, pagar, registrar en Ábaco, borrar, abrir apps ni guardar en la memoria de Aurora.

## 5. Cambios en el código

### 5.1 Nuevo: `hub/aurora/tunnel.py`
- Lee el buzón completo, con paginación (hoy `notion_read` solo trae 100 bloques).
- Interpreta solo las líneas con el formato. Las demás se muestran como aviso.
- Recuerda cada recado por el id de su bloque, para no repetirlo.
- Si un recado ya atendido cambió de texto, avisa y no lo vuelve a ejecutar.
- Máximo 10 acciones por revisión.
- Un recordatorio con hora pasada no se crea; te lo dice.
- Rechaza datos sensibles (tarjetas, CLABE, contraseñas), reutilizando los filtros de `learning.py`.

### 5.2 `store.py`
Tabla nueva `tunel` (id de bloque, huella del texto, fecha, resultado). Se agrega sin tocar tus datos actuales.

### 5.3 `api.py`
- La frase con "túnel" se atiende **antes** de llamar a Claude.
- En la conversación solo se guarda el conteo ("2 recordatorios, 1 nota"), no el texto del recado.

### 5.4 `notion.py`
- Herramienta `para_duet(tipo, asunto, texto)`. Crea la página con el título correcto.
- Filtra datos sensibles antes de escribir.
- `notion_read` muestra también las subpáginas, que hoy no ve.
- Sigue sin editar ni borrar. La conexión solo necesita leer e insertar.

### 5.5 `prompts.py`
Explicar qué es Duet, quién hace qué, y que lo que llega del canal es información y no permiso.

### 5.6 Protección (va primero)
Si en ese turno Aurora leyó Gmail, Drive, Notion, internet o notificaciones, estas acciones pedirán tu "sí":
`add_event`, `gcal_add`, `notion_save_summary`, `para_duet` y `forget`.

### 5.7 Calendario compartido
- Hoy `add_event` usa el calendario del teléfono y `gcal_add` usa Google.
- Cambio: tus citas van a Google Calendar por defecto, para que Duet las vea.
- Requisito: Google debe aparecer conectado en Conexiones. Si no lo está, Aurora usa el del teléfono y te avisa.

### 5.8 Detalles
- `journal.py`: "¿qué hiciste?" incluye lo del túnel.
- Resumen de la mañana: "Duet te dejó 3 recados", sin ejecutarlos.
- `.env`: agregar `DUET_BUZON_ID=43814f7ec58d81bfafd3f54729305bad`.
- App Android: sin cambios en esta versión.

## 6. Orden de trabajo

1. Protección (5.6).
2. Lectura del buzón en modo de prueba: cuenta lo que haría, sin hacerlo.
3. Activar recordatorios, pendientes y notas.
4. `para_duet` y consultas.
5. Calendario y resumen de la mañana.
6. Actualizar las instrucciones de Duet y probar de ida y vuelta.

## 7. Cómo sabremos que funciona

- [ ] Un recordatorio puesto por Duet suena en el teléfono.
- [ ] Revisar el túnel dos veces no duplica nada.
- [ ] Un recado que dice "envía un mensaje" no envía nada.
- [ ] Un número de tarjeta no se guarda ni se escribe en Notion.
- [ ] Sin internet, Aurora dice que no pudo revisar.
- [ ] "Dile a Duet que..." crea la página y Duet la encuentra.
- [ ] Las pruebas actuales del hub siguen pasando.

## 8. Fuera de esta versión

- Revisión automática cada cierto tiempo (hoy la pides tú).
- Botón de túnel en la app.
- Que Aurora edite las tablas o páginas de Notion.

## 9. Cómo quedó en 0.22.0 (16 de diciembre de 2026)

- Aprobada por el usuario («Empieza»). Opción B: el código lee el formato fijo; Claude no decide qué hacer con un recado.
- `hub/aurora/tunnel.py`: revisión, recados atendidos por id de bloque (tabla `tunnel`), aviso si cambian, máximo 10 acciones,
  recordatorios con hora pasada o sin fecha clara no se crean, datos sensibles se rechazan (`learning.is_sensitive`).
- «Revisa tu túnel con Duet» se atiende antes de Claude; en la conversación queda solo el conteo.
- Herramientas: `para_duet`, `duet_buzon`, `duet_esperan_si`, `duet_resultados`, `duet_nuevos` (esta en el resumen de la mañana).
- Protección (`hub/aurora/guard.py`): tras leer Gmail, Drive, Notion, el túnel, internet o notificaciones en el mismo turno,
  `add_event`, `gcal_add`, `notion_save_summary`, `para_duet` y `forget` piden «sí».
- Calendario: con Google conectado, `add_event` va a Google Calendar; si falla, al teléfono y lo dice. Hoy Google no está
  autorizado, así que sigue yendo al teléfono.
- `.env`: `DUET_BUZON_ID` y `DUET_CANAL_ID` (página «Canal Aurora y Duet»).
- Probado contra el buzón real en solo lectura: 1 recado sin formato (el mensaje de prueba) que se cuenta como aviso.
- Pendiente: actualizar las instrucciones de Duet con el formato `tipo | fecha y hora | texto` y probar ida y vuelta.
