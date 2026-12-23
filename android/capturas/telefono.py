"""Maneja un teléfono virtual con una app hecha en WebView: encuentra las cosas por dentro (DevTools) y las toca por fuera (adb).

El emulador es una compilación de pruebas de Android, así que su WebView deja mirar por dentro sin cambiar la app.
"""
import json, os, re, subprocess, time

import websocket   # pip install websocket-client


class Telefono:
    def __init__(s, paquete, salida="salida"):
        s.paq, s.salida, s.ws, s.n, s.bien, s.fallas, s.errores = paquete, salida, None, 0, 0, [], []
        os.makedirs(salida, exist_ok=True)

        s.alcaer = lambda: None   # qué apagar si se muere el emulador

    # ----- adb
    def adb(s, *a, ok=True, bin=False):
        for _ in range(15):
            r = subprocess.run(["adb", *a], capture_output=True)
            if not r.returncode or not re.search(rb"device offline|no devices|device '.*' not found", r.stderr): break
            time.sleep(3)
        else:   # 45 s sin contestar: se murió el emulador, no la app. El flujo de GitHub lo ve y prueba con otro
            print("EL EMULADOR DEJÓ DE RESPONDER", flush=True); open(f"{s.salida}/emulador-caido", "w").close(); s.alcaer(); os._exit(75)
        if ok and r.returncode: raise SystemExit(f"adb {' '.join(a)}: {r.stderr.decode()} {r.stdout.decode()}")
        return r.stdout if bin else r.stdout.decode("utf-8", "replace")

    def sh(s, c): return s.adb("shell", c, ok=False)
    def foto(s, n):
        """Una captura; si el emulador la corta a medias, se descarta."""
        d = s.adb("exec-out", "screencap", "-p", ok=False, bin=True)
        if d.endswith(b"IEND\xaeB`\x82"): open(f"{s.salida}/{n}.png", "wb").write(d); print("foto", n)
        else: print("foto", n, "(no salió)")

    def pid(s): return s.sh(f"pidof {s.paq}").strip().split(" ")[0]
    def alfrente(s): return s.paq in s.sh("dumpsys window | grep -E mCurrentFocus")
    def regresa(s, pausa=1.2): s.sh("input keyevent BACK"); time.sleep(pausa)

    def revisa(s, que, si, extra=""):
        if si: s.bien += 1
        else: s.fallas.append(que)
        print("bien" if si else "MAL ", que, "" if si else str(extra)[:900], flush=True)

    def prepara(s):
        """Deja quieto al emulador: sin la tienda (se actualiza y cierra la app), sin su lanzador (se traba y su aviso tapa la pantalla) y sin avisos de «no responde»."""
        s.adb("root", ok=False); time.sleep(3); s.adb("wait-for-device")
        for p in ("com.android.vending", "com.google.android.apps.nexuslauncher"): s.sh(f"pm disable-user --user 0 {p}")
        s.sh("settings put global hide_error_dialogs 1"); s.sh("settings put global anr_show_background 0"); s.sh("cmd uimode night yes"); s.sh("cmd uimode night no"); time.sleep(8); print("fecha", s.sh("date").strip())

    def porque(s):
        """Por qué Android cerró la app, según él mismo (dumpsys activity exit-info), y lo que quedó escrito cerca."""
        r = s.sh(f"dumpsys activity exit-info {s.paq}"); print("      " + "\n      ".join(re.sub(r"\s+", " ", x)[:420] for x in re.findall(r"ApplicationExitInfo #\d+:.*?(?=ApplicationExitInfo #|\Z)", r, re.S)[:3]))
        for l in s.sh("logcat -b all -d").splitlines():
            if re.search(r"E AndroidRuntime|Fatal signal|>>> " + re.escape(s.paq) + r"|" + re.escape(s.paq) + r".*(depends on provider|has died|ANR)|(Killing|ANR in).*" + re.escape(s.paq) + r"|Render process|renderer", l): print("     ", l[:260])

    # ----- abrir y mirar por dentro
    def abre(s, extra="", espera=60):
        s.sh(f"am start -n {s.paq}/.MainActivity {extra}"); s.conecta(espera)

    def conecta(s, espera=60):
        s.ws = None; fin = time.time() + espera
        while time.time() < fin:
            p = s.pid()
            if p:
                s.adb("forward", "tcp:9222", f"localabstract:webview_devtools_remote_{p}", ok=False)
                try:
                    l = json.loads(subprocess.run(["curl", "-s", "-m", "5", "http://127.0.0.1:9222/json"], capture_output=True).stdout or b"[]")
                    u = next(x["webSocketDebuggerUrl"] for x in l if "interfaz" in x["url"])
                    s.ws = websocket.create_connection(u, timeout=20, suppress_origin=True); s.pidws = p; s.cdp("Runtime.enable"); s.cdp("Log.enable")
                    s.cdp("Runtime.evaluate", expression="if(!window.__p){window.__p={max:0,t:performance.now()};setInterval(()=>{const n=performance.now();if(n-__p.t>__p.max){__p.max=n-__p.t;__p.donde=typeof PAGES!=='undefined'?PAGES[cur]:''}__p.t=n},40)}"); return
                except Exception as e: err = e
            time.sleep(1)
        s.porque(); open(f"{s.salida}/registro.txt", "w").write(s.sh("logcat -b all -d"))
        raise SystemExit(f"no pude mirar dentro de la app: {err if p else 'no está abierta'}")

    def cdp(s, m, **p):
        s.n += 1; s.ws.send(json.dumps({"id": s.n, "method": m, "params": p}))
        while True:
            r = json.loads(s.ws.recv())
            if r.get("method") == "Runtime.exceptionThrown": s.errores.append(json.dumps(r["params"]["exceptionDetails"])[:400])
            elif r.get("method") == "Log.entryAdded" and r["params"]["entry"]["level"] == "error": s.errores.append(r["params"]["entry"]["text"][:300])
            if r.get("id") == s.n: return r.get("result", {})

    def js(s, e):
        """Evalúa [e] en la interfaz. Si Android cerró la app (los servicios de Google se actualizan y se la llevan), la reabre."""
        for _ in range(3):
            t0 = time.time()
            try:
                if s.pid() != s.pidws: raise OSError("se cerró")
                r = s.cdp("Runtime.evaluate", expression=e, returnByValue=True, awaitPromise=True)
                if "exceptionDetails" in r: raise ValueError(r["exceptionDetails"].get("exception", {}).get("description", "error"))
                return r["result"].get("value")
            except (OSError, websocket.WebSocketException) as x:
                time.sleep(1.5)
                if s.pid() == s.pidws: print(f"   (Android rehizo la ventana o se cortó la conexión: {type(x).__name__} tras {time.time() - t0:.1f} s; la retomo)"); s.conecta(); continue
                print("  (la app se cerró sola; la abro otra vez)"); s.porque(); s.abre(); s.espera("entering===1", 30)
        raise SystemExit("la app no se queda abierta")

    def espera(s, e, seg=30):
        fin = time.time() + seg
        while time.time() < fin:
            try:
                if s.js(f"!!({e})"): return True
            except ValueError: pass   # la página todavía no termina de cargar
            time.sleep(.4)
        return False

    def rehace(s, veces=(.3, .7, 1.1, 1.6, 2.4)):
        """Android rehace la ventana a medio arranque (aquí, cambiando los botones de navegación): la app no debe cerrarse."""
        cierres = lambda: [x for x in s.sh("logcat -d").splitlines() if "E AndroidRuntime" in x]; antes = len(cierres()); barra = "com.android.internal.systemui.navbar."
        for t in veces:
            s.sh(f"am force-stop {s.paq}"); s.sh(f"am start -n {s.paq}/.MainActivity"); time.sleep(t)
            s.sh(f"cmd overlay enable-exclusive --category {barra}threebutton"); time.sleep(5); s.sh(f"cmd overlay enable-exclusive --category {barra}gestural"); time.sleep(3)
        l = cierres()[antes:]; s.revisa("rehacer la ventana al arrancar no la cierra", not l, "\n".join(x[33:] for x in l[:9]))
        print("   veces que Android la rehizo:", s.sh("logcat -d | grep -c 'finishDrawing of relaunch.*" + s.paq + "'").strip())

    def pelicula(s, abrir, n=9):
        """Repite la entrada con la app ya cargada y la retrata: así se ve la película, no la espera del emulador."""
        js = s.js; js("window.__f=0;window.__t=performance.now();if(!window.__cf){window.__cf=1;(function f(){__f++;requestAnimationFrame(f)})()};0"); js("prefs.visto='';" + abrir + ";0")
        for i in range(n): s.foto(f"30-entrada-{i}")
        print("cuadros por segundo en la entrada:", js("Math.round(__f/(performance.now()-__t)*1000)")); s.espera("entering===1", 20)

    def memoria(s, donde):
        """Cuánta memoria usa la app, en MB. No se le pregunta al motor del WebView: «dumpsys meminfo» lo tira (error 11), y parecía culpa de la app."""
        r = s.sh(f"dumpsys meminfo {s.paq}"); m = re.search(r"TOTAL PSS:\s+([\d,]+)", r); print(f"   memoria {donde}: {int(m[1].replace(',', '')) // 1024 if m else '?'} MB", flush=True)

    # ----- tocar
    def toca(s, sel, pausa=1.0):
        """Toca de verdad lo que cumple [sel]. Con «texto:…», el botón que dice eso."""
        q = json.dumps(sel)
        busca = """(q=>{const L=q.startsWith('texto:')?[...document.querySelectorAll('button,[data-a]')].filter(e=>e.textContent.trim()===q.slice(6)):[...document.querySelectorAll(q)];
          for(const e of L){let r=e.getBoundingClientRect();if(!r.width)continue;if(r.left>-2&&r.left<innerWidth&&(r.bottom>innerHeight-150||r.top<60)){e.scrollIntoView({block:'center',behavior:'instant'});r=e.getBoundingClientRect()}
          const h=document.elementFromPoint(r.left+r.width/2,r.top+r.height/2);if(h&&(e.contains(h)||h.contains(e)))return [(r.left+r.width/2)*devicePixelRatio,(r.top+r.height/2)*devicePixelRatio]}return null})(%s)""" % q
        fin = time.time() + 12; p = None
        while not p and time.time() < fin:
            p = s.js(busca)
            if not p: time.sleep(.5)
        if not p: s.revisa("tocar " + sel, False, "no está o algo lo tapa"); return False
        s.sh(f"input tap {round(p[0])} {round(p[1])}"); time.sleep(pausa); return True

    def fin(s, extra=""):
        r = s.sh("logcat -d"); open(f"{s.salida}/registro.txt", "w").write("\n".join(l for l in r.splitlines() if re.search(r"chromium|FATAL|AndroidRuntime: |" + re.escape(s.paq), l) and "uiautomator" not in l))
        s.revisa("sin cierres inesperados", "FATAL EXCEPTION" not in r, [l for l in r.splitlines() if "AndroidRuntime" in l and "E " in l][:12]); s.revisa("el motor del WebView no se cayó", "crash detected" not in r); s.revisa("sin errores en la interfaz", not s.errores, s.errores[:5])

    def resumen(s):
        print(f"\n{s.bien} bien, {len(s.fallas)} mal", s.fallas); open(f"{s.salida}/resultado.txt", "w").write(f"{s.bien} bien, {len(s.fallas)} mal\n" + "\n".join(s.fallas) + "\n"); return 1 if s.fallas else 0
