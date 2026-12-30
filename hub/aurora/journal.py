"""Bitácora: lo que Aurora hizo de verdad, para revisarlo sin preguntar. Vive solo en la base del hub."""
from dataclasses import replace
from datetime import datetime, timedelta
from typing import Callable

from .app_links import APPS, clave_app
from .tools import Tool, obj

# herramientas que cambian algo → (cómo empieza su respuesta cuando sí lo hizo, cómo se cuenta).
# Leer no se registra; lo que pide «sí» lo registra la API al confirmarse
SAYS = {
    # 0.32.1: lo que se anotó sin preguntar (o con un «sí» que ya había dado). 0.34: con lo que contestó la app
    "usar_app": ("HECHO", lambda a: f"En {APPS.get(clave_app(a.get('app', '')), 'tu app')}: {_dijo(a['_out'])}"),
    "deshacer_en_app": ("HECHO", lambda a: f"Deshice en tus apps: {_dijo(a['_out'])}"),
    "anotar_en_abaco": ("HECHO", lambda a: f"Anoté en Ábaco: {a.get('tipo', '')} de {a.get('monto', '')} {a.get('descripcion', '')}".rstrip()),
    "set_reminder": (("Recordatorio #", "Recordatorio creado"), lambda a: f"Programé el recordatorio «{a.get('text', '')}»"),
    "edit_reminder": ("Cambiado", lambda a: f"Cambié el recordatorio #{a.get('id')}"),
    "add_event": ("Cita agendada", lambda a: f"Agendé «{a.get('title', '')}»"),
    "add_task": ("Lo puse", lambda a: f"Agregué el pendiente «{a.get('text', '')}»"),
    "complete_task": ("Hecho", lambda a: f"Palomeé el pendiente #{a.get('id')}"),
    "add_note": ("Anoté", lambda a: f"Anoté «{a.get('text', '')}»"),
    "remember": ("Guardé", lambda a: f"Guardé que {a.get('text', '')}"),
    "forget": ("Olvidé", lambda a: f"Olvidé lo que sabía sobre «{a.get('text', '')}»"),
    "set_daily_summary": (("Listo", "Quité"), lambda a: f"Cambié el resumen diario ({a.get('hora', '')})"),
    "open_app": ("Abrí ", lambda a: f"Abrí {a.get('name', 'una app')}"),
    # 0.34: «Puse…» solo si el teléfono dijo que suena; lo que se hizo a medias o falló no se cuenta como puesto
    "play_music": (("Puse «", "Suena «", "Listo"), lambda a: a["_out"] if a["_out"].startswith(("Puse", "Suena")) else f"Busqué música: {a.get('query') or 'lo último que oías'}"),
    "navigate": ("Abrí la navegación", lambda a: f"Abrí la ruta a {a.get('destination', '')}"),
}


def _dijo(out: str) -> str:
    """«HECHO: Agregué Música. Díselo en una frase…» → «Agregué Música.»"""
    return out.removeprefix("HECHO:").split(" Díselo en una frase", 1)[0].strip()


def _did_it(out: str, ok) -> bool:
    return out.startswith(ok)


class Journal:
    def __init__(self, store, now: Callable[[], datetime] = datetime.now):
        self._store, self._now = store, now

    def log(self, text: str) -> None:
        self._store.add_activity(text, self._now())

    def recent(self, days: int = 1, limit: int = 40) -> list[str]:
        since = (self._now() - timedelta(days=max(0, days - 1))).replace(hour=0, minute=0, second=0, microsecond=0)
        return [f"{at:%d/%m %H:%M} {text}" for text, at in self._store.activity(since)[-limit:]]

    def watch(self, tools: list[Tool]) -> list[Tool]:
        """Las mismas herramientas, anotando en la bitácora cada una que sí hizo algo."""
        def watched(t: Tool, ok, say) -> Callable[..., str]:
            def run(**kwargs):
                out = t.fn(**kwargs)
                if _did_it(str(out), ok):
                    self.log(say({**kwargs, "_out": str(out)}))
                return out
            return run
        return [replace(t, fn=watched(t, *SAYS[t.name])) if t.name in SAYS else t for t in tools]

    def tools(self) -> list[Tool]:
        def what_i_did(dias: str = "1") -> str:
            done = self.recent(int(dias) if str(dias).isdigit() else 1)
            return "\n".join(done) if done else "No hice cambios en ese tiempo."

        return [Tool("que_hice", "Lo que Aurora hizo (recordatorios, pendientes, notas, envíos, Ábaco…). dias=1 es hoy.",
                     {**obj(dias=1), "required": []}, what_i_did)]
