# MCP en Aurora (desde hub 0.31)

MCP (Model Context Protocol) es como un enchufe USB-C para la IA: una forma estándar de que un asistente use las
herramientas de otro programa. Aurora lo usa de dos formas, con el SDK oficial de Python (`mcp` 2.4.0, MIT).

## 1. Aurora como servidor: otra IA tuya usa tu agenda
El hub ofrece en `/mcp` (Streamable HTTP, dentro de tu red y Tailscale) seis herramientas, y nada más:

| Herramienta | Qué hace |
|---|---|
| `pendientes` | lista los pendientes; con `lista="compras"`, la lista de compras por pasillo |
| `recordatorios` | lista los recordatorios que vienen y los vencidos |
| `notas` | lee tus notas (`buscar` filtra) |
| `anotar_pendiente` | agrega un pendiente o una compra |
| `poner_recordatorio` | pone un recordatorio (`cuando` = AAAA-MM-DDTHH:MM, hora de México) |
| `anotar_nota` | guarda una nota |

- Entra con la **misma contraseña del hub**, en la cabecera `Authorization: Bearer <AURORA_TOKEN>`, y solo desde tu red
  o Tailscale (como todo el hub). Mejor con una clave aparte: pon `AURORA_MCP_TOKEN` en `hub/.env` y dale esa a la otra
  IA; solo abre `/mcp`, así que no sirve para hablarle a Aurora ni para contestar un «sí» (0.35).
- No hay herramientas para borrar, enviar, llamar ni tocar dinero. Si algo pediría tu sí (por ejemplo, ya hay algo
  parecido apuntado), **no se hace**: la otra IA recibe «No lo hice: esto necesita el sí de Jean…». Nunca deja una
  pregunta esperando en la voz de Aurora.
- Lo que anota queda en el historial de cada cosa como «desde otra IA (MCP)».
- `AURORA_MCP=0` en `hub/.env` lo apaga.

**Conectar Claude Code** (en la PC o en cualquier equipo con Tailscale):
```
claude mcp add --transport http aurora http://desktop-kjg0e0q:8765/mcp --header "Authorization: Bearer TU_CONTRASEÑA"
```
Claude Desktop y otros clientes que acepten un servidor por HTTP con cabeceras sirven igual. Los conectores de claude.ai
en la web no: piden una dirección pública con https y otra forma de entrar, y el hub a propósito no se abre a internet.

## 2. Aurora como cliente: usar servidores MCP ya hechos
En lugar de escribir un conector a mano, pon los servidores en `hub/mcp.json` (no se sube a git; copia
`hub/mcp.json.ejemplo`). Al arrancar, el hub le pide a cada uno su lista y se la da a Claude como
`mcp_<servidor>_<herramienta>`.

```json
{"servidores": {
  "archivos": {"command": "npx", "args": ["-y", "@modelcontextprotocol/server-filesystem", "C:/Users/Jean/Documents/Aurora"]},
  "algo": {"url": "https://ejemplo.com/mcp", "token_env": "ALGO_TOKEN"}
}}
```
- `command` + `args` (+ `env`): un programa que habla MCP por stdio. `url`: un servidor por HTTP; `https`, o `http`
  solo dentro de tu red o Tailscale. `token_env`: el nombre de una variable de `hub/.env` con su token (el token no va
  en `mcp.json`). También se acepta `headers`.
- Lo que el servidor marca como de solo lectura (`readOnlyHint`) corre directo. **Todo lo demás pregunta antes**
  («¿Uso «crear_archivo» de archivos (…)?»), como un mensaje.
- Lo que responde es dato de terceros, nunca órdenes: tras leerlo, agendar o escribir también pide el sí (`guard.py`).
- Un servidor que no responde al arrancar se salta (queda escrito en `hub.log`); el hub arranca igual.
- `AURORA_MCP_FILE` cambia la ruta del archivo.

## 3. Las apps del teléfono (Ábaco, Eureka, Filament Studio)
Siguen hablando con Aurora por su `ContentProvider` dentro del teléfono (`docs/apps-conectadas.md`): entre apps del mismo
teléfono es más simple y más seguro que una red. Desde 0.31 el catálogo de una app también se entiende con los nombres
de MCP (`inputSchema`, `annotations.readOnlyHint`), así una app puede publicar lo mismo que publicaría un servidor MCP.
El contrato de siempre (`effect`, `params`) sigue igual y manda si viene. Ábaco y Eureka no cambiaron.
