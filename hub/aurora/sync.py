"""Lo que se hizo en el teléfono sin conexión (0.24). Al reconectar, la app manda su fila de cambios y el hub los aplica en orden.

- Cada cambio lleva un número (seq) único del teléfono: si la respuesta se pierde y la app lo reenvía, no se hace dos veces.
- Lo creado sin conexión trae un id negativo (temporal); el hub le da uno real y los cambios siguientes de la misma fila lo usan.
- Choques: si algo cambió en la PC después de que el teléfono lo vio (updated_at más nuevo que base), gana lo más reciente
  (la hora del cambio en el teléfono contra la de la PC). Cada choque se le cuenta al usuario como pregunta: él decide si lo deja así.
- Mismas reglas que la pantalla (3 en curso, 3 prioridades, sin hora no hay recordatorio). La madrugada ya la confirmó el teléfono.
"""
import json
import logging
import re
from datetime import date, datetime

from . import compras
from .store import Limit
from .tools import REPEATS

MAX_KEPT = 2000   # números de cambio ya aplicados que se recuerdan (para no repetirlos)
PER_CALL = 500   # cambios que se aplican por envío; el resto se contesta en el siguiente (la app reenvía lo no contestado)
KINDS = {"reminder": "recordatorio", "task": "pendiente", "note": "nota"}
STATUS = {"todo": "por hacer", "doing": "en curso", "done": "hecho"}


_TIME = re.compile(r"^([01]\d|2[0-3]):[0-5]\d$")


def _clean(data: dict) -> dict:
    """Lo que trae el teléfono, revisado: fechas y horas válidas, duración en rango y repetición conocida. Lo demás se tira."""
    out = dict(data)
    day = out.get("day")
    if day is not None:
        out["day"] = date.fromisoformat(str(day)[:10]).isoformat()   # ValueError: ese cambio no se aplica
    time = out.get("time")
    if time is not None and not _TIME.match(str(time)):
        raise ValueError("hora inválida")
    dur = out.get("dur")
    out["dur"] = dur if isinstance(dur, int) and not isinstance(dur, bool) and 5 <= dur <= 1440 else None
    if out.get("repeat") not in REPEATS:
        out["repeat"] = None
    for key, cap in (("text", 4000), ("note", 1000)):
        if out.get(key) is not None:
            out[key] = str(out[key])[:cap]
    if out.get("status") not in (None, "todo", "doing", "done"):
        out["status"] = None
    if out.get("list") != "compras":   # 0.27: la única lista que hay
        out["list"] = None
    for key in ("qty", "aisle", "tienda"):   # 0.28: compras (None = no vino; "" = quitarlo)
        if out.get(key) is not None:
            out[key] = str(out[key])[:40]
    before = out.get("before")
    out["before"] = before if isinstance(before, int) and not isinstance(before, bool) else None   # negativo: creada sin conexión
    return out


def _when(day: str | None, time: str | None) -> str:
    if not day:
        return "sin fecha"
    return f"{day[8:10]}/{day[5:7]}" + (f" {time}" if time else "")


class Sync:
    def __init__(self, store, sched):
        self._store, self._sched = store, sched

    # ---- estado de cada cosa, para comparar y para contarlo

    def _current(self, kind: str, id: int) -> dict | None:
        if kind == "reminder":
            r = self._sched.get(id)
            if r is None:
                return None
            return {"text": r.text, "updated_at": r.updated_at, "day": r.due.date().isoformat(), "time": f"{r.due:%H:%M}"}
        if kind == "task":
            return self._store.task_item(id)
        return self._store.note(id)

    @staticmethod
    def _describe(kind: str, state: dict | None, op: str = "", data: dict | None = None) -> str:
        """Cómo quedó (o quedaría) algo, en palabras."""
        data = data or {}
        if op == "delete":
            return "borrado"
        if op in ("complete",) or data.get("status") == "done":
            return "hecho"
        if op == "reopen":
            return "reabierto"
        if op == "status":
            return STATUS.get(data.get("status"), "")
        if op == "top":
            return "en tus 3 de hoy" if data.get("on") else "fuera de tus 3"
        if op == "pin":
            return "fijada" if data.get("on") else "sin fijar"
        if op == "shop":
            return "compra cambiada"
        if op in ("reschedule", "schedule"):
            return _when(data.get("day"), data.get("time"))
        if state is None:
            return "borrado"
        if kind == "task":
            return f"{STATUS.get(state['status'], '')}, {_when(state['day'], state['time'])}"
        if kind == "reminder":
            return _when(state["day"], state["time"])
        return "fijada" if state.get("pin") else "sin fijar"

    # ---- aplicar

    def _seen(self) -> dict[str, dict]:
        try:
            return json.loads(self._store.setting("sync_done", "{}"))
        except ValueError:
            return {}

    def apply(self, ops: list[dict], device: str, now: datetime) -> dict:
        """Aplica la fila en orden. Devuelve {"results": [...], "conflicts": [...], "ids": {temporal: real}}.

        0.25: todo el envío se guarda junto con la lista de números ya aplicados (un solo lote de la base). Si el hub se
        apaga a la mitad no queda nada aplicado, y el reenvío del teléfono no duplica nada. Un cambio que truena por algo
        inesperado se deshace solo él y se contesta como rechazado, para que no atore la fila para siempre."""
        ids, results, conflicts, touched = {}, [], [], set()
        with self._store.batch():
            done = self._seen()
            for raw in ops[:PER_CALL]:
                key = f"{device}:{raw.get('seq')}"
                if key in done:   # ya aplicado en un envío anterior cuya respuesta se perdió
                    results.append(done[key])
                    for tmp, real in done[key].get("ids", {}).items():
                        ids[int(tmp)] = real
                    continue
                try:
                    with self._store.step():
                        res = self._one(raw, ids, now, conflicts, touched)
                except (ValueError, TypeError):   # una fecha u hora mal formada: ese cambio no se aplica, los demás sí
                    res = {"ok": False, "why": "dato"}
                except Exception:
                    logging.exception("Sincronización: un cambio falló y se descartó (%s %s)", raw.get("op"), raw.get("kind"))
                    res = {"ok": False, "why": "error"}
                res["seq"] = raw.get("seq")
                results.append(res)
                done[key] = res
            if len(done) > MAX_KEPT:
                done = dict(list(done.items())[-MAX_KEPT:])
            self._store.set_setting("sync_done", json.dumps(done, ensure_ascii=False))
        return {"results": results, "conflicts": conflicts, "ids": {str(k): v for k, v in ids.items()}}

    def _one(self, raw: dict, ids: dict, now: datetime, conflicts: list, touched: set) -> dict:
        kind, op, data = raw.get("kind"), raw.get("op"), _clean(raw.get("data") or {})
        if kind not in KINDS:
            return {"ok": False, "why": "tipo"}
        if data.get("before") is not None and data["before"] < 0:   # la nota de referencia se creó en esta misma fila
            data["before"] = ids.get(data["before"])
        id = raw.get("id")
        if isinstance(id, int) and id < 0:
            id = ids.get(id, id)
        at = str(raw.get("at") or "")
        if op == "add":
            out = self._add(kind, data, raw.get("id"), ids, now, conflicts)
            if out.get("id") is not None:
                touched.add((kind, out["id"]))
            return out
        if not isinstance(id, int) or id < 0:
            return {"ok": False, "why": "sin_id"}   # se creó sin conexión y su alta falló: no hay a qué aplicarlo
        state = self._current(kind, id)
        title = (state or {}).get("text") or data.get("text") or ""
        if state is None:
            if op != "delete":   # lo borraron en la PC mientras tanto: no se revive sin preguntar
                conflicts.append({"kind": kind, "id": id, "title": title or f"#{id}", "phone": self._describe(kind, None, op, data),
                                  "hub": "borrado", "kept": "hub"})
            return {"ok": True, "id": id, "gone": True}
        base, changed = raw.get("base"), state.get("updated_at")
        # lo que esta misma fila ya cambió no cuenta como choque (su updated_at es de hace un momento)
        if base is not None and changed and changed > str(base) and (kind, id) not in touched:
            # cambió en la PC después de que el teléfono lo vio: gana lo más reciente
            phone_newer = at > changed
            conflicts.append({"kind": kind, "id": id, "title": title, "phone": self._describe(kind, None, op, data),
                              "hub": self._describe(kind, state), "kept": "phone" if phone_newer else "hub"})
            if not phone_newer:
                return {"ok": True, "id": id, "kept": "hub"}
        touched.add((kind, id))
        try:
            ok = self._change(kind, op, id, data, now)
        except Limit as e:
            conflicts.append({"kind": kind, "id": id, "title": title, "phone": self._describe(kind, None, op, data),
                              "hub": self._describe(kind, state), "kept": "hub", "why": str(e)})
            return {"ok": False, "id": id, "why": "limite"}
        return {"ok": ok, "id": id}

    def _add(self, kind: str, data: dict, tmp, ids: dict, now: datetime, conflicts: list) -> dict:
        text = str(data.get("text") or "").strip()
        if not text:
            return {"ok": False, "why": "vacio"}
        day, time = data.get("day") or None, data.get("time") or None
        if kind == "reminder":
            if not day or not time:
                return {"ok": False, "why": "sin_hora"}
            real = self._sched.schedule(text[:500], datetime.fromisoformat(f"{day}T{time}"), data.get("repeat") or None)
            if data.get("dur") or data.get("note"):
                self._store.set_reminder_details(real, data.get("dur"), data.get("note"))
        elif kind == "task":
            name, qty, aisle = text[:300], data.get("qty"), data.get("aisle")
            if data.get("list") == "compras":   # 0.28: cantidad y pasillo como si se hubiera apuntado con conexión
                name, qty, aisle = compras.alta(self._store, name, qty, aisle)
            real = self._store.add_task(name, day, time, data.get("dur"), data.get("note"), list=data.get("list"), qty=qty, aisle=aisle,
                                        tienda=compras.tienda(data.get("tienda")))
            if data.get("top"):
                try:
                    self._store.set_task_top(real, True, now)
                except Limit as e:
                    conflicts.append({"kind": kind, "id": real, "title": text, "phone": "en tus 3 de hoy", "hub": "fuera de tus 3",
                                      "kept": "hub", "why": str(e)})
        else:
            real = self._store.add_note(text[:4000])
        out = {"ok": real is not None, "id": real}
        if isinstance(tmp, int) and tmp < 0 and real is not None:
            ids[tmp] = real
            out["ids"] = {str(tmp): real}
        return out

    def _change(self, kind: str, op: str, id: int, data: dict, now: datetime) -> bool:
        s, store = self._sched, self._store
        if kind == "reminder":
            if op == "reschedule":
                if not data.get("day") or not data.get("time"):
                    return False
                when = datetime.fromisoformat(f"{data['day']}T{data['time']}")
                s.edit(id, due=when)
                if data.get("dur"):   # 0.34: moverlo sin conexión no le quita lo que dura
                    store.set_reminder_details(id, data["dur"])
                r = s.get(id)
                if r is not None and r.repeat is None and when <= now:
                    store.mark_overdue(id)
                return True
            if op == "complete":
                return s.complete(id, now) is not None
            if op == "reopen":
                return store.reopen_reminder(id, now) is not None
            if op == "delete":
                s.delete([id])
                return True
        if kind == "task":
            if op == "schedule":
                return store.schedule_task(id, data.get("day") or None, data.get("time") or None, data.get("dur"))
            if op == "status" and data.get("status") in STATUS:
                return store.set_task_status(id, data["status"], now) is not None
            if op == "top":
                return store.set_task_top(id, bool(data.get("on")), now) is not None
            if op == "delete":
                return store.delete_tasks([id]) > 0
            if op == "shop":   # 0.28: cantidad, pasillo o tienda de una compra
                return compras.cambiar(store, id, now, data.get("qty"), data.get("aisle"), data.get("tienda"))
        if kind == "note":
            if op == "pin":
                return store.pin_note(id, bool(data.get("on")))
            if op == "delete":
                return store.delete_notes([id]) > 0
            if op == "to_task":
                return store.note_to_task(id) is not None
            if op == "move":   # 0.27: la nota queda antes de «before» (None: al final)
                return store.move_note(id, data.get("before"))
        return False


def question(conflicts: list[dict]) -> tuple[str, str] | None:
    """(lo que Aurora le dice al usuario, la nota con números para el modelo) o None si no hubo choques."""
    if not conflicts:
        return None
    said, notes = [], []
    for c in conflicts[:4]:
        what = f"{KINDS[c['kind']]} «{c['title'][:60]}»"
        kept = "lo del teléfono" if c["kept"] == "phone" else "lo de la PC"
        if c.get("why"):
            said.append(f"no pude dejar el {what} como {c['phone']}: {c['why']}")
        elif c["hub"] == "borrado":
            said.append(f"el {what} ya estaba borrado en la PC, así que no apliqué lo que cambiaste ({c['phone']})")
        else:
            said.append(f"el {what} quedó {c['phone']} en el teléfono y {c['hub']} en la PC; dejé {kept}")
        notes.append(f"{c['kind']} #{c['id']} «{c['title'][:60]}»: teléfono → {c['phone']}; PC → {c['hub']}; quedó {kept}")
    more = f" Y {len(conflicts) - 4} más." if len(conflicts) > 4 else ""
    text = "Señor, mientras no había conexión hubo cambios que chocan: " + "; ".join(said) + f".{more} ¿Lo dejo así o lo cambio?"
    note = ("(Nota del programa: al volver la conexión apliqué los cambios que el usuario hizo sin red. Choques, con sus números: "
            + "; ".join(notes) + ". Si el usuario pide lo contrario, usa las herramientas de recordatorios o pendientes con esos números.)")
    return text, note
