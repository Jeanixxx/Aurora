// 0.32: el calendario de siempre (Día, Semana, Mes) con todas sus funciones y el diseño nuevo. Las citas del teléfono se ven,
// pero no se mueven desde aquí.
/** Lo que se puede arrastrar: todo menos las citas del teléfono. */
const drag = i => i.k === 'ev' ? '' : `data-drag="${i.id}"`;
const CAL = window.CAL = {
  view: 'dia', day: HOY, full: false, nohour: false, nodate: false, pick: null,
  reset() { this.view = 'dia'; this.day = HOY; this.full = false; this.pick = null; },

  html() {
    const v = this.view, n = ['dia', 'semana', 'mes'].indexOf(v);
    const now = v === 'dia' ? this.day === HOY : v === 'semana' ? monday(this.day) === monday(HOY) : this.day.slice(0, 7) === HOY.slice(0, 7);
    const a = monday(this.day), b = add(a, 6);
    const title = v === 'dia' ? (this.day === HOY ? 'Hoy, ' : '') + (this.day === HOY ? DN[dow(this.day)] : cap(DN[dow(this.day)])) + ' ' + dnum(this.day) + (mon(this.day) === mon(HOY) ? '' : ' ' + MA(mon(this.day))) : v === 'semana' ? `${dnum(a)}${mon(a) === mon(b) ? '' : ' ' + MA(mon(a))} – ${dnum(b)} ${MA(mon(b))}` : cap(MN[mon(this.day)]) + (this.day.slice(0, 4) === HOY.slice(0, 4) ? '' : ' ' + this.day.slice(0, 4));
    const what = { dia: 'día', semana: 'semana', mes: 'mes' }[v];
    return `<div class="calhead"><div style="display:flex;gap:8px;padding:12px 20px 0"><div class="seg" role="tablist" aria-label="Vista"><i style="transform:translateX(${n * 100}%)"></i>${[['dia', 'Día'], ['semana', 'Semana'], ['mes', 'Mes']].map(([k, t]) => `<button type="button" role="tab" aria-selected="${v === k}" data-a="view:${k}">${t}</button>`).join('')}</div><button type="button" class="b ghost" style="height:48px;border-radius:17px;${now ? 'opacity:.45' : ''}" data-a="hoy">Hoy</button></div>
      <div class="when"><button type="button" class="ib press" data-a="step:-1" data-dwell="-1" aria-label="${what} anterior">${icon('back', 26, 2.1)}</button><h1 id="cal-title" aria-live="polite">${title}</h1><button type="button" class="ib press" data-a="step:1" data-dwell="1" aria-label="${what} siguiente">${icon('chev', 26, 2.1)}</button></div></div>
      <div id="cal-view">${this[v]()}</div>`;
  },

  // ------------------------------------------------------------ Día
  dia() {
    const l = onDay(this.day), timed = l.filter(i => i.time), free = l.filter(i => !i.time), late = this.day === HOY ? uno(D.items).filter(i => isLate(i) && i.k === 'rem' && i.day < HOY) : [];
    // de 7 a 22, y más si algo cae fuera (o si ya es de madrugada)
    const ts = timed.map(i => mins(i.time)), ends = timed.map(i => mins(i.time) + (i.dur || 30)); if (this.day === HOY) { ts.push(AHORA); ends.push(AHORA); }
    const h0 = this.full ? 0 : Math.min(7, ...ts.map(m => Math.floor(m / 60))), h1 = this.full ? 24 : Math.min(24, Math.max(22, ...ends.map(m => Math.ceil(m / 60)))), pph = this.pph(h1 - h0), px = pph / 60;
    // choques: cada cosa ocupa al menos lo que mide dibujada; si se encima, se reparten el ancho
    const box = timed.map(i => ({ i, a: mins(i.time), b: mins(i.time) + Math.max(i.dur || 30, (i.done ? 25 : 31) / px) })), lanes = [];
    let bunch = [], end = -1; const close = () => { bunch.forEach(x => { x.w = 1 / bunch.n; }); bunch = []; };
    box.forEach(x => { if (x.a >= end - 1) { if (bunch.length) close(); end = -1; lanes.length = 0; } let n = lanes.findIndex(e => e <= x.a + 1); if (n < 0) n = lanes.length; lanes[n] = x.b; x.l = n; bunch.push(x); bunch.n = Math.max(bunch.n || 1, lanes.length); end = Math.max(end, x.b); });
    if (bunch.length) close();
    const ev = box.map(({ i, l, w }) => { const t = mins(i.time) / 60, d = Math.min(24 - t, (i.dur || 30) / 60), tall = d * pph > 48; return `<button type="button" class="ev press ${i.done ? 'done' : i.suggested ? 'sugd' : ''} ${i.k === 'ev' ? `cita ${i.past ? 'past' : ''}` : ''}" data-key="${i.id}" ${drag(i)} data-a="item:${i.id}" style="--t:${t};--d:${d};--l:${l * w};--w:${w};--min:${i.done ? 25 : 32}" aria-label="${esc(i.t)}, ${h12(i.time)}${i.done ? ', hecho' : i.suggested ? ', sugerida' : ''}">${w < .4 ? '' : mark(i)}<b class="${tall ? '' : 'cut'}">${esc(i.t)}${tall && i.dur ? `<span class="small mist" style="display:block;font-weight:400">${h12(i.time)} a ${h12(hhmm(mins(i.time) + i.dur))}</span>` : ''}</b>${tall && i.dur || w < .6 || i.done ? '' : `<time>${i.suggested ? 'sugerida ' : ''}${h12(i.time)}</time>`}</button>`; }).join('');
    let hrs = ''; for (let t = h0; t <= h1; t++) hrs += `<div class="hr" style="--t:${t}"><span ${this.day === HOY && Math.abs(t * 60 - AHORA) * px < 15 ? 'style="visibility:hidden"' : ''}>${t}</span></div>`;
    return `<div class="nohour ${this.nohour ? 'open' : ''}" data-drop="nohour"><div class="bar"><button type="button" class="press" data-a="fold:nohour" aria-expanded="${this.nohour}">Sin hora${free.length ? ` · ${free.length}<span class="chev">${icon('chev', 20)}</span>` : ''}</button><button type="button" class="chip" aria-pressed="${this.full}" data-a="full"><span>24 h</span></button></div>
        <div class="fold"><div><div class="bag">${free.map(i => this.pill(i)).join('') }</div></div></div></div>
      ${late.length ? `<button type="button" class="late press" data-key="late" data-a="tab:rem" aria-label="Vencido: ${esc(late[0].t)}" style="width:calc(100% - 40px);padding-right:12px"><span style="color:var(--bad)">${icon('bell', 18, 2)}</span><span class="grow cut">${esc(late[0].t)}${late.length > 1 ? ` · ${late.length - 1} más` : ''}</span><span style="color:var(--bad)">${icon('chev', 20)}</span></button>` : ''}
      <div id="tl" data-drop="hour" data-a="slot" style="--pph:${pph};--h0:${h0};--span:${h1 - h0}">${hrs}${ev}${this.day === HOY ? `<div id="nowl" style="--t:${AHORA / 60}"><span>${h12(hhmm(AHORA))}</span></div>` : ''}${timed.length ? '' : '<p class="serif" style="position:absolute;left:38px;right:0;top:34%;text-align:center;font-size:24px;color:var(--mist);pointer-events:none">Libre</p>'}${this.pick !== null ? this.guide(this.pick, 30) : ''}</div>`;
  },
  pph(span) {
    if (this.full) return 48;
    const H = app.clientHeight, used = topH() + 47 + 60 + 58 + 52 + (this.day === HOY && uno(D.items).some(i => isLate(i) && i.day < HOY && i.k === 'rem') ? 56 : 0) + 12 + 16 + dockH() + 14;
    return clamp((H - used) / span, 32, 46);
  },
  pill: i => `<button type="button" class="pillx press ${i.done ? 'done' : i.suggested ? 'sugd' : ''}" data-key="${i.id}" ${drag(i)} data-a="item:${i.id}" ${i.done ? 'style="color:var(--done);text-decoration:line-through"' : ''}>${mark(i, 16)}<span class="grow">${esc(i.t)}</span>${i.suggested && !i.done ? '<small class="mist">sugerida</small>' : ''}</button>`,
  guide: (m, d) => `<div id="guidebox" style="--t:${m / 60};--d:${d / 60}"><b>${h12(hhmm(m))}</b></div>`,
  /** De la altura del dedo a una hora, de 15 en 15 minutos. */
  minuteAt(y) { const t = $('#tl'), r = t.getBoundingClientRect(), cs = getComputedStyle(t), p = +cs.getPropertyValue('--pph'), h = +cs.getPropertyValue('--h0'); return clamp(Math.round(((y - r.top - 8) / p + h) * 4) * 15, h * 60, (this.full ? 23.75 : 21.75) * 60); },

  // ------------------------------------------------------------ Semana
  semana() {
    const a = monday(this.day);
    const cols = DL.map((L, n) => {
      const d = add(a, n), l = onDay(d).sort((x, y) => (x.done ? 1 : 0) - (y.done ? 1 : 0) || isLate(y) - isLate(x) || (y.rep === 'Diario' ? 1 : 0) - (x.rep === 'Diario' ? 1 : 0)), show = l.length > 5 ? l.slice(0, 4) : l;
      return `<div class="wd ${d === HOY ? 'hoy' : ''}" data-drop="day:${d}"><button type="button" class="press" data-a="today:${d}" aria-label="Abrir ${longDay(d)}, ${l.length} cosas">${L}<b class="num">${dnum(d)}</b></button>${show.map(i => `<button type="button" lang="es" class="wc press k-${isLate(i) ? 'late' : i.k} ${i.done ? 'done' : i.suggested ? 'sugd' : ''} ${i.past ? 'past' : ''} ${i.rep === 'Diario' ? 'day' : ''}" data-key="${i.id}" ${drag(i)} data-a="item:${i.id}" aria-label="${esc(i.t)}${i.time ? ', ' + h12(i.time) : ''}${i.suggested ? ', sugerida' : ''}">${i.rep === 'Diario' ? `<span class="mist" style="display:block">${icon('rep', 13, 2.2)}</span><time>${h12(i.time)}</time>` : `${i.time && !i.done ? `<time>${h12(i.time)}</time>` : ''}<span>${esc(i.t)}</span>`}</button>`).join('')}${l.length > show.length ? `<button type="button" class="more press" data-a="today:${d}" aria-label="Ver ${l.length - show.length} más">+${l.length - show.length}</button>` : ''}</div>`;
    }).join('');
    return `<div class="week">${cols}</div>${this.bag()}`;
  },
  bag() {
    const l = D.items.filter(i => !i.day && !i.done);
    return `<div class="nohour ${this.nodate ? 'open' : ''}" style="margin-top:14px" data-drop="nodate"><div class="bar"><button type="button" class="press" data-a="fold:nodate" aria-expanded="${this.nodate}">Sin fecha${l.length ? ` · ${l.length}<span class="chev">${icon('chev', 20)}</span>` : ''}</button></div><div class="fold"><div><div class="bag">${l.map(i => this.pill(i)).join('')}</div></div></div></div>`;
  },

  // ------------------------------------------------------------ Mes
  mes() {
    const y = this.day.slice(0, 7), first = y + '-01', lead = (dow(first) + 6) % 7, n = new Date(Date.UTC(+y.slice(0, 4), +y.slice(5), 0)).getUTCDate();
    const days = [...Array(n)].map((_, k) => `${y}-${String(k + 1).padStart(2, '0')}`);
    const cell = d => { const l = onDay(d), late = l.some(isLate), open = l.filter(i => !i.done), dots = (open.length ? open : l).slice(0, 3); return `<button type="button" class="md ${late ? 'lateday' : ''} ${d === HOY ? 'hoy' : ''} ${d === this.day && d !== HOY ? 'sel' : ''}" data-drop="day:${d}" data-day="${d}" data-a="today:${d}" aria-label="${longDay(d)}, ${l.length} cosas">${dnum(d)}<i>${dots.map(i => `<u style="background:var(${i.done ? '--done' : isLate(i) ? '--bad' : ({ task: '--mint', ev: '--peach' })[i.k] || '--lilac'})"></u>`).join('')}</i></button>`; };
    const say = d => onDay(d).filter(i => !i.done && i.rep !== 'Diario'), busy = days.filter(d => say(d).length);
    return `<div class="month">${DL.map(l => `<span>${l}</span>`).join('')}${'<i></i>'.repeat(lead)}${days.map(cell).join('')}</div>${this.bag()}
      <div class="pad crono" style="padding-top:14px">${busy.map(d => `<section class="cd ${d === HOY ? 'hoy' : ''}" data-key="cd-${d}"><button type="button" class="press" data-a="today:${d}" aria-label="Abrir ${longDay(d)}">${DN[dow(d)].slice(0, 3)}<b class="num">${dnum(d)}</b></button><div class="grow">${say(d).map(i => `<button type="button" class="cl press ${i.done ? 'done' : ''} ${i.past ? 'past' : ''}" data-key="${i.id}" ${drag(i)} data-a="item:${i.id}"><i>${mark(i)}</i><b>${esc(i.t)}</b><time class="num">${i.suggested ? 'sugerida ' : ''}${i.time ? h12(i.time) : ''}</time></button>`).join('')}</div></section>`).join('') || '<p class="serif" style="font-size:24px;line-height:32px;padding:20px 0;text-align:center;color:var(--mist)">Libre</p>'}</div>`;
  },
  peek(d) {
    const l = onDay(d);
    return `<b>${cap(DN[dow(d)])} ${dnum(d)}</b>${l.slice(0, 6).map(i => `<span class="fl" style="${i.done ? 'opacity:.6;text-decoration:line-through' : i.past ? 'opacity:.6' : ''}"><span class="cut">${esc(i.t)}</span><span class="num">${i.time ? h12(i.time) : ''}</span></span>`).join('') || 'Libre'}${l.length > 6 ? `y ${l.length - 6} más` : ''}`;
  },

  // ------------------------------------------------------------ cambios de vista
  /** En pantallas bajas el día no cabe entero: entra ya en la hora de ahora. */
  toNow() { const s = $('#ags-cal'), n = $('#nowl'); if (this.view !== 'dia' || !n) return; const y = n.getBoundingClientRect().top - s.getBoundingClientRect().top + s.scrollTop, h = s.clientHeight - dockH(); if (y > h - 60) s.scrollTop = y - h * .64; },
  /** origin: el elemento del que nace la vista nueva (un día del mes o de la semana). dir: hacia dónde camina el tiempo. */
  show(change, { origin, dir, back } = {}) {
    const a = app.getBoundingClientRect(), o = origin && origin.getBoundingClientRect(), old = $('#cal-view');
    change(); this.pick = null; $('#ags-cal').scrollTop = 0; renderTab('cal'); this.toNow(); hint();
    const v = $('#cal-view'); if (!v || still()) return;
    if (o) { const r = v.getBoundingClientRect(); v.style.transformOrigin = `${o.left + o.width / 2 - r.left}px ${o.top + o.height / 2 - r.top}px`; anim(v, [{ opacity: 0, transform: 'scale(.86)' }, { opacity: 1, transform: 'none' }], 340); }
    else if (back) { v.style.transformOrigin = `50% 30%`; anim(v, [{ opacity: 0, transform: 'scale(1.08)' }, { opacity: 1, transform: 'none' }], 300); }
    else if (dir) { anim(v, [{ opacity: 0, transform: `translateX(${dir * 44}px)` }, { opacity: 1, transform: 'none' }], 280); anim($('#cal-title'), [{ opacity: 0, transform: `translateX(${dir * 16}px)` }, { opacity: 1, transform: 'none' }], 280); }
  },
  setView(k) {
    if (k === this.view) return; const O = ['dia', 'semana', 'mes'], n = O.indexOf(k) - O.indexOf(this.view), was = O.indexOf(this.view);
    hap('tac'); const src = n < 0 && ($(`[data-day="${this.day}"]`) || $(`[data-drop="day:${this.day}"]`));
    this.show(() => { this.view = k; }, n < 0 ? { origin: src || $('#cal-title') } : { back: true });
    anim($('.seg i', $('#agb-cal')), [{ transform: `translateX(${was * 100}%)` }, { transform: `translateX(${O.indexOf(k) * 100}%)` }], 340, SPRING);
  },
  step(n) {
    hap('tac');
    this.show(() => { if (this.view === 'dia') this.day = add(this.day, n); else if (this.view === 'semana') this.day = add(this.day, 7 * n); else { const x = dt(this.day.slice(0, 8) + '01'); x.setUTCMonth(x.getUTCMonth() + n); const m = iso(x); this.day = m.slice(0, 7) === HOY.slice(0, 7) ? HOY : m; } }, { dir: n });
  },
  open(d, el) { hap('tac'); this.show(() => { this.view = 'dia'; this.day = d; }, { origin: el }); this.slideSeg(2); },
  slideSeg() { const i = $('.seg i', $('#agb-cal')); anim(i, [{ transform: 'translateX(100%)' }, { transform: 'translateX(0)' }], 320, SPRING); },
  today() { if (this.day === HOY) return; const d = this.day > HOY ? -1 : 1; hap('tac'); this.show(() => { this.day = HOY; }, { dir: d }); },
  toggle24() {
    this.full = !this.full; hap(this.full ? 'si' : 'no'); const t = $('#tl'), p = getComputedStyle(t), a = p.getPropertyValue('--pph'), h = p.getPropertyValue('--h0');
    renderTab('cal'); const n = $('#tl'); if (still()) return;
    const P = n.style.getPropertyValue('--pph'), H = n.style.getPropertyValue('--h0');
    n.style.transition = 'none'; n.style.setProperty('--pph', a); n.style.setProperty('--h0', h); void n.offsetHeight; n.style.transition = ''; n.style.setProperty('--pph', P); n.style.setProperty('--h0', H);
    if (this.full) { const s = $('#ags-cal'); setTimeout(() => s.scrollTo({ top: (this.day === HOY ? AHORA / 60 : Math.max(1, (onDay(this.day).filter(i => i.time).map(i => mins(i.time))[0] || 480) / 60 - 1)) * 48 - 60, behavior: 'smooth' }), 120); } else $('#ags-cal').scrollTo({ top: 0, behavior: 'smooth' });
  },
  fold(k) { this[k] = !this[k]; hap('toque'); const b = $(`[data-a="fold:${k}"]`); b.setAttribute('aria-expanded', this[k]); b.closest('.nohour').classList.toggle('open', this[k]); },
  slot(e) {
    const m = this.minuteAt(e.clientY), off = this.pick !== null && Math.abs(this.pick - m) < 30; this.pick = off ? null : Math.floor(m / 30) * 30; hap('tic');
    const g = $('#guidebox'); if (g) g.remove(); if (this.pick !== null) { $('#tl').insertAdjacentHTML('beforeend', this.guide(this.pick, 30)); anim($('#guidebox'), [{ opacity: 0, transform: 'scale(.94)' }, { opacity: 1, transform: 'none' }], 220, SPRING); }
    hint();
  },
};

// ---------------------------------------------------------------- mover una cosa de lugar
function moved(i, day, time) { return !day ? 'Sin fecha' : day === i.day && time ? h12(time) : cap(rel(day)) + (time ? ' ' + h12(time) : ''); }
/** Regla de siempre: un recordatorio necesita hora para sonar; sin fecha previa, entra a las 9:00. */
function move(id, day, time, o = {}) {
  const i = get(id); if (!i || i.k === 'ev') return;
  if (i.k === 'rem' && (!day || (!time && i.time))) { hap('borra'); toast('Necesita hora para sonar'); return; }
  if (i.k === 'rem' && !time) time = '09:00';
  if (time && mins(time) < 360 && time !== i.time && !o.sure) { hap('pide'); openSheet(`<h1>¿${h12(time)} de la madrugada?</h1><div style="display:flex;gap:10px;margin-top:20px">${btn(`Sí, ${h12(time)}`, `sure:${id}|${day}|${time}`, 'ghost big grow')}${btn(h12(hhmm(mins(time) + 720)), `sure:${id}|${day}|${hhmm(mins(time) + 720)}`, 'pri big grow')}</div>`); return; }
  if ((i.day || null) === (day || null) && (i.time || null) === (time || null)) { hap('sale'); return; }
  return act(`${moved(i, day, time)}: ${i.t}`, C.mueve(i, day, time, o.sure), { key: i.occ ? `${i.id.split('@')[0]}` : i.id, h: o.h });
}
