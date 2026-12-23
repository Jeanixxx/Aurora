// 0.32: Aurora: escuchar, preguntar al hub y contestar por frases; agregar desde la Agenda; ordenar el día; la entrada y el coche.
// Lo que se dice o se escribe va al hub (Charla.kt); aquí solo se dibuja. Nada se manda sin el sí de la persona: el hub pregunta
// y los botones «Sí» y «No» son esa respuesta.

// ---------------------------------------------------------------- escuchar y contestar
const EAR = { on: false, run: 0, amp: 1, phase: .6, hear: false, para: '', turn: 0, live: false };
function earWave(d) {
  if (!EAR.on) return; const k = orb.state === 'listen' ? 1 : .55; EAR.phase += d * (orb.state === 'listen' ? 1.1 : .35); EAR.amp += ((k + orb.amp * .9) - EAR.amp) * Math.min(1, d * 6);
  if (still() && EAR.drawn) return; EAR.drawn = true;
  const g = $('#earwave'); if (!g.firstChild) g.innerHTML = `<defs>${['#5ED9B8', '#9B87F5', '#FF8DBE'].map((c, i) => `<linearGradient id="ew${i}" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="${c}" stop-opacity=".85"/><stop offset=".75" stop-color="${c}" stop-opacity=".06"/><stop offset="1" stop-color="${c}" stop-opacity="0"/></linearGradient>`).join('')}</defs><path fill="var(--bar)"/>${[0, 1, 2].map(i => `<path fill="url(#ew${i})"/>`).join('')}`;
  const p = $$('path', g); for (let i = 0; i < 3; i++) { let s = 'M0 131'; for (let x = 0; x <= 400; x += 8) s += `L${x} ${(30 + i * 22 + (13 + i * 2) * EAR.amp * Math.sin(TAU * x / 400 * (1.1 + i * .45) + EAR.phase * (2.2 + i * .6) + i * 2.1) * (.6 + .4 * Math.sin(Math.PI * x / 400))).toFixed(1)}`; s += 'L400 131Z'; p[i + 1].setAttribute('d', s); if (!i) p[0].setAttribute('d', s); }
}
const TRIES = [['bell', 'Recordar', 'Recuérdame '], ['today', 'Mi día', '¿Cómo viene mi día?'], ['cart', 'Comprar', 'Agrega a las compras '], ['talk', 'Mensajes', '¿Qué me escribieron?']];
function earOpen(low) {
  hideToast(); const e = $('#ear'); EAR.on = true; EAR.run++; e.classList.toggle('low', !!low); e.classList.add('on'); app.classList.add('veiled'); pager.inert = true; $('#dock').inert = !low; $('#dock').style.zIndex = low ? 51 : '';
}
/** Tocar la esfera: escuchar. Tocarla otra vez: ya terminé de hablar. */
function listen() {
  if (EAR.hear) { N.paraOido(); return; } const no = N.escucha(); if (no) { hap('no'); if (no !== 'permiso') toast(no); return; } hearing();
}
/** Ya hay micrófono: la hoja sube, la esfera va al centro y se dibuja lo que va entendiendo. ask: lo que Aurora acaba de preguntar. */
function hearing(ask = '') {
  if ($('#sheet').classList.contains('on')) closeSheet(); if (LEAD.on) leadClose();
  const e = $('#ear'), first = !EAR.on || e.classList.contains('low'); earOpen(false); EAR.hear = true; hap('oye');
  $('#earbody').innerHTML = `<div id="earspot" style="margin-top:-56px;height:170px"></div>${ask ? `<p class="mist" style="text-align:center;font-size:17px;line-height:24px;margin-top:14px;text-wrap:balance">${esc(ask)}</p>` : ''}<p class="said" id="said" style="margin-top:18px" aria-live="polite"></p>
    <div id="tries" class="asks" style="margin:auto auto 0;max-width:290px">${ask || EAR.para ? '' : TRIES.map(([i, t, x]) => `<button type="button" class="b" data-a="${x.endsWith(' ') ? 'start' : 'say'}:${esc(x)}">${icon(i, 21)}${t}</button>`).join('')}</div>
    <div style="display:flex;justify-content:space-between;padding-top:22px;flex:none" id="earbtns"><button type="button" class="rb press" data-a="closeear" aria-label="Cancelar">${icon('x', 26, 2.1)}</button><button type="button" class="rb press" data-a="write" aria-label="Escribir">${icon('pen', 24)}</button></div>`;
  orb.state = 'listen'; orb.level = .12; orbGo(spotOf($('#earspot'), 196), { up: true }); e.tabIndex = -1; e.focus({ preventScroll: true });
  if (first) stagger([...$$('#tries > *'), $('#earbtns')], 14);
}
/** Lo que va entendiendo: solo las palabras nuevas aparecen; las corregidas cambian en su lugar. */
function heard(t) {
  const p = $('#said'); if (!p || !EAR.hear) return; const tr = $('#tries'); if (t && tr && tr.style.visibility !== 'hidden') { anim(tr, [{ opacity: 1 }, { opacity: 0, transform: 'translateY(10px)' }], 160); tr.style.visibility = 'hidden'; }
  const w = t.trim().split(/\s+/).filter(Boolean), now = [...p.children]; w.forEach((x, i) => { if (now[i]) { if (now[i].textContent !== x + ' ') now[i].textContent = x + ' '; } else { const e = document.createElement('span'); e.className = 'word'; e.textContent = x + ' '; p.append(e); anim(e, [{ opacity: 0, transform: 'translateY(8px)' }, { opacity: 1, transform: 'none' }], 200); } }); now.slice(w.length).forEach(e => e.remove());
}

// ---------------------------------------------------------------- un turno con el hub
/** Manda lo dicho o lo escrito. La respuesta llega por frases (phrase) y se cierra con lo que cambió (closeTurn). */
function turn(text, voice) {
  text = text.trim(); if (!text) return; const para = EAR.para, n = ++EAR.turn; EAR.para = ''; EAR.hear = false; EAR.live = false;
  if (voice && EAR.on && !$('#ear').classList.contains('low')) { heard(text); $('#said').classList.add('sent'); }
  else { earOpen(true); $('#earbody').innerHTML = `<p class="said" style="text-align:left;min-height:0">${esc(text)}</p>`; orbGo(pagerSpot, { up: true }); }
  orb.state = 'think'; N.decir(n, para ? `Responde a ${para}: ${text}` : text, !!voice);
}
/** La hoja baja, la esfera vuelve a su sitio y Aurora habla. */
function answer() {
  const e = $('#ear'), was = EAR.on, top = e.getBoundingClientRect().top, high = !e.classList.contains('low'); if ($('#sheet').classList.contains('on')) closeSheet(); earOpen(true); EAR.hear = false; EAR.live = true;
  $('#earbody').innerHTML = '<p class="ans" id="ans" style="margin-top:4px" aria-live="polite"></p><div id="extra"></div>';
  if (was) { const n = e.getBoundingClientRect().top; anim(e, [{ transform: `translateY(${top - n}px)` }, { transform: 'none' }], 380); }
  orb.state = 'talk'; app.classList.add('orbup'); if (high || !was) orbGo(pagerSpot, { up: true });
}
function words(t, wait0 = 0) {
  const p = $('#ans'); if (!p) return 0; let n = 0;
  t.split('\n').forEach((l, i) => { if (i) p.append(document.createElement('br')); l.split(/\s+/).filter(Boolean).forEach(w => { const e = document.createElement('span'); e.className = 'word'; e.textContent = w + ' '; p.append(e); if (n < 60) anim(e, [{ opacity: 0, transform: 'translateY(5px)' }, { opacity: 1, transform: 'none' }], 240, EASE, { delay: wait0 + n * 38 }); n++; }); });
  p.classList.toggle('long', p.textContent.length > 150); return n;
}
function phrase(n, t) { if (n !== EAR.turn || !EAR.on) return; if (!EAR.live) { answer(); hap('habla'); } words(t); const b = $('#earbody'); b.scrollTop = b.scrollHeight; }
const extra = html => { const x = $('#extra'); if (!x) return; x.style.marginTop = html ? '18px' : ''; x.innerHTML = html; [...x.children].forEach((c, n) => anim(c, [{ opacity: 0, transform: 'translateY(14px) scale(.97)' }, { opacity: 1, transform: 'none' }], 320, SPRING, { delay: 120 + n * 60 })); const b = $('#earbody'); b.scrollTop = b.scrollHeight; };
const SHOW = { car: 'coche', chat: 'aurora', today: 'hoy', learned: 'tu' }, SUBS = { calendar: 0, reminders: 1, tasks: 2, board: 2, compras: 3, notes: 4 };
/** «Muéstrame…»: se abre esa ventana y se queda. */
function showWin(k, v = {}) {
  if (SHOW[k]) { go(SHOW[k]); if (k === 'learned') setTimeout(knowSheet, 420); return; } const s = SUBS[k]; if (s === undefined) return;
  if (s === 0) { const w = { day: 'dia', week: 'semana', month: 'mes' }[v.calendar]; if (w) CAL.view = w; CAL.day = v.date || HOY; CAL.pick = null; renderTab('cal'); $('#ags-cal').scrollTop = 0; CAL.toNow(); }
  if (s === 2) { AG.board = k === 'board' || v.tasks === 'board'; AG.filter = { today: 'hoy', next: 'prox', none: 'sin' }[v.filter] || 'todos'; renderTab('pen'); }
  go('agenda', { sub: s });
}
/** r: { ok, reply, confirm, awaiting, show, stay, view, voice }. */
function closeTurn(n, r) {
  if (n !== EAR.turn) return; const text = r.reply || '';
  if (r.show && r.stay && !r.confirm && r.ok) { if (EAR.on) closeEar(true); hap('habla'); showWin(r.show, r.view || {}); if (text) toast(text); return; }
  if (!EAR.on && !r.confirm && !r.awaiting) { hap(r.ok ? 'habla' : 'pide'); toast(text); return; }
  const said = EAR.live && $('#ans') ? $('#ans').textContent.replace(/\s+/g, ' ').trim() : null, all = text.replace(/\s+/g, ' ').trim();
  if (said === null) { answer(); words(text); hap(!r.ok ? 'borra' : r.confirm ? 'pide' : 'habla'); } else { if (said !== all) { $('#ans').innerHTML = ''; words(text); } if (r.confirm) hap('pide'); }
  if (r.confirm) extra(`<div style="display:flex;gap:10px">${btn('No', 'answer:no', 'ghost big grow')}${btn('Sí', 'answer:sí', 'pri big grow')}</div>`);
  else if (!r.ok) extra(`<div style="display:flex">${btn('Intentar otra vez', 'again', 'pri big grow')}</div>`.repeat(r.again === false ? 0 : 1));
  EAR.last = r; if (!r.voice) { const run = EAR.run; setTimeout(() => { if (run === EAR.run && !EAR.hear && orb.state === 'talk') orb.state = 'idle'; }, 500 + Math.min(60, text.split(' ').length) * 40); }
}
/** Lo que Aurora anotó o cambió, con sus datos ya al día: tarjetas que llevan a su lugar. */
function receipt(n, L) {
  refresh(); if (n !== EAR.turn || !EAR.on || !EAR.live || !L.length || (EAR.last && EAR.last.confirm)) return;
  const one = L.length === 1 && L[0], o = one && [...D.items, ...D.shop, ...D.notes].find(x => x.id === one.key), I = l => l.kind === 'Compra' ? 'cart' : l.key[0] === 'n' ? 'note' : l.key[0] === 'r' ? 'bell' : 'check';
  extra(`<div id="receipt" style="display:flex;flex-direction:column;gap:8px">${L.map(l => `<button type="button" class="rcp press" data-a="eargo:${l.key}" aria-label="${esc(l.verb)}: ${esc(l.title)}"><span style="color:var(--mint)">${icon(l.verb === 'Hecho' ? 'check' : I(l), 21)}</span><b class="grow">${esc(l.title)}</b>${l.when ? `<span class="small mist num">${esc(l.when)}</span>` : ''}</button>`).join('')}</div>${o && one.op === 'added' ? `<div style="display:flex;gap:8px;margin-top:10px;flex-wrap:wrap">${btn('Deshacer', 'undoear:' + o.id, 'ghost')}${o.time ? btn('Otra hora', 'eartime:' + o.id, 'ghost') : ''}</div>` : ''}`);
  if (one && one.op === 'added') setTimeout(() => { fly($('#receipt'), 'agenda'); hap('listo'); }, 420);
}
/** Aurora dice algo por su cuenta (una pregunta al volver la conexión, «no te oí»). */
function saySelf(t, html = '', h = 'pide') { EAR.turn++; EAR.last = null; answer(); words(t); hap(h); if (html) extra(html); const run = EAR.run; setTimeout(() => { if (run === EAR.run && !EAR.hear && orb.state === 'talk') orb.state = 'idle'; }, 1200); }
/** quiet: cerrar sin callarla (abrió la ventana que le pediste y sigue hablando). */
function closeEar(quiet) {
  if (!EAR.on) return; EAR.run++; EAR.on = false; EAR.hear = false; EAR.live = false; EAR.para = ''; if (!quiet) N.calla(); const e = $('#ear'); e.classList.remove('on'); orb.state = 'idle'; orb.level = 0; orbGo(pagerSpot);
  app.classList.remove('veiled'); pager.inert = false; $('#dock').inert = false; awake(); setTimeout(() => { if (!EAR.on) $('#dock').style.zIndex = ''; }, 300);
}
/** Lo guardado vuela a la ventana donde vivirá, para que sepas dónde buscarlo. */
function fly(from, to) {
  if (still() || !from) return; const a = app.getBoundingClientRect(), f = from.getBoundingClientRect(), b = $(`[data-a="go:${to}"] span`).getBoundingClientRect(), c = document.createElement('div');
  c.style.cssText = `position:absolute;z-index:59;width:18px;height:18px;border-radius:9px;background:var(--mint);left:${f.left - a.left + 14}px;top:${f.top - a.top + 18}px;pointer-events:none`; app.append(c);
  const dx = b.left + b.width / 2 - f.left - 23, dy = b.top + b.height / 2 - f.top - 27;
  c.animate([{ transform: 'none', opacity: 1 }, { transform: `translate(${dx * .35}px,${dy * .55 - 40}px) scale(1.15)`, opacity: 1, offset: .5 }, { transform: `translate(${dx}px,${dy}px) scale(.4)`, opacity: .7 }], { duration: 620, easing: 'ease-in-out' }).onfinish = () => { c.remove(); anim($(`[data-a="go:${to}"] svg`), [{ transform: 'scale(1)' }, { transform: 'scale(1.32)' }, { transform: 'scale(1)' }], 340); hap('tac'); };
}

// ---------------------------------------------------------------- agregar desde la Agenda: se entiende aquí mismo, con o sin conexión
const plano = t => t.toLowerCase().normalize('NFD').replace(/\p{M}/gu, '');
function parseWhen(s) {
  let day = null, time = null, t = ' ' + s + ' ', m, guess = false, sure = false;
  if ((m = t.match(/\sen\s+(\d{1,3})\s*(min|minutos?|h|horas?)(?=[\s,.])/i))) { const n = AHORA + +m[1] * (/^m/i.test(m[2]) ? 1 : 60); if (n > AHORA && n < AHORA + 2880) { day = add(HOY, Math.floor(n / 1440)); time = n % 1440; sure = true; t = t.replace(m[0], ' '); } }
  if (time === null && ((m = t.match(/\s(?:a\s+)?las?\s+(\d{1,2})(?::(\d{2}))?(?:\s+y\s+(media|cuarto))?(?:\s+de\s+la\s+(mañana|tarde|noche|madrugada)|\s*(am|pm)(?=\s))?(?=[\s,.])/i)) || (m = t.match(/\s(\d{1,2}):(\d{2})()()(?:\s*(am|pm))?(?=[\s,.])/i)) || (m = t.match(/\s(\d{1,2})()()()\s?(am|pm)(?=[\s,.])/i))) && +m[1] < 24) {
    let h = +m[1]; const mi = m[2] ? +m[2] : m[3] ? (m[3].toLowerCase() === 'media' ? 30 : 15) : 0, p = (m[4] || m[5] || '').toLowerCase();
    if (/tarde|noche|pm/.test(p) && h < 12) h += 12; else if (/am|madrugada|mañana/.test(p) && h === 12) h = 0; else if (!p && h >= 1 && h <= 6 && m[1].length < 2) h += 12;
    time = h * 60 + Math.min(59, mi); t = t.replace(m[0], ' '); guess = !p && m[1].length < 2; sure = /am|madrugada/.test(p);
  }
  m = null; if (day === null) {
    if ((m = t.match(/\s(?:para )?pasado mañana(?=[\s,.])/i))) day = add(HOY, 2); else if ((m = t.match(/\s(?:para )?mañana(?=[\s,.])/i))) day = add(HOY, 1); else if ((m = t.match(/\s(?:para )?hoy(?=[\s,.])/i))) day = HOY;
    else if ((m = t.match(/\s(?:para |este |próximo |el próximo )?(?:el )?(lunes|martes|mi[eé]rcoles|jueves|viernes|s[aá]bado|domingo)(?=[\s,.])/i))) day = add(HOY, (DN.findIndex(n => plano(n) === plano(m[1])) - dow(HOY) + 7) % 7 || 7);
    else if ((m = t.match(/\s(?:para )?el (?:d[ií]a )?(\d{1,2})(?: de ([a-z]+))?(?=[\s,.])/i)) && +m[1] >= 1 && +m[1] <= 31) {
      const w = m[2] ? MN.indexOf(m[2].toLowerCase()) : -1; if (m[2] && w < 0) m = null; else for (let k = 0; k < 13 && !day; k++) { const x = new Date(Date.UTC(+HOY.slice(0, 4), +HOY.slice(5, 7) - 1 + k, +m[1])); if (x.getUTCDate() === +m[1] && (w < 0 || x.getUTCMonth() === w) && iso(x) >= HOY) day = iso(x); }
    }
    if (m) t = t.replace(m[0], ' ');
  }
  if (time !== null && (day || HOY) === HOY && guess && time < AHORA && time + 720 < 1440) time += 720;
  if (time !== null && !day) day = time > AHORA ? HOY : add(HOY, 1);
  return { day, time: time === null ? null : hhmm(time), sure, rest: t.replace(/\s+/g, ' ').replace(/\s+([,.])/g, '$1').trim().replace(/[,\s]+$/, '') };
}
/** Lo escrito con la Agenda abierta se agrega ahí mismo; una pregunta o una orden se la lleva Aurora. */
const paraAurora = t => /\?$|^¿/.test(t) || /^(borra|elimina|mu[eé]stra(me)?|ens[eé][ñn]ame)\s/i.test(t);
let PEND = null;
function agrega(raw) {
  const s = raw.trim(), tab = AG.tab;
  if (tab === 'com') { const w = plano(s), twin = D.shop.find(x => !x.done && (plano(x.t) === w || plano(`${x.q} de ${x.t}`) === w || plano(`${x.q} ${x.t}`) === w)); if (twin) { hap('sale'); toast(`Ya está en la lista: ${twin.t}`); halo(twin.id); return; } return put({ k: 'shop', t: s, d: { text: s, ...(AG.store !== 'todas' ? { tienda: AG.store } : {}) } }); }
  if (tab === 'not') return put({ k: 'note', t: s, d: { text: s } });
  const w = parseWhen(s), order = /^(recu[eé]rdame|recordar|av[ií]same|ag[eé]ndame|agenda)\s+(que\s+|de\s+)?/i, cal = tab === 'cal';
  if (cal) { if (!w.day && CAL.view === 'dia') w.day = CAL.day; if (!w.time && CAL.pick !== null) { w.time = hhmm(CAL.pick); w.day = w.day || CAL.day; } }
  // con hora es un recordatorio, como siempre; en Pendientes se respeta que es un pendiente
  const rem = order.test(s) || tab === 'rem' || (cal && w.time), t = cap(w.rest.replace(order, '') || s); let note = '';
  if (rem && !w.time) { w.time = '09:00'; w.day = w.day && w.day !== HOY ? w.day : add(HOY, 1); note = ', a las 9'; }
  put({ k: rem ? 'rem' : 'task', t, note, day: w.day, time: w.time, sure: w.sure, d: { text: t, day: w.day, time: w.time } });
}
/** ok: ya respondiste lo que hubiera que preguntar. */
function put(p, ok) {
  if ((p.k === 'rem' || p.k === 'task') && !ok) { const g = leerJson(N.gemelo(p.t), null); if (g) { PEND = p; hap('pide'); openSheet(`<div><h1>¿Es lo mismo?</h1><div style="margin:8px 0 14px"><button type="button" class="try press" style="min-height:60px" data-a="item:${g.id}">${mark({ ...g }, 20)}<span class="grow">${esc(g.t)}</span><span class="small mist num">${g.day ? rel(g.day) + (g.time ? ' ' + h12(g.time) : '') : ''}</span></button></div><div style="display:flex;gap:10px">${btn('Agregar otro', 'puttwin', 'ghost big grow')}${btn('Es lo mismo', 'closesheet', 'pri big grow')}</div></div>`); return; } }
  if (p.time && mins(p.time) < 360 && !p.sure) { PEND = p; const l = hhmm(mins(p.time) + 720); hap('pide'); openSheet(`<div><h1>¿${h12(p.time)} de la madrugada?</h1><div style="display:flex;gap:10px;margin-top:20px">${btn(`Sí, ${h12(p.time)}`, 'putat:' + p.time, 'ghost big grow')}${btn(h12(l), 'putat:' + l, 'pri big grow')}</div></div>`); return; }
  const d = { ...p.d }; if (p.time) { d.time = p.time; if (mins(p.time) < 360) d.confirm_early = true; } if (p.day && AG.tab === 'cal') CAL.day = p.day; CAL.pick = null;
  const say = p.k === 'shop' ? 'En la lista' : p.k === 'note' ? 'Anotado' : p.time ? `${cap(rel(p.day))} ${h12(p.time)}` : p.day ? cap(rel(p.day)) : 'Sin fecha', r = act(`${say}: ${p.t}`, C.nuevo(p.k, d)); hint();
  if (r) requestAnimationFrame(() => { const e = $(`[data-key="${r.ids[0]}"]`, page()); if (e) e.scrollIntoView({ block: 'nearest', behavior: still() ? 'instant' : 'smooth' }); });
}
function send(text) { text = text.trim(); if (!text) return; if (PAGES[cur] === 'agenda' && !EAR.on && !paraAurora(text)) agrega(text); else turn(text, false); }

// ---------------------------------------------------------------- ordenar mi día: Aurora propone, tú decides
const LEAD = { on: false };
/** Huecos libres de verdad: de 15 en 15, sin encimar nada y con 10 minutos de aire. */
function freeSlots(dur, max = 4, skip) {
  const out = [];
  for (let d = 0; d < 4 && out.length < max; d++) {
    const day = add(HOY, d), busy = onDay(day).filter(i => i.time && !fin(i) && i.id !== skip && !(day === HOY && mins(i.time) < AHORA - 10)).map(i => [mins(i.time) - 10, mins(i.time) + (i.dur || 20) + 10]);
    let t = d ? (dow(day) % 6 === 0 ? 600 : 1050) : Math.ceil((AHORA + 20) / 30) * 30; let n = 0; const end = 21 * 60 + 30;
    for (; t + dur <= end && n < (d ? 1 : 3) && out.length < max; t += 30) { const hit = busy.find(b => t < b[1] && t + dur > b[0]); if (hit) { continue; } out.push({ day, t }); n++; t += Math.max(0, Math.ceil(dur / 30) * 30 - 30) + 30; }
  }
  return out;
}
function lead() {
  const q = loose(); hideToast(); closeSheet(true); if (EAR.on) closeEar();
  if (!q.length) { saySelf('Todo está en orden, señor.', '', 'habla'); return; }
  Object.assign(LEAD, { on: true, q: q.map(i => i.id), n: 0, undo: [], did: [], back: document.activeElement });
  const L = $('#lead'); L.innerHTML = `<button type="button" class="ib press" data-a="leadend" aria-label="Dejarlo aquí" style="position:absolute;right:12px;top:calc(var(--st) + 2px);z-index:2">${icon('x', 26, 2.1)}</button><div id="leadspot"></div><div class="steps">${q.map(() => '<i></i>').join('')}</div><div id="leadbody" class="grow" style="display:flex;flex-direction:column;overflow-y:auto;scrollbar-width:none"></div>`;
  L.classList.add('on'); app.classList.add('nodock', 'lifted-toast'); pager.inert = true; $('#dock').inert = true;
  orb.state = 'talk'; orbGo(spotOf($('#leadspot')), { up: true }); hap('habla'); L.tabIndex = -1; L.focus({ preventScroll: true });
  leadStep();
}
const saidDur = i => i.dur || 30;
function leadStep() {
  const id = LEAD.q[LEAD.n]; if (!id) return leadDone(); const i = get(id); if (!i || i.done) { LEAD.n++; return leadStep(); } const dur = saidDur(i), s = LEAD.slots = freeSlots(dur, 4, id); LEAD.pick = 0;
  const body = $('#leadbody'), at = p => `${p.day === HOY ? 'hoy' : p.day === add(HOY, 1) ? 'mañana' : 'el ' + DN[dow(p.day)]} a las ${h12(hhmm(p.t))}`;
  LEAD.draw = () => { const p = s[LEAD.pick]; return p ? `<p class="serif" id="leadsay" style="font-size:32px;line-height:41px;text-align:center;text-wrap:balance">¿${cap(at(p))}?</p>` : `<p class="serif" id="leadsay" style="font-size:32px;line-height:41px;text-align:center">¿Ya está?</p>`; };
  body.innerHTML = `<div style="margin:auto 0;padding:4px 0 10px"><p style="font-size:19px;line-height:26px;text-align:center;color:var(--mist);text-wrap:balance;margin-bottom:8px">${esc(i.t)}</p><div id="leadsaybox">${LEAD.draw()}</div>
      <div class="slots" id="slots" style="margin-top:26px"></div>
      <div class="asks" style="margin-top:10px">${s.map((p, n) => `<button type="button" class="b press" style="height:44px;padding:0 16px;font-size:15px" data-a="leadpick:${n}" aria-label="${at(p)}">${p.day === HOY ? h12(hhmm(p.t)) : cap(p.day === add(HOY, 1) ? 'mañana' : DN[dow(p.day)])}</button>`).join('')}</div></div>
    <div style="display:flex;flex-direction:column;gap:10px;flex:none;padding-top:8px">${s.length ? '<button type="button" class="b pri big fillw" style="height:62px;border-radius:20px;font-size:20px" data-a="leadyes">Sí</button>' : ''}<div style="display:flex;gap:10px">${btn('Ya está', 'leaddid', 'ghost big grow')}${btn('Después', 'leadskip', 'ghost big grow')}</div></div>`;
  drawSlots(true); markPick();
  stagger([...body.firstElementChild.children, ...body.lastElementChild.children], 18); setTimeout(() => { if (LEAD.on && orb.state === 'talk') orb.state = 'idle'; }, 1900);
}
function markPick() { $$('[data-a^="leadpick"]').forEach((b, n) => { b.setAttribute('aria-pressed', n === LEAD.pick); b.style.background = n === LEAD.pick ? 'var(--surf2)' : ''; b.style.boxShadow = n === LEAD.pick ? 'inset 0 0 0 1.5px var(--fill)' : ''; }); }
function drawSlots() {
  const p = LEAD.slots[LEAD.pick], i = get(LEAD.q[LEAD.n]), box = $('#slots'); if (!p) { box.innerHTML = ''; return; }
  const a = p.day === HOY ? Math.min(17.5, Math.floor(AHORA / 30) / 2) : Math.min(17, Math.floor(p.t / 60) - 1), b = Math.max(22, a + 4), x = t => clamp((t / 60 - a) / (b - a)) * 100;
  const had = $('.new', box), html = onDay(p.day).filter(e => e.time && e.id !== i.id && !fin(e) && mins(e.time) / 60 >= a).map(e => `<div class="bl" style="left:${x(mins(e.time))}%;width:max(${x(mins(e.time) + (e.dur || 30)) - x(mins(e.time))}% - 3px, 46px)">${mark(e, 16)}</div>`).join('') + [...Array(Math.floor(b - a) + 1)].map((_, n) => Math.ceil(a) + n).filter(h => h < b).map(h => `<span class="hh" style="left:${x(h * 60)}%${x(h * 60) < 4 ? ';transform:none' : ''}">${h}</span>`).join('');
  $$('.bl:not(.new), .hh', box).forEach(e => e.remove()); box.insertAdjacentHTML('afterbegin', html);
  if (!had) box.insertAdjacentHTML('beforeend', `<div class="bl new"></div>`); const n = $('.new', box); n.classList.remove('set'); n.style.left = x(p.t) + '%'; n.style.width = `max(${x(p.t + saidDur(i)) - x(p.t)}% - 3px, 44px)`; n.innerHTML = `<b class="num" style="font-weight:500;font-size:13px">${h12(hhmm(p.t))}</b>`;
}
function leadPick(n) { LEAD.pick = n; hap('tac'); drawSlots(); markPick(); const b = $('#leadsaybox'); b.innerHTML = LEAD.draw(); anim(b, [{ opacity: 0, transform: 'translateY(6px)' }, { opacity: 1, transform: 'none' }], 240); }
async function leadNext(what) {
  if (LEAD.busy) return; LEAD.busy = true; const i = get(LEAD.q[LEAD.n]), p = LEAD.slots[LEAD.pick], save = ops => { const r = manda(ops); if (r.no) { toast(r.no); hap('pide'); return false; } LEAD.undo.push(...r.n); return true; };
  if (what === 'yes' && p) { if (save(C.mueve(i, p.day, hhmm(p.t)))) { LEAD.did.push([i.t, `${rel(p.day)} ${h12(hhmm(p.t))}`]); hap('listo'); const n = $('#slots .new'); n.classList.add('set'); anim(n, [{ transform: 'scale(1)' }, { transform: 'scale(1.09)' }, { transform: 'none' }], 320); } else LEAD.did.push([i.t, 'después']); }
  else if (what === 'did') { if (save(C.hecho(i, true))) { LEAD.did.push([i.t, 'hecho']); hap('listo'); } } else { LEAD.did.push([i.t, 'después']); hap('tac'); }
  const st = $$('.steps i')[LEAD.n]; if (st) st.classList.add('on'); await wait(what === 'yes' ? 380 : 180);
  const a = anim($('#leadbody'), [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateX(-30px)' }], 170); if (a) await a.finished;
  LEAD.n++; LEAD.busy = false; orb.state = 'talk'; if (LEAD.on) leadStep();
}
function leadDone() {
  refresh();
  $('#leadbody').innerHTML = `<div style="margin:auto 0"><p class="serif" style="font-size:34px;line-height:43px;text-align:center">Listo, señor.</p><div style="margin-top:24px">${LEAD.did.map(([t, w]) => `<div style="display:flex;gap:12px;min-height:50px;align-items:center;border-top:1px solid var(--line)"><span class="grow">${esc(t)}</span><span class="mist num" style="font-size:15px">${w}</span></div>`).join('')}</div></div>
    <div style="display:flex;gap:10px;flex:none">${btn('Regresar', 'leadundo', 'ghost big grow')}${btn('Ver', 'leadsee', 'pri big grow')}</div>`;
  hap('habla'); stagger([...$('#leadbody').firstElementChild.children, $('#leadbody').lastElementChild], 18); setTimeout(() => { if (LEAD.on) orb.state = 'idle'; }, 1600);
}
function leadClose(undo) {
  if (!LEAD.on) return; LEAD.on = false; LEAD.busy = false; if (undo) { regresa(LEAD.undo); LEAD.undo = []; hap('sale'); }
  $('#lead').classList.remove('on'); app.classList.remove('nodock', 'lifted-toast'); pager.inert = false; $('#dock').inert = false; awake(); orb.state = 'idle'; orbGo(pagerSpot); HO.sel = null; refresh(); if (HO.sel) toCard(HO.sel, false);
  if (cur === 2 && HO.now) { HO.from = crests().map(r => r.map(v => v * .55)); HO.to = crests(); HO.t0 = performance.now(); }
}
// ---------------------------------------------------------------- la entrada
let entering = 0;
const sleep = ms => new Promise(r => setTimeout(r, ms));
/** Antes de la película: la esfera quieta, igual al ícono con que arranca Android. */
function quieta() {
  const S = $('#splash'), W = app.clientWidth, H = app.clientHeight; dark = true; S.style.opacity = 1; S.style.visibility = 'visible'; pager.inert = true; $('#dock').inert = true; app.classList.add('orbup');
  Object.assign(orb, { x: W / 2, y: H / 2, s: 104 }); orbGo(() => ({ x: W / 2, y: H / 2, s: 104 }), { up: true, bounce: false });
}
/** Un solo movimiento: el ícono de Android ya es la esfera, crece hasta ser el cielo, se recoge y baja a su lugar. Completa la primera
    vez del día; después, corta. Cada parte arranca antes de que termine la anterior y la esfera nunca se detiene. */
async function enter(to = '') {
  const me = entering = Date.now(), first = prefs.visto !== HOY, S = $('#splash'), W = app.clientWidth, H = app.clientHeight; prefs.visto = HOY; savePrefs(); enter.to = to; dark = true; S.style.opacity = 1; S.style.visibility = 'visible'; pager.inert = true; $('#dock').inert = true;
  if (still() || to === 'hablar') return finishIn(); // la llamaste con el botón: directo a escucharte
  const show = (e, k, ms, d = 0, ease = 'cubic-bezier(.2,.7,.2,1)') => $(e).animate(k, { duration: ms, delay: d, easing: ease, fill: 'both' }), t0 = performance.now(), T = () => (performance.now() - t0) / 1000;
  Object.assign(orb, { x: W / 2, y: H / 2, s: 104 }); app.classList.add('orbup'); hap('abre');
  if (first) {
    orb.full = orb.sky = true; orb.state = 'talk'; orbGo(() => ({ x: W / 2 + 14 * Math.sin(T() * .8), y: H * .84 - 16 * T(), s: Math.max(W * 2.9, 1120) * (1 + .03 * T()) }), { up: true, bounce: false, w: 6.4 });
    show('#jean', [{ opacity: 0, transform: 'translateY(34px) scale(.97)' }, { opacity: 1, transform: 'none' }], 900, 420); await sleep(1850); if (entering !== me) return;
    show('#jean', [{ opacity: 1, transform: 'none' }, { opacity: 0, transform: 'translateY(26px) scale(.86)' }], 520, 0, 'cubic-bezier(.4,0,.6,1)'); orb.sky = false;
  } else orb.state = 'talk';
  orbGo(() => ({ x: W / 2, y: H * .44 - 4 * Math.sin(T() * 1.7), s: (first ? 200 : 170) * (1 + .012 * Math.sin(T() * 2.1)) }), { up: true, bounce: false, w: first ? 7 : 9 });
  show('#assist', [{ opacity: 0, transform: 'translateY(22px)' }, { opacity: 1, transform: 'none' }], 700, first ? 420 : 120); if (first) setTimeout(() => entering === me && hap('habla'), 420);
  await sleep(first ? 1650 : 700); if (entering === me) finishIn();
}
function skipIn() { if (entering && entering !== 1) finishIn(); }
function finishIn() {
  entering = 1; dark = false; const S = $('#splash'), to = enter.to; orb.sky = false; if (to === 'compras') AG.tab = 'com';
  go({ compras: 'agenda', hablar: 'aurora', escribir: 'aurora', coche: 'coche' }[to] || 'hoy', { instant: true }); follow(); pager.inert = false; $('#dock').inert = false; awake(); orb.state = 'idle'; orbGo(pagerSpot, { w: 7.6, bounce: false });
  const end = () => { S.style.visibility = 'hidden'; $$('#jean,#assist').forEach(e => e.getAnimations().forEach(a => a.cancel())); };
  if (still()) end(); else {
    $$('#jean,#assist').forEach(e => { const o = +getComputedStyle(e).opacity; e.getAnimations().forEach(a => a.cancel()); if (o > .02) e.animate([{ opacity: o, transform: 'none' }, { opacity: 0, transform: 'translateY(18px)' }], { duration: 300, easing: 'cubic-bezier(.4,0,.6,1)', fill: 'forwards' }); });
    S.animate([{ opacity: 1 }, { opacity: 0 }], { duration: 560, easing: 'cubic-bezier(.4,0,.3,1)', fill: 'forwards' }).onfinish = e => { end(); e.target.cancel(); };
  }
  anim($('#dock'), [{ transform: 'translateY(100%)' }, { transform: 'none' }], 680, 'cubic-bezier(.2,.8,.2,1)', { delay: 60 });
  if (cur === 2) buildHoy(); else stagger([...agOr().children]); N.tema(D.tema); startAt(to);
}
/** Lo que pidió el atajo o el botón de encendido, ya con la pantalla lista. */
function startAt(to) { if (to === 'hablar') listen(); if (to === 'escribir') setTimeout(() => $('#say').focus(), 420); }
const agOr = () => cur === 3 ? agB() : page().firstElementChild;

// ---------------------------------------------------------------- coche
const CARSAY = { WAITING: 'Diga «Aurora».', LISTENING: 'Lo escucho', THINKING: 'Un momento', SPEAKING: '' };
/** Entra y sale del modo coche según lo que diga el servicio, no según el botón. */
function carShow() {
  const on = D.car.on, st = D.car.st; if (!CO.shown && !on) return;
  if (on !== CO.shown) {
    CO.shown = CO.on = on; hap(on ? 'si' : 'no'); const H = app.clientHeight, W = app.clientWidth; if (on && cur !== 0) go('coche', { instant: true }); if (on) { closeEar(); closeSheet(); if (LEAD.on) leadClose(); } pager.style.overflowX = on ? 'hidden' : ''; app.classList.toggle('nodock', on);
    if (!on) renderCoche(); ['#co-say', '#co-box', '#spot-coche'].forEach(s => { $(s).style.visibility = on ? 'hidden' : ''; }); const o = $('#co-on'); o.hidden = !on;
    if (on) { orbGo(() => ({ x: W / 2, y: Math.min(H * .33, 330), s: Math.min(W * .8, H * .46) }), { up: true }); stagger([...o.children], 26); hideToast(); } else { orb.state = 'idle'; measure(); orbGo(pagerSpot); stagger([$('#co-say'), $('#co-box')]); }
  }
  if (!on) return; orb.state = { LISTENING: 'listen', THINKING: 'think', SPEAKING: 'talk' }[st] || 'idle'; if (st === 'LISTENING') orb.level = .3;
  const e = $('#co-st'), t = st === 'SPEAKING' ? D.car.live || '' : CARSAY[st] || CARSAY.WAITING; if (e.dataset.v !== t) { e.dataset.v = t; e.textContent = t; const big = t.length <= 60; e.style.fontSize = big ? '38px' : '22px'; e.style.lineHeight = big ? '48px' : '31px'; anim(e, [{ opacity: 0 }, { opacity: 1 }], 220); }
}
