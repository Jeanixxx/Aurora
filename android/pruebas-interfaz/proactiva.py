"""0.35: lo que Aurora deja listo: la fecha sugerida, el botón del siguiente paso y cuánto se puede gastar hoy.

Uso: python3 android/pruebas-interfaz/proactiva.py [prueba…]
"""
import asyncio, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from banco import Revisa

R = Revisa(); ok = R.ok
LINEA = "Hoy puedes gastar $120.50, hasta el jueves 14"


async def ir(t, i): await t.js(f"closeSheet();go('agenda',{{instant:true,sub:{i}}})"); await t.pg.wait_for_timeout(300)
async def aviso(t): return await t.js("$('#toast').classList.contains('on')?$('#toast').textContent:''")
async def ultimo(t): return (await t.pidio("cambiar"))[-1][0]


async def sugerida(t):
    await t.abre(700); await t.js("toCard('t61',false)"); await t.pg.wait_for_timeout(200); ok("la tarjeta dice sugerida", "sugerida" in await t.js("$('.card.on').textContent"))
    await ir(t, 2); ok("en la lista se ve distinta", await t.js("$$('#agb-pen .sug').length") == 3 and "sugerida" in await t.js("$('[data-a=\"sugiere:t62\"]').textContent")); await t.toca('[data-a="sugiere:t62"]', 600); c = (await ultimo(t))[0]
    ok("un toque la acepta", c["op"] == "schedule" and c["id"] == 62 and c["data"]["day"] == "2026-12-23", c); ok("y deja de ser sugerida", not await t.js("get('t62').suggested") and await t.js("$$('#agb-pen .sug').length") == 2)
    await t.toca('[data-a="item:t66"]', 500); ok("abierta también lo dice", await t.js("$('#dr-day').textContent") == "Sáb 26 sugerida" and await t.js("!!$('#sheet [data-a=\"sugiere:t66\"]')"), await t.js("$('#dr-day').textContent")); await t.toca('[data-a="dr:day|1"]', 300); ok("al cambiarla ofrece mover", await t.js("$('#dr-go').textContent") == "Mover" and "sugerida" not in await t.js("$('#dr-day').textContent")); await t.toca('[data-a="mv:t66"]', 700); c = (await ultimo(t))[0]; ok("se cambia", c["data"]["day"] == "2026-12-27", c)
    await ir(t, 0); ok("en el día va punteada", await t.js("!!$('.ev.sugd[data-key=t61]')")); await t.js("CAL.setView('mes')"); await t.pg.wait_for_timeout(400); ok("y en el mes lo dice", await t.js("$('.cl[data-key=t61] time').textContent") == "sugerida 19:00")


async def mensaje(t):
    await t.abre(700); await t.js("toCard('t61',false)"); await t.pg.wait_for_timeout(200); await t.toca('.card.on [data-a="paso:t61"]', 600); ok("primero se ve, no se manda", not await t.pidio("paso") and await t.js("$('#sheet h1').textContent") == "Para Rosa" and "¿Paso a dejarlo o lo recoges?" in await t.js("$('#pasotext').value"))
    await t.js("$('#pasotext').value='  '"); await t.toca('[data-a="pasoenvia:t61"]', 300); ok("vacío no sale", not await t.pidio("paso")); await t.js("$('#pasotext').value='Hola Rosa, ya está listo.'"); await t.toca('[data-a="pasoenvia:t61"]', 600)
    ok("sale lo que dejaste escrito", (await t.pidio("paso")) == [[{"kind": "message", "who": "Rosa", "text": "Hola Rosa, ya está listo."}]], await t.pidio("paso")); ok("no dice «enviado»: solo se abrió el chat", "Falta tocar enviar" in await aviso(t) and "Enviado" not in await aviso(t), await aviso(t))


async def falla(t):
    await t.abre(700); await t.js("openItem('t61')"); await t.pg.wait_for_timeout(450); await t.toca('#sheet [data-a="paso:t61"]', 600); await t.toca('[data-a="pasoenvia:t61"]', 400)
    ok("si no se pudo, dice por qué y no pierde el texto", await t.js("$('#pasono').textContent") == "No encuentro a Rosa." and await t.js("$('#pasotext').value.startsWith('Hola Rosa')") and "Enviado" not in await aviso(t)); await t.js("closeSheet()"); await t.pg.wait_for_timeout(400); await t.js("openItem('t62')"); await t.pg.wait_for_timeout(450); await t.toca('#sheet [data-a="paso:t62"]', 500); ok("la llamada también", "No encuentro a Rosa" in await aviso(t))


async def pasos(t):
    await t.abre(700); await t.js("openItem('t62')"); await t.pg.wait_for_timeout(450); await t.toca('#sheet [data-a="paso:t62"]', 600); ok("llamar", (await t.pidio("paso"))[-1] == [{"kind": "call", "who": "Proveedor", "text": ""}] and "Llamando a Proveedor" in await aviso(t), await aviso(t)); await t.js("openItem('t63')"); await t.pg.wait_for_timeout(450); ok("cada uno con su nombre", await t.js("$('#sheet [data-a=\"paso:t63\"]').textContent") == "Cómo llegar"); await t.toca('#sheet [data-a="paso:t63"]', 600); ok("ir", (await t.pidio("paso"))[-1][0]["who"] == "Taller de moldes, Centro")
    await t.js("openItem('t64')"); await t.pg.wait_for_timeout(450); await t.toca('#sheet [data-a="paso:t64"]', 600); c = await ultimo(t); ok("pasa a las compras", [o["op"] for o in c] == ["add", "delete"] and c[0]["data"]["list"] == "compras" and c[1]["id"] == 64 and await t.js("D.shop.some(s=>s.t==='Cinta de aislar')&&!get('t64')"), c); await t.toca('#toast [data-a="undo"]', 500); ok("deshacer regresa las dos", await t.js("!!get('t64')&&!D.shop.some(s=>s.t==='Cinta de aislar')"))
    await t.js("openItem('t65')"); await t.pg.wait_for_timeout(450); await t.toca('#sheet [data-a="paso:t65"]', 600); await t.toca('[data-a="setday:t65|2026-12-29"]', 600); ok("agendar: el día y luego la hora", await t.js("!!$('#sheet .wheel')")); await t.js("$('[data-wheel=h]').scrollTop=11*52"); await t.pg.wait_for_timeout(350); await t.toca('#wheelok', 500); await t.toca('[data-a="mv:t65"]', 700); c = (await ultimo(t))[0]; ok("queda agendado", c["data"]["day"] == "2026-12-29" and c["data"]["time"] == "11:00", c)


async def gasto(t):
    await t.abre(700); ok("sin dato, el mosaico de siempre", await t.js("!$('[data-key=gasto]')&&$('#tiles [data-a=money]').textContent==='Dinero$3,258'")); await t.js(f"desdeApp('gasto',{{today:120.5,until:'2027-01-14',line:'{LINEA}'}})"); await t.pg.wait_for_timeout(300); ok("enseña cuánto puede gastar", LINEA in await t.js("$('[data-key=gasto]').textContent") and await t.js("$$('#tiles [data-a=money]').length") == 1)
    ok("se ve sin bajar", await t.js("$('[data-key=gasto]').getBoundingClientRect().bottom<innerHeight-dockH()")); await t.toca('[data-key="gasto"]'); ok("abre Ábaco", len(await t.pidio("abaco")) == 1); await t.js("desdeApp('gasto',null)"); await t.pg.wait_for_timeout(300); ok("si se va el dato, regresa", not await t.js("!!$('[data-key=gasto]')"))


async def chica(t):
    await t.abre(700); await t.js("toCard('t61',false)"); await t.pg.wait_for_timeout(200); ok("en pantalla chica caben los dos botones", await t.js("(()=>{const [a,b]=$$('.card.on > div .b').map(e=>e.getBoundingClientRect()),c=$('.card.on').getBoundingClientRect();return b.left-a.right>=8&&b.right<=c.right})()"))


async def sinnada(t):
    await t.abre(700); await ir(t, 2); ok("sin campos nuevos todo se ve igual", not await t.js("!!$('.sug,.sugd,[data-a^=\"paso:\"]')")); await t.js("D.items.push({id:'t700',n:700,k:'task',t:'Algo',step:{kind:'raro',label:'X'}});refresh();openItem('t700')"); await t.pg.wait_for_timeout(400); ok("un paso desconocido no se ofrece", not await t.js("!!$('[data-a^=\"paso:\"]')"))


P = {"propone": True}
asyncio.run(R.corre([(sugerida, P), (mensaje, P), (falla, {**P, "sinpaso": "No encuentro a Rosa."}), (pasos, P), (gasto, {}), (sinnada, {}), (chica, {**P, "w": 360, "h": 640})]))
