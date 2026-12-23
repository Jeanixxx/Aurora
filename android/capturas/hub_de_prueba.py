"""0.32: el hub de verdad (carpeta hub/) con datos inventados y un modelo de mentira, para probar la app en un teléfono virtual.

Uso: python3 hub_de_prueba.py <carpeta de trabajo> <puerto>     (con las dependencias de hub/requirements.lock)
La base se crea la primera vez y se queda en la carpeta: apagarlo y volver a encenderlo es como reiniciar la PC. No llama a
Claude ni a ningún servicio: las respuestas están escritas aquí. Lo demás (rutas, reglas, confirmaciones, base) es el código real.
"""
import os
import sys
from datetime import datetime, time, timedelta
from types import SimpleNamespace as NS

carpeta, puerto = os.path.abspath(sys.argv[1]), int(sys.argv[2])
os.makedirs(carpeta, exist_ok=True)
sys.path.insert(0, os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "..", "hub"))
CLAVE = "hub-de-muestra"
os.environ.update(AURORA_TOKEN=CLAVE, ANTHROPIC_API_KEY="de-mentira", AURORA_WEB="0", AURORA_MCP="0",
                  AURORA_MCP_FILE=os.path.join(carpeta, "sin-mcp.json"), GOOGLE_TOKEN_FILE=os.path.join(carpeta, "sin-google.json"))
os.chdir(carpeta)

import anthropic  # noqa: E402
import uvicorn    # noqa: E402

hoy = datetime.now().replace(microsecond=0)
dia = lambda n: (hoy + timedelta(days=n)).date().isoformat()
alas = lambda n, h: datetime.combine((hoy + timedelta(days=n)).date(), time.fromisoformat(h))


def di(t): return [NS(type="text", text=t)]
def usa(nombre, **datos): return [NS(type="tool_use", id="t1", name=nombre, input=datos)]


# lo que dice el modelo cuando la persona dice algo: una herramienta y luego la frase, o solo la frase
GUION = {
    "Recuérdame cambiar la banda mañana a las 11": (usa("set_reminder", text="Cambiar la banda", due_iso=alas(1, "11:00").isoformat()), "Listo, señor. Mañana a las 11 le recuerdo cambiar la banda."),
    "Borra la nota del garrafón": (usa("delete_note", buscar="Garrafón"), "¿Borro la nota del garrafón?"),
    "Hola": (None, "Hola, señor. Lo más cercano es la junta de mantenimiento."),
}


class Mensajes:
    def create(self, **k):
        ultimo = k["messages"][-1]["content"]
        if isinstance(ultimo, str):
            self.guion = next((v for t, v in GUION.items() if ultimo.strip().endswith(t)), (None, "Listo, señor."))
            if self.guion[0]: return NS(stop_reason="tool_use", content=self.guion[0], usage=None)
        return NS(stop_reason="end_turn", content=di(self.guion[1]), usage=None)

    def stream(self, **k):
        r = self.create(**k); textos = [b.text for b in r.content if b.type == "text"]

        class En:
            text_stream = iter(textos)
            def __enter__(s): return s
            def __exit__(s, *a): return False
            def get_final_message(s): return r
        return En()


class Modelo:
    def __init__(self, *a, **k): self.messages = Mensajes()


def sembrar(ruta):
    """Un día normal de mantenimiento, inventado. Las horas son de hoy, así que lo que ya pasó queda hecho (menos uno, vencido)."""
    from aurora.store import Store
    s = Store(ruta)
    s.mark_overdue(s.add_reminder("Enviar el reporte semanal", alas(-1, "18:00")))
    for t, n, h, d, nota, rep in [
        ("Revisar el compresor de la línea 2", 0, "08:30", 30, "", None), ("Junta de mantenimiento", 0, "12:30", 60, "Sala B. Llevar el reporte de paros.", None),
        ("Pagar la luz", 0, "17:00", None, "", None), ("Cambiar el filtro del agua", 1, "09:00", None, "", None), ("Cita en el taller", 2, "11:00", 90, "Afinación y revisar frenos", None),
        ("Regar las plantas", 1, "07:30", None, "", "daily"), ("Cumpleaños de Ana", 5, "10:00", None, "", None), ("Renovar el seguro del coche", 12, "10:00", None, "", None)]:
        r = s.add_reminder(t, alas(n, h), rep, d, nota)
        if alas(n, h) <= hoy: s.complete_reminder(r)
    for t, n, d, nota in [("Revisar la tarjeta del variador", 0, 45, "Medir la compuerta con el osciloscopio"), ("Ordenar la bodega", 3, None, None), ("Comprar café", None, None, None),
                          ("Actualizar el inventario de refacciones", None, None, None), ("Arreglar la llave del baño", -2, None, None)]:
        s.add_task(t, dia(n) if n is not None else None, None, d, nota)
    s.set_task_top(1, True, hoy); s.set_task_top(4, True, hoy)
    s.set_task_status(s.add_task("App de bodega: pantalla de entradas", dia(1)), "doing", hoy)
    for t, p, c, tienda in [("tortilla", "Panadería y tortillería", "2 kg", "Soriana"), ("jitomate", "Frutas y verduras", "1 kg", "Soriana"), ("leche deslactosada", "Lácteos y huevo", "2 litros", ""),
                            ("espuma para colchón", "Hogar y ferretería", "", "Home Depot")]:
        s.add_task(t, list="compras", qty=c, aisle=p, tienda=tienda)
    for t in ["Medidas del cuarto: 3.20 × 2.80 m", "Tornillos M6 × 20 para la guarda del motor (pedir 50)", "Idea: que la app de bodega lea el código de barras", "Garrafón: pedir 2 el jueves"]: s.add_note(t)
    s.add_memory("Prefiere que le diga «señor»."); s.add_memory("Los avisos le sirven 10 minutos antes."); s.add_priority_contact("Mamá", hoy)


anthropic.Anthropic = Modelo
from aurora.main import build_app  # noqa: E402

base = os.path.join(carpeta, "aurora.db")
if not os.path.exists(base): sembrar(base)
print("hub de prueba listo", flush=True)
uvicorn.run(build_app(base), host="127.0.0.1", port=puerto, log_level="warning")
