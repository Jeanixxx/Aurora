"""Copia diaria de la base del hub (recordatorios, pendientes, memoria) en hub/respaldos. Se guardan las últimas 14."""
import logging
import os
import shutil
import sqlite3
from datetime import datetime, timedelta
from pathlib import Path

EVERY = timedelta(days=1)   # antes cada 7: con hasta una semana de cambios perdidos si la base se dañaba


def backup_if_due(store, folder, now: datetime, keep: int = 14) -> Path | None:
    folder = Path(folder)
    old = sorted(folder.glob("aurora-????-??-??.db"))
    if old and now.date() - datetime.strptime(old[-1].stem[7:], "%Y-%m-%d").date() < EVERY:
        return None
    folder.mkdir(parents=True, exist_ok=True)
    health = store.quick_check() if hasattr(store, "quick_check") else "ok"
    if health != "ok":   # una copia de una base dañada empujaría fuera a las buenas: mejor no copiar y avisar
        logging.error("No respaldé la base: tiene daños (%s). Los respaldos anteriores siguen intactos.", health)
        return None
    target = folder / f"aurora-{now:%Y-%m-%d}.db"
    partial = target.with_suffix(".tmp")
    store.copy_to(partial)
    partial.replace(target)   # nunca queda un respaldo a medias con el nombre bueno
    _segunda_copia(target, keep)
    _poda(folder, keep)
    return target


def _poda(folder: Path, keep: int) -> None:
    for extra in sorted(folder.glob("aurora-????-??-??.db"))[:-keep]:
        extra.unlink()


def _segunda_copia(hecho: Path, keep: int) -> None:
    """0.35: el mismo respaldo en otra carpeta (AURORA_RESPALDO_COPIA: una USB, OneDrive…), por si falla el disco de la PC.
    Si no está conectada, el respaldo de siempre ya quedó: se avisa en hub.log y mañana se intenta otra vez."""
    otra = os.environ.get("AURORA_RESPALDO_COPIA", "").strip()
    if not otra:
        return
    try:
        partial = Path(otra) / f"{hecho.stem}.tmp"
        shutil.copyfile(hecho, partial)
        partial.replace(partial.with_suffix(".db"))
        _poda(Path(otra), keep)
    except OSError as e:
        logging.warning("No pude dejar la segunda copia del respaldo en %s: %s", otra, e)


def backup_before_upgrade(db_path, folder, version: str) -> Path | None:
    """Antes de que una versión nueva toque la base (migraciones), una copia intacta de lo que Aurora ya sabe.
    Una sola por versión; nunca se borra sola."""
    db, folder = Path(db_path), Path(folder)
    target = folder / f"aurora-antes-de-{version}.db"
    if not db.exists() or target.exists():
        return None
    folder.mkdir(parents=True, exist_ok=True)

    src, partial = sqlite3.connect(db), target.with_suffix(".tmp")
    try:
        dst = sqlite3.connect(partial)
        try:
            src.backup(dst)   # copia consistente aunque quede un diario a medias
        finally:
            dst.close()
    finally:
        src.close()
    partial.replace(target)
    return target
