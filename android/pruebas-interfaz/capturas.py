"""0.32: retrata todas las ventanas de la interfaz con datos inventados y arma el índice (lista.txt y README.md).

Uso: python3 android/pruebas-interfaz/capturas.py <carpeta de salida>
"""
import asyncio, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from banco import con

SALIDA = sys.argv[1] if len(sys.argv) > 1 else "salida"
LISTA = []


async def toma(t, n, grupo, que, pausa=0):
    if pausa: await t.pg.wait_for_timeout(pausa)
    await t.foto(n); LISTA.append((n, grupo, que))


async def ir(t, i): await t.js(f"closeSheet();go('agenda',{{instant:true,sub:{i}}})"); await t.pg.wait_for_timeout(300)


async def ventanas(t, pre="", grupo="Ventanas"):
    await t.abre(1300); await toma(t, pre + "hoy", grupo, "Hoy")
    for k, n in [("aurora", "Aurora"), ("coche", "Coche"), ("tu", "Tú y Aurora")]: await t.js(f"go('{k}',{{instant:true}})"); await toma(t, pre + k, grupo, n, 500)
    for i, (k, n) in enumerate([("calendario", "Agenda: Calendario, Día"), ("recordatorios", "Agenda: Recordatorios"), ("pendientes", "Agenda: Pendientes"), ("compras", "Agenda: Compras"), ("notas", "Agenda: Notas")]): await ir(t, i); await toma(t, pre + k, grupo, n, 200)
    await ir(t, 0)
    for k, n in [("semana", "Semana"), ("mes", "Mes")]: await t.js(f"CAL.setView('{k}')"); await toma(t, pre + k, grupo, "Agenda: Calendario, " + n, 600)


async def detalles(t):
    await t.abre(1200); g = "Detalles"
    await t.js("openItem('r6')"); await toma(t, "abierta", g, "Una cosa abierta", 500); await t.js("pickTime('r6')"); await toma(t, "hora", g, "La rueda de hora", 400); await t.js("pickDay('r6')"); await toma(t, "dia", g, "Elegir día", 400)
    await t.js("openBuy('t72')"); await toma(t, "compra", g, "Cantidad, tienda y pasillo", 400); await t.js("closeSheet();openNote('n62')"); await toma(t, "nota", g, "Una nota", 500); await t.js("closeSheet();knowSheet()"); await toma(t, "sabe", g, "Lo que sé de ti", 500)
    await t.js("closeSheet();consSheet('hub')"); await toma(t, "conexiones", g, "Conexiones", 600); await t.js("closeSheet();talksSheet()"); await toma(t, "conversacion", g, "Lo que hemos hablado", 800); await t.js("closeSheet();inboxSheet()"); await toma(t, "mensajes", g, "Mensajes sin leer", 500); await t.js("closeSheet();hapticsSheet()"); await toma(t, "vibraciones", g, "Vibraciones", 500); await t.js("closeSheet()"); await t.pg.wait_for_timeout(400)
    await ir(t, 2); await t.js("A.board()"); await toma(t, "tablero", g, "Pendientes como tablero", 500); await t.js("A.board()"); await ir(t, 0)
    await t.manten('.ev[data-key="t36"]'); await t.lleva(250, 560); await toma(t, "arrastre", g, "Llevar una cosa a otra hora", 300); await t.lleva(220, 930); await toma(t, "papelera", g, "La papelera", 500); await t.lleva(220, 400); await t.dedo("touchCancel"); await t.pg.wait_for_timeout(600)


async def mazo(t, pre="", grupo="Ordenar y limpiar"):
    await t.abre(1200); p = t.pg.wait_for_timeout
    await t.js("lead()"); await toma(t, pre + "ordenar-1", grupo, "Ordenar: una pregunta y una barra", 1300); await t.js("leadDias()"); await toma(t, pre + "ordenar-dias", grupo, "Al tocar el día", 500); await t.js("leadPon({t:20*60+15,dur:60})"); await toma(t, pre + "ordenar-choca", grupo, "Choca, y ofrece el hueco más cercano", 600); await t.js("leadRueda()"); await toma(t, pre + "ordenar-hora", grupo, "La hora exacta", 600); await t.js("closeSheet()"); await p(400)
    t.x, t.y, _, _ = await t.caja(".leadt"); await t.dedo("touchStart", t.x, t.y); await t.lleva(t.x + 110, t.y, 8, 14); await toma(t, pre + "ordenar-gesto", grupo, "Llevarla a la derecha es sí"); await t.lleva(t.x - 110, t.y); await t.suelta()
    await t.js("leadAll()"); await toma(t, pre + "ordenar-todos", grupo, "Acomodar todos", 900); await t.js("leadAllYes()"); await toma(t, pre + "ordenar-listo", grupo, "Cómo quedaron", 900); await t.js("leadClose(true)"); await p(500)
    await ir(t, 4); await t.js("limpiar()"); await toma(t, pre + "limpiar-1", grupo, "Limpiar notas, una por una", 1200)
    for k in ["borra", "pend", "borra", "queda"]: await t.js(f"limpiaDecide('{k}')"); await p(700)
    await toma(t, pre + "limpiar-repaso", grupo, "El repaso, antes de borrar", 700); await t.js("limpiaDeja()"); await p(400)


async def propone(t, pre="", grupo="Lo que Aurora deja listo"):
    await t.abre(1200); await t.js("toCard('t61',false)"); await toma(t, pre + "propone-hoy", grupo, "Fecha sugerida, siguiente paso y cuánto gastar", 400); await t.js("openItem('t61')"); await toma(t, pre + "propone-abierta", grupo, "Una cosa con su paso listo", 500); await t.js("paso('t61')"); await toma(t, pre + "propone-mensaje", grupo, "El mensaje, antes de mandarlo", 600); await ir(t, 2); await toma(t, pre + "propone-pendientes", grupo, "Fechas sugeridas en Pendientes", 500)


async def voz(t):
    await t.abre(1200); g = "Hablar con Aurora"
    await t.js("window.__cfg.mudo=true;listen()"); await toma(t, "escucha", g, "Te escucho", 900); await t.js("heard('Recuérdame cambiar la banda');orb.level=.7"); await toma(t, "entiende", g, "Lo que va entendiendo", 500)
    await t.js("desdeApp('dijo','Recuérdame cambiar la banda mañana a las 11')"); await toma(t, "piensa", g, "Pensando", 350); await toma(t, "responde", g, "La respuesta y lo que anotó", 2300)
    await t.js("turn('Borra la nota del garrafón',false)"); await toma(t, "confirma", g, "Pide tu sí antes de borrar", 2300); await t.js("closeEar()"); await t.pg.wait_for_timeout(500)
    await t.js("lead()"); await toma(t, "ordenar", g, "Ordenar el día", 1300); await t.js("leadClose()"); await t.pg.wait_for_timeout(500); await t.js("__car({need:false});__car({on:true,st:'LISTENING'})"); await toma(t, "coche-encendido", g, "Modo coche encendido", 1200)


async def entrada(t):
    await t.abre(0, entrada=True)
    for i, ms in enumerate([350, 500, 600, 600, 700, 700, 500, 600]): await toma(t, f"entrada-{i}", "La entrada", f"Cuadro {i + 1}", ms)


async def main():
    err = await con(lambda t: ventanas(t), SALIDA); err += await con(detalles, SALIDA); err += await con(voz, SALIDA); err += await con(entrada, SALIDA)
    err += await con(lambda t: ventanas(t, "dia-", "De día"), SALIDA, cfg={"oscuro": False}, dpr=1.5); err += await con(lambda t: ventanas(t, "vacio-", "Sin datos"), SALIDA, cfg={"vacio": True}, dpr=1.5)
    con_todo = {"propone": True, "gasto": {"today": 120.5, "until": "2027-01-14", "line": "Hoy puedes gastar $120.50, hasta el jueves 14"}}
    for pre, g, cfg, kw in (("", "", {}, {}), ("dia-", ", de día", {"oscuro": False}, dict(dpr=1.5)), ("chico-", ", pantalla chica", {}, dict(w=360, h=640))):
        err += await con(lambda t: mazo(t, pre, "Ordenar y limpiar" + g), SALIDA, cfg=cfg, **kw); err += await con(lambda t: propone(t, pre, "Lo que Aurora deja listo" + g), SALIDA, cfg={**cfg, **con_todo}, **kw)
    err += await con(lambda t: ventanas(t, "chico-", "Pantalla chica (360 × 640)"), SALIDA, w=360, h=640)
    with open(os.path.join(SALIDA, "lista.txt"), "w") as f: f.writelines(f"{n}.png\t{g}\t{q}\n" for n, g, q in LISTA)
    if err: print("La interfaz dio errores:", err[:5]); sys.exit(1)


asyncio.run(main())
