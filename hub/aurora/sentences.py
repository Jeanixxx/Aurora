import re

_END = re.compile(r"[.!?…]+[\"'»”)\]]*(\s+)|\n+")
MIN_CHARS = 18
# Un punto tras estas palabras no cierra la frase: «Sr.», «Dra.», «p. m.», «etc.»… (cortarlas hace que la voz se trabe)
ABBREVIATIONS = {"sr", "sra", "srta", "dr", "dra", "lic", "ing", "prof", "arq", "mtro", "mtra", "núm", "num", "no",
                 "etc", "aprox", "av", "col", "dpto", "ej", "vs", "p", "a", "m", "pág", "pag", "tel", "ud", "uds", "vol"}  # frases más cortas se unen a la siguiente: «Sí.» solo sonaría entrecortado


class SentenceSplitter:
    """Convierte texto que llega a pedazos en frases completas que ya se pueden leer en voz alta."""

    def __init__(self):
        self._buf = ""
        self._carry = ""

    def feed(self, chunk: str) -> list[str]:
        self._buf += chunk
        out, pos = [], 0
        for m in _END.finditer(self._buf):
            before = re.search(r"(\w+)$", self._buf[:m.start()])
            if self._buf[m.start()] == "." and before and before.group(1).lower() in ABBREVIATIONS:
                continue   # abreviatura: la frase sigue
            piece = (self._carry + self._buf[pos:m.start(1) if m.group(1) else m.start()]).strip()
            pos = m.end()
            if len(piece) < MIN_CHARS:
                self._carry = piece + " "
                continue
            self._carry = ""
            out.append(piece)
        self._buf = self._buf[pos:]
        return out

    def flush(self) -> str | None:
        rest = (self._carry + self._buf).strip()
        self._buf = self._carry = ""
        return rest or None
