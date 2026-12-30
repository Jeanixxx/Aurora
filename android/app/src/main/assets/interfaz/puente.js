// 0.32: el puente con el teléfono. Lee lo que hay (N.estado), pide cambios (N.cambiar) y recibe avisos (desdeApp, en gestos.js).
// Del otro lado está Puente.kt. La agenda manda: después de cada cambio se dibuja lo que contestó AgendaStore, no lo que
// supone la pantalla.
const N = window.Nativo;
const leerJson = (s, d) => { try { return JSON.parse(s); } catch (e) { return d; } };

/** Llega la agenda completa. Lo recién creado cambia de número provisional a definitivo sin parpadear. */
function poner(a) {
  if (!a) return;
  const had = [...D.items, ...D.shop, ...D.notes].filter(o => o.n < 0), ids = new Set([...D.items, ...D.shop, ...D.notes].map(o => o.id));
  ['items', 'shop', 'usual', 'notes', 'pairs', 'online', 'queued', 'loaded'].forEach(k => { if (k in a) D[k] = a[k]; });
  if (had.length) {
    const now = [...D.items, ...D.shop, ...D.notes], still = new Set(now.map(o => o.id)), fresh = now.filter(o => o.n > 0 && !o.occ && !ids.has(o.id));
    had.filter(o => !still.has(o.id)).forEach(o => {
      const i = fresh.findIndex(f => f.id[0] === o.id[0] && f.t === o.t && (f.day || '') === (o.day || '')); if (i < 0) return;
      const f = fresh.splice(i, 1)[0]; RENAME.set(o.id, f.id); document.querySelectorAll(`[data-key="${o.id}"]`).forEach(e => { e.dataset.key = f.id; });
    });
  }
}
/** Número provisional -> definitivo: quien se quedó con el viejo (un «Deshacer», una hoja abierta) encuentra lo mismo. */
const RENAME = new Map(), real = id => RENAME.get(id) || id;

// ---------------------------------------------------------------- las citas del calendario del teléfono: solo se ven
const EV = new Map();
function citas(d) {
  const m = d.slice(0, 7);
  if (!EV.has(m)) { const t = {}; leerJson(N.citas(m), []).forEach(e => { (t[e.day] = t[e.day] || []).push(e); }); EV.set(m, t); }
  const l = EV.get(m)[d] || []; l.forEach(e => { const [h, x] = (e.time || '0:0').split(':'); e.past = d < HOY || (d === HOY && !!e.time && +h * 60 + +x + (e.dur || 0) <= AHORA); }); return l;
}
const cita = id => { for (const t of EV.values()) for (const l of Object.values(t)) { const e = l.find(x => x.id === id); if (e) return e; } return null; };

// ---------------------------------------------------------------- los cambios, con el mismo vocabulario del hub (AgendaEdit.kt)
const kindOf = o => o.id[0] === 'n' ? 'note' : o.id[0] === 'r' ? 'reminder' : 'task';
const C = {
  hecho: (o, on) => kindOf(o) === 'reminder' ? { op: on ? 'complete' : 'reopen', kind: 'reminder', id: o.n } : C.estado(o, on ? 'done' : 'todo'),
  estado: (o, s) => ({ op: 'status', kind: 'task', id: o.n, data: { status: s } }),
  borra: o => ({ op: 'delete', kind: kindOf(o), id: o.n }),
  /** dur: solo si cambia cuánto dura. */
  mueve: (o, day, time, sure, dur) => ({ op: o.k === 'rem' ? 'reschedule' : 'schedule', kind: kindOf(o), id: o.n, data: { day: day || null, time: time || null, ...(sure ? { confirm_early: true } : {}), ...(dur ? { dur } : {}) } }),
  mis3: (o, on) => ({ op: 'top', kind: 'task', id: o.n, data: { on } }),
  fija: (o, on) => ({ op: 'pin', kind: 'note', id: o.n, data: { on } }),
  antes: (o, b) => ({ op: 'move', kind: 'note', id: o.n, data: { before: b ? b.n : null } }),
  pendiente: o => ({ op: 'to_task', kind: 'note', id: o.n }),
  compra: (o, data) => ({ op: 'shop', kind: 'task', id: o.n, data }),
  // id 0: el teléfono aparta el número provisional
  nuevo: (k, data) => ({ op: 'add', kind: { rem: 'reminder', task: 'task', shop: 'task', note: 'note' }[k], id: 0, data: k === 'shop' ? { ...data, list: 'compras' } : data }),
};
/** Manda uno o varios cambios. Devuelve { n: fichas para deshacer, ids: lo creado } o { no: por qué no }. */
function manda(ops, late) { const r = leerJson(N.cambiar(JSON.stringify([].concat(ops)), !!late), { no: 'No pude guardarlo' }); poner(r.agenda); return r; }
function regresa(n) { poner(leerJson(N.deshacer(JSON.stringify(n)), null)); }
