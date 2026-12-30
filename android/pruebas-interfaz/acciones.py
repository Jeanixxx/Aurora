"""0.32: toca cada botón de la interfaz y revisa qué le pide al teléfono, con qué datos, y que «Deshacer» regrese.

Uso: python3 android/pruebas-interfaz/acciones.py
"""
import asyncio, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from banco import con

bien, mal = 0, []


def ok(que, si, extra=""):
    global bien
    if si: bien += 1
    else: mal.append(que); print("MAL ", que, str(extra)[:400])


async def cambio(t, que, op, **datos):
    """El último cambio pedido es [op] con esos datos."""
    l = await t.pidio("cambiar"); c = l[-1][0][-1] if l else {}
    d = {**c, **c.get("data", {})}
    ok(que, c.get("op") == op and all(d.get(k) == v for k, v in datos.items()), c)


async def ir(t, i): await t.js(f"closeSheet();go('agenda',{{instant:true,sub:{i}}})"); await t.pg.wait_for_timeout(260)
async def aviso(t): return await t.js("document.querySelector('#toast').classList.contains('on')?document.querySelector('#toast').textContent:''")
async def deshacer(t): await t.toca('#toast [data-a="undo"]', 420)
async def hay(t, sel): return await t.js(f"!!document.querySelector({json.dumps(sel)})")


async def hoy(t):
    await t.abre()
    ok("saludo y fecha", await t.js("$('#hoy-h').textContent==='Buenas tardes, señor.'&&$('#hoy-d').textContent==='Martes 22'"))
    ok("cuenta del día", await t.js("count().join()") == "5,9", await t.js("count().join()"))
    await t.toca('.card.on [data-a^="done:"]', 1100); await cambio(t, "hecho desde la tarjeta", "status", kind="task", id=36, status="done")
    await deshacer(t); ok("deshacer hecho", await t.js("!get('t36').done")); ok("pidió deshacer", len(await t.pidio("deshacer")) == 1)
    await t.toca('#tiles [data-a="done:t31"]', 1000); await cambio(t, "hecho desde Mis 3", "status", id=31, status="done")
    await t.toca('[data-a="pick3"]'); await t.toca('#sheet [data-a="top:t32"]'); await cambio(t, "elegir Mis 3", "top", id=32, on=True)
    await t.toca('[data-a="inbox"]'); ok("mensajes sin leer", await t.js("$('#sheet h1').textContent==='5 mensajes sin leer'&&$('#sheet').textContent.includes('Llego mañana a las 9')")); await t.js("atras()"); await t.pg.wait_for_timeout(400)
    await t.toca('[data-a="reply"]', 1300); await t.toca('#extra [data-a="write"]', 700); await t.pg.keyboard.type("Sí voy, llego a las 2"); await t.pg.keyboard.press("Enter"); await t.pg.wait_for_timeout(300)
    ok("responder pasa por Aurora", (await t.pidio("decir"))[-1][1:] == ["Responde a Mamá: Sí voy, llego a las 2", False], (await t.pidio("decir"))[-1:])
    await t.js("closeEar()"); await t.pg.wait_for_timeout(450); await t.toca('[data-a="money"]'); ok("abre Ábaco", len(await t.pidio("abaco")) == 1)


async def cosa(t):
    await t.abre(); await ir(t, 1)
    await t.toca('[data-a="item:r5"]'); await t.toca('[data-a="dr:day|1"]', 260); await t.toca('[data-a="dr:time|1"]', 260); await t.toca('[data-a="mv:r5"]', 700)
    await cambio(t, "mover con los pasos", "reschedule", kind="reminder", id=5, day="2026-12-24", time="10:00"); await deshacer(t); ok("deshacer mover", await t.js("get('r5').day==='2026-12-23'&&get('r5').time==='09:00'"))
    await t.toca('[data-a="item:r5"]'); await t.toca('[data-a="pickday:r5"]'); await t.toca('[data-a="setday:r5|2026-12-30"]'); await t.toca('[data-a="picktime:r5"]'); await t.js("$('[data-wheel=h]').scrollTop=15*52;$('[data-wheel=m]').scrollTop=6*52"); await t.pg.wait_for_timeout(400); await t.toca('#wheelok'); await t.toca('[data-a="mv:r5"]', 700)
    await cambio(t, "día del mes y rueda de hora", "reschedule", id=5, day="2026-12-30", time="15:30")
    await t.toca('[data-a="item:r8"]'); await t.toca('[data-a="hist:r8"]', 700); ok("historial", (await t.pidio("historial"))[-1] == ["reminder", 8] and await t.js("$('.hist').textContent.includes('por voz')"))
    await t.toca('#sheet [data-a="del:r8"]', 1100); await cambio(t, "borrar", "delete", kind="reminder", id=8); ok("borrar espera al aviso", (await t.pidio("cambiar"))[-1][1] is True); await deshacer(t); ok("deshacer borrar", await t.js("!!get('r8')"))
    await t.toca('[data-a="latemove"]', 700); await cambio(t, "vencidos a mañana", "reschedule", id=20, day="2026-12-23", time="18:00")
    await t.js("openItem('r9')"); await t.pg.wait_for_timeout(400); await t.js("DR.time='03:00';drawDR('time',1)"); await t.toca('[data-a="mv:r9"]', 700); ok("pregunta la madrugada", await t.js("$('#sheet h1').textContent.includes('madrugada')")); await t.toca('#sheet .b.ghost', 700); await cambio(t, "madrugada confirmada", "reschedule", id=9, time="03:00", confirm_early=True)
    await t.js("openItem('r7@2026-12-25')"); await t.pg.wait_for_timeout(400); ok("una repetición no se marca", not await hay(t, '#sheet [data-a^="done:"]')); await t.toca('[data-a="item:r7"]'); ok("abre la que sigue", await t.js("DR.id==='r7'")); await t.js("closeSheet();openItem('e1')"); await t.pg.wait_for_timeout(500); ok("una cita solo se ve", not await hay(t, '#sheet .b') and await t.js("$('#sheet').textContent.includes('Consultorio 4')"))


async def agregar(t):
    await t.abre(); await t.js("window.__cfg.rapido=true")

    async def escribe(x): await t.js("$('#say').value='';$('#say').focus()"); await t.pg.keyboard.type(x); await t.pg.keyboard.press("Enter"); await t.pg.wait_for_timeout(420)
    await ir(t, 1); await escribe("Cambiar la banda mañana a las 11"); await cambio(t, "recordatorio con día y hora", "add", kind="reminder", text="Cambiar la banda", day="2026-12-23", time="11:00")
    await t.pg.wait_for_timeout(200); ok("pasa a su número definitivo", await t.js("D.items.some(i=>i.t==='Cambiar la banda'&&i.n>=900)"), await t.js("JSON.stringify(D.items.slice(-1))")); await deshacer(t); ok("deshacer lo creado", await t.js("!D.items.some(i=>i.t==='Cambiar la banda')"))
    for txt, k in [("Sacar la basura en 10 min", dict(time="17:47", day="2026-12-22")), ("Llamar al banco el viernes 5 pm", dict(day="2026-12-25", time="17:00")), ("Pagar la renta el 1 de enero a las 9", dict(day="2027-01-01", time="09:00")), ("Medir el motor pasado mañana 18:30", dict(day="2026-12-24", time="18:30")), ("Comprar pilas", dict(day="2026-12-23", time="09:00"))]: await escribe(txt); await cambio(t, "se entiende: " + txt, "add", kind="reminder", **k)
    await ir(t, 2); await escribe("Lavar el coche el sábado"); await cambio(t, "pendiente con día", "add", kind="task", text="Lavar el coche", day="2026-12-26"); await escribe("Lavar el coche"); ok("avisa si ya lo tenías", await t.js("$('#sheet h1').textContent==='¿Es lo mismo?'")); await t.toca('[data-a="puttwin"]', 700); await cambio(t, "agregar otro igual", "add", text="Lavar el coche", day=None)
    await ir(t, 3); await escribe("2 kg de limón"); await cambio(t, "compra", "add", kind="task", list="compras", text="2 kg de limón"); await t.pg.wait_for_timeout(200); ok("el hub separa la cantidad", await t.js("D.shop.some(s=>s.t==='limón'&&s.q==='2 kg')")); await escribe("aguacates"); ok("compra repetida", "Ya está" in await aviso(t))
    await ir(t, 4); await escribe("El sensor va en la caja 3"); await cambio(t, "nota", "add", kind="note", text="El sensor va en la caja 3")
    await ir(t, 0); await t.js("CAL.day='2026-12-23';renderTab('cal')"); r = await t.js("(()=>{const r=$('#tl').getBoundingClientRect();return [r.left+200,r.top+8+(13-7)*CAL.pph(15)+4]})()"); await t.dedo("touchStart", *r); await t.dedo("touchEnd"); await t.pg.wait_for_timeout(300); ok("elegir hora vacía", await t.js("$('#say').placeholder") == "Agregar a las 13:00", await t.js("$('#say').placeholder")); await escribe("Comer con Luis"); await cambio(t, "en la hora elegida", "add", kind="reminder", day="2026-12-23", time="13:00")
    n = len(await t.pidio("decir")); await escribe("¿Qué tengo mañana?"); ok("una pregunta se la lleva Aurora", len(await t.pidio("decir")) == n + 1)


async def listas(t):
    await t.abre(); await ir(t, 2)
    await t.toca('[data-a="filter:hoy"]'); ok("filtro Hoy", await t.js("$$('#agb-pen .wrap').length===2"), await t.js("$$('#agb-pen .wrap').length")); await t.toca('[data-a="board"]'); ok("tablero", await t.js("$$('.bc').map(b=>b.querySelectorAll('.bcard').length).join()") == "6,2,2", await t.js("$$('.bc').map(b=>b.querySelectorAll('.bcard').length).join()"))
    await t.manten('.bcard[data-key="t32"]'); x, y, _, _ = await t.caja('[data-drop="col:doing"] h2'); await t.lleva(x, y + 60); await t.suelta(); await cambio(t, "arrastrar a En curso", "status", id=32, status="doing")
    await t.manten('.bcard[data-key="t33"]'); await t.lleva(x, y + 60); await t.suelta(); ok("cuarto en curso no pasa", "3 en curso" in await aviso(t) and await t.js("!get('t33').doing"))
    await ir(t, 3); await t.toca('[data-a="cart:t73"].mid', 900); await cambio(t, "al carrito", "status", id=73, status="done"); await t.toca('[data-a="buy:t74"]'); await t.js("$('#by-q').value='3 litros'"); await t.toca('[data-pick="Soriana"]', 250); await t.toca('[data-a="buysave:t74"]'); await cambio(t, "cantidad y tienda", "shop", id=74, qty="3 litros", tienda="Soriana")
    await t.toca('[data-a="store:Soriana"]'); ok("filtro por tienda", await t.js("$$('#agb-com .row.big:not(.on)').length") == 3, await t.js("$$('#agb-com .row.big:not(.on)').length")); await t.toca('[data-a="share"]'); ok("compartir", (await t.pidio("compartir")) == [["Soriana"]]); await t.toca('[data-a="store:todas"]')
    await t.toca('[data-a="usual:0"]', 700); await cambio(t, "lo de siempre", "add", list="compras", text="Huevo", qty="1 kg", aisle="Lácteos y huevo")
    await t.js("D.shop.forEach(s=>s.done=true);refresh()"); await t.toca('[data-a="endshop"]', 700); ok("terminar la compra", len(await t.pidio("terminarCompra")) == 1)
    await ir(t, 4); await t.toca('[data-a="note:n62"]'); await t.js("$('#notetext').value='Idea: leer el código con la cámara'"); await t.toca('[data-a="savenote:n62"]', 800); l = (await t.pidio("cambiar"))[-1][0]; ok("corregir una nota", [o["op"] for o in l] == ["add", "move", "delete"] and l[1]["data"]["before"] == 63, l); ok("queda en su lugar", await t.js("D.notes.findIndex(n=>n.t.startsWith('Idea: leer'))") == 1)
    await deshacer(t); ok("deshacer la corrección", await t.js("D.notes.some(n=>n.id==='n62')")); await t.toca('[data-a="note:n63"]'); await t.toca('[data-a="pinnote:n63"]'); await cambio(t, "fijar nota", "pin", id=63, on=True); await t.toca('[data-a="note:n64"]'); await t.toca('[data-a="noteto:n64"]'); await cambio(t, "nota a pendiente", "to_task", id=64)
    await t.manten('.note[data-key="n66"]'); x, y, _, _ = await t.caja('.note[data-key="n61"]'); await t.lleva(x, y); await t.suelta(); await cambio(t, "ordenar notas", "move", id=66)


async def calendario(t):
    await t.abre(); await ir(t, 0)
    await t.manten('.ev[data-key="t36"]'); r = await t.js("$('#tl').getBoundingClientRect().top+8+(19.5-7)*CAL.pph(15)+16"); await t.lleva(250, r); await t.suelta(); await cambio(t, "arrastrar a otra hora", "schedule", id=36, day="2026-12-22", time="19:30")
    await t.manten('.ev[data-key="t36"]'); H = await t.js("innerHeight"); await t.lleva(220, H - 50); await t.suelta(900); await cambio(t, "arrastrar a la papelera", "delete", id=36); await deshacer(t)
    ok("las citas no se arrastran", not await t.js("$('.ev.cita').dataset.drag")); await t.toca('[data-a="view:semana"]', 700); ok("semana", await t.js("$$('.wd').length") == 7); await t.manten('.wc[data-key="t33"]'); x, y, _, _ = await t.caja('.wd[data-drop="day:2026-12-26"]'); await t.lleva(x, y + 60); await t.suelta(); await cambio(t, "arrastrar a otro día", "schedule", id=33, day="2026-12-26")
    await t.toca('[data-a="view:mes"]', 700); ok("mes", await t.js("$$('.md').length") == 31); await t.toca('[data-a="step:1"]', 600); ok("mes siguiente pide sus citas", ["2027-01"] in await t.pidio("citas")); await t.toca('[data-a="hoy"]', 600); await t.toca('[data-day="2026-12-25"]', 700); ok("abre un día", await t.js("CAL.view==='dia'&&CAL.day==='2026-12-25'"))
    await t.js("atras()"); await t.pg.wait_for_timeout(500); ok("regresar lleva a Hoy", await t.js("PAGES[cur]") == "hoy"); ok("regresar en Hoy sale", await t.js("atras()") is False)


async def hablar(t):
    await t.abre(); await t.js("window.__voz='Recuérdame cambiar la banda mañana a las 11'")
    await t.toca('#talk', 1500); ok("escucha y escribe", await t.js("EAR.hear&&$('#said').textContent.includes('Recuérdame')&&orb.state==='listen'")); await t.pg.wait_for_timeout(1900); ok("lo manda con voz", (await t.pidio("decir"))[-1][1:] == ["Recuérdame cambiar la banda mañana a las 11", True]); await t.pg.wait_for_timeout(1700)
    ok("contesta", await t.js("$('#ans').textContent.includes('cambiar la banda')")); ok("enseña lo anotado", await t.js("!!$('.rcp')&&$('.rcp').textContent.includes('11:00')")); await t.toca('[data-a^="undoear:"]', 700); await cambio(t, "quitar lo anotado", "delete", kind="reminder")
    await t.js("turn('Borra la nota del garrafón',false)"); await t.pg.wait_for_timeout(1900); ok("pregunta sí o no", await t.js("$$('#extra .b').map(b=>b.textContent).join()") == "No,Sí"); await t.toca('[data-a="answer:sí"]', 300); ok("el sí va al hub", (await t.pidio("decir"))[-1][1] == "sí"); await t.pg.wait_for_timeout(1500)
    await t.js("turn('Muéstrame la semana',false)"); await t.pg.wait_for_timeout(2000); ok("muéstrame abre la ventana", await t.js("!EAR.on&&cur===3&&CAL.view==='semana'")); ok("y dice qué abrió", "su semana" in await aviso(t))
    await t.js("turn('falla',false)"); await t.pg.wait_for_timeout(1200); ok("dice que no llegó", await t.js("$('#ans').textContent.includes('Tailscale')")); await t.toca('[data-a="again"]', 300); ok("intentar otra vez", (await t.pidio("decir"))[-1][1] == "falla"); await t.js("closeEar()"); await t.pg.wait_for_timeout(900)
    await t.js("window.__voz='- '"); await t.toca('#talk', 1700); ok("no le oí", await t.js("$('#ans').textContent.includes('No le oí')")); await t.js("atras()"); await t.pg.wait_for_timeout(500); ok("cerrar la calla", len(await t.pidio("calla")) > 0 and await t.js("!EAR.on&&!pager.inert"))
    await t.js("desdeApp('pregunta','¿Dejo la junta a las 12 o a la 1?')"); await t.pg.wait_for_timeout(700); ok("pregunta por su cuenta", await t.js("EAR.on&&$('#ans').textContent.includes('junta')")); await t.js("closeEar()")


async def ordenar(t):
    await t.abre(); await t.toca('[data-a="lead"]', 900); ok("empieza por el vencido", await t.js("$('#leadbody').textContent.includes('reporte semanal')")); await t.toca('[data-a="leadyes"]', 1300); await cambio(t, "acepta el hueco", "reschedule", id=20, day="2026-12-22")
    await t.toca('[data-a="leaddid"]', 1100); c = (await t.pidio("cambiar"))[-1][0][0]; ok("ya está", c["op"] == "status" and c["data"]["status"] == "done", c); 
    for _ in range(4): await t.toca('[data-a="leadskip"]', 1000)   # 0.35: después de lo atrasado siguen los que no tienen fecha
    ok("termina", await t.js("$('#leadbody').textContent.includes('Listo, señor')")); await t.toca('[data-a="leadundo"]', 900); ok("regresar deshace todo", await t.js("get('r20').day==='2026-12-21'&&!LEAD.on"))


async def tu(t):
    await t.abre(); await t.js("go('tu',{instant:true})"); await t.pg.wait_for_timeout(300)
    await t.toca('[data-a="need:notif"]'); ok("dar acceso", (await t.pidio("conexion"))[-1][:2] == ["notif", "abrir"]); await t.toca('[data-a="need:palabra"]', 700); ok("abre lo que falta", await t.js("$('.cn.open').textContent.includes('Palabra')")); await t.toca('[data-a="cdo:bajar"]'); ok("descarga", (await t.pidio("conexion"))[-1][:2] == ["palabra", "bajar"])
    await t.toca('[data-a="con:hub"]', 600); await t.js("$('#cf-clave').value='secreta'"); await t.toca('[data-a="cdo:guardar"]'); ok("guarda la contraseña", (await t.pidio("conexion"))[-1] == ["hub", "guardar", {"url": "http://desktop:8765", "clave": "secreta"}]); await t.js("desdeApp('conex',D.con)"); ok("no borra lo escrito al llegar otro estado", await t.js("$('#cf-clave').value") == "secreta"); await t.js("atras()"); await t.pg.wait_for_timeout(450)
    await t.toca('[data-a="know"]', 600); await t.toca('[data-a="forget:f1"]', 500); ok("olvidar", (await t.pidio("olvida")) == [["f1"]]); await t.js("closeSheet()"); await t.pg.wait_for_timeout(450); await deshacer(t); ok("recordar otra vez", (await t.pidio("recuerda")) == [["f1"]])
    await t.toca('[data-a="know"]', 600); await t.toca('[data-a="forgetall"]', 600); ok("dice qué se olvida y qué se queda", await t.js("$('#sheet').textContent.includes('conversación')&&$('#sheet').textContent.includes('se quedan')")); await t.toca('[data-a="forgetall2"]', 600); ok("olvidar todo", (await t.pidio("olvida"))[-1] == ["todo"])
    await t.js("desdeApp('olvidado','En la PC todavía quedan 3 copias de respaldo.')"); await t.pg.wait_for_timeout(500); ok("avisa de los respaldos", await t.js("$('#sheet').textContent.includes('3 copias')")); await t.js("closeSheet()"); await t.pg.wait_for_timeout(450)
    await t.toca('#tuin [data-a="talks"]', 800); ok("lo hablado", await t.js("$$('.tk').length") == 4); await t.toca('[data-a="talkcopy"]', 500); ok("copiar el chat", len(await t.pidio("copiarChat")) == 1); await t.toca('[data-a="vips"]', 600); await t.js("$('#vip-n').value='Luis'"); await t.toca('[data-a="vipadd"]', 500); ok("contacto prioritario", ["Luis", True] in await t.pidio("vips") and await t.js("$('#sheet').textContent.includes('Luis')")); await t.js("closeSheet()"); await t.pg.wait_for_timeout(450)
    await t.toca('[data-a="sw:vib"]'); ok("apagar la vibración", (await t.pidio("vibrar"))[-1] == [False]); n = len(await t.pidio("vibra")); await t.toca('[data-a="letra:1"]'); ok("letra grande", (await t.pidio("letra")) == [[1]]); ok("ya no vibra", len(await t.pidio("vibra")) == n); await t.toca('[data-a="tema:dia"]', 900); ok("tema de día", (await t.pidio("tema"))[-1] == ["dia"] and await t.js("app.dataset.themeApp") == "dia")
    await t.js("go('coche',{instant:true})"); await t.pg.wait_for_timeout(400); await t.toca('[data-a="car:get"]', 1700); ok("descarga del coche", await hay(t, '[data-a="car:on"]')); await t.toca('[data-a="car:on"]', 900); ok("modo coche", await t.js("CO.shown&&$('#co-st').textContent==='Diga «Aurora».'")); await t.js("__car({st:'SPEAKING',live:'En diez minutos llega.'})"); await t.pg.wait_for_timeout(300); ok("se lee lo que dice", await t.js("$('#co-st').textContent") == "En diez minutos llega."); await t.toca('[data-a="car:off"]', 900); ok("apagar el coche", await t.js("!CO.shown&&!app.classList.contains('nodock')"))


async def pares(t):
    await t.abre(); await ir(t, 2); await t.toca('[data-a^="pair:"]'); await t.toca('[data-a="pairkeep:a|x1"]', 600); ok("resolver repetidos", (await t.pidio("par")) == [["x1", "a"]] and await t.js("!D.pairs.length"))


async def vacio(t):
    await t.abre(); ok("sin datos no inventa", await t.js("$('#cards').textContent.includes('Día libre')&&!$('.tile[data-key=msg]')&&!$('.leadbar')"), await t.js("$('#cards').textContent"))
    for i in range(5): await ir(t, i)
    await t.js("CAL.setView('semana')"); await t.pg.wait_for_timeout(300); await t.js("CAL.setView('mes')"); await t.pg.wait_for_timeout(300)


async def sinhub(t):
    await t.abre(); await t.toca('[data-a="con:hub"]', 700); ok("primera vez: pide conectar", await t.js("$('.cn.open').textContent.includes('Contraseña')||!!$('#cf-clave')"))


async def main():
    err = []
    for f, cfg in [(hoy, {}), (cosa, {}), (agregar, {}), (listas, {}), (calendario, {}), (hablar, {}), (ordenar, {}), (tu, {}), (pares, {"pares": True}), (vacio, {"vacio": True}), (sinhub, {"hub": False, "vacio": True})]:
        if len(sys.argv) > 1 and f.__name__ not in sys.argv[1:]: continue
        try: err += await con(f, cfg=cfg, salida=os.environ.get("SALIDA", "salida"), dpr=1)
        except Exception as e: mal.append(f"{f.__name__} se detuvo: {e}"); print("SE DETUVO", f.__name__, str(e)[:500])
    ok("sin errores en la interfaz", not err, err); print(f"\n{bien} bien, {len(mal)} mal"); [print(" -", m[:200]) for m in mal]; sys.exit(1 if mal else 0)


asyncio.run(main())
