import os


def load_env(path: str = ".env") -> int:
    """Lee CLAVE=valor de un archivo .env (el que el usuario llena una vez) sin pisar lo que ya esté en el entorno."""
    try:
        lines = open(path, encoding="utf-8").read().splitlines()
    except OSError:
        return 0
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
