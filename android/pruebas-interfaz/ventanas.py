"""0.35: todas las ventanas dicen lo mismo. Cambia un recordatorio, un pendiente y una cita (mover, otro texto, hecho, borrar, deshacer) y,
sin recargar ni volver a abrir nada, lee lo que quedó dibujado en Hoy, Calendario, Recordatorios y Pendientes.

Uso: python3 android/pruebas-interfaz/ventanas.py [prueba…]
"""
import asyncio, json, os, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from banco import Revisa

R = Revisa(); ok = R.ok
HOY, MANANA = "2026-12-22", "2026-12-23"
# lo que se ve de una cosa en cada ventana, leído de la pantalla (no de los datos)
LEE = """id=>{
  const tx=(e,s)=>{const x=s?e&&e.querySelector(s):e;return x?x.textContent.replace(/\\s+/g,' ').trim():''}, q=s=>document.querySelector(s), k=`[data-key="${id}"]`, r={};
  const c=q('#cards '+k); r.hoy=c?{t:tx(c,'.cut'),h:tx(c,'.num')}:null; r.punto=!!q(`#cu-dots [data-d="${id}"]`); const t3=q(`[data-key="top-${id}"]`); r.mis3=t3?tx(t3,'.grow'):null;
  const v=q('#cal-view '+k); r.vista=CAL.view; if(!v) r.cal=null; else if(CAL.view==='dia') r.cal={t:v.classList.contains('ev')?tx(v,'b').replace(/\\d+:\\d\\d a \\d+:\\d\\d$/,''):tx(v,'.grow'),h:v.classList.contains('ev')?h12(hhmm(Math.round(parseFloat(v.style.getPropertyValue('--t'))*60))):'',d:CAL.day,x:v.classList.contains('done')};
  else if(CAL.view==='semana'){const w=v.closest('.wd');r.cal={t:tx(v,'span:last-child'),h:v.classList.contains('done')?null:tx(v,'time'),d:w?w.dataset.drop.slice(4):'',x:v.classList.contains('done')}} else {const w=v.closest('.cd');r.cal={t:tx(v,w?'b':'.grow'),h:tx(v,'time'),d:w?w.dataset.key.slice(3):'',x:false}}
  if(!v&&CAL.view==='semana'){const o=thing(id),m=o&&o.day&&q(`.wd[data-drop="day:${o.day}"] .more`);if(m)r.mas=tx(m)} // no cabe en la columna: está detrás de «+N»
  const l=s=>{const e=q(s+' '+k);if(!e)return null;const b=e.closest('.bc');if(b)return {t:tx(e),col:b.dataset.drop.slice(4)};let g=e;while(g&&!(g.classList.contains('group')||g.classList.contains('foldrow')))g=g.previousElementSibling||(g.parentElement.closest('.fold')?g.parentElement.closest('.fold').previousElementSibling:null);return {t:tx(e,'.strike'),h:tx(e,'.row > .num'),x:!!e.querySelector('.row.on'),g:tx(g,'h2')||tx(g)}};
  r.rem=l('#agb-rem'); r.pen=l('#agb-pen'); return r}"""


async def lee(t, id): return await t.js(f"({LEE})({json.dumps(id)})")


async def igual(t, que, id, k, texto=None, day=None, time="", done=False, top=False):
    """Todas las ventanas deben decir esto. Sin [texto]: ya no debe estar en ninguna."""
    r = await lee(t, id); mal = []

    def pide(v, x, si):
        if bool(x) != bool(si): mal.append(f"{v}: {'falta' if si else 'sobra'}"); return False
        return bool(si)

    def dice(v, r_, /, **e): mal.extend(f"{v}: {c}={r_.get(c)!r}, debía {y!r}" for c, y in e.items() if r_.get(c) != y and not (c == "h" and r_.get("h") is None))
    esta, h = texto is not None, (time or "").lstrip("0") if time != "00:00" else "0:00"
    if pide("Hoy", r["hoy"], esta and not done and (day == HOY or (k == "rem" and day < HOY))): dice("Hoy", r["hoy"], t=texto, h=h if day == HOY else r["hoy"]["h"])
    pide("la cortina", r["punto"], esta and day == HOY and time)
    if k == "task" and pide("Mis 3", r["mis3"], esta and top and not done): dice("Mis 3", {"t": r["mis3"]}, t=texto)
    v, en = r["vista"], esta and day and {"dia": day == HOY, "semana": "2026-12-21" <= day <= "2026-12-27", "mes": day[:7] == "2026-12" and not done}[r["vista"]]
    if v in ("semana", "mes") and esta and not day and not done: en = True   # en la bolsa «Sin fecha»
    if r.get("mas") and en: pass
    elif pide("Calendario, " + v, r["cal"], en): dice("Calendario, " + v, r["cal"], t=texto, h=h if day else r["cal"]["h"], d=day or "", x=done)
    for n, l, kk in (("Recordatorios", r["rem"], "rem"), ("Pendientes", r["pen"], "task")):
        if not pide(n, l, esta and k == kk): continue
        if "col" in l: dice(n + ", tablero", l, t=texto, col="done" if done else "todo"); continue
        dice(n, l, t=texto, x=done); d = {HOY: h or l["h"], MANANA: f"mañana {h}".strip() if k == "rem" else "mañana"}.get(day)
        if not done and d is not None and l["g"] not in ("Mañana",): dice(n, l, h=d)
        elif not done and l["g"] == "Mañana": dice(n, l, h=h)
    n = await t.js("(()=>{const c=count();return [$('#c-done').textContent,$('#c-all').textContent].map(x=>+x.slice(0,2)||+x[0]).join()===c.join()||$('#c-done').dataset.v+','+$('#c-all').dataset.v===c.join()})()")
    if not n: mal.append("la cuenta de Hoy")
    ok(f"{que} ({v})", not mal, (mal, r))


async def prepara(t, vista, tablero):
    await t.abre(600); await t.js(f"CAL.setView('{vista}');if({str(tablero).lower()})A.board();go('agenda',{{instant:true,sub:1}})"); await t.pg.wait_for_timeout(450)


async def hub(t, js):
    """Cambia algo desde la PC o por voz: llega la agenda completa, como la manda Puente.kt."""
    await t.js(f"(()=>{{const A=__A();{js};desdeApp('agenda',JSON.parse(JSON.stringify(A)))}})()"); await t.pg.wait_for_timeout(450)


async def deshacer(t): await t.toca('#toast [data-a="undo"]', 550)
def ag(i): return f"closeSheet();go('agenda',{{instant:true,sub:{i}}})"


async def recordatorio(t, vista, tablero):
    A = "Cambiar el filtro del agua"; await prepara(t, vista, tablero); await igual(t, "recordatorio: al empezar", "r5", "rem", A, MANANA, "09:00")
    await t.toca('#agb-rem [data-a="item:r5"]', 450); await t.toca('[data-a="dr:set|2026-12-22"]', 250); await t.js("DR.time='19:15';drawDR('time',1)"); await t.toca('[data-a="mv:r5"]', 700); await igual(t, "recordatorio: movido a hoy", "r5", "rem", A, HOY, "19:15")
    await hub(t, "A.items.find(i=>i.id==='r5').t='Cambiar los dos filtros'"); B = "Cambiar los dos filtros"; await igual(t, "recordatorio: otro texto desde la voz", "r5", "rem", B, HOY, "19:15")
    await t.toca('#agb-rem [data-a="done:r5"]', 950); await igual(t, "recordatorio: hecho", "r5", "rem", B, HOY, "19:15", True); await deshacer(t); await igual(t, "recordatorio: deshacer hecho", "r5", "rem", B, HOY, "19:15")
    await t.js("go('hoy',{instant:true});toCard('r5',false)"); await t.pg.wait_for_timeout(300); await t.toca('.card[data-card="r5"] [data-a="done:r5"]', 950); await igual(t, "recordatorio: hecho desde Hoy", "r5", "rem", B, HOY, "19:15", True); await deshacer(t)
    await t.js(ag(1)); await t.pg.wait_for_timeout(300); await t.manten('#agb-rem [data-drag="r5"]'); await t.lleva(220, await t.js("innerHeight") - 50); await t.suelta(800); await igual(t, "recordatorio: a la papelera", "r5", "rem"); await deshacer(t); await igual(t, "recordatorio: deshacer borrar", "r5", "rem", B, HOY, "19:15")


async def pendiente(t, vista, tablero):
    A = "Revisar la tarjeta del variador"; await prepara(t, vista, tablero); await igual(t, "pendiente: al empezar", "t31", "task", A, HOY, "10:30", top=True)
    await t.js("go('hoy',{instant:true})"); await t.pg.wait_for_timeout(250); await t.toca('[data-key="top-t31"] [data-a="item:t31"]', 450); await t.toca('[data-a="dr:day|1"]', 250); await t.toca('[data-a="mv:t31"]', 700); await igual(t, "pendiente: movido a mañana desde Hoy", "t31", "task", A, MANANA, "10:30", top=True); await deshacer(t); await igual(t, "pendiente: deshacer mover", "t31", "task", A, HOY, "10:30", top=True)
    await hub(t, "Object.assign(A.items.find(i=>i.id==='t31'),{t:'Probar la tarjeta',time:'20:00'})"); B = "Probar la tarjeta"; await igual(t, "pendiente: otro texto y hora desde la voz", "t31", "task", B, HOY, "20:00", top=True)
    await t.js(ag(2)); await t.pg.wait_for_timeout(300); await t.toca('#agb-pen [data-a="item:t31"]', 450); await t.toca('#sheet [data-a="done:t31"]', 900); await igual(t, "pendiente: hecho", "t31", "task", B, HOY, "20:00", True, top=True); await deshacer(t); await igual(t, "pendiente: deshacer hecho", "t31", "task", B, HOY, "20:00", top=True)
    await t.toca('#agb-pen [data-a="item:t31"]', 450); await t.toca('[data-a="dr:none"]', 250); await t.toca('[data-a="mv:t31"]', 700); await igual(t, "pendiente: sin fecha", "t31", "task", B, None, "", top=True)
    await t.toca('#agb-pen [data-a="item:t31"]', 450); await t.toca('#sheet [data-a="del:t31"]', 1000); await igual(t, "pendiente: borrado", "t31", "task"); await deshacer(t); await igual(t, "pendiente: deshacer borrar", "t31", "task", B, None, "", top=True)


async def cita_(t, vista, tablero):
    """Las citas viven en el calendario del teléfono: si Aurora mueve una por voz, no llega una agenda nueva."""
    await prepara(t, vista, tablero); lee_ = "(()=>{const e=$('#cal-view [data-key=e2]'),c=$('#cards [data-key=e2]');return [e?e.textContent:'',c?c.textContent:'',onDay(HOY).filter(i=>i.id==='e2').map(i=>i.t+' '+i.time).join()]})()"
    async def habla(x): await t.js("turn('cambia la comida',false)"); await t.js(x); await t.pg.wait_for_timeout(2600); await t.js("closeEar()"); await t.pg.wait_for_timeout(450); return await t.js(lee_)
    a, b, c = await habla("Object.assign(__citas[1],{t:'Comida con Ana',time:'19:00'})"); ok(f"cita: movida y con otro nombre ({vista})", "Comida con Ana" in a and "Comida con Ana" in b and "19:00" in b and c == "Comida con Ana 19:00" and await t.js("!!$('#cu-dots [data-d=e2]')"), (a, b, c))
    a, b, c = await habla("__citas.splice(1,1)"); ok(f"cita: borrada ({vista})", not a and not b and not c, (a, b, c))
    await t.js("__citas.push({id:'e2',k:'ev',t:'Junta nueva',day:HOY,time:'20:00',dur:30,note:''});desdeApp('citas')"); await t.pg.wait_for_timeout(400); a, b, c = await t.js(lee_); ok(f"cita: nueva cuando el teléfono avisa ({vista})", "Junta nueva" in a and "Junta nueva" in b, (a, b, c))


def en(f, vista, tablero):
    async def g(t): await f(t, vista, tablero)
    g.__name__ = f"{f.__name__.strip('_')}_{vista}"; return g


async def abierta(t):
    await prepara(t, "dia", False); await t.toca('#agb-rem [data-a="item:r5"]', 450); await hub(t, "Object.assign(A.items.find(i=>i.id==='r5'),{t:'Otro nombre',time:'12:00'})"); ok("la hoja abierta también cambia", await t.js("$('#sheet h1').textContent+$('#dr-time').textContent") == "Otro nombre12:00", await t.js("$('#sheet').textContent"))
    await t.toca('[data-a="dr:day|1"]', 250); await hub(t, "A.items.find(i=>i.id==='r5').t='Otro más'"); ok("sin perder lo que llevas movido", await t.js("$('#sheet h1').textContent+$('#dr-day').textContent") == "Otro másJue 24", await t.js("$('#sheet').textContent")); await hub(t, "A.items=A.items.filter(i=>i.id!=='r5')"); ok("si se borró, se cierra", not await t.js("$('#sheet').classList.contains('on')"))


asyncio.run(R.corre([(en(f, v, b), {}) for v, b in (("dia", False), ("semana", True), ("mes", False)) for f in (recordatorio, pendiente, cita_)] + [(abierta, {})]))
