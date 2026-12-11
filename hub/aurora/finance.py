from datetime import datetime, timedelta

STALE_AFTER = timedelta(hours=24)
SHOWN = 15  # movimientos que se enseñan al modelo; el resto solo cuenta en los totales


def money(v) -> str:
    return f"${float(v):,.2f}"


def _when(ms) -> datetime:
    ms = float(ms)
    return datetime.fromtimestamp(ms / 1000 if ms > 1e11 else ms)   # tolera segundos además de milisegundos


def _clean(m) -> dict | None:
    """Un movimiento con forma inesperada se salta: nunca tumba el resumen entero."""
    try:
        return {**m, "at": float(m["at"]), "amount": abs(float(m.get("amount") or 0)),
                "direction": m.get("direction") or "", "description": m.get("description") or "",
                "kind": m.get("category") or m.get("type") or "general"}
    except (TypeError, ValueError, KeyError):
        return None


def _since(periodo: str, now: datetime) -> datetime | None:
    midnight = now.replace(hour=0, minute=0, second=0, microsecond=0)
    return {
        "hoy": midnight,
        "semana": midnight - timedelta(days=6),
        "mes": midnight.replace(day=1),
    }.get(periodo)  # "todo" u otro: sin límite


def describe(snap: dict, now: datetime, periodo: str = "mes", categoria: str = "", buscar: str = "") -> str:
    """Resume la copia de Ábaco en texto para que Claude responda con números reales (nunca inventados)."""
    if not isinstance(snap, dict) or snap.get("v") != 1:
        return "No pude leer la copia de Ábaco (versión no compatible). Actualiza Aurora y Ábaco."
    lines = []
    at = _when(snap["at"]) if snap.get("at") else None
    if at:
        stale = now - at > STALE_AFTER
        lines.append(f"Copia de Ábaco del {at:%d/%m %H:%M}" + (" (desactualizada: abre Ábaco para refrescarla)" if stale else "") + ".")
    t = snap.get("totals") or {}
    lines.append(f"Total disponible {money(t.get('available', 0))}; deudas {money(t.get('debt', 0))}; patrimonio {money(t.get('netWorth', 0))}.")
    if snap.get("accounts"):
        lines.append("Cuentas: " + "; ".join(f"{a['name']} {money(a['balance'])}" for a in snap["accounts"]) + ".")
    if snap.get("cards"):
        lines.append("Tarjetas: " + "; ".join(f"{c['name']} debes {money(c['owed'])} de {money(c['limit'])}" for c in snap["cards"]) + ".")
    if snap.get("loans"):
        lines.append("Préstamos: " + "; ".join(f"{l['name']} debes {money(l['owed'])}" for l in snap["loans"]) + ".")
    if snap.get("owedToMe"):
        lines.append("Te deben: " + "; ".join(f"{d['person']} {money(d['amount'])} ({d['concept']})" for d in snap["owedToMe"]) + ".")
    if snap.get("budgets"):
        lines.append("Presupuestos del mes: " + "; ".join(
            f"{b['category']}: gastado {money(b['spent'])} de {money(b['amount'])}" for b in snap["budgets"]) + ".")

    soon = []
    for u in snap.get("upcoming") or []:
        try:
            soon.append(f"{u['concept']} {money(u['amount'])} el {_when(u['due']):%d/%m}" + (f" ({u['card']})" if u.get("card") else ""))
        except (TypeError, ValueError, KeyError):
            continue
    if soon:
        lines.append("Próximos pagos: " + "; ".join(soon[:8]) + ".")

    since = _since(periodo, now)
    cat, text = categoria.strip().lower(), buscar.strip().lower()
    clean = [c for c in map(_clean, snap.get("movements") or []) if c is not None]
    clean.sort(key=lambda m: m["at"], reverse=True)   # «los más recientes» de verdad, venga como venga el orden
    moves = [m for m in clean
             if (since is None or _when(m["at"]) >= since)
             and (not cat or cat in str(m.get("category", "")).lower())
             and (not text or text in str(m.get("description", "")).lower())]
    label = {"hoy": "hoy", "semana": "últimos 7 días", "mes": "este mes"}.get(periodo, "todo lo guardado")
    if not moves:
        lines.append(f"Sin movimientos ({label}) con ese filtro.")
        return "\n".join(lines)
    inc = sum(m["amount"] for m in moves if m["direction"] == "in")
    exp = sum(m["amount"] for m in moves if m["direction"] == "out")
    lines.append(f"Movimientos ({label}): ingresos {money(inc)}, gastos {money(exp)}, {len(moves)} en total.")
    by_cat: dict[str, float] = {}
    for m in moves:
        if m["direction"] == "out":
            by_cat[m.get("category") or "general"] = by_cat.get(m.get("category") or "general", 0) + m["amount"]
    if by_cat:
        lines.append("Gasto por categoría: " + "; ".join(f"{k} {money(v)}" for k, v in sorted(by_cat.items(), key=lambda kv: -kv[1])) + ".")
    lines.append(f"Los {min(SHOWN, len(moves))} más recientes:")
    for m in moves[:SHOWN]:
        sign = "+" if m["direction"] == "in" else "-" if m["direction"] == "out" else "~"
        lines.append(f"{_when(m['at']):%d/%m} {m['description']} {sign}{money(m['amount'])} ({m['kind']}, {m.get('account', '')})")
    return "\n".join(lines)
