import os


def load_env(path: str = ".env") -> int:
    """Lee CLAVE=valor de un archivo .env (el que el usuario llena una vez) sin pisar lo que ya esté en el entorno."""
    try:
        with open(path, "rb") as f:
            raw = f.read()
    except OSError:
        return 0
    try:
        lines = raw.decode("utf-8-sig").splitlines()   # -sig: el Bloc de notas y PowerShell 5 anteponen una marca
    except UnicodeDecodeError:
        lines = raw.decode("cp1252", "replace").splitlines()   # guardado como «ANSI» en Windows
    loaded = 0
    for line in lines:
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        key, value = key.strip(), value.strip().strip('"').strip("'")
        if key and key not in os.environ:
            os.environ[key] = value
            loaded += 1
    return loaded
