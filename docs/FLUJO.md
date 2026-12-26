# Cómo se trabaja en Aurora (ramas, versiones, pruebas y publicar)

Guía práctica para quien cambie el repositorio, persona o IA. Resume la costumbre que ya sigue el proyecto.

## Ramas
| Rama | Para qué |
|---|---|
| `main` | lo que Jean usa. Cada cambio en `android/` publica el APK en el enlace fijo `releases/download/ultima/aurora.apk`. |
| `actualizacion-<tema>` | trabajo en curso. GitHub corre pruebas, compila y saca capturas, pero **no** reemplaza el APK. |
| `respaldo-main-<versión>` | copia de `main` justo antes de reemplazarlo, con la versión que había. Es la costumbre antes de subir algo a `main`; no se borra. |
| `capturas` | la escribe GitHub sola (fotos de la interfaz y del teléfono virtual por rama). No se edita a mano. |

Ojo: en GitHub la rama por omisión del repositorio todavía es una rama vieja de trabajo (`ccr-9317f205-8wuwl8`, de la
época 0.23), no `main`. Un clon sin `-b main` cae ahí. Cambiarla es un ajuste de la cuenta de Jean (Settings > General >
Default branch); mientras tanto, clona con `git clone -b main` o haz `git fetch origin main` y trabaja desde `origin/main`.

## Versiones
- Hub: `hub/aurora/__init__.py` (`__version__`). `hub/pyproject.toml` la toma de ahí.
- App: `android/app/build.gradle.kts`, `versionName` y `versionCode` (el código sube de 1 en 1; Android no instala uno menor).
- Hub y app llevan números propios (hoy hub 0.32.3, app 0.33.1). Cuando la app usa una ruta nueva, la costumbre es dejarle
  un respaldo para un hub más viejo (por ejemplo, `/utterance/stream` cae a `/utterance` si recibe 404).
- Al cambiar de versión, actualiza el encabezado de `docs/ARCHITECTURE.md` y agrega una sección al final de `docs/HISTORIAL.md`.

## Pasos para una actualización
1. Rama `actualizacion-<tema>` desde `origin/main`.
2. Primero el esqueleto (firmas, rutas, pruebas que todavía fallan), luego el cuerpo. Los commits lo dicen:
   «Hub 0.27 (esqueleto): …» y después «Hub 0.27.0: …». Mensajes en español, que digan qué cambia para la persona.
3. Pruebas locales del hub (`hub/README.md`) y de la app (`android/README.md`). Sube la rama y espera a que GitHub quede en
   verde en «Hub tests» y en el trabajo `build` de «Android APK» (si fallan `interfaz` o `telefono`, averigua por qué antes de unir).
4. Si cambió la interfaz, mira las capturas de tu rama (`docs/capturas.md`) antes de decir que se ve bien. Para
   el recorrido, `capturas/<rama>/telefono/resultado.txt` debe decir «0 mal».
5. Respaldo: `git push origin origin/main:refs/heads/respaldo-main-<versión que había en main>`.
6. Sube a `main` sin reescribir historia (avance rápido desde tu rama, ya rebasada sobre `main`).
7. Documenta: `docs/ARCHITECTURE.md` si cambió una ruta o una regla, `docs/HISTORIAL.md` siempre, y `hub/README.md` o
   `android/README.md` si agregaste o quitaste un archivo.

## Lo que Jean hace en su lado
- En la PC, desde la carpeta Aurora: `.\actualizar.ps1` (baja el código, reinicia el hub, baja los APK de Aurora y JeanLauncher y los
  instala si el teléfono está conectado con `adb`; `-ConAbaco`, `-ConEureka <enlace>`, `-SinLauncher`, `-SinTelefono`). Nunca desinstala nada.
- Una sola vez, desde `hub/`: `.\install-actualizaciones.ps1`. Desde ahí la PC revisa `main` cada 10 minutos y, si la carpeta `hub/` cambió y
  GitHub ya la probó («Hub tests» en verde), corre `actualizar.ps1 -SinTelefono`. **Ojo: con eso encendido, lo que subas a `main` en `hub/`
  llega a su PC sin que nadie lo revise antes.** El resultado queda en `hub\actualizacion-estado.log`. `-Remove` lo apaga.
- La huella de Eureka: desde 0.27.1 el APK lleva la del certificado con que se publican las APK de Eureka
  (`android/app/build.gradle.kts`, `eurekaPublicada`). La variable `EUREKA_SHA256` de GitHub, si existe, manda sobre ella
  (por ejemplo, si Eureka cambia de llave).

## Límites de una sesión en la nube (Claude Code y parecidos)
- No hay teléfono: nada se ha probado en el Motorola de Jean salvo que él lo diga. No afirmes que algo funciona en el teléfono.
- Los artefactos de Actions no se pueden bajar desde la sesión; la rama `capturas` sí (`docs/capturas.md`).
- No hay `ANTHROPIC_API_KEY`: las pruebas usan un Claude falso.
- El repo no trae `gradlew`: Gradle tiene que estar instalado (GitHub usa 8.10.2 con Java 17).
