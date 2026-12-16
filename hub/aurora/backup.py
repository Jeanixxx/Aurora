"""Copia semanal de la base del hub (recordatorios, pendientes, memoria) en hub/respaldos."""
import sqlite3
from datetime import datetime, timedelta
from pathlib import Path

EVERY = timedelta(days=7)


def backup_if_due(store, folder, now: datetime, keep: int = 8) -> Path | None:
    folder = Path(folder)
    old = sorted(folder.glob("aurora-????-??-??.db"))
    if old and now.date() - datetime.strptime(old[-1].stem[7:], "%Y-%m-%d").date() < EVERY:
        return None
    folder.mkdir(parents=True, exist_ok=True)
    target = folder / f"aurora-{now:%Y-%m-%d}.db"
    partial = target.with_suffix(".tmp")
    store.copy_to(partial)
    partial.replace(target)   # nunca queda un respaldo a medias con el nombre bueno
    for extra in sorted(folder.glob("aurora-????-??-??.db"))[:-keep]:
        extra.unlink()
    return target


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
