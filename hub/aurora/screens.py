"""Qué ventana de la app conviene enseñar según lo que Aurora acaba de hacer. Lo decide el código, no el modelo."""
from datetime import date

# herramienta → ventana. Leer o cambiar la misma cosa lleva a la misma ventana
SCREEN_OF = {
    "list_tasks": "tasks", "add_task": "tasks", "complete_task": "tasks", "delete_task": "tasks",
    "reprogramar_pendiente": "tasks", "prioridad_pendiente": "tasks",
    "move_task": "board", "complete_reminder": "calendar",
    "list_reminders": "reminders", "set_reminder": "reminders", "edit_reminder": "reminders", "delete_reminders": "reminders",
    "read_notes": "notes", "add_note": "notes", "delete_note": "notes", "fijar_nota": "notes",
    "ver_repetidos": "tasks", "resolver_repetido": "tasks",
    "compras_sugerencias": "compras", "limpiar_comprados": "compras", "cambiar_compra": "compras",
    "what_i_know": "learned", "remember": "learned", "forget": "learned",
}


# lo que el usuario pidió ver con «muéstrame…» (mostrar_ventana) → clave de la ventana en la app.
# «tablero» sigue existiendo (desde 0.24 es Pendientes en vista Tablero; una app vieja lo abre como ventana aparte)
ASKED = {"chat": "chat", "hoy": "today", "recordatorios": "reminders", "pendientes": "tasks", "notas": "notes",
         "lo que sé de ti": "learned", "coche": "car",
         "calendario": "calendar", "tablero": "board", "compras": "compras"}

# vistas dentro de una ventana (0.24): valores cerrados, nunca texto libre del modelo
VISTAS = {"dia": ("calendar", "day"), "semana": ("calendar", "week"), "mes": ("calendar", "month"),
          "lista": ("tasks", "list"), "tablero": ("tasks", "board")}
FILTROS = {"todos": "all", "hoy": "today", "proximos": "next", "sin_fecha": "none"}
# la vista que pide cada vista: si dijo «la semana» sin ventana, es el calendario
WINDOW_OF_VIEW = {"calendar": "calendar", "tasks": "tasks"}


def valid_date(value: str | None) -> str | None:
    try:
        return date.fromisoformat((value or "").strip()[:10]).isoformat() if value else None
    except ValueError:
        return None


def screen_for(calls: list[tuple[str, dict]]) -> str | None:
    """La ventana de la última herramienta de este turno que tiene una (la más reciente es de la que se habla)."""
    for name, args in reversed(calls):
        if name == "mostrar_ventana" and args.get("ventana") in ASKED:
            return ASKED[args["ventana"]]
        # 0.28: agregar o ver compras abre la pestaña Compras, no Pendientes
        if name in ("add_task", "list_tasks") and str(args.get("lista") or "").strip().lower() == "compras":
            return "compras"
        if name in SCREEN_OF:
            return SCREEN_OF[name]
    return None


def view_for(calls: list[tuple[str, dict]], screen: str | None) -> dict:
    """La vista dentro de la ventana que se abre: solo de los argumentos cerrados de mostrar_ventana (o tablero por move_task)."""
    for name, args in reversed(calls):
        if name == "mostrar_ventana" and ASKED.get(args.get("ventana")) == screen:
            out: dict = {}
            vista = VISTAS.get(args.get("vista") or "")
            if screen == "board":
                out["tasks"] = "board"
            elif vista and vista[0] == ("tasks" if screen == "tasks" else "calendar") and screen in ("tasks", "calendar"):
                out[vista[0]] = vista[1]
            fecha = valid_date(args.get("fecha"))
            if fecha and screen == "calendar":
                out["date"] = fecha
                out.setdefault("calendar", "day")
            filtro = FILTROS.get(args.get("filtro") or "")
            if filtro and screen in ("tasks", "board"):
                out["filter"] = filtro
                out.setdefault("tasks", "list")
            return out
        if name in SCREEN_OF and SCREEN_OF[name] == screen:
            return {"tasks": "board"} if screen == "board" else {}
    return {}
