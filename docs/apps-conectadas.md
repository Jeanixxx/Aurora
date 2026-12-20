# Apps conectadas: las apps de Jean como herramientas de Aurora (desde hub 0.26 / app 0.25)

Aurora usa las apps propias de Jean como si fueran servidores MCP, pero sin red: cada app publica un **catálogo de
herramientas** y Aurora lo usa con dos herramientas genéricas del hub, `apps_conectadas` (como `tools/list` de MCP) y
`usar_app` (como `tools/call`). Hoy está preparada **Filament Studio** (`mx.taller.app`). Ábaco y Eureka siguen con su
puente propio, que ya funciona; pueden pasarse a este contrato más adelante.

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

## Lo que tiene que hacer la app (pendiente en Filament Studio)

1. Un `ContentProvider` exportado con autoridad **`mx.taller.app.aurora`** (paquete + `.aurora`).
2. En cada llamada, comprobar que quien llama es Aurora: `callingPackage == "com.aurora"` y que su certificado de firma
   coincide con el que se guardó la primera vez que Jean activó la conexión en Filament (así lo hace Ábaco). Si no, responder
   `{"ok": false, "error": "…"}`.
3. Responder en `call(method, arg, extras)`, con el pedido en `extras.getString("json")` y la respuesta en un `Bundle` con
   la clave `"result"` (texto JSON):

| method | arg | json de entrada | result |
|---|---|---|---|
| `tools` | `""` | `{}` | `{"ok": true, "tools": [ … ]}` |
| `run` | id de la orden del hub | `{"tool": "nombre", "args": {…}}` | `{"ok": true, "message": "lo que Aurora dirá"}` o `{"ok": false, "error": "por qué no"}` |

Cada herramienta del catálogo:

```json
{"name": "pedidos_pendientes",
 "description": "Pedidos sin entregar, con fecha y saldo",
 "effect": "read",
 "params": {"cliente": "nombre del cliente (opcional)"}}
```

- `effect`: `"read"` (solo consulta) o `"write"` (cambia algo: Aurora pregunta antes).
- `params`: nombre → para qué sirve. Aurora no manda otros.
- **Mismo id, misma respuesta:** si `run` llega dos veces con el mismo `arg`, la segunda no repite el cambio (el hub
  reintenta si no recibió el acuse).
- `message` debe ser corto y en español: Aurora lo dice tal cual (en el coche, en voz alta).
- La app puede tardar hasta 25 s (se abre en segundo plano si estaba cerrada).

## Herramientas que tendría sentido empezar a ofrecer desde Filament Studio
Solo como idea, sacada de sus tablas actuales (Pedido, Pago, Gasto, Prospecto, Material, Recordatorio):
`pedidos_pendientes` (read), `cobros_pendientes` (read), `materiales_por_acabarse` (read), `seguimientos_de_hoy` (read),
`registrar_pago` (write), `marcar_pedido_entregado` (write).
