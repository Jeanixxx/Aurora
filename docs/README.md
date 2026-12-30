# Documentación de Aurora: qué leer y en qué orden

Como el índice de un libro: primero lo que es verdad hoy, después lo que explica por qué, al final los borradores viejos.

## Vigente (describe Aurora como es hoy)
| Archivo | Para qué |
|---|---|
| `../AGENTS.md` | punto de entrada para una IA: reglas, comandos y mapa corto |
| `ARCHITECTURE.md` | cómo se hablan hub y app, todas las rutas HTTP, variables, reglas que atraviesan todo |
| `../hub/README.md` | qué hace cada módulo del hub y dónde está cada herramienta de Claude |
| `../android/README.md` | qué hace cada archivo de la app, cómo compilar y probar |
| `FLUJO.md` | ramas, versiones, respaldos, pruebas y cómo subir a `main` |
| `DECISIONES.md` | lo que Jean ya decidió (la esfera, Ábaco, sus apps, cómo borrar…) |
| `capturas.md` | ver la interfaz sin teléfono (rama `capturas`) |
| `timbre.md` | el timbre de ntfy: que las órdenes lleguen aunque Android duerma a Aurora (0.31) |
| `modelo-local.md` | Aurora sin Claude: reglas y el modelo local de llama.cpp (0.32) |
| `shizuku.md` | cambiar ajustes del teléfono con Shizuku: qué puede y cómo se enciende (0.32) |
| `pin.md` | desbloquear con sus audífonos, hacer lo pedido y volver a bloquear: qué hace, riesgos y cómo probarlo (app 0.35) |
| `mcp.md` | Aurora como servidor MCP (para otra IA tuya) y como cliente de servidores MCP (0.31) |
| `apps-conectadas.md` | contrato de las apps de Jean como herramientas al estilo MCP (Filament Studio, desde 0.29; JeanLauncher, desde 0.32.2) |
| `reviews/2026-12-14-adversarial/eureka-contrato.md` | contrato entre Eureka y Aurora (captura de ideas y conversación) |

## Historia (explica por qué)
- `HISTORIAL.md`: qué trajo cada versión, de la 0.9.4 a la de hoy.
- `superpowers/specs/`: diseños por tema, con fecha. Los últimos que siguen vigentes en lo esencial:
  `2026-12-19-agenda-nueva-design.md` (agenda), `2026-12-16-tunel-duet.md` (Duet), `2026-12-11-recordatorios-pendientes-design.md`.
- `superpowers/audits/` y `reviews/`: auditorías y revisión adversarial con sus hallazgos y arreglos.
- Desde la 0.24, varias auditorías y planes se escribieron como Claude Docs fuera del repo (por ejemplo «Auditoría de
  interfaz de Aurora 0.24» y «Auditoría del back end de Aurora 0.25»); `HISTORIAL.md` dice cuál va con cada versión.

## Borradores viejos (no describen el presente)
- `superpowers/plans/`: planes de implementación de las primeras versiones (7 y 8 de diciembre de 2026). Ya se
  ejecutaron y el código cambió mucho después. Sirven solo para ver de dónde salió algo.

La carpeta se llama `superpowers` porque así la nombra la herramienta con la que se escribieron esos documentos; no se
renombra para no romper sus enlaces.
