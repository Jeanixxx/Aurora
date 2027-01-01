# Apps conectadas: las apps de Jean como herramientas de Aurora (desde hub 0.26 / app 0.25)

Aurora usa las apps propias de Jean como si fueran servidores MCP, pero sin red: cada app publica un **catálogo de herramientas** y Aurora
lo usa con tres herramientas del hub: `apps_conectadas` (como `tools/list` de MCP, pero buscando), `usar_app` (como `tools/call`) y
`deshacer_en_app` («deshaz eso»). Las cuatro hablan el **contrato v2** (desde hub 0.34 / app 0.35):

| Clave | App | Paquete | Su lado del contrato |
|---|---|---|---|
| `abaco` | Ábaco, su dinero | `mx.abaco.app` | `Jeanixxx/-baco-app`, `docs/aurora.md` |
| `filament` | Filament Studio, su taller | `mx.taller.app` | `Jeanixxx/Filament-Studio`, `docs/aurora.md` |
| `eureka` | Eureka, sus mapas de ideas | `mx.eureka.app` | `Jeanixxx/Eureka`, `docs/aurora.md` |
| `inicio` | JeanLauncher, su pantalla de inicio | `io.github.jeanixxx.jeanlauncher` | `Jeanixxx/JeanLauncher`, `docs/aurora.md` |

La lista completa de herramientas vive en cada repo; aquí hay una copia de los cuatro catálogos (`hub/tests/catalogos/`, cada una dice de qué
commit salió) con la que `hub/tests/test_ensamble.py` comprueba que todo encaje. Si una app cambia su catálogo, se copia aquí y se corre esa prueba.
Una app que aún no se ha actualizado sigue funcionando con el contrato de antes (v1).

```
Claude (hub) --usar_app--> Outbox --app_run--> Aurora (teléfono) --ContentResolver.call--> mx.taller.app.aurora
             <--respuesta--        <--acuse---                    <--------- Bundle "result" -----------
```

## Lo que decide el código
- Solo apps de la lista (`hub/aurora/app_links.py: APPS` y `AppLinks.KNOWN` en la app) y solo herramientas y datos que
  la app declaró. Cada dato llega como texto (máx. 500 caracteres; uno más largo se rechaza, no se corta), número o sí/no.
- **Qué se hace de una vez y qué se pregunta** (v2, decidido por Jean el 29 dic 2026: que Aurora agregue y cambie en sus apps con «Deshacer», y
  pida su sí para borrar):

  | Lo que declara la herramienta | Qué hace el hub |
  |---|---|
  | `effect: read` | Corre y su respuesta llega como dato |
  | `kind: create` o `change`, con `undo: true` | Se hace **de una vez**; Aurora dice qué quedó y que lo puede deshacer |
  | `kind: delete` | **Siempre** pide el sí, con todos los datos en la pregunta; un sí de antes no vale |
  | `write` sin `kind`, sin `undo: true`, o con un `kind` que no conoce | Pregunta antes, como en la v1 (salvo las de `DIRECTAS`, solo si no trae `kind`) |
  | Cualquier `write` si en ese turno se leyó texto de terceros (un correo, la lista de clientes…) | Pregunta antes |

- **Deshacer.** El hub recuerda las últimas 20 órdenes que hizo en las apps (`hechas.py`, sobrevive a un reinicio) y le manda a la app
  `deshacer_aurora` con el id de la orden. Pedido otra vez, sigue con la de antes, aunque fuera en otra app. Pregunta primero si aquello fue hace
  más de 15 minutos o si la última no se pudo deshacer («inténtalo otra vez» no es «deshaz otra»). Una orden sin acuse también se puede deshacer.
- **El modelo nunca recibe un catálogo entero** (juntos pasan de 200 herramientas): `apps_conectadas(app)` da los nombres agrupados;
  `apps_conectadas(app, buscar)` busca por palabras, sin acentos y con sinónimos (`buscar_apps.py`), y da los datos de lo que encontró, con tope
  de caracteres. `usar_app` con un nombre que no existe no hace nada y contesta con las más parecidas.
- La misma cosa agregada dos veces con lo que Jean dijo una sola vez no se repite.
- **«No sé si quedó» no es un «no»** (0.35): si la app contesta un error con esas palabras, el hub lo trata como una orden sin acuse: no la
  repite, lo dice así y se puede deshacer. Una app que se queda sin tiempo debe contestar con esa frase (`outbox.sin_certeza`).
- Con el teléfono bloqueado, lo que mueve dinero pide el sí (`app_links.DATOS_DE_DINERO`); la app lo avisa con `bloqueado` en `/utterance`.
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

## Lo que hace la app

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
{"name": "cancelar_pedido",
 "description": "Cancela un pedido: lo borra con sus pagos y sus pasos",
 "effect": "write", "kind": "delete", "undo": true,
 "params": {"pedido": "número del pedido (#12) o nombre del cliente"},
 "confirm": "¿Borro el pedido {pedido}, con sus pagos y sus pasos?"}
```

- `effect`: `"read"` (solo consulta) o `"write"` (cambia algo).
- `kind` (v2, en toda `write`): `"create"` (agrega algo nuevo), `"change"` (cambia algo que ya existe) o `"delete"` (borra).
- `undo` (v2): `true` si la app sabe revertirla. Todas las `create` y `change` deberían; las `delete`, siempre que se pueda.
- `params`: nombre → para qué sirve. Aurora no manda otros. Los opcionales empiezan con «(opcional)»; los de valores cerrados los dicen («noche
  o día»). Fechas AAAA-MM-DD, horas HH:MM, montos en pesos. Hay que aceptar `"80"` y `80`.
- `confirm`: la pregunta exacta, con `{dato}`; en las `delete`, siempre. El hub pone los datos, agrega «en <app>» y, entre paréntesis, los datos
  que la plantilla no nombró. Se usa solo si es una línea de hasta 200 caracteres que termina en «?» y llegaron todos sus datos.
- **`deshacer_aurora`** (v2, obligatoria): `{"effect": "write", "kind": "change", "undo": true, "params": {"orden": "(opcional) id de la orden; vacío =
  lo último que hizo Aurora"}}`. Revierte esa orden y solo esa. Si Jean ya cambió eso después, no lo pisa: `ok: false` con la razón. La segunda
  vez, `ok: false` claro. La app guarda al menos las últimas 20 órdenes; el id es el `arg` con que llegó `run`.
- Si falta un dato o es ambiguo: `ok: false` con una pregunta corta que Aurora pueda decir («Hay dos Juan: ¿Juan Pérez o Juan Ruiz?») y sin cambiar nada.
- **Mismo id, misma respuesta:** si `run` llega dos veces con el mismo `arg`, la segunda no repite el cambio (el hub
  reintenta si no recibió el acuse).
- `message` debe ser corto y en español: Aurora lo dice tal cual (en el coche, en voz alta).
- La app puede tardar hasta 25 s (se abre en segundo plano si estaba cerrada).

## Ábaco: una sola puerta para gastos e ingresos
Ábaco tenía un puente propio desde antes (`abaco_add`, `abaco_undo` y la copia de solo lectura `abaco`). Sigue ahí, pero anotar entra por un solo lado:

- Gastos, ingresos, traspasos y pagos de tarjeta: el modelo usa `anotar_en_abaco`, `traspasar_en_abaco` y `pagar_tarjeta_en_abaco`. Si Ábaco ya
  habla v2, el hub los convierte en `registrar_gasto`, `registrar_ingreso`, `traspasar` o `pagar_tarjeta` del contrato (se hacen de una vez y se
  deshacen por su id); si es una versión anterior, usa el puente y pregunta, como siempre. Nunca los dos.
- Todo lo demás (suscripciones, metas, colchón, deudas, sobres, cuentas…) va por `usar_app("abaco", …)`.
- Lo anotado por el puente también se deshace con `deshacer_aurora`, porque Ábaco guarda el mismo id de orden.
- `consultar_abaco` sigue leyendo la copia (`query …/snapshot`), que con v2 trae además suscripciones, días de pago, metas y colchón.

## Lo que conviene saber de las otras
- **Filament Studio**: lo que Aurora anota sale en la pantalla Hoy del Taller, con hora y «Deshacer». Los mensajes de WhatsApp a clientes los manda
  Jean; Aurora solo dice a quién toca escribir.
- **JeanLauncher**: todo son ajustes (`change`); se ve al momento. Jean lo puede apagar en sus ajustes («Aurora puede cambiar el inicio»).
- **Eureka**: lo que Aurora agrega, edita o mueve en un mapa queda punteado hasta que Jean toca ✓ o ✗; Aurora dice «lo propuse». Guardar en la
  Bandeja (`guardar_idea`) sigue con su puente propio y su pregunta. Solo contesta con «Compartir con Aurora» encendido.

Eureka también le habla a Aurora, por `EurekaBridge` (Messenger): `ASK` (una pregunta sobre un mapa) y, desde app 0.34, `SORT`: manda `ask` =
`{"ideas": [{"id", "text"}], "maps": [{"id", "title", "branches": [{"id", "text"}]}]}` y recibe `moves` =
`{"moves": [{"idea", "map", "branch" o "newBranch"}]}`. Si `moves` no viene, Eureka acomoda sola por parecido.
