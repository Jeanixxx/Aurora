"""0.35: ordenar el día con el dedo: mover y estirar el bloque, la rueda, los días, los choques, los gestos y acomodar todos.

Uso: python3 android/pruebas-interfaz/ordenar.py [prueba…]
"""
import asyncio, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from banco import Revisa

R = Revisa(); ok = R.ok
H15 = 16   # lo que miden 15 minutos en la barra


async def dice(t): return await t.js("$('#leadsay').textContent")
async def centro(t, sel): return await t.js(f"(()=>{{const r=$('{sel}').getBoundingClientRect();return [r.left+r.width/2,r.top+r.height/2]}})()")
async def ultimo(t): return (await t.pidio("cambiar"))[-1][0]


async def jala(t, sel, dx, dy=0, suelta=True, n=16):
    """Pone el dedo en algo y lo lleva; con toques de verdad."""
    t.x, t.y = await centro(t, sel); await t.dedo("touchStart", t.x, t.y); await t.pg.wait_for_timeout(30); await t.lleva(t.x + dx, t.y + dy, n, 14)
    if suelta: await t.suelta(500)


async def abre(t): await t.abre(700); await t.toca('[data-a="lead"]', 1000)


async def mover(t):
    await t.abre(700); ok("el botón cuenta lo mismo que abre", await t.js("$('[data-a=lead]').textContent==='Ordenar 6 cosas'"), await t.js("$('[data-a=lead]').textContent"))
    await t.toca('[data-a="lead"]', 1000); ok("los pasos son esos", await t.js("$$('.steps i').length") == 6); ok("propone sin encimar", await dice(t) == "¿Hoy a las 19:00?", await dice(t))
    await t.limpia(); await jala(t, ".new", H15 * 5, suelta=False); ok("la pregunta va con el dedo", await dice(t) == "¿Hoy a las 20:15?", await dice(t))
    ok("un tic por cada 15 minutos", len([v for v in await t.pidio("vibra") if v == ["tic"]]) == 5, await t.pidio("vibra")); ok("avisa el choque", await t.js("$('#slots').classList.contains('choca')&&$('#leadnote').textContent.includes('Llamar a mamá')"))
    await t.suelta(500); ok("arrastrar la barra no responde ni cambia de ventana", await t.js("LEAD.on&&LEAD.n===0&&cur===2&&!$('#lead .carta').style.transform"))
    ok("ofrece el hueco más cercano", await t.js("$('[data-a^=leadfree]').textContent") == "20:00 libre", await t.js("$('#leadnote').textContent")); await t.toca('[data-a^="leadfree"]', 500); ok("el hueco se toma", await dice(t) == "¿Hoy a las 20:00?" and not await t.js("$('#slots').classList.contains('choca')"), await dice(t))
    await jala(t, ".new", -H15 * 20); ok("hoy no se va antes de ahora", await dice(t) == "¿Hoy a las 17:45?", await dice(t))
    await jala(t, ".new", 330, suelta=False); await t.pg.wait_for_timeout(900); ok("en la orilla la barra camina", await t.js("$('#slots').scrollLeft") > 20 and await t.js("LEAD.p.t") > 23 * 60, await dice(t)); await t.suelta(400)
    await t.js("leadPon({t:18*60})"); await t.pg.wait_for_timeout(400); await t.limpia(); await t.toca('[data-a="leadyes"]', 900); c = (await ultimo(t))[0]; ok("aceptar encimado se puede", c["op"] == "reschedule" and c["data"]["time"] == "18:00" and "dur" not in c["data"], c)


async def hora(t):
    await abre(t); await t.toca('[data-a="leadtime"].q', 600); ok("la rueda se abre encima", await t.js("!!$('#sheet.on .wheel')&&$('#lead').inert"))
    await t.js("$('[data-wheel=h]').scrollTop=21*52;$('[data-wheel=m]').scrollTop=5*52"); await t.pg.wait_for_timeout(400); await t.toca("#wheelok", 600)
    ok("al volver sigue ordenando con esa hora", await dice(t) == "¿Hoy a las 21:25?" and await t.js("LEAD.on&&!$('#lead').inert&&pager.inert&&!$('#sheet').classList.contains('on')"), await dice(t))
    await jala(t, ".new", -H15); ok("al arrastrar vuelve a cuartos de hora", await dice(t) == "¿Hoy a las 21:15?", await dice(t))
    await t.toca('.new', 600); await t.js("$('[data-wheel=h]').scrollTop=8*52;$('[data-wheel=m]').scrollTop=0"); await t.pg.wait_for_timeout(400); await t.toca("#wheelok", 600); ok("una hora que ya pasó es mañana", await dice(t) == "¿Mañana a las 8:00?", await dice(t))
    await t.toca('.new', 600); await t.js("atras()"); await t.pg.wait_for_timeout(450); ok("regresar solo cierra la rueda", await t.js("LEAD.on") and await dice(t) == "¿Mañana a las 8:00?")
    await t.js("leadHora('03:00')"); await t.pg.wait_for_timeout(300); ok("la madrugada se dice", await dice(t) == "¿Mañana a las 3:00 de la madrugada?", await dice(t)); await t.toca('[data-a="leadyes"]', 900); c = (await ultimo(t))[0]; ok("y con el sí se guarda", c["data"].get("confirm_early") is True and await t.js("get('r20').time") == "03:00", c)


async def dias(t):
    await abre(t); ok("los días no estorban", await t.js("$('#leaddays').hidden")); await t.toca('[data-a="leaddays"]', 450); ok("aparecen al tocar el día", await t.js("$$('[data-a^=leadday\\\\:]').length") == 7)
    x = await t.js("$('#leaddays .chips').scrollLeft"); await jala(t, '#leaddays [data-a="leadday:2026-12-25"]', -120); ok("deslizar los días no responde", await t.js("LEAD.on&&LEAD.n===0") and await t.js("$('#leaddays .chips').scrollLeft") > x)
    await t.toca('[data-a="leadday:2026-12-24"]', 500); ok("otro día busca su hueco", await dice(t) == "¿El jueves a las 17:30?", await dice(t)); await t.js("$('#leaddays .chips').scrollLeft=999"); await t.toca('[data-a="leadcal"]', 600); await t.toca('[data-a="pickday:r20|2027-01"]', 500); await t.toca('[data-a="setday:r20|2027-01-14"]', 600)
    ok("una fecha lejana del calendario", await dice(t) == "¿El jueves 14 de enero a las 17:30?" and await t.js("LEAD.on&&!$('#sheet').classList.contains('on')"), await dice(t)); await t.toca('[data-a="leadyes"]', 900); c = (await ultimo(t))[0]; ok("guarda ese día", c["data"]["day"] == "2027-01-14", c)


async def estirar(t):
    await abre(t); await jala(t, ".asa", H15 * 3, suelta=False); ok("dice cuánto dura mientras se estira", await t.js("$('#leadnote').textContent") == "1 h 15 min", await t.js("$('#leadnote').textContent")); await t.suelta(400)
    ok("la hora no se mueve", await dice(t) == "¿Hoy a las 19:00?"); await t.toca('[data-a="leadyes"]', 900); c = (await ultimo(t))[0]; ok("se guarda cuánto dura", c["data"].get("dur") == 75 and await t.js("get('r20').dur") == 75, c)
    await jala(t, ".asa", -H15 * 9); await t.pg.wait_for_timeout(200); ok("a lo menos 15 minutos", await t.js("LEAD.p.dur") == 15, await t.js("LEAD.p.dur")); await t.js("leadPon({dur:45})"); await t.toca('[data-a="leadyes"]', 900); c = (await ultimo(t))[0]; ok("si queda igual no se manda", "dur" not in c["data"], c)


async def teclas(t):
    await abre(t); await t.js("$('.new').focus()"); k = t.pg.keyboard
    await k.press("ArrowRight"); await k.press("ArrowRight"); ok("las flechas mueven la hora", await dice(t) == "¿Hoy a las 19:30?"); ok("el lector oye la hora", await t.js("$('.new').getAttribute('role')==='slider'&&$('.new').getAttribute('aria-valuetext')==='hoy a las 19:30'"), await t.js("$('.new').getAttribute('aria-valuetext')"))
    await k.press("ArrowLeft"); await k.press("Tab"); await k.press("ArrowRight"); ok("y la orilla, la duración", await t.js("LEAD.p.dur===45&&$('.asa').getAttribute('aria-valuetext')==='45 min'"), await t.js("LEAD.p.dur"))


async def gestos(t):
    await abre(t); await jala(t, ".leadt", 60); ok("un gesto corto no hace nada", await t.js("LEAD.n===0&&!$('#lead .carta').style.transform&&!$('.sello')")); await t.limpia()
    await jala(t, ".leadt", 170, suelta=False); ok("enseña lo que hará", await t.js("$('.sello.ya').textContent") == "Sí" and ["entra"] in await t.pidio("vibra")); await t.lleva(t.x - 160, t.y); ok("regresar el dedo lo cancela", not await t.js("!!$('.sello.ya')") and ["sale"] in await t.pidio("vibra")); await t.suelta(400); ok("y no pasó nada", await t.js("LEAD.n") == 0)
    await jala(t, ".leadt", 190); await t.pg.wait_for_timeout(500); c = (await ultimo(t))[0]; ok("derecha es sí", c["op"] == "reschedule" and c["id"] == 20 and await t.js("LEAD.n") == 1, c)
    n = len(await t.pidio("cambiar")); await jala(t, ".leadt", -190); await t.pg.wait_for_timeout(500); ok("izquierda es después", len(await t.pidio("cambiar")) == n and await t.js("LEAD.n") == 2)
    await jala(t, ".leadt", 0, -200); await t.pg.wait_for_timeout(500); c = (await ultimo(t))[0]; ok("arriba es ya está", c["op"] == "status" and c["data"]["status"] == "done" and await t.js("LEAD.n") == 3, c); ok("nunca cambió de ventana", await t.js("cur") == 2)


async def todos(t):
    await abre(t); await t.limpia(); await t.toca('[data-a="leadall"]', 800); ok("enseña el plan sin guardar nada", await t.js("$$('.planr').length") == 6 and not await t.pidio("cambiar"))
    ok("nada se encima", await t.js("[...LEAD.plan].every(([id,p])=>!choca(p,id))")); await t.toca('[data-a="leadedit:t35"]', 800); await jala(t, ".new", H15 * 2); d = await dice(t); await t.toca('[data-a="leadyes"]', 900); ok("se cambia uno y vuelve al plan", d == "¿Mañana a las 19:00?" and "19:00" in await t.js("$('[data-a=\"leadedit:t35\"]').textContent"), d)
    await t.toca('[data-a="leadedit:t32"]', 800); await t.toca('[data-a="leadskip"]', 800); ok("uno se puede dejar para después", "Después" in await t.js("$('[data-a=\"leadedit:t32\"]').textContent")); await t.toca('[data-a="leadallyes"]', 900)
    l = await t.pidio("cambiar"); ok("se aceptan de una vez", len(l) == 1 and len(l[0][0]) == 5, l); ok("dice cómo quedaron", await t.js("$$('.hechos > div').length") == 6); await t.toca('[data-a="leadundo"]', 900)
    ok("regresar deshace todo", await t.js("get('r20').day==='2026-12-21'&&!get('t34').day&&!get('t42').day&&get('t35').day==='2026-12-20'&&!LEAD.on")); ok("y vuelve a contarlos", await t.js("$('[data-a=lead]').textContent") == "Ordenar 6 cosas")


async def tandas(t):
    await t.js("0"); await t.abre(700); await t.js("for(let i=0;i<12;i++)D.items.push({id:'t'+(500+i),n:500+i,k:'task',t:'Cosa '+i});__A().items=JSON.parse(JSON.stringify(D.items));refresh()"); ok("con muchas, de siete en siete", await t.js("$('[data-a=lead]').textContent") == "Ordenar 7 cosas")
    ok("primero lo atrasado", await t.js("tanda().slice(0,3).every(i=>i.day)&&tanda().slice(3).every(i=>!i.day)")); await t.toca('[data-a="lead"]', 900)
    for _ in range(7): await t.toca('[data-a="leadskip"]', 520)
    ok("ofrece la siguiente tanda", await t.js("$('[data-a=leadmore]').textContent") == "Seguir con 7 más", await t.js("$('#leadbody').textContent")); await t.toca('[data-a="leadmore"]', 900); ok("con otras cosas", await t.js("LEAD.q.every(id=>!LEAD.vistos.includes(id))")); await t.js("A.leadend()"); await t.pg.wait_for_timeout(500)
    ok("lo de después ya no se cuenta hoy", not await t.js("loose().some(i=>['t34','t32'].includes(i.id))")); await t.abre(600); ok("ni al abrir otra vez", not await t.js("loose().some(i=>i.id==='t34')")); await t.js("HOY=add(HOY,1)"); ok("mañana sí", await t.js("loose().some(i=>i.id==='t34')"))


async def noche(t):
    await t.abre(700); await t.js("lead()"); await t.pg.wait_for_timeout(900); ok("tarde en la noche propone mañana", (await dice(t)).startswith("¿Mañana"), await dice(t)); await t.toca('[data-a="leaddays"]', 400); await t.js("leadDia(HOY)"); await t.pg.wait_for_timeout(300); ok("hoy casi no queda", await t.js("LEAD.p.day!==HOY||LEAD.p.t>AHORA"), await dice(t))


asyncio.run(R.corre([(mover, {}), (hora, {}), (dias, {}), (estirar, {}), (teclas, {}), (gestos, {}), (todos, {}), (tandas, {}), (noche, {"ahora": "2026-12-22T23:40:00-06:00"})]))
