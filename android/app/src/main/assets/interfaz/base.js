// 0.32: piezas compartidas: fechas, íconos, vibración, movimiento, esfera, ventanas, avisos.
const $ = (s, r = document) => r.querySelector(s), $$ = (s, r = document) => [...r.querySelectorAll(s)];
const app = $('#app'), pager = $('#pager');
const mq = matchMedia('(prefers-reduced-motion: reduce)');
const still = () => mq.matches;
const EASE = 'cubic-bezier(.23,1,.32,1)', SPRING = 'cubic-bezier(.34,1.45,.64,1)', IO = 'cubic-bezier(.77,0,.175,1)';
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v)), lerp = (a, b, t) => a + (b - a) * t;
const esc = s => String(s).replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const wait = ms => new Promise(r => setTimeout(r, still() ? Math.min(ms, 60) : ms));

/** vib y tema viven en el teléfono (Puente.kt); visto: el último día en que se vio la entrada completa. */
const prefs = { vib: true, tema: 'noche', visto: '' };
try { Object.assign(prefs, JSON.parse(localStorage.getItem('aurora') || '{}')); } catch (e) { /* sin memoria: la entrada completa otra vez */ }
const savePrefs = () => { try { localStorage.setItem('aurora', JSON.stringify({ visto: prefs.visto })); } catch (e) { /* igual */ } };

// ---------------------------------------------------------------- fechas
const DN = ['domingo', 'lunes', 'martes', 'miércoles', 'jueves', 'viernes', 'sábado'], DL = ['L', 'M', 'M', 'J', 'V', 'S', 'D'];
const MN = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'septiembre', 'octubre', 'noviembre', 'diciembre'];
const dt = d => new Date(d + 'T12:00:00Z'), iso = x => x.toISOString().slice(0, 10);
const add = (d, n) => { const x = dt(d); x.setUTCDate(x.getUTCDate() + n); return iso(x); };
const dow = d => dt(d).getUTCDay(), dnum = d => +d.slice(8), mon = d => +d.slice(5, 7) - 1;
const monday = d => add(d, -((dow(d) + 6) % 7));
const mins = t => { const [h, m] = t.split(':'); return +h * 60 + +m; };
const hhmm = m => `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`;
const h12 = t => t.replace(/^0/, '');
const cap = s => s[0].toUpperCase() + s.slice(1);
const longDay = d => `${cap(DN[dow(d)])} ${dnum(d)} de ${MN[mon(d)]}`;
const shortDay = d => `${DN[dow(d)].slice(0, 3)} ${dnum(d)}`;
const MA = m => MN[m].slice(0, 3);
/** Lo más corto que se entiende: hoy, mañana, jue 24, dom 3 ene. */
const rel = d => d === HOY ? 'hoy' : d === add(HOY, 1) ? 'mañana' : d === add(HOY, -1) ? 'ayer' : shortDay(d) + (d.slice(0, 7) === HOY.slice(0, 7) ? '' : ' ' + MA(mon(d)));
const relDay = d => d === HOY ? 'hoy' : d === add(HOY, 1) ? 'mañana' : d === add(HOY, -1) ? 'ayer' : `${DN[dow(d)]} ${dnum(d)}`;
const isLate = i => !i.done && i.k !== 'ev' && i.day && (i.late || i.day < HOY || (i.k === 'rem' && i.day === HOY && i.time && mins(i.time) < AHORA));
const byTime = (a, b) => (a.day || '9').localeCompare(b.day || '9') || (a.time || '').localeCompare(b.time || '') || (b.done ? 1 : 0) - (a.done ? 1 : 0);
const get = id => { id = real(id); return D.items.find(i => i.id === id) || (id[0] === 'e' ? cita(id) : undefined); };
const onDay = d => [...D.items.filter(i => i.day === d), ...citas(d)].sort(byTime);
/** Ya no pide nada: se hizo, o la cita terminó. */
const fin = i => i.done || i.past;
/** Lo que se repite, una sola vez (las demás veces solo se ven en el calendario). */
const uno = l => l.filter(i => !i.occ);

// ---------------------------------------------------------------- íconos
const IC = {
  chat: '<path d="M5 5.500h14v10.500h-7.500L7.500 19.500V16H5z"/><path d="M8.500 9.500h7M8.500 12.500h4.500"/>', link: '<path d="M10 14a4 4 0 0 0 5.700 0l3-3A4 4 0 0 0 13 5.300l-1 1"/><path d="M14 10a4 4 0 0 0-5.700 0l-3 3A4 4 0 0 0 11 18.700l1-1"/>', text: '<path d="M4 18.500L8.500 6h1L14 18.500M5.500 14.500h7"/><path d="M14.500 18.500l2.700-7h.6l2.700 7M15.400 16.200h4.200"/>', copy: '<rect x="8.500" y="8.500" width="11" height="11" rx="2.500"/><path d="M15.500 8.500V6A1.500 1.500 0 0 0 14 4.500H6A1.500 1.500 0 0 0 4.500 6v8A1.500 1.500 0 0 0 6 15.500h2.500"/>', stop: '<rect x="7" y="7" width="10" height="10" rx="2.500"/>',
  phone: '<path d="M6.500 4.500h3l1.500 4-2 1.500a11 11 0 0 0 5 5l1.500-2 4 1.500v3a1.500 1.500 0 0 1-1.600 1.500C11 18.400 5.600 13 5 6.100A1.500 1.500 0 0 1 6.500 4.500z"/>', map: '<path d="M12 20.500s-6.500-5.800-6.500-10.500a6.500 6.500 0 0 1 13 0c0 4.700-6.500 10.500-6.500 10.500z"/><circle cx="12" cy="10" r="2.300"/>',
  car: '<path d="M4 16.5v-4.2l2-5.1A2 2 0 0 1 7.9 6h8.2a2 2 0 0 1 1.9 1.2l2 5.1v4.2"/><path d="M3.5 12.5h17"/><path d="M4 16.5h16v2.2h-2.6v-2.2M6.6 16.5v2.2H4v-2.2"/>',
  talk: '<path d="M3.5 9c2.8-2.4 5.7-2.4 8.5 0s5.7 2.4 8.5 0M3.5 13.5c2.8-2.4 5.7-2.4 8.5 0s5.7 2.4 8.5 0M3.5 18c2.8-2.4 5.7-2.4 8.5 0s5.7 2.4 8.5 0"/>',
  today: '<circle cx="12" cy="12" r="4"/><path d="M12 3.500v2M12 18.500v2M3.500 12h2M18.500 12h2M6 6l1.400 1.400M16.600 16.600L18 18M18 6l-1.400 1.400M7.400 16.600L6 18"/>',
  cal: '<rect x="4" y="6" width="16" height="14" rx="3"/><path d="M4 11h16M8.500 3.500v4M15.500 3.500v4"/>',
  you: '<circle cx="12" cy="8.500" r="3.800"/><path d="M4.800 19.500c1-3.700 3.800-5.300 7.200-5.300s6.200 1.600 7.200 5.300"/>',
  bell: '<path d="M6 17h12l-1.500-2v-5c0-4.200-9-4.200-9 0v5z"/><path d="M10.200 19.500c.5 1 3.100 1 3.600 0"/>',
  check: '<path d="M5.500 12.500l4.300 4.300 8.700-9.300"/>', plus: '<path d="M12 5.500v13M5.500 12h13"/>',
  send: '<path d="M12 19V5M6.500 10.500L12 5l5.500 5.500"/>', mic: '<rect x="9" y="3" width="6" height="10.500" rx="3"/><path d="M6 11.500a6 6 0 0 0 12 0M12 17.500V21"/>',
  board: '<rect x="4" y="5" width="4.600" height="14" rx="1.500"/><rect x="10.700" y="5" width="4.600" height="9" rx="1.500"/><path d="M19.500 5v5"/>',
  list: '<path d="M9 6.500h11M9 12h11M9 17.500h11M4.500 6.500h.01M4.500 12h.01M4.500 17.500h.01"/>',
  share: '<path d="M12 14.500V4M8 7.500L12 3.700l4 3.800"/><path d="M5 12v6.500a1.500 1.500 0 0 0 1.500 1.500h11a1.500 1.500 0 0 0 1.500-1.500V12"/>',
  note: '<path d="M5 5h14v9l-5 5H5z"/><path d="M19 14h-5v5M8.500 9.500h7M8.500 13h3"/>', chev: '<path d="M9.500 6l6 6-6 6"/>', back: '<path d="M14.500 6l-6 6 6 6"/>',
  voice: '<path d="M4 9.500h4l5-4.500v14l-5-4.500H4z"/><path d="M16.500 9a4 4 0 0 1 0 6"/>', pin: '<path d="M9 4h6l-1 6 3 3.500H7L10 10z"/><path d="M12 13.500V20"/>',
  bin: '<path d="M5 7h14M9.500 7V4.500h5V7M7 7l1 12.500h8L17 7M10.500 11v5M13.500 11v5"/>', pen: '<path d="M5 19l1-4L16 5l3 3L9 18z"/>', cart: '<path d="M3 5h2.500l2.200 10h10.300l1.900-7H6.300"/><circle cx="9.500" cy="18.800" r="1.200"/><circle cx="16.500" cy="18.800" r="1.200"/>',
  vib: '<rect x="8.500" y="4.500" width="7" height="15" rx="2"/><path d="M5 9v6M2.500 10.500v3M19 9v6M21.500 10.500v3"/>', door: '<path d="M6 20V5.500L14 4v16zM14 6h4v14M10.800 12h.01"/>', clock: '<circle cx="12" cy="12" r="8"/><path d="M12 7.500V12l3 2"/>', rep: '<path d="M5 11a7 7 0 0 1 12-3.500L19 9.500M19 5v4.500h-4.500M19 13a7 7 0 0 1-12 3.500L5 14.500M5 19v-4.500h4.500"/>', reply: '<path d="M9 6.500L4.500 11 9 15.500"/><path d="M5 11h8.500a6 6 0 0 1 6 6v1"/>', x: '<path d="M6.500 6.500l11 11M17.500 6.500l-11 11"/>', hist: '<path d="M4.500 12a7.500 7.500 0 1 0 2.400-5.500L4.500 8.500M4.500 4.500v4h4"/><path d="M12 8v4.500l3 1.500"/>', flash: '<path d="M4 8V5.500A1.500 1.500 0 0 1 5.500 4H8M16 4h2.500A1.500 1.500 0 0 1 20 5.500V8M20 16v2.500a1.500 1.500 0 0 1-1.500 1.500H16M8 20H5.500A1.500 1.500 0 0 1 4 18.500V16"/>',
};
const icon = (n, s = 22, w = 1.9) => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${w}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${IC[n]}</svg>`;
const mark = (i, s = 18) => i.k === 'ev' ? `<span style="color:var(--peach)">${icon('cal', s, 2)}</span>` : i.done ? `<span style="color:var(--done)">${icon('check', s, 2.2)}</span>` : i.k === 'task' ? '<span class="kind"></span>' : `<span style="color:var(${isLate(i) ? '--bad' : '--lilac'})">${icon('bell', s, 2)}</span>`;
const kindName = i => ({ task: 'Pendiente', ev: 'Cita' })[i.k] || 'Recordatorio';

// ---------------------------------------------------------------- vibración: un vocabulario corto y siempre igual
const HAP = {
  tic:    { n: 'Tic', p: [5], w: 'Cada 15 minutos al arrastrar y cada número de la rueda' },
  tac:    { n: 'Paso', p: [9], w: 'Otra ventana, otra tarjeta u otro día' },
  toque:  { n: 'Toque', p: [10], w: 'Presionar un botón importante' },
  toma:   { n: 'Lo tomaste', p: [22], w: 'Mantener algo hasta que se despega' },
  alza:   { n: 'Va contigo', p: [12, 30, 8], w: 'Empezar a arrastrar' },
  entra:  { n: 'Si sueltas, pasa', p: [26], w: 'Llegar a la papelera o al punto donde el gesto cuenta' },
  sale:   { n: 'Ya no pasa', p: [7], w: 'Salirte de la papelera o regresar el gesto' },
  listo:  { n: 'Quedó', p: [12, 60, 18], w: 'Hecho, guardado o movido' },
  borra:  { n: 'Borrado', p: [34, 40, 12], w: 'Borrar algo' },
  si:     { n: 'Encendido', p: [14], w: 'Encender un interruptor' },
  no:     { n: 'Apagado', p: [8], w: 'Apagar un interruptor' },
  oye:    { n: 'Te escucho', p: [18], w: 'Aurora empieza a escuchar' },
  habla:  { n: 'Aurora contesta', p: [14, 70, 14], w: 'La respuesta está lista' },
  pide:   { n: 'Aurora pregunta', p: [16, 60, 16, 60, 16], w: 'Necesita tu sí o tu no' },
  abre:   { n: 'Despierta', p: [4, 26, 7, 22, 11, 18, 24], w: 'Abrir Aurora desde el ícono' },
};
/** La vibración la toca el teléfono (Vibra.kt), afinada a su motor. */
function hap(k) { if (HAP[k] && prefs.vib) N.vibra(k); }

// ---------------------------------------------------------------- movimiento
const anim = (el, kf, ms, easing = EASE, o = {}) => el && !still() ? el.animate(kf, { duration: ms, easing, fill: 'backwards', ...o }) : null;
function stagger(els, dy = 16) { els.slice(0, 11).forEach((e, n) => anim(e, [{ opacity: 0, transform: `translateY(${dy}px)` }, { opacity: 1, transform: 'none' }], 280, EASE, { delay: n * 28 })); }
/** Cambia el contenido y lleva cada cosa de donde estaba a donde quedó. */
function flip(root, fn, animate = true) {
  if (!animate || still()) return fn();
  const old = new Map($$('[data-key]', root).map(e => [e.dataset.key, e.getBoundingClientRect()]));
  fn();
  const box = app.getBoundingClientRect(); let fresh = 0;
  $$('[data-key]', root).forEach(e => {
    const a = old.get(e.dataset.key), b = e.getBoundingClientRect();
    if (!b.width || b.top > box.bottom + 400) return;
    if (!a || !a.width) { if (fresh++ < 14) anim(e, [{ opacity: 0, transform: 'scale(.92)' }, { opacity: 1, transform: 'none' }], 300, SPRING); return; }
    const dx = a.left - b.left, dy = a.top - b.top;
    if (Math.abs(dx) + Math.abs(dy) > 1 && Math.abs(dy) < 900) anim(e, [{ transform: `translate(${dx}px,${dy}px)` }, { transform: 'none' }], 360);
  });
}
function halo(key) {
  requestAnimationFrame(() => $$(`[data-key="${key}"]`, page()).forEach(e => { const t = e.querySelector('.row') || e; t.classList.remove('halo'); void t.offsetWidth; t.classList.add('halo'); setTimeout(() => t.classList.remove('halo'), 1350); }));
}
function rollTo(el, v) {
  if (!el) return; const old = el.dataset.v; if (old === String(v)) return; el.dataset.v = v;
  if (old === undefined || still()) { el.innerHTML = `<span>${v}</span>`; return; }
  const up = +v > +old ? 1 : -1, h = 20;
  el.innerHTML = `<span style="position:relative"><span style="display:block">${v}</span><span style="position:absolute;left:0;top:${up * -h}px">${old}</span></span>`;
  anim(el.firstChild, [{ transform: `translateY(${up * h}px)` }, { transform: 'none' }], 320);
}

// ---------------------------------------------------------------- cambios con «Deshacer»
let toastTimer = 0, undoFn = null;
function toast(msg, undo) {
  const t = $('#toast'); undoFn = undo || null;
  t.classList.remove('run');
  const [head, ...more] = msg.split(': ');
  t.innerHTML = `<span class="grow">${esc(head)}${more.length ? `<span class="sr">: ${esc(more.join(': '))}</span>` : ''}</span>${undo ? '<button type="button" class="press" data-a="undo">Deshacer</button>' : ''}`;
  void t.offsetWidth; t.classList.add('on', 'run');
  clearTimeout(toastTimer); toastTimer = setTimeout(hideToast, 4800);
}
function hideToast() { $('#toast').classList.remove('on', 'run'); undoFn = null; }
/** Todo cambio pasa por aquí: se lo pide al teléfono, redibuja con movimiento y deja la puerta para regresar.
    late: borrar no sale del teléfono hasta que se va el aviso, así «Deshacer» no tiene que revivir nada. */
function act(msg, ops, { h = 'listo', key, quiet, late } = {}) {
  const r = manda(ops, late); if (r.no) { hap('pide'); refresh(); toast(r.no); return null; }
  const id = key === undefined ? r.ids[0] : key; if (h) hap(h); refresh(); if (id) halo(id);
  const undo = () => { regresa(r.n); hap('sale'); refresh(); if (id) halo(real(id)); };
  if (!quiet) toast(msg, undo); return { ...r, undo };
}

// ---------------------------------------------------------------- la esfera: una sola en pantalla, y viaja
const orb = { el: $('#orb'), x: 0, y: 0, s: 60, off: { x: 0, y: 0, l: 0 }, vel: { x: 0, y: 0, l: 0 }, w: 13.8, z: .8, to: null, phase: .9, amp: .08, rate: .3, ring: 0, arc: 0, state: 'idle', level: 0, spin: 0, back: 0, full: false };
orb.cx = orb.el.getContext('2d');
let core = '#3A3060', dark = false; // dark: en el inicio del teléfono y la entrada siempre es de noche
/** Cambiar de destino no la frena: conserva la velocidad que llevaba, y el tamaño crece en proporción (como un acercamiento de cámara). */
function orbGo(target, { bounce = true, up = false, w = 13.8 } = {}) {
  const g = target(), o = orb; o.to = target; o.w = w; o.z = bounce ? .8 : 1;
  o.off = still() ? { x: 0, y: 0, l: 0 } : { x: o.x - g.x, y: o.y - g.y, l: Math.log(Math.max(10, o.s) / g.s) }; if (still()) o.vel = { x: 0, y: 0, l: 0 };
  if (up) app.classList.add('orbup'); o.lower = !up;
}
function orbStep(d) {
  const o = orb, n = Math.max(1, Math.ceil(d / .004)), h = d / n;
  for (const k of ['x', 'y', 'l']) { const w = o.w * (k === 'x' ? 1.08 : 1); for (let i = 0; i < n; i++) { o.vel[k] += (-w * w * o.off[k] - 2 * o.z * w * o.vel[k]) * h; o.off[k] += o.vel[k] * h; } }
  if (Math.abs(o.off.x) + Math.abs(o.off.y) < .2 && Math.abs(o.off.l) < .002 && Math.abs(o.vel.x) + Math.abs(o.vel.y) < 3) { o.off = { x: 0, y: 0, l: 0 }; o.vel = { x: 0, y: 0, l: 0 }; }
  const g = o.to(); o.x = g.x + o.off.x; o.y = g.y + o.off.y; o.s = g.s * Math.exp(o.off.l);
  if (o.lower && Math.abs(o.off.l) < .06 && Math.abs(o.off.y) < 8) { app.classList.remove('orbup'); o.lower = false; if (entering === 1) o.full = false; }
}
const spotOf = (el, size) => () => { const a = app.getBoundingClientRect(), r = el.getBoundingClientRect(); return { x: r.left - a.left + r.width / 2, y: r.top - a.top + r.height / 2, s: size || Math.min(r.height, r.width) }; };
let spots = [];
/** Dónde vive la esfera en cada ventana; entre dos ventanas sigue al dedo. */
function measure() {
  const W = app.clientWidth, H = app.clientHeight, talk = $('#talk');
  const slot = { x: talk.offsetLeft + 30, y: H - dockH() + 11 + 30, s: 60 }; if (!talk.offsetWidth) return;
  const big = id => { const e = $(id); if (!e) return slot; let y = 0, n = e; while (n && !n.classList.contains('page')) { y += n.offsetTop; n = n.offsetParent; } return { x: W / 2, y: y + e.offsetHeight / 2, s: Math.min(e.offsetHeight, e.dataset.max ? +e.dataset.max : 290) }; };
  spots = [big('#spot-coche'), big('#spot-aurora'), slot, slot, slot];
  measureNav();
}
function pagerSpot() {
  const p = clamp(progress(), 0, 4), i = Math.min(3, Math.floor(p)), f = p - i, a = spots[i], b = spots[i + 1], e = f * f * (3 - 2 * f);
  return { x: lerp(a.x, b.x, f), y: lerp(a.y, b.y, e), s: lerp(a.s, b.s, e) };
}
orb.to = pagerSpot;
const TINT = [[94, 217, 184], [155, 135, 245], [255, 141, 190]], TAU = Math.PI * 2;
function drawOrb(dtm) {
  const o = orb, st = o.state;
  const rate = { idle: .3, listen: .8, think: 1.5, talk: 1.1 }[st], soft = Math.min(1, dtm * 5);
  o.rate += (rate - o.rate) * soft; o.ring += (((st === 'listen' || st === 'talk') && !o.sky ? 1 : 0) - o.ring) * soft; o.ring = clamp(o.ring); o.arc += ((st === 'think' && !o.sky ? 1 : 0) - o.arc) * soft;
  const goal = st === 'idle' ? .08 : st === 'listen' ? o.level : st === 'think' ? .3 : .34 + .3 * Math.abs(Math.sin(o.phase * 3.7) * Math.sin(o.phase * 1.9));
  if (!still()) { o.phase += dtm * o.rate; o.spin += dtm * 250; }
  o.amp += (goal - o.amp) * Math.min(1, dtm * 9);
  const g = o.cx; let k = 1, cx, cy, need = 0, dpr;
  const box = Math.max(20, o.s * 1.3), moving = o.off.l || o.off.x || o.off.y;
  if (o.full && (o.sky || box > 470)) { // mientras es cielo, el lienzo es la pantalla entera: así no se estira ni cambia de tamaño a medio camino
    const W = app.clientWidth, H = app.clientHeight; dpr = Math.min(1.25, devicePixelRatio || 1); const id = W + 'x' + H;
    if (o.back !== id) { o.back = id; o.el.width = Math.round(W * dpr); o.el.height = Math.round(H * dpr); o.el.style.width = W + 'px'; o.el.style.height = H + 'px'; o.el.style.transform = 'none'; }
    cx = o.x; cy = o.y; g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
  } else {
    const tier = b => b < 100 ? 100 : b < 210 ? 210 : b < 330 ? 330 : 470; need = tier(box); if (moving && o.back > need) need = Math.min(o.back, tier(box * 1.5)); dpr = Math.min(need > 330 ? 1.75 : 2.5, devicePixelRatio || 1);
    if (o.back !== need) { o.back = need; o.el.width = o.el.height = Math.round(need * dpr); o.el.style.width = o.el.style.height = need + 'px'; }
    o.el.style.transform = `translate(${o.x - need / 2}px,${o.y - need / 2}px) scale(${box / need})`; k = need / box; cx = cy = need / 2; g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, need, need);
  }
  const r = o.s / 2 * .74 * k;
  let q = g.createRadialGradient(cx, cy, 0, cx, cy, r * 1.34);
  q.addColorStop(.62, 'rgba(155,135,245,.27)'); q.addColorStop(.82, 'rgba(94,217,184,.12)'); q.addColorStop(1, 'rgba(255,141,190,0)');
  g.fillStyle = q; g.beginPath(); g.arc(cx, cy, r * 1.34, 0, TAU); g.fill();
  q = g.createRadialGradient(cx, cy - r * .35, 0, cx, cy - r * .35, r * 1.4); q.addColorStop(0, dark ? '#3A3060' : core); q.addColorStop(1, 'rgba(155,135,245,.235)');
  g.fillStyle = q; g.beginPath(); g.arc(cx, cy, r, 0, TAU); g.fill();
  g.save(); g.beginPath(); g.arc(cx, cy, r, 0, TAU); g.clip();
  for (let i = 0; i < 3; i++) {
    const base = cy + (i - 1) * r * .3, a = r * (.10 + .36 * o.amp), f = 1.1 + i * .45, off = i * 2.1, sp = 2.2 + i * .6, [R, G, B] = TINT[i];
    q = g.createLinearGradient(0, base - r * .4, 0, base + r * .9); q.addColorStop(0, `rgba(${R},${G},${B},.824)`); q.addColorStop(1, `rgba(${R},${G},${B},0)`);
    g.fillStyle = q; g.beginPath(); g.moveTo(cx - r, cy + r);
    const n = clamp(Math.round(r / 3), 14, 120);
    for (let j = 0; j <= n; j++) { const t = j / n; g.lineTo(cx - r + 2 * r * t, base + a * Math.sin(TAU * t * f + o.phase * sp + off) * (.6 + .4 * Math.sin(Math.PI * t))); }
    g.lineTo(cx + r, cy + r); g.closePath(); g.fill();
  }
  g.restore();
  g.lineWidth = 1 * k; g.strokeStyle = 'rgba(155,135,245,.43)'; g.beginPath(); g.arc(cx, cy, r, 0, TAU); g.stroke();
  if (o.ring > .02) for (let j = 0; j < 2; j++) {
    const t = (o.phase * .6 + j * .5) % 1; g.lineWidth = 1.5 * k; g.strokeStyle = `rgba(94,217,184,${((1 - t) * (.15 + .6 * o.amp) * o.ring).toFixed(3)})`;
    g.beginPath(); g.arc(cx, cy, need ? Math.min(r * (1.04 + .4 * t * (.5 + o.amp)), need / 2 - 2) : r * (1.04 + .4 * t * (.5 + o.amp)), 0, TAU); g.stroke();
  }
  if (o.arc > .02) { const s = o.spin * Math.PI / 180; g.lineWidth = 2.5 * k; g.lineCap = 'round'; g.strokeStyle = `rgba(94,217,184,${o.arc.toFixed(3)})`; g.beginPath(); g.arc(cx, cy, r * 1.12, s, s + 1.5 * o.arc); g.stroke(); }
}

// ---------------------------------------------------------------- ventanas
// Una sola tira: Coche, Aurora, Hoy, [Calendario, Recordatorios, Pendientes, Compras, Notas], Tú.
// Fuera de la Agenda el dedo cambia de ventana; dentro recorre sus cinco vistas, y al pasar la primera o la última sale a la vecina.
const PAGES = ['coche', 'aurora', 'hoy', 'agenda', 'tu'], NAMES = ['Coche', 'Aurora', 'Hoy', 'Agenda', 'Tú'], NAVI = ['car', 'talk', 'today', 'cal', 'you'], SUB = ['cal', 'rem', 'pen', 'com', 'not'];
/** Lo que mide una ventana de verdad: con la densidad del Motorola son 443.6 puntos, y redondear se notaba en la última. */
let ANCHO = 0; const ancho = () => ANCHO || (ANCHO = parseFloat(getComputedStyle(pager).width) || 0);
let cur = 2, slide = null;
const dockH = () => $('#dock').offsetHeight, topH = () => parseFloat(getComputedStyle(app).getPropertyValue('--st')) || 24;
const page = () => cur === 3 ? $('#ag-' + AG.tab) : $('#p-' + PAGES[cur]);
const strip = () => $$('.page', pager), rawOf = (i, s) => i < 3 ? i : i === 3 ? 3 + s : 8;
/** Dónde va el dedo: win entre las cinco ventanas, sub entre las cinco vistas de la Agenda. */
function where() { if (slide) return slide.m; const r = ancho() ? clamp(pager.scrollLeft / ancho(), 0, 8) : 2; return { win: r <= 3 ? r : r >= 7 ? r - 4 : 3, sub: clamp(r - 3, 0, 4) }; }
const progress = () => where().win;
$('#nav').innerHTML = '<span id="navpill"></span>' + PAGES.map((p, i) => `<button type="button" class="press" data-a="go:${p}"><span>${icon(NAVI[i])}${p === 'tu' ? '<b class="badge" id="badge"></b>' : ''}</span>${NAMES[i]}</button>`).join('');
$('#plus').innerHTML = icon('plus', 20); $('#send').innerHTML = icon('send', 20, 2.2); $('#mic').innerHTML = icon('mic', 24);
let navx = [], tabx = [];
function measureNav() { navx = $$('#nav button').map(b => b.offsetLeft + b.offsetWidth / 2); tabx = $$('#agtop [role=tab]').map(b => [b.offsetLeft, b.offsetWidth]); }
function endSlide() { if (!slide) return; cancelAnimationFrame(slide.id); const s = slide; slide = null; s.hid.forEach(e => { e.style.display = ''; }); pager.scrollLeft = s.b * ancho(); pager.classList.remove('auto'); lastP = ''; }
/** Tocar un botón: aunque el destino esté lejos, viaja una sola pantalla. */
function go(name, { instant, sub } = {}) {
  endSlide(); const i = PAGES.indexOf(name), s = i === 3 ? (sub === undefined ? SUB.indexOf(AG.tab) : sub) : where().sub, w = ancho(), b = rawOf(i, s), a = pager.scrollLeft / w, n = Math.round(a);
  if (instant || still() || Math.abs(a - b) < .002) { pager.scrollLeft = b * w; lastP = ''; arrive(i, s, instant); return; }
  const all = strip(), hid = all.slice(Math.min(n, b) + 1, Math.max(n, b)), from = where(); if (SUB.every(k => hid.includes($('#ag-' + k)))) hid.push($('#p-agenda'));
  if (i === 3 && cur !== 3) from.sub = s; pager.classList.add('auto'); hid.forEach(e => { e.style.display = 'none'; });
  const S0 = ((b > n ? n : b + 1) + a - n) * w, S1 = (b > n ? n + 1 : b) * w, t0 = performance.now(), ms = 380; pager.scrollLeft = S0;
  slide = { b, hid, m: from, id: 0 }; arrive(i, s);
  const step = t => { const k = clamp((t - t0) / ms), e = 1 - Math.pow(1 - k, 3.6); pager.scrollLeft = lerp(S0, S1, e); slide.m = { win: lerp(from.win, i, e), sub: lerp(from.sub, s, e) }; if (k < 1) slide.id = requestAnimationFrame(step); else endSlide(); };
  slide.id = requestAnimationFrame(step);
}
pager.addEventListener('pointerdown', endSlide);
/** Solo la ventana que ves recibe toques y lector de pantalla. */
function awake() { const on = page(); strip().forEach(p => { p.inert = p !== on; }); $('#agtop').inert = cur !== 3; }
function arrive(i, s, quiet) {
  const was = cur + AG.tab; cur = i; if (i === 3) AG.tab = SUB[s]; if (cur + AG.tab === was && !quiet) return;
  $$('#nav button').forEach((b, n) => n === i ? b.setAttribute('aria-current', 'page') : b.removeAttribute('aria-current')); tabMark();
  if (!pager.inert) awake(); if (!quiet) hap('tac'); hint(); N.despierta(i === 3 && AG.tab === 'com');
}
let lastP = '', drawn = false;
function follow() {
  const m = where(), w = ancho(), key = pager.scrollLeft + '|' + m.win.toFixed(3) + '|' + m.sub.toFixed(3); if (key === lastP || !navx.length) return; lastP = key;
  $('#agrail').style.visibility = m.win > 2.002 && m.win < 3.998 ? '' : 'hidden'; // fuera de la vista no se dibuja: un WebView viejo la dejaba asomada al volver a la app
  const i = clamp(Math.floor(m.win), 0, 3), f = m.win - i, pill = $('#navpill'), pw = 60 + Math.sin(f * Math.PI) * 26;
  pill.style.width = pw + 'px'; pill.style.transform = `translateX(${lerp(navx[i], navx[i + 1], f) - pw / 2}px)`;
  let n = 0; strip().forEach(el => { if (el.style.display) return; const d = pager.scrollLeft / w - n++, k = el.firstElementChild.classList.contains('in') ? el.firstElementChild : el.firstElementChild.firstElementChild; if (Math.abs(d) >= 1.02) return; const at = Math.abs(d) < .002; k.style.transform = at ? '' : `translateX(${-d * 40}px)`; k.style.opacity = at ? '' : 1 - .5 * Math.abs(d); });
  const j = clamp(Math.floor(m.sub), 0, 3), q = m.sub - j, A = tabx[j], B = tabx[j + 1], x0 = lerp(A[0], B[0], q), tw = lerp(A[1], B[1], q); $('#tabline').style.transform = `translateX(${x0}px) scaleX(${tw})`;
  const mic = $('#mic'), o = clamp(2 - m.win); mic.style.opacity = o; mic.style.transform = `scale(${.6 + .4 * o})`;
  if (!slide) arrive(Math.round(m.win), Math.round(m.sub));
}
function hint() {
  const c = window.CAL; $('#say').placeholder = cur !== 3 ? 'Escribe' : AG.tab === 'cal' && c.pick !== null ? `Agregar a las ${h12(hhmm(c.pick))}` : AG.tab === 'not' ? 'Nota' : 'Agregar'; app.classList.toggle('adding', cur === 3);
}

let prev = 0, rest = 0;
function frame(t) {
  const d = prev ? Math.min(.05, (t - prev) / 1000) : .016; prev = t;
  follow(); orbStep(d); if (window.onFrame) window.onFrame(t, d);
  // en reposo se dibuja un cuadro sí y uno no: se ve igual y gasta la mitad de batería
  const o = orb, calm = o.state === 'idle' && !o.off.x && !o.off.y && !o.off.l && o.ring < .02 && o.arc < .02 && Math.abs(progress() % 1) < .001; rest += d;
  if (!calm || (drawn = !drawn)) { drawOrb(Math.min(.05, rest)); rest = 0; }
  requestAnimationFrame(frame);
}
