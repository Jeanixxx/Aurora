// 0.32: la hora viva y la forma de los datos. Todo llega del teléfono (puente.js): la interfaz nunca inventa nada.
let HOY = '', AHORA = 0;
/** Lee el reloj del teléfono. Devuelve qué cambió desde la última vez: '' nada, 'min' el minuto, 'dia' el día. */
function reloj() {
  const n = new Date(), p = x => String(x).padStart(2, '0'), d = `${n.getFullYear()}-${p(n.getMonth() + 1)}-${p(n.getDate())}`, m = n.getHours() * 60 + n.getMinutes();
  const r = d !== HOY ? 'dia' : m !== AHORA ? 'min' : ''; HOY = d; AHORA = m; return r;
}
reloj();

/** Lo que se ve. items, shop, usual, notes y pairs son la agenda; lo demás llega por separado. */
const D = {
  items: [], shop: [], usual: [], notes: [], pairs: [], online: true, queued: 0, loaded: false, hub: true,
  msg: { n: 0, l: [] }, money: null, gasto: null, know: [], con: [], car: { on: false, st: 'STOPPED', missing: '', pct: -1, err: '', brief: true, live: '' },
};
