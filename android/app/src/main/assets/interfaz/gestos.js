// 0.32: el dedo: tocar, mantener, arrastrar, deslizar, asomarse. Lo que hace cada botón, lo que avisa el teléfono y el arranque.
const G = { mode: null, eat: false };
let TOUCH = 0;
const local = e => { const a = app.getBoundingClientRect(); return { x: e.clientX - a.left, y: e.clientY - a.top }; };
const thing = id => { id = real(id); return get(id) || D.notes.find(n => n.id === id) || D.shop.find(n => n.id === id); };

// ---------------------------------------------------------------- hecho y borrar, con su movimiento
const busy = new Set();
async function done(id) {
  const i = get(id); if (!i || i.k === 'ev' || busy.has(id)) return; busy.add(id); const on = !i.done, wasSheet = $('#sheet').classList.contains('on'); closeSheet();
  hap(on ? 'listo' : 'no');
  $$(`[data-a="done:${id}"].ck`, page()).forEach(c => { c.setAttribute('aria-checked', on); const s = c.parentElement.querySelector('.strike'); if (s) s.classList.toggle('on', on); });
  const card = $(`.card[data-card="${id}"]`), b = card && $('.b.pri', card);
  if (cur === 2 && b && on) { b.innerHTML = icon('check', 22, 2.6); b.style.background = 'var(--mint)'; $('path', b) && anim($('path', b), [{ strokeDasharray: 22, strokeDashoffset: 22 }, { strokeDasharray: 22, strokeDashoffset: 0 }], 260); }
  const ev = $(`.ev[data-key="${id}"]`); if (cur === 3 && ev && on) anim(ev, [{ transform: 'none' }, { transform: 'scale(1.03)' }, { transform: 'none' }], 280);
  await wait(wasSheet ? 240 : 420); busy.delete(id);
  act(`${on ? 'Hecho' : 'Reabierto'}: ${i.t}`, C.hecho(i, on), { h: null, key: null });
}
async function del(id, now) {
  const o = thing(id); if (!o || busy.has(id)) return; const sheet = $('#sheet').classList.contains('on'); if (sheet) { closeSheet(); await wait(200); } hap('borra');
  if (!now && !still()) { busy.add(id); const l = $$(`[data-key="${id}"]`, page()).map(e => e.animate([{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateX(-46px) scale(.97)' }], { duration: 210, easing: EASE, fill: 'forwards' }).finished); await Promise.all(l); busy.delete(id); }
  act(`Borrado: ${o.t}`, C.borra(o), { h: null, key: null, late: true });
}
async function cart(id) {
  const s = D.shop.find(x => x.id === id); if (!s || busy.has(id)) return; busy.add(id); const on = !s.done; hap(on ? 'listo' : 'no');
  $$(`[data-a="cart:${id}"].ck`, page()).forEach(c => { c.setAttribute('aria-checked', on); $('.strike', c.parentElement).classList.toggle('on', on); }); await wait(360); busy.delete(id);
  const r = act(on ? `En el carrito: ${s.t}` : `A la lista: ${s.t}`, C.hecho(s, on), { h: null, key: null }); if (r && on && D.shop.every(x => x.done)) { hideToast(); await wait(260); hap('habla'); }
}

// ---------------------------------------------------------------- tarjeta que flota al mantener
function float(html, el) {
  const f = $('#float'), a = app.getBoundingClientRect(); f.innerHTML = html; f.style.width = el ? '' : 'calc(100% - 40px)'; f.style.visibility = 'visible';
  const w = f.offsetWidth, h = f.offsetHeight; let x = 20, y = app.clientHeight - dockH() - h - 14 - ($('#toast').classList.contains('on') ? 72 : 0);
  if (el) { const r = el.getBoundingClientRect(); x = clamp(r.left - a.left + r.width / 2 - w / 2, 12, app.clientWidth - w - 12); y = r.top - a.top - h - 12; if (y < 40) y = Math.min(r.bottom - a.top + 12, app.clientHeight - h - 12); f.style.transformOrigin = `${r.left - a.left + r.width / 2 - x}px ${y < r.top - a.top ? '110%' : '-10%'}`; } else f.style.transformOrigin = '50% 100%';
  f.style.left = x + 'px'; f.style.top = y + 'px';
}
const unfloat = () => { $('#float').style.visibility = 'hidden'; };
function detail(i, el) {
  float(i.k ? `<b>${esc(i.t)}</b>${when(i)}${i.rep ? ', ' + lc(i.rep) : ''}${i.note ? `<span style="display:block;margin-top:6px">${esc(i.note)}</span>` : ''}` : `<b>${esc(i.t)}</b>${[i.w, i.q, i.s, i.a].filter(Boolean).map(esc).join(', ')}`, el);
  anim($('#float'), [{ opacity: 0, transform: 'scale(.9)' }, { opacity: 1, transform: 'none' }], 220, SPRING);
}

// ---------------------------------------------------------------- arrastrar
function dragStart() {
  const o = G.obj = thing(G.key), a = app.getBoundingClientRect(), r = G.el.getBoundingClientRect(); G.mode = 'drag'; hap('alza'); unfloat();
  const tl = G.el.classList.contains('ev'); G.off = tl ? clamp(G.y0 - r.top, 0, 40) : 0; G.home = { x: r.left - a.left, y: r.top - a.top };
  const g = document.createElement('div'); g.id = 'ghost'; g.innerHTML = `${o.k ? mark({ ...o, done: false }) : ''}<span class="cut">${esc(o.t)}</span>`; app.append(g); G.g = g; G.gw = g.offsetWidth; G.gx = G.home.x; G.gy = G.home.y; G.rot = 0;
  anim(g, [{ opacity: 0 }, { opacity: 1 }], 120); $$(`[data-key="${G.key}"]`).forEach(e => e.classList.add('lifted')); G.el.classList.remove('down');
  $('#trash').classList.add('on'); $('#trashtext').textContent = 'Borrar'; G.min = null; G.over = null; G.dwell = null;
}
function dragOver() {
  const { cx, cy } = G, p = { x: cx, y: cy }, a = app.getBoundingClientRect(), y = cy - a.top, hot = y > app.clientHeight - dockH() - 8;
  if (hot !== !!G.hot) { G.hot = hot; $('#trash').classList.toggle('hot', hot); $('#trashtext').textContent = hot ? 'Suelta' : 'Borrar'; hap(hot ? 'entra' : 'sale'); }
  const el = hot ? null : document.elementFromPoint(p.x, p.y), dw = el && el.closest('[data-dwell]');
  if (dw !== G.dwell) { G.dwell && G.dwell.classList.remove('hot'); clearTimeout(G.dt); G.dwell = dw; if (dw && G.obj.k) { dw.classList.add('hot'); const n = +dw.dataset.dwell; const again = () => { if (G.mode !== 'drag' || !G.dwell) return; CAL.step(n); $$(`[data-key="${G.key}"]`).forEach(e => e.classList.add('lifted')); G.over = null; G.dwell = null; }; G.dt = setTimeout(again, 520); } }
  let t = el && el.closest('[data-drop]'); if (t && (!page().contains(t) || (G.key[0] === 'n') !== t.dataset.drop.startsWith('note') || (G.key[0] !== 'n' && !G.obj.k) || t.dataset.key === G.key)) t = null; if (t && G.obj.k === 'rem' && t.dataset.drop.startsWith('col')) t = null;
  if (t !== G.over) { if (G.over) G.over.classList.remove('over'); const gb = $('#guidebox'); if (gb) gb.remove(); G.min = null; G.over = t; if (t && t.dataset.drop !== 'hour') { t.classList.add('over'); hap('tac'); } }
  if (t && t.dataset.drop === 'hour') {
    const m = CAL.minuteAt(cy - G.off); if (m !== G.min) { hap('tic'); G.min = m; const gb = $('#guidebox'); if (!gb) t.insertAdjacentHTML('beforeend', CAL.guide(m, G.obj.dur || 30)); else { gb.style.setProperty('--t', m / 60); gb.firstElementChild.textContent = h12(hhmm(m)); } }
  }
}
function dragEnd(ok) {
  const g = G.g, o = G.obj, id = G.key, a = app.getBoundingClientRect(), t = G.over, hot = G.hot, min = G.min; clearTimeout(G.dt);
  $('#trash').classList.remove('hot', 'on'); if (t) t.classList.remove('over'); if (G.dwell) G.dwell.classList.remove('hot'); const gb = $('#guidebox'); if (gb) gb.remove(); $$('.lifted').forEach(e => e.classList.remove('lifted')); G.mode = null; G.g = null; G.hot = false; G.over = null;
  const at = `translate(${G.gx}px,${G.gy}px) rotate(${G.rot}deg)`, bye = (to, ms, e = EASE) => { if (still()) { g.remove(); return Promise.resolve(); } const q = g.animate([{ transform: at, opacity: 1 }, to], { duration: ms, easing: e, fill: 'forwards' }).finished; return q.then(() => g.remove()); };
  if (ok && hot) { hap('borra'); $$(`[data-key="${id}"]`, page()).forEach(e => { e.style.opacity = 0; }); bye({ transform: `translate(${app.clientWidth / 2 - G.gw / 2}px,${app.clientHeight - 60}px) scale(.2) rotate(0deg)`, opacity: 0 }, 240).then(() => act(`Borrado: ${o.t}`, C.borra(o), { h: null, key: null, late: true })); return; }
  let went = false;
  if (ok && t) {
    const [k, v] = t.dataset.drop.split(':');
    if (k === 'hour') went = move(id, CAL.day, hhmm(min)); else if (k === 'day') went = move(id, v, o.time || null); else if (k === 'nohour') { if (o.day !== CAL.day || o.time) went = move(id, CAL.day, null); } else if (k === 'nodate') went = move(id, null, null);
    else if (k === 'note') { const L = [...D.notes].sort((x, y) => (y.pin ? 1 : 0) - (x.pin ? 1 : 0)), to = L.findIndex(n => n.id === v), from = L.findIndex(n => n.id === id); went = act('Movida', C.antes(o, from < to ? L[to + 1] : L[to]), { key: id }); }
    else if (k === 'col') { const now = o.done ? 'done' : o.doing ? 'doing' : 'todo'; if (now !== v) went = act(`${{ todo: 'Por hacer', doing: 'En curso', done: 'Hecho' }[v]}: ${o.t}`, C.estado(o, v), { key: id }); }
  }
  if (went) { g.remove(); const n = $(`[data-key="${id}"]`, page()); if (n && !still()) { n.getAnimations().forEach(x => x.cancel()); const r = n.getBoundingClientRect(); anim(n, [{ transform: `translate(${G.gx + a.left - r.left}px,${G.gy + a.top - r.top}px) scale(1.03)` }, { transform: 'none' }], 380, SPRING); } }
  else { if (!ok || !t) hap('sale'); bye({ transform: `translate(${G.home.x}px,${G.home.y}px)`, opacity: .2 }, 240); }
}

// ---------------------------------------------------------------- el dedo
const stopTouch = e => { if (G.mode && G.mode !== 'wait' && e.cancelable) e.preventDefault(); };
app.addEventListener('touchmove', stopTouch, { passive: false });
app.addEventListener('contextmenu', e => { if (!e.target.closest('input,textarea')) e.preventDefault(); });
app.addEventListener('pointerdown', e => {
  if (e.button || G.mode === 'drag') return; G.eat = false; const t = e.target; TOUCH = Date.now();
  Object.assign(G, { x0: e.clientX, y0: e.clientY, cx: e.clientX, cy: e.clientY, pid: e.pointerId, mode: null });
  if (entering && entering !== 1) { skipIn(); G.eat = true; return; }
  const hold = (el, ms, fn) => { G.mode = 'wait'; G.el = el; el.addEventListener('touchmove', stopTouch, { passive: false }); clearTimeout(G.t); G.t = setTimeout(() => { if (G.mode === 'wait') fn(); }, ms); };
  if (t.closest('[data-grab]')) { G.mode = 'sheet'; G.dy = 0; $('#sheet').classList.add('drag'); try { app.setPointerCapture(e.pointerId); } catch (x) { /* sin captura */ } return; }
  const day = t.closest('#cal-view [data-day]'); if (day) { hold(day, 300, () => { G.mode = 'peek'; G.eat = true; hap('toma'); peekAt(day, true); }); return; }
  const it = t.closest('[data-drag]'); if (it) { G.key = it.dataset.drag; it.classList.add('down'); hold(it, 360, () => { G.mode = 'held'; G.eat = true; hap('toma'); it.classList.remove('down'); detail(thing(G.key), it); try { app.setPointerCapture(e.pointerId); } catch (x) { /* sin captura */ } }); return; }
});
function peekAt(el, first) {
  if (G.day) G.day.classList.remove('peek'); G.day = el; el.classList.add('peek'); if (!first) hap('tic'); float(CAL.peek(el.dataset.day));
  if (first) anim($('#float'), [{ opacity: 0, transform: 'translateY(24px) scale(.96)' }, { opacity: 1, transform: 'none' }], 260, SPRING);
}
addEventListener('pointermove', e => {
  if (!G.mode || e.pointerId !== G.pid) return; const dx = e.clientX - G.x0, dy = e.clientY - G.y0, d = Math.hypot(dx, dy); G.cx = e.clientX; G.cy = e.clientY;
  if (G.mode === 'wait') { if (d > 10) { clearTimeout(G.t); G.mode = null; G.el.classList.remove('down'); } }
  else if (G.mode === 'held') { if (d > 8 && G.el.dataset.drag) dragStart(); }
  else if (G.mode === 'drag') dragOver();
  else if (G.mode === 'peek') { const el = document.elementFromPoint(e.clientX, e.clientY), c = el && el.closest('#cal-view [data-day]'); if (c && c !== G.day) peekAt(c); }
  else if (G.mode === 'sheet') { G.vy = dy - G.dy; G.dy = dy; $('#sheet').style.transform = `translateY(${dy > 0 ? dy : dy * .12}px)`; $('#veil').style.opacity = clamp(1 - dy / 500, .2, 1); }
});
function lift(e, ok) {
  if (e.pointerId !== G.pid) return; clearTimeout(G.t); const m = G.mode; if (G.el) { G.el.classList.remove('down'); G.el.removeEventListener('touchmove', stopTouch); }
  if (m === 'drag') { dragEnd(ok); return; } G.mode = null;
  if (m === 'held') { unfloat(); if (ok && G.el.dataset.a && G.el.dataset.a.startsWith('cart:')) openBuy(G.key); }
  else if (m === 'peek') { unfloat(); if (G.day) G.day.classList.remove('peek'); G.day = null; hap('sale'); }
  else if (m === 'sheet') { const s = $('#sheet'); s.classList.remove('drag'); $('#veil').style.opacity = ''; if (ok && (G.dy > 110 || G.vy > 9)) { hap('sale'); closeSheet(); } else s.style.transform = ''; }
}
addEventListener('pointerup', e => lift(e, true)); addEventListener('pointercancel', e => lift(e, false));
addEventListener('click', e => { if (G.eat) { e.stopPropagation(); e.preventDefault(); G.eat = false; } }, true);

let tw = 0;
window.onFrame = (t, d) => {
  curtainFrame(t); earWave(d);
  if (G.mode === 'drag') {
    const a = app.getBoundingClientRect(), tx = clamp(G.cx - a.left - G.gw * .3, 6, app.clientWidth - G.gw - 6), ty = G.cy - a.top - 66, f = still() ? 1 : 1 - Math.pow(.00002, d), vx = tx - G.gx;
    G.gx += vx * f; G.gy += (ty - G.gy) * f; G.rot += (clamp(vx * .12, -5, 5) - G.rot) * Math.min(1, d * 12); G.g.style.transform = `translate(${G.gx}px,${G.gy}px) rotate(${still() ? 0 : G.rot}deg)`;
    const s = agS(), y = G.cy - a.top, H = app.clientHeight, K = dockH(), hd = AG.tab === 'cal' && $('.calhead'), top = (hd ? hd.getBoundingClientRect().bottom - a.top : 80) + 46, v = G.dwell ? 0 : y < top ? -Math.min(90, top - y) : y > H - K - 70 && y < H - K - 8 ? y - (H - K - 70) : 0;
    if (v && cur === 3) { const w = s.scrollTop; s.scrollTop += v * d * 7; if (s.scrollTop !== w) dragOver(); }
  }
  if (G.mode === 'drag' || tw > .02) {
    tw += ((G.mode === 'drag' ? G.hot ? 1.5 : .8 : 0) - tw) * Math.min(1, d * 8); const w = $('#trashwave'); if (!w.firstChild) w.innerHTML = '<path fill="#9B87F5" opacity=".8"/><path fill="#FF8DBE"/>'; const k = still() ? 1 : t / 420, q = o => { let s = 'M0 60'; for (let x = 0; x <= 400; x += 10) s += `L${x} ${(7 + tw * 3.2 * Math.sin(x / 52 + k + o) * (.6 + .4 * Math.sin(Math.PI * x / 400)) - o * 1.4).toFixed(2)}`; return s + 'L400 60Z'; }; w.children[0].setAttribute('d', q(1.7)); w.children[1].setAttribute('d', q(0));
  }
};

// ---------------------------------------------------------------- lo que hace cada botón
/** El tema se guarda en el teléfono; «Auto» sigue al sistema. Cambia como una gota desde donde tocaste. */
function paint(t) { D.oscuro = t !== 'dia'; prefs.tema = t; app.dataset.themeApp = t; core = getComputedStyle(app).getPropertyValue('--core').trim(); $('meta[name=theme-color]').content = getComputedStyle(app).getPropertyValue('--bg').trim(); }
function theme(k, el) {
  if (k === D.tema) return; hap('tac'); D.tema = k; const t = N.tema(k), b = el.getBoundingClientRect(), x = b.left + b.width / 2, y = b.top + b.height / 2, put = () => { paint(t); renderTu(false); buildCurtain(); tabMark(); };
  if (t === prefs.tema || !document.startViewTransition || still()) return put();
  const v = document.startViewTransition(put); v.ready.then(() => document.documentElement.animate({ clipPath: [`circle(0px at ${x}px ${y}px)`, `circle(${Math.hypot(innerWidth, innerHeight)}px at ${x}px ${y}px)`] }, { duration: 520, easing: IO, pseudoElement: '::view-transition-new(root)' })).catch(() => { });
}
/** Abre el calendario en un día, venga de donde venga. */
function toDay(d) { Object.assign(CAL, { view: 'dia', day: d, full: false, pick: null }); renderTab('cal'); $('#ags-cal').scrollTop = 0; CAL.toNow(); go('agenda', { sub: 0 }); }
/** Lleva a una cosa en su ventana y la ilumina. */
function goTo(key) {
  const o = thing(key); if (!o) { toast('Ya no está'); return; } if (o.id[0] === 'n') go('agenda', { sub: 4 }); else if (!o.k) go('agenda', { sub: 3 }); else if (o.day) toDay(o.day); else { AG.board = false; AG.filter = 'todos'; renderTab('pen'); go('agenda', { sub: 2 }); }
  setTimeout(() => { const e = $(`[data-key="${o.id}"]`, page()); if (e) e.scrollIntoView({ block: 'center', behavior: still() ? 'instant' : 'smooth' }); halo(o.id); }, 460);
}
const F = id => D.con.find(c => c.id === id), vals = id => { const v = {}; ((F(id) || {}).f || []).filter(x => x.k === 'campo').forEach(x => { const e = $('#cf-' + x.id); if (e) v[x.id] = e.value; }); return JSON.stringify(v); };
/** Escribir con un comienzo ya puesto: «Recuérdame…». */
function start(t) { if (EAR.on) closeEar(); if (cur === 3) go('aurora'); const i = $('#say'); i.value = t; app.classList.toggle('typing', !!t.trim()); setTimeout(() => { i.focus(); i.setSelectionRange(t.length, t.length); }, 60); }
const A = {
  go: k => { if (EAR.on) closeEar(); if (PAGES[cur] !== k) return go(k); if (k === 'agenda' && AG.tab !== 'cal') return go(k, { sub: 0 }); const s = $('.scroll', page()); if (s) s.scrollTo({ top: 0, behavior: still() ? 'instant' : 'smooth' }); },
  goto: k => { closeEar(); go('agenda', { sub: SUB.indexOf(k) }); }, tab: k => setTab(k), view: k => CAL.setView(k), hoy: () => CAL.today(), step: n => CAL.step(+n), today: (d, el) => CAL.open(d, el), fold: k => CAL.fold(k), full: () => CAL.toggle24(), slot: (_, el, e) => CAL.slot(e),
  item: id => openItem(id), done, del: id => del(id), cart, note: id => openNote(id), undo: () => { const f = undoFn; hideToast(); if (f) f(); }, closesheet: () => { if (EAR.on) { hap('sale'); closeEar(); } closeSheet(); },
  // hablar con Aurora
  listen: () => listen(), say: t => { closeSheet(); if (EAR.hear) N.calla(); turn(t, false); }, start, answer: t => { hap('toque'); turn(t, false); }, again: () => { hap('toque'); EAR.turn++; N.otra(EAR.turn); orb.state = 'think'; EAR.live = false; earOpen(true); $('#earbody').innerHTML = '<p class="said mini">Otra vez</p>'; }, closeear: () => { hap('sale'); closeEar(); }, write: () => { const p = EAR.para; closeEar(); EAR.para = p; setTimeout(() => $('#say').focus(), 60); },
  reply: () => { const l = D.msg.l[D.msg.l.length - 1]; if (!l) return; const who = l.split(': ')[0]; saySelf(`¿Qué le digo a ${who}?`, `<div style="display:flex;gap:10px">${btn('Escribirlo', 'write', 'ghost big grow')}${btn('Decirlo', 'listen', 'pri big grow')}</div>`, 'habla'); EAR.para = who; }, inbox: () => inboxSheet(),
  undoear: id => { const o = thing(id); closeEar(); if (o) act('Quitado', C.borra(o), { h: 'borra', key: null, late: true }); }, eartime: id => { closeEar(); DR = null; pickTime(real(id)); }, eargo: id => { closeEar(); hap('tac'); goTo(id); },
  latemove: () => { const l = uno(D.items).filter(i => i.k === 'rem' && isLate(i)); act(l.length === 1 ? `Mañana: ${l[0].t}` : `${l.length} pasaron a mañana`, l.map(i => C.mueve(i, add(HOY, 1), i.time)), { key: l[0].id }); },
  filter: k => { AG.filter = k; AG.board = false; hap('tac'); renderTab('pen', true); }, board: () => { AG.board = !AG.board; hap('tac'); renderTab('pen', true); }, store: k => { AG.store = k; hap('tac'); renderTab('com', true); },
  sugiere: id => { const i = get(id); closeSheet(); if (i) act(`${cap(rel(i.day))}${i.time ? ' ' + h12(i.time) : ''}: ${i.t}`, C.mueve(i, i.day, i.time), { key: i.id }); }, paso: id => paso(id), pasoenvia: id => pasoEnvia(id),
  dr: stepDR, mv: id => { const d = DR; closeSheet(); if (d) move(id, d.day, d.time, { sure: d.sure }); DR = null; }, pickday: a => pickDay(...a.split('|')), picktime: id => pickTime(id), setday: a => { const [id, d] = a.split('|'); if (LEAD.on) { closeSheet(); return leadDia(d); } hap('tac'); if (!DR || DR.id !== id) DR = { id, day: d, time: get(id).time || null }; DR.day = d; if (DR.cadena) return pickTime(id); openItem(id, true); }, settime: (id, el) => { const i = get(id), t = el.dataset.t; if (LEAD.on) { closeSheet(); return leadHora(t); } hap('tac'); if (DR && DR.id === id) { DR.time = t; DR.day = DR.day || HOY; DR.sure = false; openItem(id, true); } else { closeSheet(); move(id, i.day || HOY, t); } }, sure: a => { const [id, d, t] = a.split('|'); closeSheet(); move(id, d, t, { sure: true }); },
  hist: (id, el) => { const h = $('.hist'); hap('toque'); if (h) return h.remove(); const o = thing(id); el.parentElement.insertAdjacentHTML('afterend', '<div class="hist" data-for="' + o.id + '">Un momento…</div>'); $('.hist').scrollIntoView({ block: 'end' }); anim($('.hist'), [{ opacity: 0, transform: 'translateY(-8px)' }, { opacity: 1, transform: 'none' }], 220); N.historial(kindOf(o), o.n); },
  // el hub no sabe corregir una nota: se escribe la nueva en el lugar de la anterior
  savenote: id => { const n = D.notes.find(x => x.id === real(id)), v = $('#notetext').value.trim(); closeSheet(); if (!n || !v || v === n.t) return; const next = D.notes[D.notes.indexOf(n) + 1]; act('Guardada', [C.nuevo('note', { text: v }), ...(n.pin ? [{ op: 'pin', kind: 'note', id: 0, data: { on: true } }] : []), { op: 'move', kind: 'note', id: 0, data: { before: next ? next.n : null } }, C.borra(n)], { late: true }); }, pinnote: id => { const n = D.notes.find(x => x.id === real(id)); closeSheet(); act(n.pin ? 'Suelta' : 'Fijada', C.fija(n, !n.pin), { key: n.id }); },
  noteto: id => { const n = D.notes.find(x => x.id === real(id)); closeSheet(); act(`Pendiente: ${n.t}`, C.pendiente(n), { quiet: true }); toast(`Pendiente: ${n.t}`); }, delnote: id => del(id),
  usual: k => { const u = D.usual[+k]; act(`En la lista: ${u.t}`, C.nuevo('shop', { text: u.x || u.t, ...(u.q ? { qty: u.q } : {}), ...(u.a ? { aisle: u.a } : {}), ...(u.s ? { tienda: u.s } : {}) })); }, endshop: () => { hap('toque'); N.terminarCompra(); }, share: () => { hap('toque'); N.compartir(AG.store === 'todas' ? '' : AG.store); }, buy: id => openBuy(id),
  buysave: id => { const s = D.shop.find(x => x.id === real(id)), q = $('#by-q').value.trim(), t = $('#by-s').value.trim(), a = picked('by-a'); closeSheet(); if (s && (q !== (s.q || '') || t !== (s.s || '') || a !== (s.a || 'Otros'))) act(`Guardado: ${s.t}`, C.compra(s, { qty: q, tienda: t, aisle: a }), { key: s.id }); },
  card: id => { hap('tac'); toCard(id); }, money: () => { hap('toque'); if (!N.abaco()) toast('Ábaco no está instalada'); },
  pick3: () => { hap('toque'); const L = D.items.filter(i => i.k === 'task' && !i.done && !i.top); openSheet(`<div><h1>¿Cuál es la ${['primera', 'segunda', 'tercera'][D.items.filter(i => i.top && !i.done).length] || 'siguiente'}?</h1><div style="margin-top:8px">${L.map(i => `<button type="button" class="try press" style="min-height:56px" data-a="top:${i.id}">${mark(i)}<span class="grow">${esc(i.t)}</span><span class="small mist">${i.day ? rel(i.day) : ''}</span></button>`).join('') || '<p class="mist" style="padding:14px 0">Sin pendientes para elegir.</p>'}</div></div>`); }, top: id => { const i = get(id); closeSheet(); act(`Entre tus 3: ${i.t}`, C.mis3(i, true), { key: 'top-' + i.id }); }, untop: id => { const i = get(id); closeSheet(); act(`Fuera de tus 3: ${i.t}`, C.mis3(i, false), { key: i.id }); },
  puttwin: () => { const p = PEND; closeSheet(); setTimeout(() => put(p, true), 200); }, putat: t => { const p = { ...PEND, time: t, sure: true }; if (t !== PEND.time && p.day === HOY && mins(t) < AHORA) p.day = add(HOY, 1); closeSheet(); setTimeout(() => put(p, true), 200); },
  pair: k => pairSheet(k), pairkeep: a => { const i = a.indexOf('|'); closeSheet(); hap('listo'); N.par(a.slice(i + 1), a.slice(0, i)); },
  // ordenar mi día y limpiar notas (ordenar.js, limpiar.js)
  lead: () => lead(), leadyes: () => leadNext('yes'), leaddid: () => leadNext('did'), leadskip: () => leadNext('skip'), leaddays: () => leadDias(), leadday: d => leadDia(d), leadcal: () => { hap('toque'); DR = { id: LEAD.id, day: LEAD.p.day, time: null }; pickDay(LEAD.id, LEAD.p.day.slice(0, 7)); }, leadtime: () => leadRueda(), leadat: (_, el, e) => leadAt(e), leadfree: a => { const [day, t] = a.split('|'); LEAD.suya = true; leadPon({ day, t: +t }); },
  leadall: () => leadAll(), leadedit: id => leadEdit(id), leadallyes: () => leadAllYes(), leadone: () => { hap('toque'); LEAD.plan = null; leadStep(); }, leadmore: () => leadMore(), leadend: () => leadEnd(), leadundo: () => leadClose(true), leadsee: () => { const d = LEAD.ver; leadClose(); setTimeout(() => toDay(d || HOY), 120); },
  limpiar: () => limpiar(), limpia: k => limpiaDecide(k), limpiaatras: () => limpiaAtras(), limpiaregresa: id => limpiaRegresa(id), limpiaya: () => limpiaYa(), limpiamas: () => limpiaMas(),
  car: k => { hap('toque'); N.coche(k === 'get' ? 'descarga' : k); },
  sw: (k, el) => { const on = el.getAttribute('aria-checked') !== 'true', i = k.indexOf('|'), f = i < 0 ? k : k.slice(0, i); el.setAttribute('aria-checked', on); if (f === 'vib') { if (!on) hap('no'); prefs.vib = on; N.vibrar(on); if (on) hap('si'); return; } if (f === 'resumen') { D.car.brief = on; N.coche(on ? 'resumen' : 'callado'); } if (f === 'app') N.leerApp(k.slice(i + 1), on); hap(on ? 'si' : 'no'); },
  tema: (k, el) => theme(k, el), letra: k => { hap('tac'); D.letra = +k; N.letra(+k); renderTu(false); }, haptics: () => { hap('toque'); hapticsSheet(); }, know: () => { hap('toque'); N.sabe(); knowSheet(); }, talks: () => talksSheet(), talkcopy: () => { hap('toque'); closeSheet(); N.copiarChat(); }, talkclear: () => askSheet('¿Borro lo que hemos hablado? Lo que sé de usted no cambia.', 'Borrar', 'talkclear2'), talkclear2: () => { closeSheet(); hap('borra'); N.borrarChat(); toast('Borrado'); },
  foldbox: (k, el) => { AG.fold[k] = !AG.fold[k]; hap('toque'); el.setAttribute('aria-expanded', AG.fold[k]); el.parentElement.classList.toggle('open', AG.fold[k]); },
  forget: id => { const k = D.know.find(x => x.id === id); if (!k) return; k.off = true; hap('borra'); N.olvida(id); knowSheet(); renderTu(cur === 4); toast('Olvidado', () => { N.recuerda(id); k.off = false; hap('sale'); if (SHEET === 'know') knowSheet(); renderTu(cur === 4); }); }, forgetall: () => askSheet(`¿Olvido las ${D.know.filter(k => !k.off).length} cosas que sé de ti, la conversación y los avisos guardados? Tus pendientes, recordatorios y notas se quedan. No se puede deshacer.`, 'Olvidar todo', 'forgetall2'), forgetall2: () => { closeSheet(); hap('borra'); N.olvida('todo'); },
  need: id => { const c = F(id); hap('toque'); if (c && c.f) consSheet(id); else N.conexion(id, 'abrir', '{}'); }, cons: () => { hap('toque'); N.revisar(); consSheet(''); },
  con: id => { const c = F(id); hap('toque'); if (!c || !c.f) { if (c && c.a) N.conexion(id, 'abrir', '{}'); else if (!c) consSheet(''); return; } if (SHEET !== 'cons') return consSheet(id); CON = CON === id ? '' : id; $$('#sheet .cn').forEach((e, i) => { const on = D.con[i] && D.con[i].id === CON; e.classList.toggle('open', on); e.firstElementChild.setAttribute('aria-expanded', on); }); }, cdo: a => { const c = D.con.find(x => (x.f || []).some(y => y.id === a)); hap('toque'); if (c) N.conexion(c.id, a, vals(c.id)); },
  vips: () => { hap('toque'); D.vipno = ''; N.vips('', false); vipSheet(); }, vipadd: () => { const e = $('#vip-n'), v = e.value.trim(); if (v.length < 2) { e.focus(); return; } hap('listo'); e.value = ''; N.vips(v, true); }, vipno: n => { hap('borra'); N.vips(n, false); },
};
$('#stage').addEventListener('click', e => {
  const h = e.target.closest('[data-hap]'); if (h) return N.vibra(h.dataset.hap);
  const p = e.target.closest('[data-pick]'); if (p) { hap('tac'); const r = p.parentElement, was = p.getAttribute('aria-pressed') === 'true'; $$('[data-pick]', r).forEach(b => b.setAttribute('aria-pressed', b === p && !(was && r.id === 'by-st'))); if (r.id === 'by-st') $('#by-s').value = was ? '' : p.dataset.pick; return; }
  const el = e.target.closest('[data-a]'); if (!el || el.disabled) return; const s = el.dataset.a, k = s.indexOf(':'), f = A[k < 0 ? s : s.slice(0, k)]; if (f) f(k < 0 ? '' : s.slice(k + 1), el, e);
});
$('#compose').addEventListener('submit', e => { e.preventDefault(); const i = $('#say'), v = i.value; if (!v.trim()) return; i.value = ''; app.classList.remove('typing'); if (PAGES[cur] !== 'agenda') i.blur(); send(v); });
$('#say').addEventListener('input', () => app.classList.toggle('typing', !!$('#say').value.trim()));
$('#say').addEventListener('focus', () => { if (EAR.hear) { N.calla(); closeEar(); } });

/** El gesto de regresar de Android: cierra lo que esté abierto; si no hay nada, sale. Devuelve si hizo algo. */
function atras() {
  if (entering && entering !== 1) { skipIn(); return true; } if (G.mode === 'drag') { dragEnd(false); return true; } if ($('#sheet').classList.contains('on')) { hap('sale'); closeSheet(); return true; } if (EAR.on) { hap('sale'); closeEar(); return true; }
  if (LEAD.on) { A.leadend(); return true; } if (CO.shown) return false; if (cur === 3 && AG.tab === 'cal' && CAL.view !== 'dia') { CAL.setView('dia'); return true; } if (cur !== 2) { go('hoy'); return true; } return false;
}
addEventListener('keydown', e => { if (e.key === 'Escape') atras(); });

// ---------------------------------------------------------------- lo que avisa el teléfono
/** Los márgenes de la barra de estado y la de gestos, en píxeles de la interfaz. */
function bordes(top, bottom) { app.style.setProperty('--st', Math.max(24, top) + 'px'); app.style.setProperty('--sb', bottom + 'px'); measure(); }
/** Si el dedo está arrastrando, se espera a que suelte para no quitarle nada de abajo. */
let waiting = false;
function redraw() { if (G.mode === 'drag' || G.mode === 'held' || LEAD.on) { if (!waiting) { waiting = true; const w = () => { if (G.mode === 'drag' || G.mode === 'held' || LEAD.on) setTimeout(w, 250); else { waiting = false; refresh(); } }; setTimeout(w, 250); } return; } refresh(); }
/** El minuto avanza la línea de «ahora»; el día nuevo rehace todo. */
function clock() { const was = HOY, r = reloj(); if (!r || document.hidden) return; if (r === 'dia') { if (CAL.day === was) CAL.day = HOY; EV.clear(); N.actualizar(); } if (G.mode) return; buildCurtain(); redraw(); }
function volver() { EV.clear(); reloj(); if (entering === 1) { buildCurtain(); redraw(); } }
const FROM = {
  // las citas viven en el calendario del teléfono: después de hablar (o si el teléfono avisa) se vuelven a leer
  agenda: a => { poner(a); redraw(); }, citas: () => { EV.clear(); redraw(); }, gasto: x => { D.gasto = x || null; redraw(); }, hoy: x => { Object.assign(D, x); redraw(); }, sabe: l => { D.know = l; if (SHEET === 'know') knowSheet(); renderTu(cur === 4); },
  coche: c => { const w = D.car; D.car = c; if (!c.on && !CO.shown && (w.pct !== c.pct || w.need !== c.need || w.err !== c.err || w.brief !== c.brief)) { const i = $('#co-dl i'); if (w.pct >= 0 && c.pct >= 0 && i) { i.style.transform = `scaleX(${c.pct / 100})`; i.nextElementSibling.textContent = c.pct + ' %'; } else { renderCoche(); measure(); if (w.pct >= 0 && !c.need) { hap('listo'); stagger([$('#co-box')]); } } } if (entering === 1) carShow(); },
  conex: l => { D.con = l; D.hub = !l.some(c => c.id === 'hub' && c.falta); if (SHEET === 'cons') consAgain(); renderTu(cur === 4); renderHoy(false); },
  escucha: ask => hearing(ask || ''), nivel: v => { if (EAR.hear) orb.level = v; }, parcial: t => heard(t),
  dijo: t => { EAR.hear = false; if (!EAR.on) return; turn(t, true); }, nada: t => { if (!EAR.on) return; const p = EAR.para; saySelf(t, `<div style="display:flex">${btn('Otra vez', 'listen', 'pri big grow')}</div>`, 'no'); EAR.para = p; },
  frase: x => phrase(x.n, x.s), cierra: x => { EV.clear(); closeTurn(x.n, x); redraw(); }, recibo: x => { EV.clear(); receipt(x.n, x.l); }, habla: on => { if (!on) { EV.clear(); redraw(); } if (CO.shown || EAR.hear) return; if (on) orb.state = 'talk'; else if (orb.state === 'talk') orb.state = 'idle'; },
  pregunta: t => saySelf(t), aviso: t => toast(t), olvidado: t => openSheet(`<div><h1>Olvidado</h1><p style="margin:10px 0 18px;line-height:23px">${esc(t)}</p>${btn('Entendido', 'closesheet', 'pri big fillw')}</div>`), historial: x => { const h = $(`.hist`); if (h) { h.innerHTML = x.e ? esc(x.e) : x.l.length ? x.l.map(esc).join('<br>') : 'Sin cambios'; h.scrollIntoView({ block: 'end', behavior: 'smooth' }); } },
  conversacion: l => { if (SHEET === 'talks') talksSheet(l); }, vips: x => { D.vips = x.l || null; D.vipno = x.e || ''; if (SHEET === 'vips') { const v = $('#vip-n').value; vipSheet(); $('#vip-n').value = v; } }, apps: l => appsSheet(l), tema: t => { if (t !== prefs.tema) { paint(t); buildCurtain(); renderTu(false); } },
  ir: to => { if (entering !== 1) { enter.to = to; return; } closeSheet(); if (LEAD.on) leadClose(); if (to !== 'hablar' && EAR.on) closeEar(); if (to === 'compras') go('agenda', { sub: 3, instant: true }); else if (to === 'coche') go('coche', { instant: true }); else if (cur === 3 || to === 'escribir') go('aurora', { instant: true }); startAt(to); },
};
function desdeApp(k, x) { if (FROM[k]) FROM[k](x); }
Object.assign(window, { atras, bordes, volver, desdeApp });

// ---------------------------------------------------------------- arranque
{ const s = leerJson(N.estado(), {}), [t, b] = (s.bordes || '24,0').split(',').map(Number); poner(s.agenda); Object.assign(D, s.hoy || {}); if (s.gasto) D.gasto = s.gasto; D.know = s.sabe || []; D.con = s.conex || []; D.car = s.coche || D.car; D.hub = !D.con.some(c => c.id === 'hub' && c.falta); D.version = s.version; D.tema = s.tema; D.letra = s.letra; prefs.vib = s.vib !== false; app.style.setProperty('--st', Math.max(24, t) + 'px'); app.style.setProperty('--sb', b + 'px'); paint(s.oscuro === false ? 'dia' : 'noche'); D.ir = s.ir || ''; }
renderCoche(); buildCurtain(); renderHoy(false); renderAgenda(false); renderTu(false); measure(); buildCurtain();
go('hoy', { instant: true }); awake(); arrive(2, 0, true); tabMark(); setTimeout(() => HO.sel && toCard(HO.sel, false), 60); setTimeout(() => CAL.toNow(), 80);
/** El ícono de Android está encima hasta que esto ya se pintó (listo); entonces el teléfono lo quita y llama a empieza(). */
let arranco = false;
function empieza() { if (arranco) return; arranco = true; enter(enter.to || D.ir); }
requestAnimationFrame(frame); quieta(); requestAnimationFrame(() => requestAnimationFrame(() => { N.listo(); setTimeout(empieza, 1500); })); setInterval(clock, 5000); if (D.car.on) setTimeout(carShow, 60);
new ResizeObserver(() => { ANCHO = 0; endSlide(); measure(); lastP = ''; pager.scrollLeft = rawOf(cur, SUB.indexOf(AG.tab)) * ancho(); buildCurtain(); renderTab('cal'); }).observe(app);
if (document.fonts && document.fonts.ready) document.fonts.ready.then(() => { measure(); lastP = ''; });
