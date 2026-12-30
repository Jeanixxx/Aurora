// 0.35: ordenar mi día: Aurora propone un hueco para cada cosa y tú decides con un botón, un gesto o moviendo la barra. La misma
// pantalla (el mazo) la usa la limpieza de notas (limpiar.js): una cosa a la vez, y la tarjeta se va hacia donde la mandas.
const LEAD = { on: false };
/** Cuántas cosas por tanda: caben en un rato y la fila de pasos se alcanza a ver completa. */
const TANDA = 7;

// ---------------------------------------------------------------- lo que dejaste para después: hoy ya no se ofrece
let LUEGO = { d: '', ids: [] };
try { LUEGO = Object.assign(LUEGO, JSON.parse(localStorage.getItem('aurora-luego') || '{}')); } catch (e) { /* sin memoria: se vuelve a ofrecer */ }
const pospuesto = id => LUEGO.d === HOY && LUEGO.ids.some(x => real(x) === id);
function pospon(ids) { LUEGO = { d: HOY, ids }; try { localStorage.setItem('aurora-luego', JSON.stringify(LUEGO)); } catch (e) { /* igual */ } }
const luegoIds = () => LUEGO.d === HOY ? LUEGO.ids : [];
/** Lo que toca ordenar ahora: lo mismo que cuenta el botón de Hoy. */
const tanda = (menos = []) => loose().filter(i => !menos.includes(i.id)).slice(0, TANDA);

// ---------------------------------------------------------------- el mazo: la pantalla, la tarjeta que sigue al dedo y cómo se va
function mazo(label, data) {
  hideToast(); closeSheet(true); if (EAR.on) closeEar(); Object.assign(LEAD, { on: true, busy: false, modo: '', d: null, back: document.activeElement }, data);
  const L = $('#lead'); L.setAttribute('aria-label', label);
  L.innerHTML = `<div id="leadtop"></div><button type="button" class="ib press" data-a="leadend" aria-label="Dejarlo aquí" style="position:absolute;right:12px;top:calc(var(--st) + 2px);z-index:2">${icon('x', 26, 2.1)}</button><div id="leadspot"></div><div class="steps"></div><div id="leadbody"></div>`;
  L.classList.add('on'); app.classList.add('nodock', 'lifted-toast'); pager.inert = true; $('#dock').inert = true;
  orb.state = 'talk'; orbGo(spotOf($('#leadspot')), { up: true }); hap('habla'); L.tabIndex = -1; L.focus({ preventScroll: true });
}
const pasos = (n, van) => { const s = $('#lead .steps'); if (s.children.length !== n) s.innerHTML = '<i></i>'.repeat(n); [...s.children].forEach((e, i) => e.classList.toggle('on', i < van)); };
/** Lo que se ve en el mazo: arriba lo que cambia, abajo los botones fijos. El aviso con «Deshacer» sale justo encima de ellos. */
function mazoPon(html, pie, top = '') {
  $('#leadtop').innerHTML = top; const b = $('#leadbody'); b.innerHTML = `<div class="medio">${html}</div><div class="pie">${pie}</div>`; b.scrollTop = 0;
  app.style.setProperty('--pie', b.lastElementChild.offsetHeight + 36 + 'px'); b.firstElementChild.style.touchAction = b.firstElementChild.scrollHeight > b.firstElementChild.clientHeight + 2 ? 'pan-y' : 'none';
  stagger([...b.querySelectorAll('.carta > *, .medio > :not(.carta)'), b.lastElementChild], 18); setTimeout(() => { if (LEAD.on && orb.state === 'talk') orb.state = 'idle'; }, 1700);
}
/** Botón del mazo con la flecha del gesto que hace lo mismo. */
const flecha = { izq: 'M19 12H5M11 6l-6 6 6 6', der: 'M5 12h14M13 6l6 6-6 6', arriba: 'M12 19V5M6 11l6-6 6 6' };
const btnG = (t, a, k, lado) => { const f = `<svg class="fl" width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${flecha[lado]}"/></svg>`; return btn(lado === 'der' ? `<span>${t}</span>${f}` : `${f}<span>${t}</span>`, a, k); };
/** La tarjeta se va hacia donde la mandaste, desde donde la dejó el dedo. */
async function sale(lado) {
  const c = $('#lead .carta'), W = app.clientWidth, a = anim(c, [{ opacity: 1, transform: c.style.transform || 'none' }, { opacity: 0, transform: { der: `translate(${W}px,8px) rotate(8deg)`, izq: `translate(${-W}px,8px) rotate(-8deg)`, arriba: `translateY(${-app.clientHeight * .5}px) scale(.88)` }[lado] }], 230, 'cubic-bezier(.4,0,.8,.6)', { fill: 'forwards' }); if (a) await a.finished;
}
/** Derecha, izquierda o arriba. La barra, los días y lo que se escribe no la mueven (data-quieto). */
{
  const L = $('#lead'); let s = null;
  const lado = v => { const { dx, dy } = s, x = Math.abs(dx); return -dy > (v && s.vy < -.45 ? 38 : 78) && -dy > x * 1.1 ? 'arriba' : x > (v && Math.abs(s.vx) > .45 && s.vx * dx > 0 ? 38 : 88) && x > Math.abs(dy) ? dx > 0 ? 'der' : 'izq' : ''; };
  const suelta = (e, ok) => {
    if (!s || e.pointerId !== s.id) return; const c = s.c, l = ok && s.on ? lado(true) : '', b = $('#lead .sello'); if (b) b.remove(); const was = c.style.transform; s = null; if (!c.isConnected) return;
    if (l && !LEAD.busy) { LEAD.gesto(l); return; } if (was) { c.style.transform = ''; anim(c, [{ transform: was }, { transform: 'none' }], 340, SPRING); }
  };
  L.addEventListener('pointerdown', e => { const c = $('.carta', L); if (e.button || s || !c || !LEAD.gesto || LEAD.busy || !e.target.closest('.medio') || e.target.closest('[data-quieto]')) return; s = { id: e.pointerId, c, x: e.clientX, y: e.clientY, dx: 0, dy: 0, vx: 0, vy: 0, t: e.timeStamp, on: false, l: '' }; });
  addEventListener('pointermove', e => {
    if (!s || e.pointerId !== s.id) return; const dx = e.clientX - s.x, dy = e.clientY - s.y, dt = Math.max(1, e.timeStamp - s.t);
    if (!s.on) { if (Math.hypot(dx, dy) < 12) return; s.on = true; G.eat = true; const b = document.createElement('div'); b.className = 'sello'; b.setAttribute('aria-hidden', 'true'); $('#leadbody').append(b); }
    s.vx = lerp(s.vx, (dx - s.dx) / dt, .6); s.vy = lerp(s.vy, (dy - s.dy) / dt, .6); s.dx = dx; s.dy = dy; s.t = e.timeStamp;
    const up = -dy > Math.abs(dx), l = lado(), b = $('#lead .sello'), q = LEAD.sellos[up ? 'arriba' : dx > 0 ? 'der' : 'izq']; s.c.style.transform = `translate(${up ? dx * .3 : dx}px,${dy > 0 ? dy * .15 : up ? dy : dy * .3}px) rotate(${still() || up ? 0 : dx / 34}deg)`;
    b.textContent = q[0]; b.style.setProperty('--c', `var(${q[1]})`); b.style.opacity = clamp((Math.max(Math.abs(dx), -dy) - 18) / 60); b.classList.toggle('ya', !!l); if (l !== s.l) { hap(l ? 'entra' : 'sale'); s.l = l; }
  });
  addEventListener('pointerup', e => suelta(e, true)); addEventListener('pointercancel', e => suelta(e, false));
}
function leadClose(undo) {
  if (!LEAD.on) return; LEAD.on = false; LEAD.busy = false; LEAD.gesto = null; LEAD.d = null; if (undo) { regresa(LEAD.undo); LEAD.undo = []; pospon(LEAD.luego); hap('sale'); } if ($('#sheet').classList.contains('on')) closeSheet(true);
  $('#lead').classList.remove('on'); app.classList.remove('nodock', 'lifted-toast'); pager.inert = false; $('#dock').inert = false; awake(); orb.state = 'idle'; orbGo(pagerSpot); HO.sel = null; refresh(); if (HO.sel) toCard(HO.sel, false);
  if (LEAD.back && LEAD.back.isConnected && LEAD.back.focus) LEAD.back.focus({ preventScroll: true });
  if (cur === 2 && HO.now) { HO.from = crests().map(r => r.map(v => v * .55)); HO.to = crests(); HO.t0 = performance.now(); }
}

// ---------------------------------------------------------------- huecos: de 15 en 15 y sin encimar
const saidDur = i => i.dur || 30, fin15 = m => Math.ceil(m / 15) * 15;
/** Lo que ya ocupa ese día, menos la cosa que se está acomodando. Lo que propone el plan cuenta como si ya estuviera ahí. */
function ocupado(day, id) {
  const P = LEAD.plan, l = onDay(day).filter(i => i.time && !fin(i) && i.id !== id && !(P && P.has(i.id))).map(i => ({ i, a: mins(i.time), b: mins(i.time) + saidDur(i) }));
  if (P) P.forEach((p, k) => { if (p.day === day && k !== id) l.push({ i: get(k), a: p.t, b: p.t + p.dur }); }); return l;
}
const choca = (p, id, aire = 0) => ocupado(p.day, id).find(o => p.t < o.b + aire && p.t + p.dur > o.a - aire);
/** Hoy no se propone nada que ya pasó. */
const piso = day => day === HOY ? fin15(AHORA + 1) : 0;
/** El primer hueco cómodo de un día: con 10 minutos de aire; entre semana en la tarde y el fin de semana desde las 10. */
function primero(day, dur, id) {
  for (let t = day === HOY ? Math.ceil((AHORA + 20) / 30) * 30 : dow(day) % 6 === 0 ? 600 : 1050; t + dur <= 1290; t += 30) if (t >= 420 && !choca({ day, t, dur }, id, 10)) return { day, t, dur };
  return null;
}
function hueco(dur, id) { for (let d = 0; d < 30; d++) { const p = primero(add(HOY, d), dur, id); if (p) return p; } return { day: add(HOY, 1), t: 1050, dur }; }
/** El hueco libre más cercano a donde lo dejaste: el mismo día si se puede. */
function cerca(p, id) {
  let best = null; for (let t = Math.max(piso(p.day), 420); t + p.dur <= 1320; t += 15) if ((!best || Math.abs(t - p.t) < Math.abs(best.t - p.t)) && !choca({ ...p, t }, id)) best = { ...p, t };
  for (let d = 1; !best && d < 15; d++) best = primero(add(p.day, d), p.dur, id); return best;
}

// ---------------------------------------------------------------- una cosa: una pregunta, una barra y tres botones
const PX = 64 / 60, diaDe = d => d === HOY ? 'hoy' : d === add(HOY, 1) ? 'mañana' : `el ${DN[dow(d)]}${d <= add(HOY, 6) ? '' : ` ${dnum(d)} de ${MN[mon(d)]}`}`;
const aLas = t => Math.floor(t / 60) === 1 ? 'a la' : 'a las', durDe = m => m < 60 ? `${m} min` : `${Math.floor(m / 60)} h${m % 60 ? ` ${m % 60} min` : ''}`, madruga = t => t < 360 ? ' de la madrugada' : '';
const dicho = p => `${diaDe(p.day)} ${aLas(p.t)} ${h12(hhmm(p.t))}${madruga(p.t)}`;
function lead() {
  const q = tanda(); if (!q.length) { hideToast(); saySelf('Todo está en orden, señor.', '', 'habla'); return; }
  mazo('Ordenar mi día', { q: q.map(i => i.id), vistos: [], n: 0, undo: [], did: [], ver: null, plan: null, edit: null, luego: luegoIds() });
  LEAD.sellos = { der: ['Sí', '--mint'], izq: ['Después', '--lilac'], arriba: ['Ya está', '--peach'] }; LEAD.gesto = l => leadNext({ der: 'yes', izq: 'skip', arriba: 'did' }[l]); leadStep();
}
/** La que sigue; si ya no está o ya se hizo por otro lado, se salta. */
function leadStep() {
  const id = LEAD.q[LEAD.n] && real(LEAD.q[LEAD.n]); if (!id) return leadDone(); const i = get(id); if (!i || i.done) { LEAD.n++; return leadStep(); }
  pasos(LEAD.q.length, LEAD.n); leadCard(id, hueco(saidDur(i), id), LEAD.q.length - LEAD.n > 1 ? btn('Acomodar todos', 'leadall', 'text') : '');
}
function leadCard(id, p, top = '') {
  const i = get(id); Object.assign(LEAD, { id, p: { ...p }, suya: false, dias: false, malo: false });
  mazoPon(`<div class="carta"><p class="leadt">${esc(i.t)}</p><p class="serif" id="leadsay"></p><div id="leaddays" data-quieto hidden></div>
      <div class="slots hs" id="slots" data-quieto><div class="tira" data-a="leadat"><div class="fondo"></div><div class="new" role="slider" tabindex="0" aria-label="Hora" data-a="leadtime"></div><div class="asa" role="slider" tabindex="0" aria-label="Cuánto dura"><i></i></div></div></div><div id="leadnote" aria-live="polite"></div></div>`,
    `${btnG('Sí', 'leadyes', 'pri fillw si', 'der')}<div style="display:flex;gap:10px">${btnG('Después', 'leadskip', 'ghost big grow', 'izq')}${btnG('Ya está', 'leaddid', 'ghost big grow', 'arriba')}</div>`, top);
  barraViva($('#slots')); leadPinta('nueva');
}
/** Todo cambio de día, hora o duración pasa por aquí: la pregunta, la barra y el choque dicen lo mismo. */
function leadPon(x, how) {
  const p = { ...LEAD.p, ...x }; p.dur = clamp(p.dur, 15, 480); p.t = clamp(p.t, piso(p.day), 1440 - p.dur); if (p.t < piso(p.day)) { p.day = add(HOY, 1); p.t = x.t || 540; }
  const was = LEAD.p; if (p.day === was.day && p.t === was.t && p.dur === was.dur) return; LEAD.p = p; hap(how === 'tic' ? 'tic' : 'tac'); leadPinta(how, p.day !== was.day);
}
function leadPinta(how = '', otroDia) {
  const { p, id } = LEAD, c = choca(p, id), say = $('#leadsay'), q = (t, a, l, x = '') => `<button type="button" class="q" data-a="${a}" aria-label="${l}" ${x}>${t}</button>`;
  say.innerHTML = `¿${q(cap(diaDe(p.day)), 'leaddays', `Cambiar el día: ${diaDe(p.day)}`, `aria-expanded="${LEAD.dias}"`)} ${aLas(p.t)} ${q(`<span class="num">${h12(hhmm(p.t))}</span>`, 'leadtime', `Cambiar la hora: ${h12(hhmm(p.t))}`)}${madruga(p.t)}?`;
  if (how === '') anim(say, [{ opacity: .2, transform: 'translateY(6px)' }, { opacity: 1, transform: 'none' }], 240);
  barra(how, otroDia, c); if (!!c !== LEAD.malo) { LEAD.malo = !!c; if (how !== 'nueva') hap(c ? 'entra' : 'sale'); }
  const n = $('#leadnote'), l = c && cerca(p, id), t = LEAD.d && LEAD.d.dur ? `<b class="num">${durDe(p.dur)}</b>` : c ? `<span class="cut"><b>Choca con</b> ${esc(c.i.t)}</span>${l ? btn(`${l.day === p.day ? '' : cap(rel(l.day)) + ' '}${h12(hhmm(l.t))} libre`, `leadfree:${l.day}|${l.t}`, 'soft') : ''}` : p.dur !== 30 ? `<span class="num">${durDe(p.dur)}</span>` : '';
  if (n.dataset.v !== t) { n.dataset.v = t; n.innerHTML = t; } n.classList.toggle('mal', !!c); if (LEAD.dias) diasPinta();
}
/** La fila de días: aparece al tocar el día de la pregunta. */
function diasPinta() {
  const p = LEAD.p, L = [...Array(7)].map((_, n) => add(HOY, n)).filter(d => piso(d) < 1425), b = $('#leaddays'), far = !L.includes(p.day), keep = b.firstChild ? b.firstChild.scrollLeft : 0;
  b.innerHTML = `<div class="chips hs">${L.map(d => `<button type="button" class="chip" aria-pressed="${d === p.day}" data-a="leadday:${d}" aria-label="${longDay(d)}"><span>${cap(d <= add(HOY, 1) ? rel(d) : shortDay(d))}</span></button>`).join('')}<button type="button" class="chip" aria-pressed="${far}" data-a="leadcal" aria-label="Otro día en el calendario"><span style="display:flex;gap:7px;align-items:center">${icon('cal', 19)}${far ? cap(rel(p.day)) : ''}</span></button></div>`; b.firstChild.scrollLeft = keep;
  const on = $('[aria-pressed="true"]', b); if (on && (on.offsetLeft < keep || on.offsetLeft + on.offsetWidth > keep + b.clientWidth)) b.firstChild.scrollLeft = on.offsetLeft - 80;
}
function leadDias() { LEAD.dias = !LEAD.dias; hap('toque'); const b = $('#leaddays'); b.hidden = !LEAD.dias; $('#leadsay .q').setAttribute('aria-expanded', LEAD.dias); if (LEAD.dias) { diasPinta(); anim(b, [{ opacity: 0, transform: 'translateY(-8px)' }, { opacity: 1, transform: 'none' }], 240); } }
/** Otro día: si la hora la puso Aurora, busca ahí el mejor hueco; si la pusiste tú, se respeta. */
function leadDia(d) { if (d < HOY) { hap('no'); toast('Ese día ya pasó'); return; } const l = !LEAD.suya && primero(d, LEAD.p.dur, LEAD.id); leadPon({ day: d, ...(l ? { t: l.t } : {}) }); }
/** Hora exacta con la rueda. Si hoy ya pasó, es mañana, y la pregunta lo dice. */
function leadHora(t) { const m = mins(t), p = LEAD.p; LEAD.suya = true; leadPon({ t: m, ...(p.day === HOY && m <= AHORA ? { day: add(HOY, 1) } : {}) }); }
function leadRueda() { const p = LEAD.p; hap('toque'); DR = { id: LEAD.id, day: p.day, time: hhmm(p.t) }; pickTime(LEAD.id); }

// ---------------------------------------------------------------- la barra: el día de lado; el bloque se lleva y se estira
function barra(how, otroDia, c) {
  const box = $('#slots'), { p, id } = LEAD, a = p.day === HOY ? Math.floor(AHORA / 60) : Math.min(6, Math.floor(p.t / 60)), X = m => (m - a * 60) * PX, T = box.firstElementChild, key = p.day + '|' + a, n = $('.new', T), s = $('.asa', T);
  if (T.dataset.k !== key) {
    T.dataset.k = key; T.style.width = X(1440) + 'px'; LEAD.a = a * 60;
    $('.fondo', T).innerHTML = (p.day === HOY ? `<i class="ido" style="width:${X(AHORA)}px"></i>` : '') + ocupado(p.day, id).filter(e => e.b > a * 60).map(e => `<div class="bl" style="left:${X(Math.max(e.a, a * 60))}px;width:${Math.max(20, X(e.b) - X(Math.max(e.a, a * 60)) - 2)}px" aria-label="${esc(e.i.t)}, ${h12(hhmm(e.a))}">${mark({ ...e.i, done: false }, 16)}${e.b - e.a >= 60 ? `<span class="cut">${esc(e.i.t)}</span>` : ''}</div>`).join('') + [...Array(24 - a)].map((_, h) => `<span class="hh" style="left:${X((a + h) * 60)}px${h ? '' : ';transform:none'}">${a + h}</span>`).join('');
  }
  box.classList.toggle('choca', !!c); n.style.left = X(p.t) + 'px'; n.style.width = p.dur * PX - 2 + 'px'; s.style.left = X(p.t + p.dur) - 2 + 'px';
  Object.entries({ valuemin: piso(p.day), valuemax: 1440 - p.dur, valuenow: p.t, valuetext: dicho(p) + (c ? `, choca con ${c.i.t}` : '') }).forEach(([k, v]) => n.setAttribute('aria-' + k, v));
  Object.entries({ valuemin: 15, valuemax: 480, valuenow: p.dur, valuetext: durDe(p.dur) }).forEach(([k, v]) => s.setAttribute('aria-' + k, v));
  if (how !== 'tic') { const to = X(p.t + p.dur / 2) - box.clientWidth / 2; box.scrollTo({ left: to, behavior: how === 'nueva' || otroDia || still() ? 'instant' : 'smooth' }); if (otroDia) anim($('.fondo', T), [{ opacity: 0 }, { opacity: 1 }], 260); }
}
/** Con el dedo: el bloque se mueve y la orilla se estira, un tic cada 15 minutos; cerca del borde la barra camina sola. */
function barraViva(box) {
  const pon = d => { const m = Math.round((d.v0 + (d.x - d.x0 + box.scrollLeft - d.s0) / PX) / 15) * 15; if (d.on) leadPon(d.dur ? { dur: Math.min(m, 1440 - LEAD.p.t) } : { t: Math.max(m, Math.max(LEAD.a, piso(LEAD.p.day))) }, 'tic'); };
  box.addEventListener('pointerdown', e => {
    const q = e.target.closest('.asa,.new'); if (!q || e.button || LEAD.busy || LEAD.d) return; const dur = q.classList.contains('asa'), d = LEAD.d = { id: e.pointerId, dur, x: e.clientX, x0: e.clientX, s0: box.scrollLeft, v0: dur ? LEAD.p.dur : LEAD.p.t, on: false };
    try { q.setPointerCapture(e.pointerId); } catch (x) { /* sin captura */ } box.classList.add('mueve'); hap('toma'); box.scrollTo({ left: box.scrollLeft, behavior: 'instant' });
    const anda = () => { if (LEAD.d !== d || !LEAD.on) return; const r = box.getBoundingClientRect(), y = d.x - r.left, v = y < 34 ? y - 34 : y > r.width - 34 ? y - r.width + 34 : 0; if (d.on && v) { box.scrollLeft += clamp(v, -34, 34) * .3; pon(d); } requestAnimationFrame(anda); }; requestAnimationFrame(anda);
  });
  box.addEventListener('pointermove', e => { const d = LEAD.d; if (!d || e.pointerId !== d.id) return; d.x = e.clientX; if (!d.on && Math.abs(d.x - d.x0) > 5) { d.on = true; G.eat = true; LEAD.suya = LEAD.suya || !d.dur; } pon(d); });
  const ya = e => { const d = LEAD.d; if (!d || e.pointerId !== d.id) return; LEAD.d = null; box.classList.remove('mueve'); if (d.on) { hap('listo'); leadPinta('tic'); } };
  box.addEventListener('pointerup', ya); box.addEventListener('pointercancel', ya);
  box.addEventListener('keydown', e => { const k = { ArrowRight: 15, ArrowUp: 15, ArrowLeft: -15, ArrowDown: -15, PageUp: 60, PageDown: -60 }[e.key]; if (!k) { if (e.key === 'Enter' && e.target.classList.contains('new')) leadRueda(); return; } e.preventDefault(); if (e.target.classList.contains('asa')) leadPon({ dur: Math.min(LEAD.p.dur + k, 1440 - LEAD.p.t) }, 'tic'); else { LEAD.suya = true; leadPon({ t: Math.round((LEAD.p.t + k) / 15) * 15 }, 'tic'); } barra(''); });
}
/** Tocar un lugar vacío de la barra lleva el bloque ahí. */
function leadAt(e) { const r = $('#slots .tira').getBoundingClientRect(); LEAD.suya = true; leadPon({ t: Math.floor((LEAD.a + (e.clientX - r.left) / PX) / 15) * 15 }); }

// ---------------------------------------------------------------- la respuesta
const mueveA = (i, p) => C.mueve(i, p.day, hhmm(p.t), p.t < 360, p.dur !== saidDur(i) ? p.dur : 0), cuando = p => `${rel(p.day)} ${h12(hhmm(p.t))}`;
/** Manda los cambios y guarda cómo regresarlos. */
function leadGuarda(ops) { const r = manda(ops); if (r.no) { toast(r.no); hap('pide'); return false; } LEAD.undo.push(...r.n); return true; }
async function leadNext(what) {
  if (LEAD.busy || LEAD.d) return; LEAD.busy = true; const { id, p } = LEAD, i = get(id), lado = { yes: 'der', did: 'arriba', skip: 'izq' }[what], plan = LEAD.edit !== null; if (!i) { LEAD.busy = false; LEAD.n++; return leadStep(); }
  if (plan) LEAD.plan.set(id, what === 'yes' ? { ...p } : { no: what === 'did' ? 'hecho' : 'después' });
  else if (what === 'yes' ? !leadGuarda(mueveA(i, p)) : what === 'did' && !leadGuarda(C.hecho(i, true))) { LEAD.busy = false; const c = $('#lead .carta'); if (c) c.style.transform = ''; return; }
  if (!plan) { leadHecho(i, what === 'yes' ? p : { no: what === 'did' ? 'hecho' : 'después' }); pasos(LEAD.q.length, LEAD.n + 1); }
  hap(what === 'skip' ? 'tac' : 'listo'); if (what === 'yes') { $('#slots .new').classList.add('set'); if (!$('#lead .carta').style.transform) await wait(220); }
  await sale(lado); LEAD.busy = false; if (!LEAD.on) return; orb.state = 'talk'; if (plan) return leadPlan(); LEAD.n++; leadStep();
}
function leadHecho(i, p) { LEAD.did.push([i.t, p.no || cuando(p)]); LEAD.vistos.push(i.id); if (p.no === 'después') pospon([...luegoIds(), i.id]); if (p.day) LEAD.ver = LEAD.ver && LEAD.ver < p.day ? LEAD.ver : p.day; }

// ---------------------------------------------------------------- acomodar todos: el plan completo, sin encimar, y se acepta de una vez
function leadAll() {
  if (LEAD.busy) return; hap('toque'); LEAD.plan = new Map(); LEAD.q.slice(LEAD.n).map(real).forEach(id => { const i = get(id); if (i && !i.done) LEAD.plan.set(id, hueco(saidDur(i), id)); }); leadPlan();
}
function leadPlan() {
  LEAD.edit = null; LEAD.id = null; const L = [...LEAD.plan], van = L.filter(([, p]) => !p.no).sort((a, b) => a[1].day.localeCompare(b[1].day) || a[1].t - b[1].t), no = L.filter(([, p]) => p.no); let d = '';
  const r = ([id, p]) => `<button type="button" class="planr press" data-a="leadedit:${id}" aria-label="Cambiar: ${esc(get(id).t)}, ${p.no || dicho(p)}"><b class="num">${p.no ? '' : h12(hhmm(p.t))}</b><span class="grow">${esc(get(id).t)}</span><span class="small mist num">${p.no ? cap(p.no) : choca(p, id) ? '<span style="color:var(--bad)">Choca</span>' : p.dur !== 30 ? durDe(p.dur) : ''}</span><span class="mist">${icon('chev', 19)}</span></button>`;
  mazoPon(`<p class="serif" id="leadsay" style="margin-top:auto">¿Así${van.length > 1 ? ' los acomodo' : ''}?</p><div class="planl" style="margin-bottom:auto">${van.map(x => { const h = x[1].day === d ? '' : `<h2>${cap(diaDe(d = x[1].day))}</h2>`; return h + r(x); }).join('')}${no.length ? '<h2></h2>' + no.map(r).join('') : ''}</div>`,
    `${btn('Sí, todos', 'leadallyes', 'pri fillw si')}${btn('Uno por uno', 'leadone', 'ghost big fillw')}`);
  $('#leadbody .medio').style.touchAction = 'pan-y';
}
function leadEdit(id) { const p = LEAD.plan.get(id), i = get(id); hap('toque'); LEAD.edit = id; leadCard(id, p.no ? hueco(saidDur(i), id) : p); }
function leadAllYes() {
  if (LEAD.busy) return; const L = [...LEAD.plan].map(([id, p]) => [get(id), p]).filter(([i]) => i), ops = L.filter(([, p]) => p.no !== 'después').map(([i, p]) => p.no ? C.hecho(i, true) : mueveA(i, p));
  if (ops.length && !leadGuarda(ops)) return; L.forEach(([i, p]) => leadHecho(i, p)); LEAD.plan = null; LEAD.n = LEAD.q.length; hap('listo'); leadDone();
}
function leadDone() {
  refresh(); LEAD.plan = null; LEAD.edit = null; LEAD.id = null; pasos(LEAD.q.length, LEAD.q.length); const mas = tanda(LEAD.vistos).length, algo = LEAD.undo.length;
  mazoPon(`<p class="serif" style="margin:auto 0 0;font-size:34px;line-height:43px;text-align:center">Listo, señor.</p><div class="hechos" style="margin:24px 0 auto">${LEAD.did.map(([t, w]) => `<div><span class="grow">${esc(t)}</span><span class="mist num" style="font-size:15px;white-space:nowrap">${w}</span></div>`).join('')}</div>`,
    `${mas ? btn(mas === 1 ? 'Seguir con una más' : `Seguir con ${mas} más`, 'leadmore', 'pri fillw si') : ''}<div style="display:flex;gap:10px">${algo ? btn('Regresar', 'leadundo', 'ghost big grow') : ''}${LEAD.ver ? btn('Ver', 'leadsee', mas ? 'ghost big grow' : 'pri big grow') : btn('Cerrar', 'leadend', mas ? 'ghost big grow' : 'pri big grow')}</div>`);
  $('#leadbody .medio').style.touchAction = 'pan-y'; hap('habla');
}
/** La tanda que sigue; «Regresar» sigue deshaciendo todo lo de esta vez. */
function leadMore() { hap('toque'); LEAD.q = tanda(LEAD.vistos).map(i => i.id); LEAD.n = 0; pasos(0, 0); leadStep(); }
function leadEnd() {
  if (LEAD.modo === 'notas') return limpiaDeja(); if (LEAD.edit !== null) { hap('sale'); return leadPlan(); }
  hap('sale'); const n = LEAD.did.filter(x => x[1] !== 'después').length, b = LEAD.undo, l = LEAD.luego; leadClose(); if (n) toast(`${n} en su lugar`, () => { regresa(b); pospon(l); hap('sale'); refresh(); });
}
