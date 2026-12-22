# El timbre: ntfy para que las órdenes lleguen aunque el teléfono duerma (hub 0.31, app 0.30)

Hasta la 0.29, el teléfono recibía las órdenes del hub (enviar, llamar, decir un recordatorio) por una espera abierta
que mantiene el lector de notificaciones (`GET /commands?wait=20`). Si Android duerme a Aurora para ahorrar batería, la
orden espera hasta que despierte.

Con ntfy, el hub toca un timbre: un aviso corto («hay algo para ti»), **sin nada de la orden**. La app ntfy del teléfono
lo recibe y despierta a Aurora, que pide la orden por el camino de siempre. Si el teléfono ya estaba esperando y se llevó
la orden en menos de 1.5 s, el timbre no suena.

```
hub: orden nueva → nadie la recogió en 1.5 s → POST a la dirección del timbre (texto «aurora»)
ntfy (servidor) → app ntfy (teléfono) → Aurora (TimbreService) → GET /commands?wait=0 → hace la orden → POST /results
```

## Qué hace Jean (una vez)
1. Instala **ntfy** en el Motorola (Google Play o F-Droid; es gratis y de código abierto).
2. En Aurora, abre el panel de conexiones y toca **«Avisos al instante (ntfy)»**. Si ntfy no está, la fila abre su página
   en la tienda; si ya está, Aurora le pide la dirección y se la manda al hub sola.
3. En ntfy, si Android pregunta, deja que ntfy funcione sin restricción de batería (es el que se queda despierto).
4. La fila queda en verde: «Con ntfy: las órdenes llegan aunque el teléfono duerma».

Por omisión ntfy usa su servidor público (`ntfy.sh`), con un tema al azar que nadie más conoce, y solo pasa el texto
«aurora». Si algún día prefieres tu propio servidor ntfy en la PC, cámbialo en los ajustes de la app ntfy; el hub acepta
`http` solo dentro de tu red o Tailscale.

## Piezas
- Hub: `timbre.py` (guarda la dirección, decide si tocar, nunca manda contenido), rutas `POST/GET/DELETE /push`,
  `Outbox.on_push`.
- App: `Timbre.kt` (elige ntfy, pide la dirección, la manda al hub), `TimbreService` (despierta y pide las órdenes),
  `TimbreElige.kt` (lógica sin Android), `Ordenes.kt` (lo que hace cada orden, venga por la espera abierta o por el
  timbre, con un solo acuse para no hacer nada dos veces). Librería `org.unifiedpush.android:connector:3.0.10`.
- Sin ntfy instalado, todo sigue como antes.
