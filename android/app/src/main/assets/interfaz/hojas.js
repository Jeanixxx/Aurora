// 0.32: la hoja de abajo y lo que se abre en ella: una cosa, su día y su hora, una nota, una compra, lo que Aurora sabe, las
// conexiones y lo que hemos hablado.
// ---------------------------------------------------------------- hoja de abajo
let sheetBack = null, SHEET = '';
/** name: qué hoja es, para volver a dibujarla cuando cambian sus datos. */
function openSheet(html, { keep, name = '' } = {}) {
  const s = $('#sheet'), was = s.classList.contains('on'), same = was && name && name === SHEET, top = s.scrollTop; SHEET = name;
  if (!was) sheetBack = document.activeElement;
  s.style.transform = ''; s.classList.remove('drag');
  s.innerHTML = `<div class="grab" data-grab></div>${html}`; s.scrollTop = same ? top : 0; if (same) return;
  app.classList.add('veiled'); s.classList.add('on'); pager.inert = true; $('#dock').inert = !keep; $('#lead').inert = true; app.classList.toggle('encima', LEAD.on);
  if (was) anim(s.children[1], [{ opacity: 0, transform: 'translateX(24px)' }, { opacity: 1, transform: 'none' }], 240);
  s.tabIndex = -1; s.focus({ preventScroll: true });
}
function closeSheet(quiet) {
  const s = $('#sheet'); if (!s.classList.contains('on')) return;
  s.classList.remove('on', 'drag'); s.style.transform = ''; SHEET = ''; if (document.activeElement && s.contains(document.activeElement)) document.activeElement.blur(); if (!EAR.on) app.classList.remove('veiled'); $('#lead').inert = false; if (!LEAD.on) { pager.inert = false; $('#dock').inert = false; awake(); }
  if (sheetBack && sheetBack.isConnected && sheetBack.focus) sheetBack.focus({ preventScroll: true });
}

// ---------------------------------------------------------------- una cosa abierta: su día, su hora y qué hacer con ella
const when = i => !i.day ? 'Sin fecha' : `${cap(rel(i.day))}${i.time ? `, ${h12(i.time)}${i.dur ? ' – ' + h12(hhmm(mins(i.time) + i.dur)) : ''}` : ''}`;
let DR = null; // lo que llevas cambiado antes de soltar
function openItem(id, keep) {
  const i = get(id); if (!i) return; if (!keep) { hap('toque'); DR = { id: i.id, day: i.day || null, time: i.time || null }; } DR.was = JSON.stringify(i); DR.d0 = i.day || null; DR.t0 = i.time || null; const rem = i.k === 'rem';
  const head = `<div style="display:flex;gap:12px;align-items:flex-start"><span style="width:26px;height:29px;display:grid;place-items:center">${mark(i, 22)}</span><div class="grow"><h1>${esc(i.t)}</h1>${i.note ? `<p class="mist" style="margin-top:4px;white-space:pre-line">${esc(i.note)}</p>` : ''}</div>${i.rep ? `<span class="mist" style="padding-top:3px" title="${i.rep}">${icon('rep', 22, 2)}</span>` : ''}</div>`;
  if (i.k === 'ev') { openSheet(`<div>${head}<p class="num" style="font-size:18px;margin:14px 0 4px 38px">${when(i)}${i.time ? '' : ', todo el día'}</p><p class="small mist" style="margin:0 0 8px 38px">Del calendario del teléfono</p></div>`, { name: 'item' }); return; }
  // otra vez de algo que se repite: marcarla es marcar la que sigue, así que se dice
  if (i.occ) { openSheet(`<div>${head}<p class="num" style="font-size:18px;margin:14px 0 20px 38px">${when(i)}<span class="mist">, ${lc(i.rep || '')}</span></p>${btn('Abrir la que sigue', 'item:' + i.id.split('@')[0], 'pri big fillw')}</div>`, { name: 'item' }); return; }
  const step = (ic, k, n1, n2) => `<div class="steprow">${icon(ic, 21)}<button type="button" class="ib press" data-a="dr:${k}|-1" aria-label="${n1}">${icon('back', 26, 2.1)}</button><button type="button" class="val num press" id="dr-${k}" data-a="${k === 'day' ? 'pickday' : 'picktime'}:${i.id}"></button><button type="button" class="ib press" data-a="dr:${k}|1" aria-label="${n2}">${icon('chev', 26, 2.1)}</button></div>`, q = (t, a) => `<button type="button" class="b ghost press" data-a="dr:${a}">${t}</button>`;
  openSheet(`<div>${head}
    <div style="height:8px"></div>${step('cal', 'day', 'Un día antes', 'Un día después')}${step('clock', 'time', 'Una hora antes', 'Una hora después')}
    <div class="quick">${q('Hoy', 'set|' + HOY)}${q('Mañana', 'set|' + add(HOY, 1))}${rem ? q('En 10 min', 'soon') : (i.time ? q('Sin hora', 'nohour') : '') + (i.day ? q('Sin fecha', 'none') : '')}</div>
    ${i.step ? `<div style="margin-bottom:8px">${pasoBtn(i, 'soft big fillw')}</div>` : ''}<div style="display:flex;gap:8px" id="dr-go"></div></div>`, { name: 'item' });
  drawDR();
}
/** Lo que está abierto cambió por otro lado (la voz, la PC): la hoja dice lo mismo que las ventanas, sin perder lo que llevas movido. */
function fichaViva() {
  if (SHEET !== 'item' || !DR) return; const i = get(DR.id); if (!i) { closeSheet(); return; } if (JSON.stringify(i) === DR.was) return;
  DR.id = i.id; if (DR.day === DR.d0 && DR.time === DR.t0) { DR.day = i.day || null; DR.time = i.time || null; } openItem(i.id, true);
}
function drawDR(k, n) {
  const i = get(DR.id), put = (e, v, on) => { if (e.dataset.v === v) return; const was = e.dataset.v; e.dataset.v = v; e.innerHTML = `<span>${v}</span>`; if (was !== undefined && on) anim(e.firstChild, [{ opacity: 0, transform: `translateX(${n * 22}px)` }, { opacity: 1, transform: 'none' }], 220); };
  put($('#dr-day'), DR.day ? cap(rel(DR.day)) + (i.suggested && DR.day === i.day ? ' <small>sugerida</small>' : '') : 'Sin fecha', n); put($('#dr-time'), DR.time ? h12(DR.time) : 'Sin hora', n);
  const ch = DR.day !== (i.day || null) || DR.time !== (i.time || null), g = $('#dr-go'); if (g.dataset.v === String(ch)) return; g.dataset.v = ch;
  g.innerHTML = (ch ? btn('Mover', 'mv:' + i.id, 'pri big grow') : (i.suggested && !i.done ? btn('Aceptar', 'sugiere:' + i.id, 'pri big grow') : '') + btn(i.done ? 'Reabrir' : 'Hecho', 'done:' + i.id, i.suggested && !i.done ? 'ghost big grow' : 'pri big grow')) + `<button type="button" class="b ghost sq press" data-a="hist:${i.id}" aria-label="Historial">${icon('hist', 23)}</button><button type="button" class="b ghost sq press" data-a="del:${i.id}" aria-label="Borrar">${icon('bin', 23)}</button>`;
  if (n !== undefined) anim(g.firstChild, [{ transform: 'scale(.95)' }, { transform: 'none' }], 260, SPRING);
}
function stepDR(a) {
  const [k, v] = a.split('|'), i = get(DR.id); let n = 1; hap('tic');
  if (k === 'day') { n = +v; DR.day = add(DR.day || HOY, DR.day ? n : 0); if (i.k === 'rem' && !DR.time) DR.time = '09:00'; }
  else if (k === 'time') { n = +v; DR.time = DR.time ? hhmm(clamp(mins(DR.time) + 60 * n, 0, 1425)) : '09:00'; DR.day = DR.day || HOY; }
  else if (k === 'set') { n = v < (DR.day || HOY) ? -1 : 1; DR.day = v; } else if (k === 'soon') { const m = AHORA + 10; DR.day = m >= 1440 ? add(HOY, 1) : HOY; DR.time = hhmm(m % 1440); DR.sure = true; } else if (k === 'nohour') { DR.time = null; } else { DR.day = DR.time = null; } if (k !== 'soon' && k !== 'day') DR.sure = false;
  drawDR(k, n);
}

// ---------------------------------------------------------------- el paso que Aurora ya dejó listo: escribir, llamar, ir, comprar o agendar
const PASOS = { message: 'send', call: 'phone', navigate: 'map', shop: 'cart', appointment: 'cal' };
/** Con su nombre («Enviar a Rosa»). Lo que esta versión no sabe hacer no se ofrece. */
function pasoBtn(i, k) {
  const s = i.step, p = s && PASOS[s.kind]; if (!p || i.done) return '';
  return `<button type="button" class="b ${k}" style="min-width:0;flex-shrink:1" data-a="paso:${i.id}">${icon(p, 19)}<span class="cut">${esc(s.label || 'Hacerlo')}</span></button>`;
}
function paso(id) {
  const i = get(id), s = i && i.step; if (!s) return; hap('toque');
  if (s.kind === 'message') return pasoMensaje(i); if (s.kind === 'shop') return pasoCompra(i, s); if (s.kind !== 'appointment') return pasoHaz(i, s.text || '');
  DR = { id: i.id, day: i.day || null, time: i.time || null, cadena: true }; pickDay(i.id);
}
/** A quién y qué, completo, y se puede corregir. De aquí se abre su chat con el texto puesto (Paso.kt): enviarlo se toca allá. */
function pasoMensaje(i) {
  openSheet(`<div><h1>Para ${esc(i.step.who)}</h1><label class="sr" for="pasotext">Mensaje para ${esc(i.step.who)}</label><textarea id="pasotext" class="papel" rows="4" style="margin-top:12px">${esc(i.step.text || '')}</textarea><p id="pasono" role="alert"></p><div class="moves">${btn('Cancelar', 'closesheet', 'ghost big grow')}${btn('Abrir el chat', 'pasoenvia:' + i.id, 'pri big grow')}</div></div>`, { name: 'paso' });
  const t = $('#pasotext'), alto = () => { t.style.height = 'auto'; t.style.height = Math.min(t.scrollHeight + 2, app.clientHeight * .42) + 'px'; }; t.addEventListener('input', alto); alto();
}
function pasoEnvia(id) { const i = get(id), t = $('#pasotext').value.trim(); if (!i) return; if (!t) { hap('no'); $('#pasotext').focus(); return; } pasoHaz(i, t); }
/** El teléfono contesta "" si se hizo, o por qué no; solo entonces se dice. */
function pasoHaz(i, text) {
  const { kind, who = '' } = i.step, no = N.paso ? N.paso(JSON.stringify({ kind, who, text })) : 'Falta actualizar la app.', e = $('#pasono');
  if (no) { hap('pide'); if (e) { e.textContent = no; anim(e, [{ opacity: 0, transform: 'translateY(-6px)' }, { opacity: 1, transform: 'none' }], 200); } else toast(no); return; }
  closeSheet(); hap('listo'); toast(kind === 'message' ? 'Falta tocar enviar en el chat' : kind === 'call' ? `Llamando a ${who}` : 'Ahí está el mapa');
}
/** Pasa a la lista de compras y sale de los pendientes; «Deshacer» regresa las dos cosas. */
function pasoCompra(i, s) {
  const t = s.text || i.t, w = plano(t), ya = D.shop.find(x => !x.done && plano(x.t) === w); closeSheet();
  act(ya ? `Ya estaba en la lista: ${ya.t}` : `En la lista: ${t}`, [...(ya ? [] : [C.nuevo('shop', { text: t })]), C.borra(i)], { key: null, late: true });
}

let pickMonth = '';
function pickDay(id, m) {
  const i = get(id); pickMonth = m || (i.day && i.day >= HOY ? i.day : HOY).slice(0, 7);
  const first = pickMonth + '-01', lead = (dow(first) + 6) % 7, n = new Date(Date.UTC(+pickMonth.slice(0, 4), +pickMonth.slice(5), 0)).getUTCDate(), nb = k => { const x = dt(first); x.setUTCMonth(x.getUTCMonth() + k); return iso(x).slice(0, 7); };
  openSheet(`<div><div class="when" style="padding:0"><button type="button" class="ib press" data-a="pickday:${id}|${nb(-1)}" aria-label="Mes anterior">${icon('back', 26, 2)}</button><h1 style="font-size:20px">${cap(MN[mon(first)])}${pickMonth.slice(0, 4) === HOY.slice(0, 4) ? '' : ' ' + pickMonth.slice(0, 4)}</h1><button type="button" class="ib press" data-a="pickday:${id}|${nb(1)}" aria-label="Mes siguiente">${icon('chev', 26, 2)}</button></div>
    <div class="month" style="margin:0 -6px">${DL.map(l => `<span>${l}</span>`).join('')}${'<i></i>'.repeat(lead)}${[...Array(n)].map((_, k) => { const d = `${pickMonth}-${String(k + 1).padStart(2, '0')}`; return `<button type="button" class="md ${d === HOY ? 'hoy' : ''} ${d === ((DR && DR.id === id && DR.day) || i.day) && d !== HOY ? 'sel' : ''}" ${d < HOY ? 'style="color:var(--done)"' : ''} data-a="setday:${id}|${d}" aria-label="${longDay(d)}">${k + 1}<i>${onDay(d).slice(0, 3).map(() => '<u style="background:var(--edge)"></u>').join('')}</i></button>`; }).join('')}</div></div>`);
}
/** Rueda de hora: cada número da un tic, como una perilla. */
function pickTime(id) {
  const i = get(id), now = (DR && DR.id === id && DR.time) || i.time, t = now ? mins(now) : 9 * 60, H = Math.floor(t / 60), M = Math.round(t % 60 / 5) % 12;
  openSheet(`<div><div class="wheel"><div data-wheel="h" tabindex="0" aria-label="Hora">${[...Array(24)].map((_, n) => `<button type="button" tabindex="-1" data-n="${n}">${n}</button>`).join('')}</div><b>:</b><div data-wheel="m" tabindex="0" aria-label="Minutos">${[...Array(12)].map((_, n) => `<button type="button" tabindex="-1" data-n="${n}">${String(n * 5).padStart(2, '0')}</button>`).join('')}</div></div><button type="button" class="b pri big fillw" style="margin-top:14px" data-a="settime:${id}" id="wheelok">Listo</button></div>`);
  const ok = $('#wheelok'), v = { h: H, m: M }, say = () => { ok.dataset.t = hhmm(v.h * 60 + v.m * 5); };
  $$('[data-wheel]').forEach(w => {
    const k = w.dataset.wheel; w.scrollTop = v[k] * 52; let ready = false; setTimeout(() => { ready = true; }, 80);
    const turn = () => { $$('button', w).forEach((b, n) => { const d = Math.min(2, Math.abs(n - w.scrollTop / 52)); b.style.transform = `scale(${1 - d * .16})`; }); };
    turn();
    w.addEventListener('scroll', () => { const n = clamp(Math.round(w.scrollTop / 52), 0, k === 'h' ? 23 : 11); turn(); if (n !== v[k] && ready) { v[k] = n; hap('tic'); say(); } }, { passive: true });
    w.addEventListener('click', e => { const b = e.target.closest('button'); if (b) w.scrollTo({ top: +b.dataset.n * 52, behavior: still() ? 'instant' : 'smooth' }); });
    w.addEventListener('keydown', e => { const d = { ArrowDown: 1, ArrowUp: -1 }[e.key]; if (d) { e.preventDefault(); w.scrollTop = (v[k] + d) * 52; } });
  });
  say();
}
function openNote(id) {
  const n = D.notes.find(x => x.id === id), b = (ic, t, a) => `<button type="button" class="b ghost sq press" data-a="${a}:${id}" aria-label="${t}">${icon(ic, 23)}</button>`; hap('toque');
  openSheet(`<div><label class="sr" for="notetext">Texto de la nota</label><textarea id="notetext" class="papel" rows="4">${esc(n.t)}</textarea><div class="moves">${btn('Guardar', 'savenote:' + id, 'pri big grow')}${b('pin', n.pin ? 'Quitar de arriba' : 'Fijar arriba', 'pinnote')}${b('check', 'Hacerla pendiente', 'noteto')}${b('bin', 'Borrar', 'delnote')}</div></div>`);
}
const wave = h => `<span style="width:36px;height:28px;display:flex;align-items:center;gap:2px;color:var(--mint);flex:none">${h.p.map((v, n) => n % 2 ? `<i style="width:${Math.min(5, v / 14)}px"></i>` : `<i style="width:3px;border-radius:2px;background:currentColor;height:${clamp(5 + v * .7, 6, 28)}px"></i>`).join('')}</span>`;
function hapticsSheet() { openSheet(`<div><h1>Toca y siente</h1><div class="vibs">${Object.entries(HAP).map(([k, h]) => `<button type="button" class="press" data-hap="${k}" aria-label="${h.n}. ${h.w}">${wave(h)}<span>${h.n}</span></button>`).join('')}</div></div>`); }

// ---------------------------------------------------------------- una compra: cuánto, dónde y en qué pasillo
const AISLES = ['Frutas y verduras', 'Carnes y pescados', 'Lácteos y huevo', 'Panadería y tortillería', 'Despensa', 'Bebidas', 'Congelados', 'Limpieza', 'Higiene y farmacia', 'Mascotas', 'Hogar y ferretería', 'Otros'];
const field = (id, label, v = '', type = 'text', x = '') => `<label class="fld"><span class="sr">${label}</span><input id="${id}" type="${type}" placeholder="${label}" value="${esc(v)}" autocomplete="off" enterkeyhint="done" ${x}></label>`;
const choose = (id, L, on) => `<div class="chips hs pickrow" id="${id}">${L.map(([k, t]) => `<button type="button" class="chip" aria-pressed="${k === on}" data-pick="${esc(k)}"><span>${esc(t)}</span></button>`).join('')}</div>`;
const picked = id => { const b = $(`#${id} [aria-pressed="true"]`); return b ? b.dataset.pick : ''; };
function openBuy(id) {
  const s = D.shop.find(x => x.id === real(id)); if (!s) return; hap('toque'); const st = [...new Set(D.shop.map(x => x.s).filter(Boolean))].sort();
  openSheet(`<div><h1>${esc(s.t)}</h1><div style="margin-top:12px">${field('by-q', 'Cantidad: 2 kg, 3…', s.q || '')}</div><div style="margin-top:10px">${field('by-s', 'Tienda', s.s || '')}</div>${st.length ? choose('by-st', st.map(x => [x, x]), s.s || '') : ''}
    ${choose('by-a', AISLES.map(x => [x, x]), s.a || 'Otros')}<div style="display:flex;gap:8px;margin-top:14px">${btn('Guardar', 'buysave:' + s.id, 'pri big grow')}<button type="button" class="b ghost sq press" data-a="hist:${s.id}" aria-label="Historial">${icon('hist', 23)}</button><button type="button" class="b ghost sq press" data-a="del:${s.id}" aria-label="Borrar">${icon('bin', 23)}</button></div></div>`);
  $$('.pickrow').forEach(r => { const on = $('[aria-pressed="true"]', r); if (on) r.scrollLeft = on.offsetLeft - 60; });
}

// ---------------------------------------------------------------- lo que sé de ti, lo que hemos hablado, mensajes
const rowline = (html, i) => `<div style="display:flex;align-items:center;gap:12px;min-height:58px;padding:8px 0;${i ? 'border-top:1px solid var(--line)' : ''}">${html}</div>`;
function knowSheet() {
  const L = D.know.filter(k => !k.off);
  openSheet(`<div><h1>Lo que sé de ti</h1><div style="margin-top:8px">${L.map((k, i) => rowline(`<span class="grow" style="line-height:22px">${esc(k.t)}</span><button type="button" class="ib press" data-a="forget:${k.id}" aria-label="Olvidar: ${esc(k.t)}" style="margin-right:-10px">${icon('x', 22)}</button>`, i)).join('') || '<p class="mist" style="padding:14px 0">Todavía nada.</p>'}</div>${L.length > 1 ? `<div style="margin-top:10px">${btn('Olvidar todo', 'forgetall', 'ghost big fillw')}</div>` : ''}</div>`, { name: 'know' });
}
function inboxSheet() { hap('toque'); openSheet(`<div><h1>${D.msg.n === 1 ? 'Un mensaje' : `${D.msg.n} mensajes`} sin leer</h1><div style="margin:8px 0 14px">${[...D.msg.l].reverse().map((m, i) => { const w = m.split(': ')[0]; return rowline(`<div class="grow"><p class="small mist">${esc(w)}</p><p style="line-height:23px">${esc(m.slice(w.length + 2))}</p></div>`, i); }).join('')}</div>${btn('Que me los lea', 'say:¿Qué me escribieron?', 'pri big fillw')}</div>`); }
let TALK = null;
function talksSheet(l) {
  if (l) TALK = l; else { hap('toque'); TALK = null; N.conversacion(); }
  openSheet(`<div><div style="display:flex;align-items:center"><h1 class="grow">Lo que hemos hablado</h1><button type="button" class="ib press" data-a="talkcopy" aria-label="Copiar todo">${icon('copy', 23)}</button><button type="button" class="ib press" data-a="talkclear" aria-label="Borrar lo guardado" style="margin-right:-10px">${icon('bin', 23)}</button></div><div id="talk-l">${!TALK ? '<p class="mist" style="padding:14px 0">Un momento…</p>' : TALK.map(m => `<p class="tk ${m.m ? 'me' : ''}">${esc(m.x)}</p>`).join('') || '<p class="mist" style="padding:14px 0">Todavía nada.</p>'}</div></div>`, { name: 'talks' });
  if (l) { const s = $('#sheet'); s.scrollTop = s.scrollHeight; }
}

// ---------------------------------------------------------------- conexiones: cada una con lo que le falta y cómo dárselo
let CON = '';
function consSheet(open) {
  if (open !== undefined) CON = open; const S = { on: '--mint', warn: '--warn', off: '--bad', wait: '--mist' };
  const f = x => x.k === 'campo' ? `<div style="margin-top:10px">${field('cf-' + x.id, x.t, x.v || '', x.secreto ? 'password' : x.url ? 'url' : 'text', 'autocapitalize="off" spellcheck="false"')}</div>` : `<div style="margin-top:10px">${btn(esc(x.t), 'cdo:' + x.id, x.pri ? 'pri big fillw' : 'ghost big fillw')}</div>`;
  openSheet(`<div><h1 style="margin-bottom:6px">Conexiones</h1>${D.con.map((c, i) => `<div class="cn ${CON === c.id && c.f ? 'open' : ''}" ${i ? 'style="border-top:1px solid var(--line)"' : ''}><button type="button" class="press" data-a="con:${c.id}" ${c.f ? `aria-expanded="${CON === c.id}"` : ''}><i style="background:var(${S[c.s] || '--mist'})"></i><span class="grow"><b>${esc(c.n)}</b><span class="small mist" style="display:block">${esc(c.d)}</span></span>${c.f ? `<span class="mist chev">${icon('chev', 20)}</span>` : c.a ? `<span class="mist">${icon('chev', 20)}</span>` : ''}</button>${c.f ? `<div class="fold"><div>${c.f.map(f).join('')}<div style="height:14px"></div></div></div>` : ''}</div>`).join('')}</div>`, { name: 'cons' });
}
/** Llegó otro estado mientras la hoja está abierta: se redibuja sin borrar lo que se está escribiendo. */
function consAgain() { const v = {}; $$('#sheet input').forEach(i => { v[i.id] = i.value; }); const a = document.activeElement && document.activeElement.id; consSheet(); Object.entries(v).forEach(([k, x]) => { const e = document.getElementById(k); if (e) e.value = x; }); if (a) { const e = document.getElementById(a); if (e) e.focus(); } }
function vipSheet() {
  openSheet(`<div><h1>Contactos prioritarios</h1><p class="small mist" style="margin-top:4px">Le aviso en voz alta cuando escriben.</p><div style="margin:8px 0 12px">${!D.vips ? `<p class="mist" style="padding:14px 0">${D.vipno || 'Un momento…'}</p>` : D.vips.map((n, i) => rowline(`<span class="grow">${esc(n)}</span><button type="button" class="ib press" data-a="vipno:${esc(n)}" aria-label="Quitar a ${esc(n)}" style="margin-right:-10px">${icon('x', 22)}</button>`, i)).join('') || '<p class="mist" style="padding:14px 0">Nadie todavía.</p>'}</div><div style="display:flex;gap:8px"><div class="grow">${field('vip-n', 'Nombre como sale en WhatsApp')}</div>${btn('Agregar', 'vipadd', 'pri big')}</div></div>`, { name: 'vips' });
}
function appsSheet(l) { openSheet(`<div><h1>¿De qué apps leo?</h1><div style="margin-top:8px">${l.map((a, i) => rowline(`<span class="grow">${esc(a.n)}</span>${sw('app|' + esc(a.p), a.on, a.n)}`, i)).join('') || '<p class="mist" style="padding:14px 0">Aún no llega ninguna notificación.</p>'}</div></div>`, { name: 'apps' }); }
/** Una pregunta corta antes de algo que no se puede deshacer. */
function askSheet(t, yes, a) { hap('pide'); openSheet(`<div><h1>${t}</h1><div style="display:flex;gap:10px;margin-top:20px">${btn('Cancelar', 'closesheet', 'ghost big grow')}${btn(yes, a, 'danger big grow')}</div></div>`); }
function pairSheet(key) {
  const p = D.pairs.find(x => x.key === key); if (!p) return; hap('toque'); const o = (s, w) => `<button type="button" class="try press" style="min-height:60px" data-a="pairkeep:${w}|${esc(key)}">${mark({ k: s.id[0] === 'r' ? 'rem' : 'task' }, 20)}<span class="grow">${esc(s.d || s.t)}</span></button>`;
  openSheet(`<div><h1>¿Con cuál me quedo?</h1><div style="margin:8px 0 14px">${o(p.a, 'a')}${o(p.b, 'b')}</div>${btn('Son distintos', `pairkeep:|${esc(key)}`, 'ghost big fillw')}</div>`);
}
