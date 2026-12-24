"""0.32: recorre Aurora en un teléfono virtual contra el hub de verdad (hub_de_prueba.py) y revisa, en la base del hub, que lo hecho quedó.

Uso: python3 recorrido.py <apk de prueba (debug)> <carpeta de salida>
Deja las capturas, resultado.txt (cuántas bien y cuáles mal) y registro.txt. Sale con error si algo falló.
"""
import json, os, shutil, subprocess, sys, time, urllib.request

import botones
from telefono import Telefono

APK, SALIDA = sys.argv[1], os.path.abspath(sys.argv[2])
PAQ, AQUI, CLAVE = "com.aurora", os.path.dirname(os.path.abspath(__file__)), "hub-de-muestra"
T = Telefono(PAQ, SALIDA); adb, sh, foto, js, toca, revisa = T.adb, T.sh, T.foto, T.js, T.toca, T.revisa
hub = None
T.alcaer = lambda: hub and hub.kill()
shutil.rmtree("/tmp/hub-de-prueba", ignore_errors=True)   # siempre con la base recién hecha


# ----- el hub
def prende():
    global hub
    hub = subprocess.Popen([sys.executable, os.path.join(AQUI, "hub_de_prueba.py"), "/tmp/hub-de-prueba", "8765"], stdout=open(f"{SALIDA}/hub.log", "a"), stderr=subprocess.STDOUT, env={**os.environ, "TZ": "America/Mexico_City"})
    for _ in range(40):
        try: pide("/ping"); return
        except Exception: time.sleep(.5)
    raise SystemExit("el hub de prueba no arrancó: " + open(f"{SALIDA}/hub.log").read()[-1500:])


def apaga(): hub.terminate(); hub.wait()


def pide(ruta):
    r = urllib.request.Request("http://127.0.0.1:8765" + ruta, headers={"Authorization": "Bearer " + CLAVE})
    return json.loads(urllib.request.urlopen(r, timeout=20).read())


def tareas(col): return [t["text"] for t in pide("/board?days=120")["tasks"][col]]
def recordatorios(): return [r["text"] for r in pide("/board?days=120")["reminders"]]
def notas(): return [n["text"] for n in pide("/notes")["notes"]]


def enhub(que, f, seg=25):
    fin = time.time() + seg
    while time.time() < fin:
        if f(): revisa(que, True); return
        time.sleep(1)
    revisa(que, False, {k: tareas(k) for k in ("todo", "doing", "done")} | {"rec": recordatorios(), "notas": notas()})


# ----- la pantalla
donde = lambda: js("PAGES[cur]+' '+AG.tab+' '+Math.round(pager.scrollLeft/pager.clientWidth*100)/100")
def en(que, e, seg=8): revisa(que, T.espera(e, seg), donde())


def desliza(hacia, que, e, y=.62):
    """Un deslizamiento con el dedo y lo que debe quedar a la vista. El emulador a veces pierde casi todo el movimiento (1 de cada 7): se vale repetir una vez."""
    w, h = js("[innerWidth*devicePixelRatio,innerHeight*devicePixelRatio]"); a, b = (w * .9, w * .1) if hacia == "izq" else (w * .1, w * .9)
    for vez in range(3):
        de = js("pager.scrollLeft"); sh(f"input swipe {int(a)} {int(h * y)} {int(b)} {int(h * y)} 260"); time.sleep(1.6)
        if abs(js("pager.scrollLeft") - de) > 5: break
        print("   (el emulador perdió el movimiento; otra vez)")
    revisa(que, js(f"!!({e})"), donde())


def escribe(t):
    """Escribe con el teclado de Android y envía. adb no escribe acentos."""
    toca("#say", 1.5); sh("input text '" + t.replace(" ", "%s") + "'"); time.sleep(1)


sh("settings put global auto_time_zone 0"); sh("cmd alarm set-timezone America/Mexico_City"); T.prepara()
prende(); print(adb("install", "-r", "-g", APK))
# la dirección y la contraseña del hub de prueba, como si ya las hubiera guardado (10.0.2.2 es la máquina que corre el emulador)
open("/tmp/aurora.xml", "w").write(f"<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map><string name=\"base\">http://10.0.2.2:8765</string><string name=\"token\">{CLAVE}</string></map>\n")
adb("push", "/tmp/aurora.xml", "/data/local/tmp/aurora.xml"); sh(f"run-as {PAQ} mkdir -p shared_prefs; cat /data/local/tmp/aurora.xml | run-as {PAQ} sh -c 'cat > shared_prefs/aurora.xml'")

# recién instalada, el emulador cambia un ajuste y rehace la ventana: se le deja pasar antes de empezar a tocar
sh(f"am start -n {PAQ}/.MainActivity"); time.sleep(30); sh(f"am force-stop {PAQ}"); time.sleep(2)
sh("logcat -c"); sh(f"am start -n {PAQ}/.MainActivity")
for i in range(12): foto(f"01-entrada-{i:02}")
T.conecta(); revisa("abre en Hoy con lo del hub", T.espera("entering===1&&D.loaded&&PAGES[cur]==='hoy'&&$('#tiles').textContent.includes('variador')", 70), donde()); time.sleep(3); foto("02-hoy"); T.memoria("al abrir")
revisa("las ventanas no se enciman", js("Math.abs($('#p-agenda').getBoundingClientRect().width-ancho()*5)<1"), js("[$('#p-agenda').getBoundingClientRect().width,ancho()]"))
for k, n in [("aurora", "03-aurora"), ("coche", "04-coche"), ("tu", "05-tu"), ("agenda", "06-calendario")]: toca(f'#nav [data-a="go:{k}"]', 1.8); foto(n); en("abre " + k, f"PAGES[cur]==='{k}'")
for v in ("semana", "mes"): toca(f'[data-a="view:{v}"]', 1.6); foto("07-" + v); en("calendario: " + v, f"CAL.view==='{v}'")
toca('[data-a="view:dia"]', 1.4)

# deslizar: dentro de Agenda recorre sus ventanas; fuera, las principales
toca('[data-a="tab:rem"]', 1.6); foto("08-recordatorios"); en("pestaña Recordatorios", "AG.tab==='rem'")
EN = "PAGES[cur]==='agenda'&&AG.tab==='%s'"
for k, n in [("pen", "09-pendientes"), ("com", "10-compras"), ("not", "11-notas")]: desliza("izq", f"deslizar en Agenda llega a {n[3:]}", EN % k); foto(n)
for k in ("com", "pen", "rem", "cal"): desliza("der", f"de regreso a {k}", EN % k)
T.regresa(1.8); en("regresar lleva a Hoy", "PAGES[cur]==='hoy'"); desliza("der", "deslizar en Hoy va a Aurora", "PAGES[cur]==='aurora'"); desliza("izq", "y de vuelta a Hoy", "PAGES[cur]==='hoy'")
desliza("izq", "de Hoy a la Agenda", EN % "cal"); js("go('hoy')"); time.sleep(1)
print("cuadros en 3 s, en reposo:", js("new Promise(r=>{let n=0;const t=performance.now(),f=()=>{n++;performance.now()-t<3000?requestAnimationFrame(f):r(n)};f()})"))

T.memoria("después de recorrerla")
# hacer y deshacer, con el hub de testigo
for k, que in (("t1", "Revisar la tarjeta del variador"), ("t4", "Actualizar el inventario de refacciones")):   # si el emulador se traba, el aviso ya se fue: se prueba con otra
    toca('#nav [data-a="go:hoy"]', 1.6); toca(f'#tiles [data-a="done:{k}"]', 1); a_tiempo = js("!!document.querySelector('#toast.on [data-a=\"undo\"]')") and toca('#toast [data-a="undo"]', .2)
    if a_tiempo: time.sleep(5); enhub("deshacer llega al hub", lambda: que in tareas("todo")); break
revisa("alcanzó a deshacer", a_tiempo)
toca('#tiles [data-a="done:t4"]' if k == "t1" else '#tiles [data-a="done:t1"]', 1.6); foto("12-hecho"); enhub("hecho llega al hub", lambda: ("Actualizar el inventario de refacciones" if k == "t1" else "Revisar la tarjeta del variador") in tareas("done"))

# hablarle por escrito: anota, y para borrar pide el sí
toca('#nav [data-a="go:aurora"]', 1.6); escribe("Hola"); foto("13-teclado"); sh("input keyevent ENTER"); en("contesta", "EAR.on&&$('#ans')?.textContent.includes('mantenimiento')", 25); foto("14-contesta")
js("closeEar()"); time.sleep(1); js("turn('Recuérdame cambiar la banda mañana a las 11',false)"); en("anota y lo enseña", "!!$('.rcp')&&$('.rcp').textContent.includes('11:00')", 25); time.sleep(1); foto("15-anotado"); enhub("el recordatorio está en el hub", lambda: "Cambiar la banda" in recordatorios())
js("closeEar()"); time.sleep(1); js("turn('Borra la nota del garrafón',false)"); en("antes de borrar pregunta", "$$('#extra .b').map(b=>b.textContent).join()==='No,Sí'", 25); foto("16-pregunta"); revisa("sin el sí no borra", any("Garrafón" in n for n in notas()))
toca('[data-a="answer:sí"]', 2); enhub("con el sí, borra", lambda: not any("Garrafón" in n for n in notas())); js("closeEar()"); time.sleep(1); T.memoria("después de hablar")

# sin conexión: se queda en el teléfono y sale al volver
apaga(); toca('#nav [data-a="go:agenda"]', 1.6); toca('[data-a="tab:com"]', 1.6); escribe("pilas"); sh("input keyevent ENTER"); en("sin conexión se anota", "D.shop.some(s=>/pilas/i.test(s.t))", 25); en("espera en el teléfono, y lo dice", "D.queued===1&&!D.online", 30); foto("17-sin-conexion")
if T.sh("dumpsys input_method | grep mInputShown=true"): T.regresa(1)
sh(f"am force-stop {PAQ}"); T.abre(); en("cerrarla no lo pierde", "entering===1&&D.shop.some(s=>/pilas/i.test(s.t))", 60); prende(); enhub("al volver la conexión, llega", lambda: any("pilas" in t.lower() for t in tareas("todo")), 60)

# detalles, tema de día, letra grande, salir
toca('#nav [data-a="go:agenda"]', 1.6); toca('[data-a="tab:pen"]', 1.6); js("openItem('t1')"); time.sleep(1.5); foto("18-abierta"); T.regresa(1.2); en("regresar cierra la hoja", "!$('#sheet').classList.contains('on')")
toca('#nav [data-a="go:tu"]', 1.6); toca('[data-a="tema:dia"]', 2); foto("19-dia"); en("tema de día", "app.dataset.themeApp==='dia'"); toca('#nav [data-a="go:hoy"]', 1.6); foto("20-hoy-dia"); js("A.tema('noche',document.body)"); time.sleep(1.5)
toca('#nav [data-a="go:hoy"]', 1.2); T.regresa(2); revisa("regresar en Hoy sale de la app", not T.alfrente()); T.abre(); time.sleep(3); foto("21-de-vuelta"); T.memoria("al final")
# la entrada no se repite aquí: dibujarla sin tarjeta gráfica tira al emulador (la retrata pruebas-interfaz/capturas.py)

botones.corre(T)   # 0.33
T.rehace(); T.fin(); apaga(); sys.exit(T.resumen())
