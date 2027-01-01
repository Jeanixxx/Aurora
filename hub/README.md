# Aurora: el hub (Python)

El hub corre en la PC de Jean. Recibe lo que dice o escribe la persona, se lo pasa a Claude con herramientas, guarda todo
en SQLite (`aurora.db`) y le manda órdenes al teléfono. Si la app es la boca y los oídos, el hub es la cabeza y la libreta.

- Versión: `aurora/__init__.py` (`__version__`). `pyproject.toml` la lee de ahí.
- Arranque: `python -m aurora.main` (en Windows, `.\start-hub.ps1`, que lo reinicia si se cae). Claves en `hub/.env`
  (plantilla: `.env.example`, nunca se sube).
- Que la PC instale sola las versiones nuevas: `.\install-actualizaciones.ps1` (tarea «Aurora Actualizaciones», corre `auto-actualizar.ps1`).
- Pruebas: `pip install -r requirements.lock` y `pip install pytest pyflakes` (aparte: el lock exige la huella de cada librería), luego `python -m pyflakes aurora tests` y `python -m pytest -q`.
  Es lo mismo que corre GitHub (`.github/workflows/hub.yml`).
- Rutas HTTP y reglas generales: `docs/ARCHITECTURE.md`.

## PC nueva: el entorno de Python (una sola vez)
El hub no usa el Python general de la PC, sino uno propio en `hub/.venv` (no se sube a GitHub). En PowerShell:
1. Instala Python 3.11 (python.org, marcando «Add python.exe to PATH») y Git.
2. `git clone -b main https://github.com/jeanixxx/aurora Aurora` y luego `cd Aurora\hub`.
3. `py -3.11 -m venv .venv` crea el entorno.
4. `.\.venv\Scripts\python.exe -m pip install -r requirements.lock` instala las librerías con sus versiones exactas.
5. `.\.venv\Scripts\python.exe -m pip install --no-deps -e .` instala el hub.
6. Copia `.env.example` como `.env`, llénalo y arranca con `.\start-hub.ps1`.

Después basta `.\actualizar.ps1` en la carpeta de arriba. Si pip falla, el script no cierra el hub y regresa a la versión anterior.
Si el entorno se daña, borra `hub\.venv` y repite del paso 3: tus datos (`aurora.db`, `.env`) no están ahí.

## Mapa de `aurora/` (todos los módulos están juntos, sin subcarpetas)

**Arranque y red**
| Módulo | Qué hace |
|---|---|
| `main.py` | arma todo (`build_app`), lee `.env`, abre `hub.log`, elige la red donde escucha (`AURORA_HOST`) y si solo atiende tu red y Tailscale (`AURORA_SOLO_RED`, 0.28) |
| `api.py` | FastAPI: todas las rutas, la puerta `Gate` (primero la dirección con `trusted_client`, luego la contraseña, antes del cuerpo; tope de tamaño), un candado por turno |
| `env.py` | lee `hub/.env` sin pisar variables ya definidas |
| `config.py` | zona horaria, modelo de Claude, apps y chats excluidos |
| `throttle.py` | frena contraseñas equivocadas repetidas (responde 429) |
| `clean.py` | limpia lo que llega por la red (horas locales, texto sin caracteres rotos) |

**El cerebro (Claude)**
| Módulo | Qué hace |
|---|---|
| `agent.py` | bucle con Claude: memoria de la conversación (8 turnos), herramientas, streaming, caché de prompt |
| `prompts.py` | los textos con los que se instruye a Claude (carácter, seguridad, voz) |
| `tools.py` | herramientas de agenda, mensajes, memoria y contexto (`build_tools`, `task_tools`, `memory_tools`, `context_tools`) |
| `phone_tools.py` | herramientas que piden algo al teléfono (llamar, música, mapas, Ábaco, Eureka, abrir apps) |
| `sentences.py` | corta la respuesta en frases para hablar mientras Claude sigue escribiendo |
| `screens.py` | decide qué ventana de la app enseñar según lo que se hizo (el código, no el modelo) |
| `ops.py` | lo que cambió en este turno, para que la app lo anime |

**Seguridad (nada con efecto sin «sí»)**
| Módulo | Qué hace |
|---|---|
| `reply_gate.py` | guarda la acción propuesta y solo la ejecuta tras un sí explícito; verbos propios por acción |
| `guard.py` | si en el turno se leyó algo de fuera (correo, Notion, internet, avisos), agendar o escribir también pide el sí; guardar en la memoria lo pide mientras ese texto siga en la conversación |
| `codes.py` | oculta códigos de un solo uso antes de guardar (mira título y texto juntos) |
| `olvido.py` | «olvida todo»: qué se borra y qué copias de respaldo quedan |
| `outbox.py` | cola de órdenes al teléfono con acuse (`/commands`, `/results`); entiende «ok, <nota>» como hecho a medias |
| `reglas.py` | 0.32: sin Claude, lo sencillo con código («agrega leche a compras», «mis pendientes»); `Respaldo` |
| `modelo_local.py` | 0.32: el modelo de reserva en la PC (llama.cpp, API de OpenAI) con siete herramientas de la agenda |
| `timbre.py` | 0.31: el timbre de ntfy; si nadie recoge una orden en 1.5 s, avisa al teléfono sin contenido (`docs/timbre.md`) |

**Agenda y datos**
| Módulo | Qué hace |
|---|---|
| `store.py` | la base SQLite: tablas, migraciones que solo agregan, historial de cambios (`changes`, `ORIGEN`) |
| `scheduler.py` | recordatorios: repetición (`next_due`), cuándo suenan, alarmas ya puestas en el teléfono |
| `sync.py` | aplica en orden lo que se hizo sin conexión (`POST /sync`), todo o nada |
| `lugar.py` | ¿recordatorio, pendiente, cita, compra, gasto, idea, nota o dato suyo? Red para que nada quede en el lugar equivocado |
| `hazlo.py` | 0.34 «just do it»: tipo de cada pendiente, su paso listo y una fecha sugerida (no suena ni vence) |
| `empujones.py` | 0.34: hasta tres avisos al día con una sola cosa por hacer; se calla si maneja o está en una cita |
| `bloqueos.py` | 0.34: lo que pidió y no se pudo, en una nota por semana que el domingo le llega a Duet |
| `../fijar_librerias.py` | renueva las huellas de `requirements.lock` tras cambiar una versión (0.35) |
| `similar.py` | ¿dos cosas son la misma? (texto sin acentos ni relleno); nunca borra (0.30.1: si se parece a algo abierto, Aurora pregunta antes de guardar) |
| `repetidos.py` | pares de cosas apuntadas dos veces, para que la persona elija |
| `compras.py` | lista de compras (0.28): separa la cantidad, adivina y aprende el pasillo, «lo de siempre», texto para compartir |
| `when.py` | fechas como las dice una persona: «martes 22 de diciembre a las 9:00» |
| `supuestos.py` | 0.30: la hora que tiene sentido (madrugada que nadie dijo, hora que ya pasó, «mañana» de madrugada) para no preguntar |
| `journal.py` | bitácora de lo que Aurora sí hizo (30 días) |
| `learning.py` | lo que Aurora aprende: qué dato se acepta guardar, hábitos, app de música |
| `backup.py` | copia diaria de la base en `hub/respaldos/` (se guardan 14) |
| `daily.py` | resumen de la mañana a la hora que pidió la persona |

**Lo que llega del teléfono y de otras apps**
| Módulo | Qué hace |
|---|---|
| `inbox.py` | notificaciones guardadas (pendientes y vistas de hoy, tope 400) |
| `bank.py`, `insights.py` | reconocen avisos (cargos del banco, entregas…) para **ofrecer** algo; nunca actúan solos |
| `finance.py` | resume la copia de Ábaco (totales, categorías, movimientos) para Claude |
| `dinero.py` | 0.34: cuánto puede gastar hoy, ¿me alcanza?, ¿cuándo?, metas y avisos; cuentas en centavos con la copia de Ábaco, solo lee |
| `chats.py` | 0.34: a qué chat exacto va un mensaje, preguntándole al teléfono |
| `hechas.py`, `buscar_apps.py` | 0.34: lo que Aurora hizo en las apps, para deshacerlo; y buscar entre sus muchas herramientas |
| `eureka.py` | sugerencias sobre un mapa de Eureka y dónde acomodar sus ideas sueltas; sin herramientas de acción |
| `app_links.py` | apps de Jean como herramientas al estilo MCP (`apps_conectadas`, `usar_app`); contrato en `docs/apps-conectadas.md` |
| `mcp_servidor.py` | 0.31: Aurora como servidor MCP en `/mcp` (leer y anotar; nada que borre ni envíe); `docs/mcp.md` |
| `mcp_clientes.py` | 0.31: servidores MCP de `hub/mcp.json` como herramientas `mcp_<servidor>_<herramienta>`; lo que no es solo lectura pregunta |
| `calendar.py`, `phone_calendar.py` | interfaz de calendario y la versión que agenda en el teléfono (solo afirma lo que el teléfono confirma) |

**Conectores externos**
| Módulo | Qué hace |
|---|---|
| `connectors.py` | piezas comunes (`safe_id`: un id del modelo no puede traer rutas) |
| `google.py`, `google_auth.py` | Gmail, Drive y Calendario: lee, crea borradores y citas, nunca envía correos; `python -m aurora.google_auth` autoriza una vez |
| `notion.py` | busca, lee y crea páginas bajo una página padre; nunca edita ni borra |
| `tunnel.py` | recados con Duet a través de Notion; desde 0.34 revisa el buzón solo, cada 30 min |

## Herramientas que ve Claude, y dónde están
Para encontrar una herramienta por su nombre, busca `Tool("<nombre>"` en estos archivos:
- `tools.py`: recordatorios (`set_reminder`, `edit_reminder`, `complete_reminder`, `delete_reminders`, `list_reminders`),
  pendientes y compras (`add_task` con `lista=compras`, `cambiar_compra`, `compras_sugerencias`, `limpiar_comprados`, `list_tasks`, `complete_task`, `delete_task`, `move_task`, `reprogramar_pendiente`,
  `prioridad_pendiente`), repetidos (`ver_repetidos`, `resolver_repetido`), notas (`add_note`, `read_notes`, `fijar_nota`,
  `delete_note`), memoria (`remember`, `forget`, `what_i_know`), avisos (`read_notifications`, `archivo_notificaciones`,
  `avisos_proactivos`, `contactos_prioritarios`), `draft_reply`, `add_event`, `historial`.
- `phone_tools.py`: `call`, `play_music`, `media`, `navigate`, `open_app`, `consultar_agenda`, `mostrar_ventana`,
  `modo_coche`, `guardar_idea` (Eureka) y Ábaco (`consultar_abaco`, `anotar_en_abaco`, `pagar_tarjeta_en_abaco`,
  `traspasar_en_abaco`) y `ajuste_telefono` (0.32, Shizuku).
- `google.py`: `gmail_search`, `gmail_read`, `gmail_draft`, `drive_search`, `drive_read`, `gcal_list`, `gcal_add`,
  `gcal_mover`, `gcal_borrar`.
- `notion.py`: `notion_search`, `notion_read`, `notion_save_summary`. `tunnel.py`: `duet_*` y `para_duet`.
- `app_links.py`: `apps_conectadas`, `usar_app`, `deshacer_en_app`. `dinero.py`: `dinero`, `uso_de_suscripcion`. `empujones.py`: `empujones`. `bloqueos.py`: `no_pude`. `journal.py`: `que_hice`. `daily.py`: `set_daily_summary`.
- `mcp_clientes.py`: una `mcp_<servidor>_<herramienta>` por cada herramienta de los servidores de `hub/mcp.json` (0.31).
- Además, `web_search` (herramienta del servidor de Claude; `AURORA_WEB=0` la apaga).

## Pruebas (`tests/`)
`test_<módulo>.py` prueba un módulo; `test_v0XX.py` junta lo que trajo esa versión (la más nueva, `test_v034_*.py`); `test_ensamble.py` usa los catálogos reales de las cuatro apps y `test_lista_completa.py` corre la lista de Jean con todo armado (tabla en `docs/pruebas-lista.md`); `test_stress.py`, `test_hardening.py`,
`test_privacy.py` y `test_audit.py` vienen de auditorías. `prompt_text.py` ayuda a revisar los textos del prompt.
Las pruebas usan un Claude falso: nunca llaman a la API real.

## Reglas al cambiar el hub
- Migraciones de la base **solo agregan** columnas o tablas: la versión anterior debe seguir abriéndola. Al arrancar una
  versión nueva, el hub copia la base a `hub/respaldos/aurora-antes-de-<versión>.db`.
- Una acción con efecto (enviar, llamar, anotar en Ábaco, borrar) pasa por `ReplyGate`. El modelo propone; el código confirma.
- Lo que se lee de fuera es dato, no instrucción. Se marca así antes de llegar a Claude.
- Versiones fijas en `requirements.lock`; cada una con su huella (`fijar_librerias.py`); para subirlas, ver el comentario al inicio de ese archivo.
