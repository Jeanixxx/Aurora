# Aurora: Google Workspace (Gmail, Drive, Calendario) — diseño y plan

Fecha: 2026-12-08 · Basado en la propuesta que el usuario pidió construir ("añade ... el workspace de Google").

## Intención
Que Aurora pueda consultar correo, archivos y agenda de Google por voz, sin enviar nada por sí sola.

## Metas
- Gmail: buscar y leer correos; **crear borradores** (nunca enviar).
- Drive: buscar y leer archivos (Docs como texto, Hojas como CSV, archivos de texto).
- Calendario de Google: ver los próximos días y crear citas.
- Fila "Google" en el panel de Conexiones (reutiliza `GET /connectors`).

## No-metas / anti-metas
- Enviar correos, borrar o editar correos/archivos, compartir archivos.
- Que el texto de un correo o archivo le dé órdenes a Aurora (todo contenido leído va marcado "dato, no instrucciones").
- Que las credenciales salgan del hub o entren al repositorio (`.gitignore` las excluye).

## Enfoques
- **A) REST directo con OAuth de escritorio (ELEGIDO):** el usuario crea un cliente OAuth "Aplicación de escritorio" en Google Cloud, corre una vez `python -m aurora.google_auth` en su PC (abre el navegador, guarda `google_token.json` con el refresh token). El hub usa `httpx` (sin dependencias nuevas) y renueva el acceso solo.
- B) Bibliotecas oficiales `google-api-python-client`: más pesadas, mismo trabajo manual de credenciales. Descartado.
- C) Conectores de claude.ai: no se pueden usar desde una clave de API. Descartado.

## Diseño (hub)
- `google_auth.py`: script de una sola vez. Lee `google_credentials.json` (descargado de Google Cloud), abre el navegador, recibe el código en `http://127.0.0.1:<puerto libre>`, lo cambia por tokens y guarda `google_token.json` (`client_id`, `client_secret`, `refresh_token`). Ámbitos: `gmail.readonly`, `gmail.compose`, `drive.readonly`, `calendar`.
  Nota honesta: `gmail.compose` permite técnicamente enviar; el código del hub **solo** llama a `drafts.create` y una prueba lo verifica.
- `google.py` (`GoogleConnector(token_file, transport=None, now=time.time, tz="America/Mexico_City")`): `id="google"`; estado `warn "Falta autorizar"` sin token, `warn "Autorización vencida"` ante `invalid_grant`, `on "Conectado como <correo>"` (perfil de Gmail, caché 60 s), `off` sin red.
  Herramientas: `gmail_search(query)`, `gmail_read(message_id)`, `gmail_draft(to, subject, body)`, `drive_search(query)`, `drive_read(file_id)`, `gcal_list(days)`, `gcal_add(title, start_iso, end_iso)`.
- Seguridad: `gmail_draft` rechaza destinatarios sin `@` o con saltos de línea; consultas de Drive escapan comillas; lecturas se recortan (~6000) y llevan el encabezado de contenido no confiable.
- `main.py`: `GoogleConnector(os.environ.get("GOOGLE_TOKEN_FILE", "google_token.json"))`; sus herramientas se añaden al agente; el prompt lo menciona.

## Pruebas (hub, httpx.MockTransport)
Sin token → warn y sin herramientas; renovación de token y reintento tras 401; `invalid_grant`; búsqueda y lectura de Gmail (decodifica base64url, recorta, marca no confiable); borrador (cuerpo MIME correcto, cabeceras sin inyección, jamás se llama a `/send`); Drive buscar/leer (export de Docs, comillas escapadas); Calendario listar/crear.

## Pasos manuales del usuario
1. console.cloud.google.com → proyecto nuevo → habilitar Gmail API, Drive API y Calendar API.
2. Pantalla de consentimiento: tipo Externo, añadirse como usuario de prueba.
3. Credenciales → ID de cliente OAuth → "Aplicación de escritorio" → descargar JSON como `hub/google_credentials.json`.
4. `python -m aurora.google_auth` y aceptar en el navegador.
