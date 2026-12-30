"""0.35: limpiar las notas una por una: los gestos, las que parecen hechas, la tanda de diez, el repaso y que nada se borre antes.

«Parece hecha» compara como hub/aurora/similar.py: aquí se corren los dos con los mismos textos.
Uso: python3 android/pruebas-interfaz/limpiar.py [prueba…]
"""
import asyncio, importlib.util, itertools, json, os, sys

AQUI = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, AQUI)
from banco import Revisa

R = Revisa(); ok = R.ok
s = importlib.util.spec_from_file_location("similar", os.path.join(AQUI, "..", "..", "hub", "aurora", "similar.py")); similar = importlib.util.module_from_spec(s); s.loader.exec_module(similar)

# los pares de hub/tests/test_v027.py, con su respuesta
CASOS = [("Llevar factura a mi tía", "llevarle la factura a la tía", True), ("Comprar espuma para colchón", "comprar espuma colchon", True), ("Ir por las cosas a casa de amorcita", "ir por las cosas a casa de amorcita", True),
         ("Comprar espuma para colchón", "Comprar listón", False), ("Llamar a Oswaldo", "Llevar material a Oswaldo", False), ("", "algo", False)]
OTROS = ["Pagar la luz", "pagar luz hoy", "Pedírselo al proveedor", "pedir al proveedor", "3.20 × 2.80 m", "Medidas: 3.20 x 2.80", "Ñoños y niños", "nonos ninos", "Llevarles las facturas", "de la", "Llamar a mamá mañana", "llamarle a mama", "Cambiar batería del control", "Cambiar la batería del control remoto", "¡¡!!", "Gas", "gas gas"]

NOTAS = "D.notes=[%s];__A().notes=JSON.parse(JSON.stringify(D.notes));refresh()"
def notas(l): return NOTAS % ",".join(json.dumps({"id": f"n{n}", "n": n, "t": x, "pin": p, "w": ""}) for n, x, p in l)


async def ventana(t, l=None):
    await t.abre(700); await t.js("go('agenda',{instant:true,sub:4})"); await t.pg.wait_for_timeout(300)
    if l: await t.js(notas(l))


async def jala(t, dx, dy=0):
    t.x, t.y, _, _ = await t.caja("#lead .carta"); await t.dedo("touchStart", t.x, t.y); await t.pg.wait_for_timeout(30); await t.lleva(t.x + dx, t.y + dy, 9, 14); await t.suelta(620)


async def texto(t): return await t.js("($('.ntx')||{}).textContent")
async def aviso(t): return await t.js("$('#toast').classList.contains('on')?$('#toast').textContent:''")


async def similares(t):
    await t.abre(300)
    for a, b, si in CASOS: ok(f"igual que el hub: {a} / {b}", await t.js(f"parecidos({json.dumps(a)},{json.dumps(b)})") is si and similar.parecidos(a, b) is si)
    L = OTROS + [x for c in CASOS for x in c[:2]]; P = list(itertools.product(L, L)); js = await t.js(f"{json.dumps(P)}.map(([a,b])=>parecidos(a,b))"); mal = [p for p, x in zip(P, js) if x != similar.parecidos(*p)]; ok(f"y en {len(P)} pares más", not mal, mal[:4])


async def gestos(t):
    await ventana(t, [(1, "Fijada", True), (2, "Idea para la app", False), (3, "Comprar pilas", False), (4, "Cambiar la batería del control", False), (5, "Medidas del cuarto", False)])
    ok("el botón dice cuántas son", await t.js("$('[data-a=limpiar]').textContent") == "Limpiar 4 notas"); await t.toca('[data-a="limpiar"]', 1000); await t.limpia()
    ok("primero la que parece hecha", await texto(t) == "Cambiar la batería del control" and "Parece hecha" in await t.js("$('.hecha').textContent"), await texto(t)); await jala(t, -190); ok("a la izquierda se borra, y sigue la otra", await t.js("LIMPIA.did.get('n4')") == "borra" and await texto(t) == "Idea para la app", await texto(t))
    ok("las demás no están marcadas", not await t.js("!!$('.hecha')")); await jala(t, 190); ok("a la derecha se queda", await t.js("LIMPIA.did.get('n2')") == "queda"); await jala(t, 0, -190); ok("arriba es pendiente", await t.js("LIMPIA.did.get('n3')") == "pend"); ok("nada ha cambiado todavía", not await t.pidio("cambiar") and await t.js("D.notes.length") == 5)
    await t.toca('[data-a="limpiaatras"]', 600); ok("se puede volver a la anterior", await texto(t) == "Comprar pilas"); await t.toca('[data-a="limpia:pend"]', 800); await t.toca('[data-a="limpia:borra"]', 900); ok("también con botones, y sigue el repaso", await t.js("$$('.rep').length") == 3 and not await t.pidio("cambiar"))
    ok("la fijada no entró", not await t.js("LIMPIA.q.includes('n1')")); await t.toca('[data-a="limpiaregresa:n5"]', 500); ok("regresas solo la que quieras", await t.js("$('#leadbody .pie').textContent") == "Borrar 1 y pasar 1", await t.js("$('#leadbody .pie').textContent")); await t.toca('[data-a="limpiaya"]', 700)
    l = await t.pidio("cambiar"); ok("hasta entonces se pide", [[o["op"] for o in x[0]] for x in l] == [["to_task"], ["delete"]] and l[1][0][0]["id"] == 4 and l[1][1] is True, l); ok("quedan las que no tocaste", await t.js("D.notes.map(n=>n.id).join()") == "n1,n2,n5" and await t.js("D.items.some(i=>i.t==='Comprar pilas')")); ok("cierra y lo dice", "Una nota borrada" in await aviso(t) and not await t.js("LEAD.on"), await aviso(t))
    await t.toca('#toast [data-a="undo"]', 500); ok("deshacer regresa lo borrado", await t.js("D.notes.some(n=>n.id==='n4')"))


async def tandas(t):
    await ventana(t, [(100 + i, f"Nota {'abcdefghijklmnopqrstuvw'[i] * 4}", False) for i in range(23)]); ok("número real", await t.js("$('[data-a=limpiar]').textContent") == "Limpiar 23 notas"); await t.toca('[data-a="limpiar"]', 900); ok("de diez en diez", await t.js("$$('.steps i').length") == 10)
    for i in range(10): await t.toca(f'[data-a="limpia:{"borra" if i < 4 else "queda"}"]', 520)
    ok("el repaso cuenta", "Se borran 4" in await t.js("$('.repaso').textContent") and "6 se quedan" in await t.js("$('.repaso').textContent"), await t.js("$('.repaso').textContent")); await t.toca('[data-a="limpiaya"]', 600); ok("sigues o lo dejas", await t.js("$('#leadsay').textContent") == "Quedan 13." and await t.js("!!$('[data-a=limpiamas]')&&D.notes.length===19"), await t.js("$('#leadbody').textContent"))
    r = await t.js("(()=>{const a=$('#toast').getBoundingClientRect(),b=$('#leadbody .pie').getBoundingClientRect();return a.bottom<=b.top+1})()"); ok("el aviso no tapa los botones", r); await t.toca('[data-a="limpiamas"]', 900); ok("sigue con otras", await t.js("LIMPIA.q.length===10&&LIMPIA.q.every(id=>!LIMPIA.vistas.includes(id))")); await t.toca('[data-a="leadend"]', 600); ok("dejarlo no toca nada", await t.js("D.notes.length") == 19)


async def medias(t):
    await ventana(t); await t.toca('[data-a="limpiar"]', 900); await t.limpia(); await t.toca('[data-a="limpia:borra"]', 700); await t.toca('[data-a="limpia:borra"]', 700); x = await texto(t); await t.js("atras()"); await t.pg.wait_for_timeout(600)
    ok("cerrar a medias no borra", not await t.pidio("cambiar") and await t.js("D.notes.length===6&&!LEAD.on") and "No se borró nada" in await aviso(t), await aviso(t)); await t.pg.wait_for_timeout(300); await t.toca('[data-a="limpiar"]', 900); ok("y al volver sigue donde ibas", await texto(t) == x and await t.js("$$('.steps i.on').length") == 2, await texto(t))
    await t.js("desdeApp('agenda',{...JSON.parse(JSON.stringify(__A())),notes:__A().notes.filter(n=>n.id!=='n64')})"); await t.toca('[data-a="limpia:queda"]', 700)
    while await t.js("!!$('[data-a=\"limpia:queda\"]')"): await t.toca('[data-a="limpia:queda"]', 600)
    ok("una nota que se fue por otro lado no estorba", await t.js("!!$('.repaso')&&!LIMPIA.q.includes('n64')"))


async def fijadas(t):
    await ventana(t, [(1, "Fijada", True)]); ok("con puras fijadas no hay botón", not await t.js("!!$('[data-a=limpiar]')")); await t.js(notas([(1, "Fijada", True), (2, "Suelta", False)])); ok("con una lo dice bien", await t.js("$('[data-a=limpiar]').textContent") == "Limpiar una nota")


async def chica(t):
    larga = "Nota muy larga. " * 60; await ventana(t, [(2, larga, False), (3, "Corta", False)]); await t.toca('[data-a="limpiar"]', 900); ok("en pantalla chica los botones se leen completos", await t.js("$$('.limpia3 .b').every(b=>b.scrollWidth<=b.clientWidth)"))
    ok("una nota larga se lee bajando, sin tapar los botones", await t.js("(()=>{const m=$('#leadbody .medio');return m.scrollHeight>m.clientHeight&&m.style.touchAction==='pan-y'&&m.getBoundingClientRect().bottom<=$('#leadbody .pie').getBoundingClientRect().top+1})()")); t.x, t.y = 180, 330; await t.dedo("touchStart", t.x, t.y); await t.lleva(180, 230); await t.suelta(400); ok("bajar no la vuelve pendiente", not await t.js("LIMPIA.did.size") and await t.js("$('#leadbody .medio').scrollTop") > 40)
    t.x, t.y = 90, 330; await t.dedo("touchStart", t.x, t.y); await t.lleva(290, 330, 9, 14); await t.suelta(700); ok("y de lado sí responde", await t.js("LIMPIA.did.get('n2')") == "queda")


asyncio.run(R.corre([(similares, {}), (gestos, {}), (tandas, {}), (medias, {}), (fijadas, {}), (chica, {"w": 360, "h": 640})]))
