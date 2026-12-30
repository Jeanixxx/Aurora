"""«Olvida todo» (0.34): qué se borra, por voz y desde «Lo que sé de ti», y qué se avisa.

Se borra lo que Aurora aprendió, la conversación, la bitácora y los avisos guardados del teléfono. Los pendientes, recordatorios, notas
y compras no se tocan. Las copias de hub/respaldos tampoco (son lo que salva la agenda si la base se daña), así que se dice
cuántas quedan y cómo quitarlas a mano: decir «olvidé todo» y callar las copias sería mentir.
"""
import logging
import re
from datetime import date, datetime
from pathlib import Path

from .store import _fold
from .when import fecha

_TODO = re.compile(r"(absolutamente )?todo( lo que (sabes|has aprendido|aprendiste|guardaste|has guardado|recuerdas))?( (de|sobre|acerca de) (mi|el usuario|usted))?")


def es_todo(texto: str) -> bool:
    """«todo», «todo lo que sabes de mí»: no es un dato que contenga la palabra «todo»."""
    return bool(_TODO.fullmatch(" ".join(_fold(texto or "").strip(" .!").split())))


def copias(carpeta) -> tuple[int, date | None]:
    """Cuántas copias de la base hay en [carpeta] y de qué día es la más vieja."""
    dias = []
    for f in Path(carpeta).glob("aurora-*.db") if carpeta else ():
        try:
            dias.append(date.fromisoformat(f.stem[7:]))
        except ValueError:   # aurora-antes-de-0.33.0.db: su día es el del archivo
            dias.append(datetime.fromtimestamp(f.stat().st_mtime).date())
    return len(dias), min(dias, default=None)


def aviso_copias(carpeta) -> str:
    n, vieja = copias(carpeta)
    if not n:
        return ""
    cuantas = "queda una copia de respaldo" if n == 1 else f"quedan {n} copias de respaldo"
    return (f"En la PC todavía {cuantas} con lo de antes" + (f", {'' if n == 1 else 'la más vieja '}del {fecha(vieja)} de {vieja.year}" if vieja else "")
            + ". Si también las quiere quitar, borre a mano los archivos de la carpeta respaldos, dentro de hub.")


def olvida_todo(store, inbox=None, agent=None, carpeta=None) -> tuple[int, str]:
    """(cuántos datos y hábitos eran, lo que se le dice). La agenda se queda."""
    if agent is not None:
        agent.forget()
    if inbox is not None:
        inbox.forget_all()
    n = store.forget_everything()
    try:
        aviso = aviso_copias(carpeta)
    except OSError:
        logging.warning("No pude revisar la carpeta de respaldos", exc_info=True)
        aviso = "En la PC puede haber copias de respaldo con lo de antes, en la carpeta respaldos, dentro de hub."
    return n, ("Olvidé lo que sabía de usted, la conversación y los avisos guardados. Sus pendientes, recordatorios y notas siguen ahí. "
               + aviso).strip()
