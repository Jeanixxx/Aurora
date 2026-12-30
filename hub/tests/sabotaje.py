"""Rompe a propósito un arreglo de cada punto, en una copia, y mira si alguna prueba se queja. Desde la raíz: python hub/tests/sabotaje.py\nEl de actualizar.ps1 necesita pwsh."""
import re, shutil, subprocess, sys, tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
repo = Path(__file__).resolve().parents[2]; PY = sys.executable

A = "hub/aurora/"
M = [
 ("2 chat exacto", A+"chats.py", r"(def elige\(self[^\n]*\n(?:\s+\"\"\".*?\"\"\"\n)?)", r"\1        return None\n", "test_v034_telefono.py"),
 ("3 solo si suena", A+"phone_tools.py", r"cual = sonando\(detail\)", 'cual = "algo"', "test_v034_telefono.py"),
 ("4 texto ajeno", A+"agent.py", r"return self\.leyo_terceros\(\) or any\(self\._ajenos\)", "return self.leyo_terceros()", "test_v034_seguridad.py"),
 ("5 códigos", A+"codes.py", r"    if not en_texto and _WORD\.search\(titulo or \"\"\):", "    if False:", "test_v034_seguridad.py"),
 ("6 olvida todo", A+"store.py", r'            self\._db\.execute\("DELETE FROM notifications"\)\n', "", "test_v034_union.py"),
 ("7 pip falla", "actualizar.ps1", r"\$LASTEXITCODE", "0", "test_v034_seguridad.py test_windows.py"),
 ("9 sugerida", A+"store.py", r"suggested = 1 AND day < \?", "suggested = 9 AND day < ?", "test_v034_hazlo.py"),
 ("9 trabajo/noche", A+"hazlo.py", r"return h\[\"despierta\"\] <= f\"\{now:%H:%M\}\" < h\[\"noche\"\] and not trabajando\(now, h\)", "return True", "test_v034_hazlo.py test_v034_duet.py"),
 ("11-14 borrar pregunta", A+"app_links.py", r'in \("create", "change"\)', 'in ("create", "change", "delete")', "test_ensamble.py"),
 ("15 lugar", A+"lugar.py", r"            avisado\[:\] = \[paso\]\n", "            return t.fn(**kwargs)\n", "test_v034_lugar.py"),
 ("17 bloqueos", A+"bloqueos.py", r"        if self\._hilo == threading\.get_ident\(\):\n            self\._turno\[clave\]", "        if False:\n            self._turno[clave]", "test_v034_bloqueos.py"),
 ("18 Edward", A+"tunnel.py", r"edward\|eduard\|", "xx|", "test_v034_duet.py"),
 ("22 colchón", A+"dinero.py", r"return self\.disponible - self\.colchon - self\.reserva", "return self.disponible - self.reserva", "test_v034_dinero.py"),
 ("sync dura", A+"sync.py", r'if data\.get\("dur"\):   # 0', 'if False:   # 0', "test_sync.py"),
]
def corre(m):
    nombre, arch, busca, pone, pruebas = m
    d = Path(tempfile.mkdtemp()); r = d / "r"
    shutil.copytree(repo, r, ignore=shutil.ignore_patterns(".git", "android", "__pycache__", "respaldos", ".pytest_cache"))
    p = r / arch; s = p.read_text(encoding="utf-8"); n, c = re.subn(busca, pone, s, flags=re.S)
    if not c or n == s: return f"SIN CAMBIO  {nombre}"
    p.write_text(n, encoding="utf-8")
    o = subprocess.run([PY, "-m", "pytest", "-q", "-x", "-p", "no:cacheprovider", *(f"tests/{t}" for t in pruebas.split())], cwd=r/"hub", capture_output=True, text=True, timeout=100)
    shutil.rmtree(d)
    f = re.search(r"^(?:FAILED|ERROR) (\S+)", o.stdout, re.M)
    return f"{'detectado' if f and o.returncode == 1 else 'NO DETECTADO'}  {nombre}  {f[1][:110] if f else o.stdout[-200:]}"
with ThreadPoolExecutor(4) as ex:
    for x in ex.map(corre, M): print(x, flush=True)
