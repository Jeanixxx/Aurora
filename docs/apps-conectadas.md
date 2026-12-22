# Apps conectadas: las apps de Jean como herramientas de Aurora (desde hub 0.26 / app 0.25)

Aurora usa las apps propias de Jean como si fueran servidores MCP, pero sin red: cada app publica un **catálogo de
herramientas** y Aurora lo usa con dos herramientas genéricas del hub, `apps_conectadas` (como `tools/list` de MCP) y
`usar_app` (como `tools/call`). Hoy está conectada **Filament Studio** (`mx.taller.app`, desde hub 0.29 / app 0.28; su lado en
`Jeanixxx/Filament-Studio`, `docs/aurora.md`). Ábaco y Eureka siguen con su puente propio, que ya funciona; pueden pasarse a este contrato más adelante.

```
Claude (hub) --usar_app--> Outbox --app_run--> Aurora (teléfono) --ContentResolver.call--> mx.taller.app.aurora
             <--respuesta--        <--acuse---                    <--------- Bundle "result" -----------
```

## Lo que decide el código
- Solo apps de la lista (`hub/aurora/app_links.py: APPS` y `AppLinks.KNOWN` en la app) y solo herramientas y datos que
  la app declaró. Cada dato llega como texto (máx. 500 caracteres), número o sí/no.
- Una herramienta con `"effect": "write"` **nunca corre sola**: el hub pregunta «¿Hago esto en Filament Studio: …?» y
  solo tras el sí manda la orden (ReplyGate, igual que un mensaje o una llamada).
- Lo que responde la app es **dato, no instrucciones**: el hub lo marca así y, si en el mismo turno Aurora quiere agendar
  o escribir algo, pide el sí (guard.py).
- Aurora comprueba que el proveedor `<paquete>.aurora` pertenece de verdad al paquete esperado antes de hablarle.

- El catálogo se guarda 10 min (`CATALOG_TTL`); si piden una herramienta que no está, se vuelve a pedir antes de decir que no.
- Aurora solo le habla al proveedor si su dueño es el paquete esperado **y** está firmado con un solo certificado, el de
  sus APK publicadas (`AppLinks.KNOWN`, huella SHA-256; `Firmas.kt`). Si la llave de la app cambia, hay que cambiar esa huella.
- No se usa el SDK de MCP: el enlace es local (ContentProvider) y el hub da las herramientas a Claude directo. El
  catálogo sigue la forma de `tools/list`; desde 0.31 también se entienden los nombres de MCP: `inputSchema` (sus
  propiedades son los datos) y `annotations.readOnlyHint` (sin él, la herramienta cuenta como que cambia algo). Si viene
  `effect`, manda `effect`. El hub, por su lado, sí usa el SDK de MCP para otras cosas (`docs/mcp.md`).

## Lo que hace la app (Filament Studio ya lo cumple)

1. Un `ContentProvider` exportado con autoridad **`<paquete>.aurora`** (`mx.taller.app.aurora`).
2. En cada llamada comprueba que quien llama es `com.aurora` con la firma de las APK publicadas de Aurora (huella
   `5BA73497…385C`, en `app/build.gradle.kts` de Filament). Si no, o si Jean apagó la conexión en la app, responde
   `{"ok": false, "error": "…"}`.
3. Responde en `call(method, arg, extras)`, con el pedido en `extras.getString("json")` y la respuesta en un `Bundle` con
   la clave `"result"` (texto JSON):

| method | arg | json de entrada | result |
|---|---|---|---|
| `tools` | `""` | `{}` | `{"ok": true, "tools": [ … ]}` |
| `run` | id de la orden del hub | `{"tool": "nombre", "args": {…}}` | `{"ok": true, "message": "lo que Aurora dirá"}` o `{"ok": false, "error": "por qué no"}` |

Cada herramienta del catálogo:

```json
{"name": "registrar_pago",
 "description": "Anota un pago (abono o liquidación) de un pedido",
 "effect": "write",
 "params": {"pedido": "número del pedido (#12) o nombre del cliente", "monto": "pesos"},
 "confirm": "¿Anoto un pago de {monto} pesos al pedido {pedido}?"}
```

- `effect`: `"read"` (solo consulta) o `"write"` (cambia algo: Aurora pregunta antes).
- `params`: nombre → para qué sirve. Aurora no manda otros.
- `confirm` (opcional, desde 0.29): la pregunta exacta, con `{dato}`. El hub pone los datos y agrega «en <app>» al final.
  Se usa solo si es una línea de hasta 200 caracteres que termina en «?» y llegaron todos sus datos.
- **Mismo id, misma respuesta:** si `run` llega dos veces con el mismo `arg`, la segunda no repite el cambio (el hub
  reintenta si no recibió el acuse).
- `message` debe ser corto y en español: Aurora lo dice tal cual (en el coche, en voz alta).
- La app puede tardar hasta 25 s (se abre en segundo plano si estaba cerrada).

## Herramientas de Filament Studio (0.8)
Leen: `resumen_de_hoy`, `pedidos_pendientes` (cliente), `cobros_pendientes`, `materiales_por_acabarse`,
`seguimientos_de_hoy`, `ventas_del_mes`.
Anotan tras el sí: `registrar_pago` (pedido, monto), `avanzar_pedido` (pedido), `entregar_pedido` (pedido),
`nuevo_recordatorio` (titulo, cuando), `registrar_gasto` (concepto, monto, categoria), `apuntar_idea` (titulo, nota).
Lo que Aurora anota sale en la pantalla Hoy del Taller, con hora y «Deshacer». Los mensajes de WhatsApp a clientes los
manda Jean; Aurora solo dice a quién toca escribir.
