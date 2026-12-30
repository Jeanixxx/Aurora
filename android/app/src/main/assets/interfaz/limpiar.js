// 0.35: limpiar las notas, una por una, en el mazo de ordenar.js. Aquí solo se decide: nada se borra hasta terminar la tanda y aceptar
// el repaso, donde se regresa la que se quiera. Las que coinciden con algo ya hecho van primero.

// ---------------------------------------------------------------- ¿son la misma cosa? Igual que parecidos() de hub/aurora/similar.py
const RELLENO = new Set('a al ante con de del el en la las lo los mi mis su sus tu tus un una unos unas y o que por para le les me te se ya hoy manana pasado recordar recuerdame recordatorio pendiente tengo hay ir que es'.split(' '));
function raiz(w) {
  for (const f of ['selo', 'sela', 'rle', 'rles', 'rlo', 'rla', 'rse']) if (w.endsWith(f) && w.length - f.length >= 3) { w = w.slice(0, -f.length) + 'r'; break; }
  return w.length > 4 && w.endsWith('s') ? w.slice(0, -1) : w;
}
const palabras = t => new Set((plano(t || '').match(/[a-z0-9]+/g) || []).filter(w => !RELLENO.has(w) && w.length > 1).map(raiz));
function parecidos(a, b) {
  const x = palabras(a), y = palabras(b); if (!x.size || !y.size) return false; const n = [...x].filter(w => y.has(w)).length, s = Math.min(x.size, y.size), g = Math.max(x.size, y.size);
  return n === s && s === g || n >= 2 && n / s >= .75 && n / g >= .5;
}

// ---------------------------------------------------------------- qué notas y en qué orden
/** did: lo que has decidido (nada de eso ha pasado todavía). vistas: las que ya pasaron en tandas anteriores. */
const LIMPIA = { q: [], did: new Map(), vistas: [] }, DIEZ = 10;
/** Las fijadas no entran: las pusiste arriba por algo. */
const sueltas = () => D.notes.filter(n => !n.pin);
const hecha = n => D.items.find(i => i.k === 'task' && i.done && parecidos(i.t, n.t));
const nota = id => D.notes.find(n => n.id === real(id));
function porLimpiar() { const L = sueltas().filter(n => !LIMPIA.vistas.some(v => real(v) === n.id)), h = new Set(L.filter(hecha)); return [...L.filter(n => h.has(n)), ...L.filter(n => !h.has(n))]; }
const limpiaBtn = () => { const n = sueltas().length; return n ? `<div class="pad" data-key="limpiar" style="padding-top:12px">${btn(n === 1 ? 'Limpiar una nota' : `Limpiar ${n} notas`, 'limpiar')}</div>` : ''; };

// ---------------------------------------------------------------- una por una
function limpiar() {
  const seguia = LIMPIA.q.filter(id => nota(id) && !nota(id).pin); LIMPIA.vistas = []; if (!porLimpiar().length) return;
  if (!LIMPIA.did.size || !seguia.length) limpiaTanda(); else LIMPIA.q = seguia; // la dejaste a medias: sigue donde ibas
  mazo('Limpiar notas', { modo: 'notas', undo: [], plan: null, edit: null }); LEAD.sellos = { der: ['Se queda', '--mint'], izq: ['Borrar', '--rose'], arriba: ['Pendiente', '--peach'] }; limpiaSigue();
}
function limpiaTanda() { LIMPIA.did = new Map(); LIMPIA.q = porLimpiar().slice(0, DIEZ).map(n => n.id); }
function limpiaSigue() {
  const L = LIMPIA.q = LIMPIA.q.filter(nota), n = L.findIndex(id => !LIMPIA.did.has(id)); pasos(L.length, n < 0 ? L.length : n); if (n < 0) return repaso(); const x = nota(L[n]), h = hecha(x); LEAD.id = L[n]; LEAD.gesto = l => limpiaDecide({ der: 'queda', izq: 'borra', arriba: 'pend' }[l]);
  mazoPon(`<div class="carta nota">${h ? `<p class="hecha">${icon('check', 17, 2.4)}<span class="cut">Parece hecha${plano(h.t) === plano(x.t) ? '' : `: ${esc(h.t)}`}</span></p>` : ''}<p class="ntx ${x.t.length > 130 ? 'larga' : ''}">${esc(x.t)}</p></div>`,
    `<div class="limpia3" style="display:flex;gap:8px">${btnG('Borrar', 'limpia:borra', 'ghost big grow', 'izq')}${btnG('Pendiente', 'limpia:pend', 'ghost big grow', 'arriba')}${btnG('Se queda', 'limpia:queda', 'pri big grow', 'der')}</div>`,
    n ? `<button type="button" class="ib press" data-a="limpiaatras" aria-label="La nota anterior">${icon('back', 26, 2.1)}</button>` : '');
}
async function limpiaDecide(k) {
  if (LEAD.busy) return; LEAD.busy = true; LIMPIA.did.set(LEAD.id, k); hap({ borra: 'borra', pend: 'listo', queda: 'tac' }[k]); pasos(LIMPIA.q.length, LIMPIA.did.size);
  await sale({ borra: 'izq', pend: 'arriba', queda: 'der' }[k]); LEAD.busy = false; if (LEAD.on) limpiaSigue();
}
/** La anterior vuelve a preguntarse. */
function limpiaAtras() { if (LEAD.busy) return; const L = LIMPIA.q.filter(id => LIMPIA.did.has(id)); if (!L.length) return; hap('sale'); LIMPIA.did.delete(L[L.length - 1]); limpiaSigue(); }

// ---------------------------------------------------------------- el repaso: lo último antes de que algo cambie
function repaso(again) {
  LEAD.gesto = null; LEAD.id = null; const g = k => LIMPIA.q.filter(id => LIMPIA.did.get(id) === k && nota(id)), b = g('borra'), p = g('pend'), q = g('queda').length, v = (n, a, z) => n === 1 ? a : z;
  const fila = (id, ic) => `<div class="rep" data-key="rep-${id}"><span style="color:var(${ic === 'bin' ? '--rose' : '--mint'})">${icon(ic, 20)}</span><span class="grow cut2">${esc(nota(id).t)}</span>${btn('Regresar', 'limpiaregresa:' + id, 'text', `aria-label="Regresar: ${esc(nota(id).t)}"`)}</div>`;
  const html = `<div class="repaso">${b.length ? `<h2>${v(b.length, 'Se borra una', `Se borran ${b.length}`)}</h2>${b.map(id => fila(id, 'bin')).join('')}` : ''}${p.length ? `<h2>${v(p.length, 'Una pasa a pendientes', `${p.length} pasan a pendientes`)}</h2>${p.map(id => fila(id, 'check')).join('')}` : ''}${b.length + p.length ? '' : '<p class="serif" id="leadsay">Todas se quedan, señor.</p>'}${q && b.length + p.length ? `<p class="small mist" style="padding:14px 0">${v(q, 'Una se queda', `${q} se quedan`)}</p>` : ''}</div>`;
  const pie = btn(b.length ? p.length ? `Borrar ${b.length} y pasar ${p.length}` : `Borrar ${b.length}` : p.length ? `Pasar ${p.length} a pendientes` : 'Listo', 'limpiaya', 'pri fillw si');
  const top = `<button type="button" class="ib press" data-a="limpiaatras" aria-label="La nota anterior">${icon('back', 26, 2.1)}</button>`;
  if (again) { flip($('#leadbody'), () => { $('#leadbody .medio').innerHTML = html; $('#leadbody .pie').innerHTML = pie; }); } else { mazoPon(html, pie, top); hap('habla'); } $('#leadbody .medio').style.touchAction = 'pan-y';
}
function limpiaRegresa(id) { hap('sale'); LIMPIA.did.set(id, 'queda'); repaso(true); }
/** Ahora sí. Lo borrado no sale del teléfono hasta que se va el aviso: «Deshacer» lo regresa completo. */
function limpiaYa() {
  const g = k => LIMPIA.q.filter(id => LIMPIA.did.get(id) === k).map(nota).filter(Boolean), b = g('borra'), p = g('pend'), one = (l, late) => { if (!l.length) return null; const r = manda(l.map(n => late ? C.borra(n) : C.pendiente(n)), late); if (r.no) { hap('pide'); toast(r.no); } return r; };
  const r2 = one(p, false); if (r2 && r2.no) return; const r = one(b, true); if (r && r.no) return;
  hap(b.length ? 'borra' : 'listo'); LIMPIA.vistas.push(...LIMPIA.q); LIMPIA.q = []; LIMPIA.did = new Map(); refresh();
  const say = [b.length && (b.length === 1 ? 'Una nota borrada' : `${b.length} notas borradas`), p.length && (p.length === 1 ? 'una es pendiente' : `${p.length} son pendientes`)].filter(Boolean).join(', '), mas = porLimpiar().length;
  if (!mas) leadClose(); else {
    pasos(0, 0); mazoPon(`<p class="serif" id="leadsay" style="margin:auto 0">${mas === 1 ? 'Queda una.' : `Quedan ${mas}.`}</p>`, `<div style="display:flex;gap:10px">${btn('Dejarlo aquí', 'leadend', 'ghost big grow')}${btn('Seguir', 'limpiamas', 'pri big grow')}</div>`);
  }
  if (say) toast(cap(say), r ? () => { regresa(r.n); LIMPIA.vistas = LIMPIA.vistas.filter(id => !b.some(n => n.id === id)); hap('sale'); refresh(); } : null);
}
function limpiaMas() { hap('toque'); limpiaTanda(); limpiaSigue(); }
/** Cerrar a medias: no cambió nada, y si vuelves hoy sigue donde ibas. */
function limpiaDeja() { hap('sale'); const media = LIMPIA.did.size; leadClose(); if (media) toast('No se borró nada'); }
