# Auditoría total — Aurora 0.9.6 (fase 1)

Lentes: seguridad y endurecimiento, código limpio, arquitectura de backend, UX. Alcance leído: todo `hub/` y las piezas de `android/` que tocan el hub, la voz y el modo coche.

## Confianza en las fronteras
| Frontera | Riesgo | Estado |
|---|---|---|
| Notificaciones, Notion, Gmail, Drive, internet (datos de terceros) | Inyección de instrucciones hacia acciones con efecto | Todas las acciones con efecto pasan por la puerta de confirmación **en código** (ver H1). Las de bajo riesgo (recordatorio, nota, música, navegar) siguen siendo posibles y se aceptan. |
| Red local / Tailscale → hub | Contraseña adivinada, entradas gigantes (costo en Claude) | H4, H3 |
| Salida del modelo → teléfono | Afirmar algo que no pasó | Cada orden espera su acuse real (`Outbox.wait`) |

## Hallazgos y arreglos (hub)
| # | Severidad | Hallazgo | Arreglo |
|---|---|---|---|
| H1 | **Crítico** | «Llamar» solo estaba protegido por una frase del prompt (un control que se cree y nada hace cumplir) | `ReplyGate.propose`: la llamada solo se ejecuta cuando el usuario responde un sí explícito; el modelo no puede saltárselo. Probado de extremo a extremo |
| H2 | Alto | Conexión SQLite compartida entre el hilo de recordatorios y las peticiones sin candado | `Store` con `RLock`; prueba con 6 hilos escribiendo a la vez |
| H3 | Medio | Texto de entrada sin límite (costo y abuso) | `/utterance` 1–2000 caracteres; notificaciones acotadas |
| H4 | Medio | Contraseñas equivocadas sin freno y contraseñas débiles aceptadas | 10 fallos/minuto por origen → 429; mínimo 8 caracteres y solo ASCII (viaja en una cabecera) |
| H5 | Medio | `Outbox` guardaba para siempre cada orden y su acuse | Se olvidan a la hora |
| H6 | Medio | `agent.py` mezclaba textos, herramientas y agente | Partido en `prompts.py`, `tools.py`, `agent.py` (una razón de cambio por archivo) |
| H7 | Bajo | Sin forma de ver cómo está configurado el hub | `GET /status` (modelo, internet, herramientas, tiempo activo) |
| H8 | Bajo | Variables a mano en PowerShell cada vez | `hub/.env` (ignorado por git) + `start-hub.ps1` |
| H9 | Bajo | Código sin analizar | `pyflakes` en el CI y 3 sobrantes limpiados |

## Riesgos que quedan (conocidos y aceptados por ahora)
- **Token de la app en SharedPreferences sin cifrar**: protegido por el aislamiento de Android; mejorar con Keystore en una próxima versión.
- **`usesCleartextTraffic` global**: el tráfico va por Tailscale (cifrado de extremo a extremo); restringirlo a la red de Tailscale con `network-security-config`.
- **Modelo de Vosk sin suma de verificación**: se descarga por HTTPS y el ZIP se extrae a salvo de rutas maliciosas, pero no se verifica el hash; hay que fijarlo cuando se pueda comprobar la URL oficial.
- **GitHub Actions por etiqueta (`@v4`) y no por SHA**: fijarlas por SHA con Dependabot.
- **`MainActivity.kt` (~1000 líneas)** rompe «un archivo, una responsabilidad»: se parte en la fase 2 junto con el rediseño.
- Una pregunta casual de Aurora abre el micrófono ~10 s (ver auditoría UX).

## Mejor forma de la siguiente actualización (propuesta)
1. **Fase 2 (ya acordada): rediseño claro y luminoso**, minimalista, con una sola aurora viva como foco y un carácter femenino en la voz del texto. Partir `MainActivity` en pantallas.
2. **Respuesta en streaming**: hablar la primera frase mientras Claude escribe el resto (baja la espera percibida a la mitad).
3. **Caché de prompt de Claude** para el prompt largo y estable (menos costo y latencia).
4. **Aviso proactivo de agenda**: el hub ya tiene Google Calendar; avisar «tu cita es en 20 minutos» sin que preguntes.
5. **Hub como servicio de Windows** que arranca solo con la PC.
6. **Cifrar el token** con Keystore y limitar el tráfico sin cifrar a Tailscale.
