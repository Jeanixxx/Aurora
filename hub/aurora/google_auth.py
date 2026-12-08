"""Autorización de Google, una sola vez:  python -m aurora.google_auth
Lee google_credentials.json (cliente OAuth "Aplicación de escritorio"), abre el navegador y guarda google_token.json."""
import http.server
import json
import sys
import threading
import urllib.parse
import webbrowser

import httpx

SCOPES = [
    "https://www.googleapis.com/auth/gmail.readonly",
    "https://www.googleapis.com/auth/gmail.compose",  # solo se usa drafts.create; el hub nunca envía
    "https://www.googleapis.com/auth/drive.readonly",
    "https://www.googleapis.com/auth/calendar",
]


def authorize(cred_file: str = "google_credentials.json", token_file: str = "google_token.json") -> None:
    with open(cred_file, encoding="utf-8") as f:
        raw = json.load(f)
    c = raw.get("installed") or raw.get("web")
    got: dict = {}
    done = threading.Event()

    class Handler(http.server.BaseHTTPRequestHandler):
        def do_GET(self):
            q = urllib.parse.parse_qs(urllib.parse.urlparse(self.path).query)
            got.update({k: v[0] for k, v in q.items()})
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.end_headers()
            self.wfile.write("<h3>Listo. Ya puedes cerrar esta ventana y volver a la terminal.</h3>".encode())
            done.set()

        def log_message(self, *a):
            pass

    server = http.server.HTTPServer(("127.0.0.1", 0), Handler)
    redirect = f"http://127.0.0.1:{server.server_port}"
    threading.Thread(target=server.serve_forever, daemon=True).start()
    url = c["auth_uri"] + "?" + urllib.parse.urlencode({
        "client_id": c["client_id"], "redirect_uri": redirect, "response_type": "code",
        "scope": " ".join(SCOPES), "access_type": "offline", "prompt": "consent"})
    print("Abriendo el navegador para autorizar. Si no se abre, copia este enlace:\n" + url)
    webbrowser.open(url)
    done.wait(300)
    server.shutdown()
    if "code" not in got:
        sys.exit("No se recibió la autorización: " + got.get("error", "tiempo agotado"))
    r = httpx.post(c["token_uri"], data={
        "code": got["code"], "client_id": c["client_id"], "client_secret": c["client_secret"],
        "redirect_uri": redirect, "grant_type": "authorization_code"})
    r.raise_for_status()
    tok = r.json()
    if "refresh_token" not in tok:
        sys.exit("Google no devolvió refresh_token. Quita el acceso de Aurora en myaccount.google.com/permissions y repite.")
    with open(token_file, "w", encoding="utf-8") as f:
        json.dump({"client_id": c["client_id"], "client_secret": c["client_secret"], "refresh_token": tok["refresh_token"]}, f)
    print("Listo: guardé", token_file)


if __name__ == "__main__":
    authorize()
