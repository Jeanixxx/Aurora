"""Copia semanal de la base del hub (recordatorios, pendientes, memoria) en hub/respaldos."""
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
