# La lista de 23 puntos (hub 0.34, app 0.35): qué la prueba

Cada punto tiene al menos una prueba automática. `hub/tests/sabotaje.py` rompe a propósito 14 arreglos, uno por uno, y comprueba que alguna prueba lo note. `hub/tests/test_lista_completa.py` corre lo principal con todo
armado como en la PC (el `build_app` de verdad, sus rutas y un teléfono que recoge y contesta), y `hub/tests/test_ensamble.py` usa los catálogos
reales de las cuatro apps. La última columna es lo que ninguna prueba de aquí puede saber: hay que verlo en el teléfono de Jean.

| # | Punto | Pruebas | Solo se sabe en el teléfono |
|---|---|---|---|
| 1 | El «sí» de verdad | `hub/tests/test_v034_seguridad.py`, `hub/tests/test_reply_gate.py`, `hub/tests/test_lista_completa.py` | cómo te oye |
| 2 | Mensaje al chat exacto | `hub/tests/test_v034_telefono.py`, `android/app/src/test/java/com/aurora/ChatsTest.kt` | contestar un WhatsApp real |
| 3 | La música que no suena | `android/app/src/test/java/com/aurora/MusicaTest.kt`, `hub/tests/test_v034_telefono.py` | Spotify con la pantalla bloqueada |
| 4 | Texto ajeno y memoria | `hub/tests/test_v034_seguridad.py`, `hub/tests/test_lista_completa.py` | |
| 5 | Códigos de verificación | `hub/tests/test_v034_seguridad.py`, `hub/tests/test_lista_completa.py` | |
| 6 | «Olvida todo» | `hub/tests/test_v034_seguridad.py`, `hub/tests/test_v034_union.py`, `android/pruebas-interfaz/acciones.py` | |
| 7 | Dependencias de la PC | `hub/tests/test_v034_seguridad.py`, `hub/tests/test_windows.py` | una actualización en tu PC |
| 8 | Ventanas consistentes | `android/pruebas-interfaz/ventanas.py`, `android/pruebas-interfaz/acciones.py` | cómo se sienten los gestos |
| 9 | «Just do it» | `hub/tests/test_v034_hazlo.py`, `android/app/src/test/java/com/aurora/PasoTest.kt`, `android/pruebas-interfaz/proactiva.py` | abrir el chat con el texto puesto |
| 10 | Conversación activa | `android/app/src/test/java/com/aurora/SeguirTest.kt`, `android/app/src/test/java/com/aurora/CarSessionTest.kt` | si el ruido la confunde |
| 11 | Ábaco completa | `hub/tests/test_ensamble.py`, `hub/tests/test_v034_apps.py` | la app dormida |
| 12 | Filament completa | `hub/tests/test_ensamble.py` | la app dormida |
| 13 | Eureka completa | `hub/tests/test_ensamble.py` | la app dormida |
| 14 | JeanLauncher completo | `hub/tests/test_ensamble.py` | la app dormida |
| 15 | Cada cosa en su lugar | `hub/tests/test_v034_lugar.py`, `hub/tests/test_lista_completa.py` | tus frases de verdad |
| 16 | Limpieza de notas | `android/pruebas-interfaz/limpiar.py` | |
| 17 | Anotar lo que no pudo | `hub/tests/test_v034_bloqueos.py`, `hub/tests/test_lista_completa.py` | |
| 18 | Canal con Duet | `hub/tests/test_v034_duet.py`, `hub/tests/test_lista_completa.py` | tu Notion real |
| 19 | «Pon música» con audífonos | `android/app/src/test/java/com/aurora/MusicaTest.kt`, `android/app/src/test/java/com/aurora/AudifonosTest.kt`, `hub/tests/test_v034_telefono.py` | tus audífonos |
| 20 | PIN cifrado | `android/app/src/test/java/com/aurora/PinGuardianTest.kt`, `android/app/src/test/java/com/aurora/PinDecideTest.kt`, `android/app/src/test/java/com/aurora/TokenCipherTest.kt` | desbloquear de verdad |
| 21 | Sin PC | `android/app/src/test/java/com/aurora/SinPcTest.kt`, `hub/tests/test_sync.py` | apagar la PC y usarla |
| 22 | Mente financiera | `hub/tests/test_v034_dinero.py`, `android/app/src/test/java/com/aurora/GastoTest.kt`, `hub/tests/test_lista_completa.py` | tus números de Ábaco |
| 23 | Elegir la hora al ordenar | `android/pruebas-interfaz/ordenar.py` | cómo se siente la rueda |
