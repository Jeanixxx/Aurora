# Rediseño claro y luminoso (0.10.0) — diseño

**Para quién y por qué.** Una asistente personal por voz que, al verla y oírla, se siente como una mujer atenta: suave, viva y sin ruido. El usuario pidió claro y luminoso, minimalista, con la apariencia como prioridad (la voz del sistema es suficiente).

**Decisiones del usuario.** Estilo claro; pantalla principal = solo la aurora y la conversación; conexiones y ajustes en un panel que se abre con un toque; entrega por fases.

## Sistema de diseño
- **Paleta «alba»:** papel `#FBF8FF` → alba `#FFF3EE` (degradado vertical, de frío a cálido); tinta ciruela `#2A2340` (nunca negro); texto secundario `#6F6A8A` (contraste AA); aurora en pastel: menta `#5ED9B8`, lila `#9B87F5`, rosa `#FF8DBE`, durazno `#FFC4A3`; estados `#2FB58A` / `#E39A2D` / `#E0525E` (con versiones oscuras para texto pequeño).
- **Tipografía:** serif solo para el saludo (la voz con carácter); sans ligera para las respuestas de Aurora (18 sp, interlineado 1.25); sans media para etiquetas. Sin mayúsculas sostenidas ni etiquetas decorativas.
- **Lo memorable:** la aurora, una perla luminosa con halo suave que respira, escucha, piensa y habla. Es lo único con color fuerte.
- **Estructura:** tus mensajes en burbuja lila muy suave; las respuestas de Aurora sin burbuja, escritas sobre la pantalla; barra de entrada flotante con sombra tenue; conexiones en una tarjeta blanca con borde fino. Movimiento solo donde responde a una acción (el texto que se escribe, la flecha que sale, la aurora que cambia de estado) más los destellos de fondo, muy lentos.
- **Voz de la marca (texto):** femenino y cálido («Lista», «Conectada», «Te escucho»), frases cortas, sin disculpas ni relleno.

## Wireframe
```
Aurora                    (⌁ 5 de 8)
Lista

          ◯  aurora grande
        Buenos días
      ¿En qué te ayudo?
   No envío nada sin que lo confirmes.
   (¿Qué me escribieron?) (Recuérdame algo) (Agenda una cita)

 ╭──────────────────────────────╮
 │ Escríbele a Aurora   🎤   ➤ │
 ╰──────────────────────────────╯
```

## Estructura del código (un archivo, una responsabilidad)
`Theme.kt` (paleta y piezas), `WelcomeStage.kt`, `ChatLog.kt`, `Composer.kt`, `ConnectionsPanel.kt`, `MainActivity.kt` (solo pega las piezas, ~350 líneas; antes 1074), `Greeting.kt` (con prueba). `CarActivity` usa la misma paleta.

## Fuera de alcance (fase 3)
Tema oscuro automático, fuentes propias, animación de la transición entre modos, cifrado del token.
