# Agenda nueva: Calendario, Recordatorios, Pendientes y Notas (0.24.0)

Diseño aprobado el 19 de diciembre de 2026 (documento «Aurora: integrar la interfaz nueva» y su prototipo HTML).
Este archivo dice qué se hizo, qué se decidió y por qué. **Nada de esto se ha probado en un teléfono real**: compila,
pasan las pruebas de la JVM y del hub, y el APK se arma en GitHub.

## Decisiones del señor (19 dic)

| Tema | Decisión |
|---|---|
| Paleta | Los tonos del documento (`mist` nuevo, `lilacInk`, `onAccent`), sin tocar la esfera de Aurora. |
| Navegación | Barra inferior para la agenda, resolviendo los choques de gestos (abajo). |
| Sin internet | Copia en el teléfono, cambios en fila con aviso «Sin conexión», gana lo más reciente; si algo choca, Aurora pregunta al reconectar y se le contesta normal. |
| Pendiente con hora | **Suena**, igual que un recordatorio (cambia la recomendación 10.3 del documento). La regla de madrugada aplica a los dos. |
| Borrar | Por voz con confirmación; por gesto al instante con «Deshacer». |
| Resto de la sección 10 | `dur` sí, `note` opcional, fuentes del sistema, `pin` en el hub. |

## Navegación: por qué una ventana «Agenda» con barra inferior

El deslizador (`Pager`) era de 9 ventanas y se queda con los gestos de lado. La agenda nueva los necesita (deslizar una
fila, columnas del tablero, arrastrar). Ahora:

- **Deslizador de 5:** Modo coche · Chat · Hoy · **Agenda** · Lo que sé de ti. El modo coche sigue siendo la ventana 0 y
  nada de la agenda lo interrumpe (`showWindow` no se mueve si estás ahí).
- **Agenda** es una sola ventana con **barra inferior** de 4 pestañas (Calendario, Recordatorios, Pendientes con
  Lista/Tablero, Notas) y el botón **+** abajo a la derecha: todo al alcance del pulgar con una mano.
- **Choques de gestos:** las filas que se deslizan (`SwipeRow`) y las columnas del tablero toman el gesto al tocarlas
  (`requestDisallowInterceptTouchEvent`) y lo sueltan si el dedo va más vertical que horizontal, para que la lista siga
  desplazándose. Un toque que empieza a 24 dp del borde de la pantalla no se toma: desde el borde (o la cabecera, la
  barra, los títulos) se sigue pasando a Hoy o a «Lo que sé de ti». Al mantener pulsado (arrastre) el gesto es de la agenda.
- **Alternativa por toque a todo gesto:** la fila abre sus botones, la tarjeta del tablero abre «Mover a…», el evento del
  calendario abre «Mover a…» (Hoy, Mañana, un día o una hora antes/después, Sin fecha, Hecho, Borrar). TalkBack tiene
  acciones con nombre (Marcar hecho, Borrar, Mover a…).
- **Claves de ventana:** `calendar`, `reminders`, `tasks`, `board` y `notes` abren la Agenda en su pestaña;
  `board` = Pendientes en Tablero. Un hub viejo sigue funcionando con la app nueva y al revés.

## Datos (hub)

Migración aditiva: `reminders(dur, note, updated_at, done_at)`, `tasks(time, dur, note, top, updated_at, rang)`,
`notes(pin, updated_at)`. Reglas en el hub (las mismas para pantalla y voz): máximo 3 en curso y 3 en «Mis 3»
(`Limit` → 409), madrugada (0–5 h) pide confirmar salvo que ya tuviera esa hora (409 `madrugada` con `confirm_early`),
un recordatorio no queda sin hora (422).

Rutas nuevas: `POST /reminders`, `POST /reminders/{id}/reschedule`, `/reopen`, `DELETE /reminders/{id}`,
`POST /reminders/overdue/tomorrow`, `POST /tasks`, `/tasks/{id}/schedule`, `/tasks/{id}/top`, `DELETE /tasks/{id}`,
`POST /notes`, `/notes/{id}/pin`, `DELETE /notes/{id}`, `/notes/{id}/to-task` (atómica), `POST /sync`.
`GET /board` y `GET /notes` traen los campos nuevos sin quitar los viejos.

**Pendientes con hora que suenan:** van en `GET /reminders/upcoming` con id `1 000 000 000 + id` (cabe en un Int de
Android y no choca con recordatorios), así hasta una app vieja los pone como alarma. Si el teléfono no la tenía, el hub
avisa una sola vez (columna `rang`); si pasaron más de 2 h (hub apagado) ya no suena. El botón «Hecho» de la
notificación también palomea el pendiente.

## Aurora mueve y anima las vistas (`ui`)

La respuesta conserva `show` y `stay` y suma `ui = {view, ops}`. `ops` sale de `Store.ops`, que llena el propio código al
cambiar datos (nunca el modelo): `added`, `changed`, `done`, `reopened`, `moved`, `deleted`, `topped`, con tipo e id.
`view` sale de los argumentos cerrados de `mostrar_ventana` (`vista`: dia, semana, mes, lista, tablero; `fecha`
AAAA-MM-DD; `filtro`: todos, hoy, proximos, sin_fecha). La app valida todo otra vez (`UiOps.kt`), anima a lo mucho los
3 primeros cambios y vuelve a leer los datos del hub. Guardas de `showWindow`: no se mueve si escribes, en el modo coche,
si tocaste la pantalla hace menos de 1.5 s o hay una hoja abierta; vuelve al chat a los 5.5 s si no se tocó (salvo
«muéstrame…»). Con «reducir movimiento» no se anima nada.

Voz nueva: `add_task(hora)`, `reprogramar_pendiente`, `prioridad_pendiente`, `fijar_nota`; `move_task` respeta los 3.

## Sin conexión

- `AgendaStore` guarda en el teléfono lo último del hub y aplica cada cambio al instante encima.
- Si el hub no responde, el cambio va a una fila guardada (`SyncQueue`): número de cambio, hora, y la versión que se vio.
  La cabecera muestra «Sin conexión · N en fila». Lo creado sin red lleva id negativo temporal.
- Las alarmas se acomodan en el teléfono con la copia local (`PhoneAlarms.local`): siguen sonando sin red.
- Al volver: `POST /sync` aplica la fila en orden; un reenvío no repite nada; gana lo más reciente (hora del cambio en
  el teléfono contra `updated_at` de la PC). Cada choque se cuenta en una pregunta que Aurora deja en el chat (y dice en
  el modo coche): «Señor, mientras no había conexión… ¿Lo dejo así o lo cambio?». La nota con los números queda en la
  conversación para que la respuesta se atienda con las herramientas de siempre.
- «Hoy» también guarda su última copia.
- Borrar con «Deshacer»: el borrado no sale del teléfono hasta que pasa el aviso (o al salir de la pantalla).

## Archivos

App: `Agenda.kt`, `AgendaEdit.kt`, `UiOps.kt` (lógica pura, probada en la JVM), `AgendaStore.kt`, `AgendaKit.kt`,
`AgendaPage.kt`, `CalendarTab.kt`, `RemindersTab.kt`, `TasksTab.kt`, `NotesTab.kt`. Se quitó `BoardPages.kt`.
Hub: `ops.py`, `sync.py`, cambios en `store.py`, `scheduler.py`, `api.py`, `screens.py`, `tools.py`, `phone_tools.py`, `prompts.py`.
Ábaco y Eureka no se tocaron.

## Pruebas

Hub: `test_agenda.py`, `test_protocol.py`, `test_sync.py` (migración desde una base vieja, límites, madrugada, rutas,
alarmas de pendientes, ops por herramienta, valores fuera de lista, fila sin conexión, choques). App: `AgendaTest`,
`AgendaEditTest`, `UiOpsTest`, `AgendaContrastTest` (auditoría de contraste con los pares que usan las pantallas, de día
y de noche) y `PaletteTest` ampliada.

## Lo que falta probar en el teléfono

Arrastrar con el dedo (choque entre desplazar y arrastrar), deslizar filas dentro del deslizador de ventanas, TalkBack,
el rendimiento de las animaciones, y la fila sin conexión con el hub apagado de verdad.
