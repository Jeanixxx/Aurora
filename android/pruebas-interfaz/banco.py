"""0.32: abre la interfaz de la app en Chrome con un teléfono de mentira (nativo.js) y deja tocarla, medirla y retratarla.

Lo usan capturas.py (todas las ventanas) y acciones.py (que cada botón pida al teléfono lo que debe).
"""
import json, mimetypes, os, sys
from playwright.async_api import async_playwright

AQUI = os.path.dirname(os.path.abspath(__file__))
INTERFAZ = os.path.join(AQUI, "..", "app", "src", "main", "assets", "interfaz")
ORIGEN = "https://appassets.androidplatform.net/interfaz/"   # la misma dirección que usa la app: así se prueba también la CSP
CHROME = os.environ.get("CHROME", "/usr/bin/google-chrome")


class Telefono:
    def __init__(s, pg, cdp, salida): s.pg, s.c, s.salida, s.err = pg, cdp, salida, []

    async def abre(s, espera=900, entrada=False):
        await s.pg.goto("about:blank"); await s.pg.goto(ORIGEN + "index.html")
        if not entrada: await s.pg.wait_for_timeout(250); await s.js("skipIn()")
        await s.pg.wait_for_timeout(espera)

    async def foto(s, n): await s.pg.screenshot(path=os.path.join(s.salida, n + ".png"))
    async def js(s, e): return await s.pg.evaluate(e)
    async def dedo(s, ty, x=None, y=None): await s.c.send("Input.dispatchTouchEvent", {"type": ty, "touchPoints": [] if x is None else [{"x": x, "y": y, "id": 1}]})

    async def caja(s, sel):
        """Dónde está algo que de verdad se puede tocar (a la vista y sin nada encima)."""
        b = await s.pg.evaluate("""q=>{const L=[...document.querySelectorAll(q)];for(const e of L){let r=e.getBoundingClientRect();if(!r.width)continue;if(r.left>-2&&r.left<innerWidth&&(r.bottom>innerHeight-150||r.top<90)){e.scrollIntoView({block:'center',behavior:'instant'});r=e.getBoundingClientRect()}const h=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);if(h&&(e.contains(h)||h.contains(e)))return [r.left+r.width/2,r.top+r.height/2,r.width,r.height]}return null}""", sel)
        assert b, "no se puede tocar " + sel
        return b

    async def toca(s, sel, pausa=520):
        x, y, _, _ = await s.caja(sel); await s.dedo("touchStart", x, y); await s.pg.wait_for_timeout(40); await s.dedo("touchEnd"); await s.pg.wait_for_timeout(pausa)

    async def manten(s, sel, ms=480): s.x, s.y, _, _ = await s.caja(sel); await s.dedo("touchStart", s.x, s.y); await s.pg.wait_for_timeout(ms)

    async def lleva(s, x, y, n=14, w=16):
        for i in range(1, n + 1): await s.dedo("touchMove", s.x + (x - s.x) * i / n, s.y + (y - s.y) * i / n); await s.pg.wait_for_timeout(w)
        s.x, s.y = x, y

    async def suelta(s, pausa=700): await s.dedo("touchEnd"); await s.pg.wait_for_timeout(pausa)

    async def desliza(s, dx, y=500):
        w = await s.js("innerWidth"); x = w / 2 - dx / 2; s.x, s.y = x, y; await s.dedo("touchStart", x, y); await s.lleva(x + dx, y, 8, 14); await s.suelta(900)

    async def pidio(s, que): return await s.js(f"window.__log.filter(x=>x[0]==={json.dumps(que)}).map(x=>x.slice(1))")
    async def limpia(s): await s.js("window.__log.length=0")


class Revisa:
    """Lleva la cuenta de lo que salió bien y mal en un archivo de pruebas, y lo corre: await Revisa().corre([(prueba, cfg)…])."""
    def __init__(s): s.bien, s.mal = 0, []

    def ok(s, que, si, extra=""):
        if si: s.bien += 1
        else: s.mal.append(que); print("MAL ", que, str(extra)[:500])

    async def corre(s, pruebas):
        err = []
        for f, cfg in pruebas:
            if len(sys.argv) > 1 and f.__name__ not in sys.argv[1:]: continue
            kw = dict(cfg); ops = {k: kw.pop(k) for k in ("ahora", "w", "h", "quieto", "pre") if k in kw}
            try: err += await con(f, cfg=kw, salida=os.environ.get("SALIDA", "salida"), dpr=1, **ops)
            except Exception as e: s.mal.append(f"{f.__name__} se detuvo: {e}"); print("SE DETUVO", f.__name__, str(e)[:700])
        s.ok("sin errores en la interfaz", not err, err); print(f"\n{s.bien} bien, {len(s.mal)} mal"); [print(" -", m[:200]) for m in s.mal]; sys.exit(1 if s.mal else 0)


async def con(fn, salida="salida", cfg=None, pre="", w=443, h=986, dpr=2, quieto=False, ahora="2026-12-22T17:37:00-06:00"):
    os.makedirs(salida, exist_ok=True)
    async with async_playwright() as p:
        b = await p.chromium.launch(executable_path=CHROME if os.path.exists(CHROME) else None)
        c = await b.new_context(viewport=dict(width=w, height=h), device_scale_factor=dpr, has_touch=True, is_mobile=True, reduced_motion="reduce" if quieto else "no-preference", locale="es-MX", timezone_id="America/Mexico_City")

        async def ruta(r):
            u = r.request.url
            f = os.path.join(INTERFAZ, u[len(ORIGEN):].split("?")[0]) if u.startswith(ORIGEN) else ""
            if f and os.path.exists(f): await r.fulfill(status=200, content_type=mimetypes.guess_type(f)[0] or "font/woff2", body=open(f, "rb").read())
            else: print("PIDE FUERA", u); await r.abort()

        await c.route("**/*", ruta); await c.clock.set_fixed_time(ahora)   # antes que nativo.js: sus fechas salen de este reloj
        await c.add_init_script(f"window.__cfg={json.dumps(cfg or {})};{pre};" + open(os.path.join(AQUI, "nativo.js")).read())
        pg = await c.new_page()
        t = Telefono(pg, await c.new_cdp_session(pg), salida)
        pg.on("pageerror", lambda e: (t.err.append(str(e)), print("ERROR", str(e)[:300], (e.stack or "")[:400])))
        pg.on("console", lambda m: m.type == "error" and (t.err.append(m.text), print("CONSOLA", m.text[:300])))
        try: await fn(t)
        finally: await b.close()
        return t.err
