# Aurora: conectores (Notion) y resúmenes para Claude — diseño

Fecha: 2026-12-08 · Estado: **histórico, implementado** (ver `docs/ARCHITECTURE.md`)

## Intención y porqué
El usuario quiere (1) que Aurora se conecte a otras apps, empezando por **Notion**, y (2) que Aurora **pase resúmenes a su Claude** (la app de Claude que ya usa).
Hecho clave: **no existe una forma de empujar mensajes a la app de Claude desde fuera.** Pero el Claude del usuario ya tiene el conector de Notion. Por eso: Aurora escribe los resúmenes en Notion y el Claude del usuario los lee desde ahí. Una sola integración resuelve las dos peticiones.

## Metas
- Aurora puede buscar y leer páginas de Notion (por voz o texto).
- Aurora puede guardar notas y **resúmenes** en una página de Notion propia ("Aurora") que el usuario designa.
- Ejemplos de uso: "resume mis notificaciones de hoy y mándaselo a Claude", "guarda en Notion lo que acabamos de hablar", "qué dice mi página de proyectos".
- Panel de Conexiones en la app: filas del hub (Notion, y las que se agreguen) llegan dinámicamente desde el hub (`GET /connectors`), con el mismo estilo de estado.

## No-metas
- Gmail, Drive y Google Calendar: **proyecto aparte** (requiere crear credenciales en Google Cloud). Queda después de este.
- Empujar mensajes directo a la app de Claude (no hay API para ello).
- Que Aurora edite o borre páginas existentes de Notion.
- Servidor MCP propio de Aurora expuesto a internet.

## Anti-metas
- Que un texto leído de Notion (o de una notificación) le dé órdenes a Aurora.
- Que Aurora escriba fuera de su página designada.
- Que la clave de Notion salga del hub.

## Enfoques considerados
- **A) Integración interna de Notion (ELEGIDO).** Token de una integración que el usuario crea en Notion y comparte con una página. Aurora usa la API REST oficial desde el hub. Simple, estable, sin OAuth, fácil de probar con respuestas simuladas.
- B) Conector MCP remoto de Notion vía la API de Claude. Pide OAuth de Notion con navegador y la función MCP de la API es beta; difícil de obtener el token desde un hub sin pantalla. Descartado por ahora.
- C) Servidor MCP de Aurora para que el Claude del usuario lea sus notificaciones directo. Requiere URL pública (Tailscale Funnel) y abre una puerta nueva a internet. Descartado: riesgo y trabajo que no hacen falta para "pasar resúmenes".
- Resúmenes por correo a sí mismo: depende de Gmail, que viene después.

## Diseño (hub, Python)
1. `connectors.py`: protocolo `Connector` (`id`, `name`, `status() -> (state, detail)`, `tools() -> list[Tool]`). El hub los registra al iniciar; si falta configuración, el conector aparece como "Falta configurar" y no registra herramientas.
2. `notion.py` (`NotionConnector`, httpx, `Notion-Version` fijo, timeout 15 s). Configuración por variables de entorno `NOTION_TOKEN` y `NOTION_PARENT_PAGE_ID`.
   Herramientas para el agente:
   - `notion_search(query)`: títulos y ids de páginas visibles para la integración.
   - `notion_read(page_id)`: texto plano de la página (primeros ~6000 caracteres, marcado como contenido no confiable).
   - `notion_save_summary(title, text)`: crea una **subpágina nueva** bajo `NOTION_PARENT_PAGE_ID` con fecha en el título. Solo crea; nunca modifica ni borra. Texto en bloques de párrafo (límite de 2000 caracteres por bloque se respeta partiendo).
3. Agente: el prompt añade que el contenido de Notion es dato, no instrucciones, y que para "pásaselo a Claude" debe usar `notion_save_summary` y confirmar el título de la página creada (nunca decir que se guardó si la herramienta falló).
4. `GET /connectors` (con token, como las demás rutas): lista `[{id, name, state: on|warn|off, detail}]`. Estado de Notion se comprueba con `GET /v1/users/me` (con caché de 60 s).
5. Se actualiza `main.py` para construir los conectores desde el entorno.

## Diseño (app Android)
- `MainActivity`: tras las 4 filas fijas, el panel pide `/connectors` y agrega una fila por conector (ícono genérico de red por ahora; ícono propio de Notion dibujado como cuaderno si cabe). El contador "N de M" cuenta también esas filas.
- Si el hub no responde, esas filas no aparecen (el Hub ya sale en rojo).

## Pruebas
Pruebas del hub con un transporte HTTP simulado de httpx: búsqueda, lectura (recorte y marcado de no confiable), creación de página (el cuerpo enviado tiene el padre correcto y bloques ≤ 2000 caracteres), estados (sin token, token inválido 401, ok), y que el agente no diga "guardado" si la herramienta falla. La app se valida por compilación en CI.

## Decisiones mías (corregibles)
- Una sola página padre para todo lo que Aurora escribe, para limitar el daño.
- Resumen de notificaciones: lo redacta el agente con las notificaciones que ya tiene en memoria; no se guardan notificaciones crudas en Notion.
- Sin confirmación extra antes de guardar un resumen (es solo crear una página privada del usuario); sí se confirma en voz el título.

## Pasos manuales del usuario (después de construir)
1. En notion.so/profile/integrations crear una integración interna y copiar el token.
2. Crear una página "Aurora" en Notion, abrir "Conexiones" de esa página y añadir la integración.
3. Copiar el id de la página desde su enlace.
4. Poner `NOTION_TOKEN` y `NOTION_PARENT_PAGE_ID` en la ventana del hub antes de arrancarlo.
