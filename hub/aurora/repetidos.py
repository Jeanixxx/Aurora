"""Cosas apuntadas dos veces (0.27): se enseñan en pares y la persona elige. Nada se borra solo.

Al quedarse con un pendiente cuyo par era un recordatorio, el pendiente toma el día y la hora del recordatorio (así sigue
sonando): lo que se pierde es la copia, no el aviso.
"""
from datetime import datetime

from .similar import pares
from .when import fecha, momento

NOMBRE = {"task": "pendiente", "reminder": "recordatorio"}


def lista(store) -> list[dict]:
    """Los pares de cosas abiertas que parecen la misma, sin los que la persona ya dijo que son distintos."""
    return pares(store.open_items(), store.distinct_keys())


def describir(item: dict) -> str:
    """«el pendiente «llevar factura» (sin fecha)» o «el recordatorio «agua» (martes 22 de diciembre a las 9:00)»."""
    when = item.get("when")
    if not when:
        cuando = "sin fecha"
    elif "T" in when:
        cuando = momento(datetime.fromisoformat(when))
    else:
        cuando = fecha(datetime.fromisoformat(when).date())
    return f"el {NOMBRE[item['kind']]} «{item['text'][:80]}» ({cuando})"


def buscar(store, key: str) -> dict | None:
    return next((p for p in lista(store) if p["key"] == key), None)


def quedarse(store, key: str, kind: str, id: int) -> dict | None:
    """Se queda con [kind] #[id] y borra la otra del par. None si el par ya no existe (alguien lo cambió)."""
    par = buscar(store, key)
    if par is None:
        return None
    keep, drop = (par["a"], par["b"]) if (par["a"]["kind"], par["a"]["id"]) == (kind, id) else (par["b"], par["a"])
    if (keep["kind"], keep["id"]) != (kind, id):
        return None
    with store.batch():
        if keep["kind"] == "task" and drop.get("when") and not keep.get("when"):
            when = drop["when"]
            day, time = (when.split("T") + [None])[:2]
            store.schedule_task(keep["id"], day, time[:5] if time else None)
        if drop["kind"] == "task":
            store.delete_tasks([drop["id"]])
        else:
            store.delete_reminders([drop["id"]])
    return {"kept": {"kind": keep["kind"], "id": keep["id"]}, "deleted": {"kind": drop["kind"], "id": drop["id"]}}
