"""Qué ventana de la app conviene enseñar según lo que Aurora acaba de hacer. Lo decide el código, no el modelo."""

# herramienta → ventana. Leer o cambiar la misma cosa lleva a la misma ventana
SCREEN_OF = {
    "list_tasks": "tasks", "add_task": "tasks", "complete_task": "tasks",
    "list_reminders": "reminders", "set_reminder": "reminders", "edit_reminder": "reminders", "delete_reminders": "reminders",
    "read_notes": "notes", "add_note": "notes",
    "what_i_know": "learned", "remember": "learned", "forget": "learned",
}


def screen_for(tool_names: list[str]) -> str | None:
    """La ventana de la última herramienta de este turno que tiene una (la más reciente es de la que se habla)."""
    for name in reversed(tool_names):
        if name in SCREEN_OF:
            return SCREEN_OF[name]
    return None
