"""Hub de mentira para el emulador: sirve los datos de muestra que escribió DatosDeMuestra (misma forma que el hub real).

Uso: python3 hub_falso.py <carpeta de datos> <puerto>. Escucha solo en 127.0.0.1 (el emulador lo ve como 10.0.2.2).
"""
import json
import os
import sys
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

folder, port = sys.argv[1], int(sys.argv[2])
FILES = {"/board": "board", "/notes": "notes", "/today": "today", "/learned": "learned", "/connectors": "connectors",
         "/contacts/priority": "priority", "/compras/sugerencias": "sugerencias"}
REPLIES = {
    "¿Qué me escribieron?": "Mamá pregunta si viene a comer el domingo.\nAna le mandó las fotos.\nY del trabajo: mañana llega el técnico a las 9.",
    "Hola Aurora": "Hola, señor.\nHoy tiene tres cosas en la agenda.\nLa primera es la junta de las 12:30.\n¿Quiere que le lea las demás?",
}
# para la prueba de navegación (navegacion.sh): Aurora abre una ventana sola, como cuando cambia algo
# Solo para navegacion.sh: en el archivo HUB_SHOW_FILE, líneas «texto=ventana» hacen que esa respuesta abra la ventana
# (como cuando Aurora cambia algo). Sin la variable, las capturas de siempre no cambian.


def shows():
    path = os.environ.get("HUB_SHOW_FILE")
    if not path or not os.path.exists(path):
        return {}
    with open(path, encoding="utf-8") as f:
        return dict(line.rstrip("\n").split("=", 1) for line in f if "=" in line)


class Hub(BaseHTTPRequestHandler):
    def send(self, body, code=200):
        data = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        path = self.path.split("?")[0]
        if path in FILES:
            with open(os.path.join(folder, FILES[path] + ".json"), encoding="utf-8") as f:
                return self.send(f.read())
        if path == "/commands":
            time.sleep(20)   # la app espera órdenes con una petición larga
            return self.send('{"items": []}')
        if path == "/reminders/upcoming":
            return self.send('{"items": []}')
        self.send('{"ok": true}')

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        if self.path.split("?")[0] == "/utterance/stream":
            # 0.25: frase por frase y al final el cierre, como el hub real (sin Content-Length: termina al cerrar)
            text = json.loads(raw or b"{}").get("text", "")
            show = shows().get(text)
            time.sleep(2.5 if show else 1.2)
            reply = REPLIES.get(text, "Listo, señor.")
            self.send_response(200)
            self.send_header("Content-Type", "application/x-ndjson; charset=utf-8")
            self.end_headers()
            for line in [l for l in reply.split("\n") if l.strip()]:
                self.wfile.write((json.dumps({"s": line}, ensure_ascii=False) + "\n").encode("utf-8"))
                self.wfile.flush()
                time.sleep(0.05)   # corto: navegacion.sh desliza a los 3.2 s y espera que la ventana ya se haya abierto
            done = {"done": True, "reply": reply, "awaiting": False}
            if show:
                done["show"] = show
            self.wfile.write((json.dumps(done, ensure_ascii=False) + "\n").encode("utf-8"))
            return
        if self.path.split("?")[0] == "/utterance":
            text = json.loads(raw or b"{}").get("text", "")
            show = shows().get(text)
            # con «show», después de 1.5 s: si llega antes, la app no se mueve porque acabas de tocar la pantalla
            time.sleep(2.5 if show else 1.2)
            answer = {"reply": REPLIES.get(text, "Listo, señor.")}
            if show:
                answer["show"] = show
            return self.send(json.dumps(answer, ensure_ascii=False))
        self.send('{"ok": true}')

    def do_DELETE(self):
        self.send('{"ok": true}')

    def log_message(self, fmt, *args):
        sys.stderr.write("hub falso: " + (fmt % args) + "\n")


ThreadingHTTPServer(("127.0.0.1", port), Hub).serve_forever()
