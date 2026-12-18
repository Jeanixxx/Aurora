"""Qué ventana de la app conviene enseñar según lo que Aurora acaba de hacer. Lo decide el código, no el modelo."""

# herramienta → ventana. Leer o cambiar la misma cosa lleva a la misma ventana
SCREEN_OF = {
    "list_tasks": "tasks", "add_task": "tasks", "complete_task": "tasks", "delete_task": "tasks",
    "move_task": "board", "complete_reminder": "calendar",
    "list_reminders": "reminders", "set_reminder": "reminders", "edit_reminder": "reminders", "delete_reminders": "reminders",
    "read_notes": "notes", "add_note": "notes", "delete_note": "notes",
    "what_i_know": "learned", "remember": "learned", "forget": "learned",
}


# lo que el usuario pidió ver con «muéstrame…» (mostrar_ventana) → clave de la ventana en la app
ASKED = {"chat": "chat", "hoy": "today", "recordatorios": "reminders", "pendientes": "tasks", "notas": "notes",
         "lo que sé de ti": "learned", "coche": "car",
         "calendario": "calendar", "tablero": "board"}


def screen_for(calls: list[tuple[str, dict]]) -> str | None:
    """La ventana de la última herramienta de este turno que tiene una (la más reciente es de la que se habla)."""
    for name, args in reversed(calls):
        if name == "mostrar_ventana" and args.get("ventana") in ASKED:
            return ASKED[args["ventana"]]
        if name in SCREEN_OF:
            return SCREEN_OF[name]
    return None
