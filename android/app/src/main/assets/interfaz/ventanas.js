// 0.32: lo que se ve en cada ventana (menos el calendario, que vive en calendario.js).
const lc = s => s[0].toLowerCase() + s.slice(1);
const btn = (t, a, k = 'ghost', x = '') => `<button type="button" class="b ${k}" data-a="${a}" ${x}>${t}</button>`;
const ck = (id, on, name, what = 'done') => `<button type="button" class="ck" role="checkbox" aria-checked="${!!on}" aria-label="${on ? 'Reabrir' : 'Hecho'}: ${esc(name)}" data-a="${what}:${id}"><span>${icon('check', 18, 2.8)}</span></button>`;
const sw = (id, on, name) => `<button type="button" class="sw" role="switch" aria-checked="${!!on}" aria-label="${name}" data-a="sw:${id}"><i></i></button>`;
const group = (t, n = '', bad) => `<div class="group ${bad ? 'badg' : ''}" data-key="g-${esc(t)}"><h2>${t}</h2><span class="small mist">${n}</span></div>`;

/** Renglón: la casilla lo marca, tocarlo lo abre y mantenerlo lo levanta para llevarlo a la papelera. */
function row({ id, t, right, bad, done, doing, big, rep, sug, what = 'done' }) {
  return `<div class="wrap" data-key="${id}"><div class="row ${big ? 'big' : ''} ${done ? 'on' : ''}">${ck(id, done, t + (doing ? ', en curso' : ''), what).replace('class="ck"', `class="ck ${doing ? 'doing' : ''}"`)}
    <button type="button" class="mid press" data-drag="${id}" data-a="${what === 'cart' ? 'cart' : 'item'}:${id}"><b><span class="strike ${done ? 'on' : ''}">${esc(t)}</span></b></button>
    ${rep ? `<span class="mist" title="${rep}">${icon('rep', 17, 2)}</span>` : ''}${what === 'cart' && !done ? `<button type="button" class="num press qty" data-a="buy:${id}" aria-label="Cantidad y tienda: ${esc(t)}">${right || icon('pen', 18)}</button>` : sug && right ? sugBtn(id, right) : right ? `<span class="num" style="font-size:15px;color:var(${bad ? '--bad' : '--mist'})">${right}</span>` : ''}</div></div>`;
}
/** La fecha la puso Aurora: se ve distinta y tocarla la acepta; para cambiarla se abre la cosa, como siempre. */
const sugBtn = (id, t) => `<button type="button" class="sug press" data-a="sugiere:${id}" aria-label="Aceptar la fecha sugerida: ${t}"><span class="num">${t}</span><small>sugerida ${icon('check', 13, 2.6)}</small></button>`;
const foldbox = (k, t, n, html) => `<div class="${AG.fold[k] ? 'open' : ''}" data-key="f-${k}"><button type="button" class="foldrow press" data-a="foldbox:${k}" aria-expanded="${!!AG.fold[k]}">${t} ${n}<span class="chev">${icon('chev', 20)}</span></button><div class="fold"><div>${html}</div></div></div>`;

// ---------------------------------------------------------------- Hoy
/** Lo que falta ordenar: primero lo atrasado (los recordatorios antes) y luego los pendientes sin fecha, menos los que hoy dejaste para después. */
const loose = () => {
  const L = uno(D.items).filter(i => !i.done), tarde = L.filter(i => i.day && (i.day < HOY || (i.day === HOY && i.time && mins(i.time) < AHORA))).sort((a, b) => (a.k === 'rem' ? 0 : 1) - (b.k === 'rem' ? 0 : 1) || (b.day || '').localeCompare(a.day || ''));
  return [...tarde, ...L.filter(i => i.k === 'task' && !i.day && !pospuesto(i.id)).sort((a, b) => (b.top ? 1 : 0) - (a.top ? 1 : 0) || (a.doing ? 1 : 0) - (b.doing ? 1 : 0))];
};
const todayCards = () => [...uno(D.items).filter(i => !i.done && i.k === 'rem' && i.day && i.day < HOY), ...onDay(HOY).filter(i => !fin(i))];
const HO = { sel: null, now: null, from: null, t0: 0, grow: 1 };
function count() { const t = onDay(HOY), l = uno(D.items).filter(i => !i.done && i.k === 'rem' && i.day < HOY).length; return [t.filter(fin).length, t.length + l]; }
const hello = () => AHORA >= 300 && AHORA < 720 ? 'Buenos días' : AHORA >= 720 && AHORA < 1140 ? 'Buenas tardes' : 'Buenas noches';

$('#p-hoy').innerHTML = `<div class="scroll" id="hoy-s"><div class="in">
  <div class="pad"><div style="display:flex;justify-content:space-between" class="mist"><span style="font-size:15px;line-height:20px" id="hoy-d"></span><span class="num" style="font-size:15px;line-height:20px;display:flex"><span class="count" id="c-done"></span>&nbsp;de&nbsp;<span class="count" id="c-all"></span><span class="sr">hechas</span></span></div>
  <h1 class="serif hello" style="font-size:32px;line-height:40px;letter-spacing:-.01em;margin-top:8px" id="hoy-h"></h1>
  <div id="hoy-say"></div></div>
  <div class="pad" style="padding-top:26px"><svg id="curtain" class="dots" width="100%" height="128" role="img"></svg></div>
  <div class="cards hs" id="cards" style="margin-top:14px"></div>
  <div class="pad" id="tiles" style="padding-top:12px;display:flex;flex-direction:column;gap:10px"></div>
</div></div>`;

/** Aurora sin la PC: lo que se ve es lo último que guardó, y lo que cambies espera su turno. */
const offline = () => !D.hub ? '' : !D.online ? `sin conexión${D.queued ? `, ${D.queued} por enviar` : ''}` : '';
function renderHoy(animate) {
  $('#hoy-d').textContent = [`${cap(DN[dow(HOY)])} ${dnum(HOY)}`, offline()].filter(Boolean).join(' · '); $('#hoy-h').textContent = `${hello()}, señor.`;
  const [a, b] = count(); rollTo($('#c-done'), a); rollTo($('#c-all'), b); $('#c-all').parentElement.style.visibility = b ? '' : 'hidden';
  const next = onDay(HOY).find(i => !fin(i) && i.time && mins(i.time) >= AHORA), n = tanda().length, box = $('#hoy-say');
  if (box.dataset.v !== String(n)) { box.dataset.v = n; box.innerHTML = n ? `<div class="leadbar">${btn(n === 1 ? 'Ordenar una cosa' : `Ordenar ${n} cosas`, 'lead', 'pri')}</div>` : ''; if (animate) anim(box, [{ opacity: 0, transform: 'translateY(6px)' }, { opacity: 1, transform: 'none' }], 260); }
  const list = todayCards(), cards = $('#cards'), keep = cards.scrollLeft;
  if (!list.find(i => i.id === HO.sel)) HO.sel = ((next && list.find(i => i.id === next.id)) || list[0] || {}).id;
  flip(cards, () => {
    cards.innerHTML = list.map(i => {
      const m = i.time && i.day === HOY ? mins(i.time) - AHORA : null, side = m !== null && m >= 0 && m < 60 ? `en ${m} min` : '';
      return `<article class="card" data-key="${i.id}" data-card="${i.id}"><button type="button" data-a="item:${i.id}" aria-label="${esc(i.t)}, ${kindName(i)}" style="display:block;width:100%"><span style="display:flex;align-items:center;justify-content:space-between;height:22px">${mark(i, 19)}<span class="num" style="font-size:15px;font-weight:500;color:var(${isLate(i) ? '--bad' : '--ink'})">${i.suggested ? '<small class="mist" style="font-size:14px;font-weight:400">sugerida</small> ' : ''}${i.day < HOY ? rel(i.day) + ' ' : ''}${i.time ? h12(i.time) : ''}</span></span><span class="cut" style="display:block;font-size:20px;line-height:26px;font-weight:500;margin-top:4px">${esc(i.t)}</span></button>
        <div style="display:flex;align-items:center;justify-content:space-between;gap:8px">${i.k === 'ev' ? `<span class="small mist cut">${esc(i.note || '')}</span>` : btn('Hecho', 'done:' + i.id, 'pri')}${i.step && pasoBtn(i, 'ghost') || (i.suggested ? btn(`Aceptar${i.time ? '' : ' hoy'}`, 'sugiere:' + i.id, 'ghost') : `<span class="small mist" style="flex:none">${side}</span>`)}</div></article>`;
    }).join('') || `<article class="card" data-key="nada" style="width:100%;justify-content:center"><span class="serif" style="font-size:24px;line-height:32px">${!D.hub ? 'Falta conectarme con su PC.' : !D.loaded ? 'Aún no llega su agenda.' : count()[1] ? 'Terminó por hoy, señor.' : 'Día libre, señor.'}</span>${!D.hub ? `<div style="margin-top:14px">${btn('Conectar', 'con:hub', 'pri')}</div>` : ''}</article>`;
    cards.scrollLeft = keep;
  }, animate);
  markCard(); setDay(animate);
  const M = D.msg, last = M.l[M.l.length - 1] || '', who = last.split(': ')[0], says = last.slice(who.length + 2), top = D.items.filter(i => i.top && !i.done).slice(0, 3), left = D.shop.filter(s => !s.done), mini = (t, v, x) => `<span class="small mist">${t}</span><b class="num" style="display:block;font-size:22px;line-height:30px;font-weight:500;white-space:nowrap">${v}</b>`;
  $('#tiles').innerHTML = `${M.n && last ? `<div class="tile" data-key="msg" style="display:flex;align-items:center;gap:12px;padding-right:10px"><button type="button" class="grow press" data-a="inbox" aria-label="Mensajes sin leer: ${M.n}"><span class="small mist cut" style="display:block">${esc(who)}${M.n > 1 ? ` · ${M.n - 1} más` : ''}</span><span class="cut2" style="font-size:17px;font-weight:500">${esc(says)}</span></button><button type="button" class="ib press" data-a="reply" aria-label="Responder a ${esc(who)}" style="color:var(--lilac)">${icon('reply', 25)}</button></div>` : ''}
    ${D.gasto && D.gasto.line ? `<button type="button" class="tile press" data-key="gasto" data-a="money"><span class="small mist num" style="display:flex;justify-content:space-between"><span>Dinero</span><span>${D.money ? esc(D.money.v) : ''}</span></span><span class="num" style="display:block;font-size:17px;line-height:24px;font-weight:500;text-wrap:balance">${esc(D.gasto.line)}</span></button>` : ''}
    <div style="display:flex;gap:10px"><div class="tile grow"><p class="small mist" style="margin-bottom:4px">Mis 3</p>${top.map(i => `<div data-key="top-${i.id}" style="display:flex;align-items:center;gap:12px;min-height:48px">${ck(i.id, false, i.t)}<button type="button" class="grow" data-a="item:${i.id}" style="font-size:15px;line-height:20px;min-height:44px">${esc(i.t)}</button></div>`).join('')}${top.length < 3 ? `<button type="button" class="press" data-a="pick3" aria-label="Elegir otra para hoy" style="display:block;height:44px;color:var(--lilac)">${icon('plus', 24)}</button>` : ''}</div>
    <div style="width:min(130px,34%);display:flex;flex-direction:column;gap:10px;flex:none"><button type="button" class="tile press grow" data-a="goto:com">${mini('Compras', left.length)}</button>${D.gasto && D.gasto.line ? '' : `<button type="button" class="tile press grow" data-a="money">${mini('Dinero', !D.money ? '—' : D.money.v.length > 8 ? `<span style="font-size:17px">${esc(D.money.v)}</span>` : esc(D.money.v))}</button>`}</div></div>`;
}

// la cortina: sube donde hay más que hacer y se acomoda sola cuando el día cambia
const T0 = 7, T1 = 22, CB = 100, SPEC = [[54, 23, 1.15], [34, 17, 1.5], [16, 11, 1.9]];
const cw = () => $('#curtain').clientWidth || app.clientWidth - 40, cx = t => 14 + (t - T0) / (T1 - T0) * (cw() - 20);
function crests() {
  const ts = onDay(HOY).filter(i => i.time).map(i => mins(i.time) / 60), out = [];
  for (let i = 0; i < 3; i++) { const l = []; for (let k = 0; k <= 60; k++) { const t = T0 + k * .25; l.push(SPEC[i][0] + ts.reduce((s, e) => s + Math.exp(-(((t - e) / 1.05) ** 2)), 0) * SPEC[i][1] + 4.5 * Math.sin(t * SPEC[i][2] + i * 2.1)); } out.push(l); }
  const k = Math.min(1, 98 / Math.max(...out[0])); // con el día muy lleno la cortina se aplana antes que pisar el saludo
  return out.map(l => l.map(v => v * k));
}
const crestAt = (t, l) => { const q = clamp((t - T0) * 4, 0, 60), a = Math.floor(q); return CB - lerp(l[a], l[Math.min(60, a + 1)], q - a); };
function buildCurtain() {
  const s = $('#curtain'), n = clamp(AHORA / 60, T0, T1);
  s.innerHTML = `<defs>${['#5ED9B8', '#9B87F5', '#FF8DBE'].map((c, i) => `<linearGradient id="cu${i}" gradientUnits="userSpaceOnUse" x1="0" y1="${CB - [100, 68, 38][i]}" x2="0" y2="${CB}"><stop offset="0" stop-color="${c}" stop-opacity=".82"/><stop offset="1" stop-color="${c}" stop-opacity=".04"/></linearGradient>`).join('')}<clipPath id="cu-a"><rect x="0" y="-60" width="${cx(n)}" height="170"/></clipPath><clipPath id="cu-b"><rect x="${cx(n)}" y="-60" width="900" height="170"/></clipPath></defs>
    ${['a', 'b'].map(q => `<g clip-path="url(#cu-${q})" opacity="${q === 'a' ? 1 : .34}">${[0, 1, 2].map(i => `<path class="cp${i}" fill="url(#cu${i})"/>`).join('')}</g>`).join('')}
    <path d="M0 ${CB}H${cw()}" stroke="var(--line)"/><path d="M${cx(n)} -2V${CB}" stroke="var(--ink)" stroke-width="1.5"/>
    ${[9, 12, 15, 20].filter(t => Math.abs(t - n) > 1).map(t => `<text x="${cx(t)}" y="119" font-size="12.5" text-anchor="middle" fill="var(--mist)">${t}</text>`).join('')}<text x="${cx(n)}" y="119" font-size="12.5" font-weight="500" text-anchor="middle" fill="var(--ink)">${h12(hhmm(AHORA))}</text>
    <g id="cu-dots"></g><circle id="cu-ring" r="11.5" fill="none" stroke="var(--ink)" stroke-width="1.5" style="transition:transform 340ms var(--spring)"/>`;
  HO.now = null; setDay(false);
}
function paintCurtain(l, g = 1) {
  const W = cw();
  for (let i = 0; i < 3; i++) { let d = `M0 ${CB}`; for (let k = 0; k <= 60; k++) d += `L${(k ? k === 60 ? W : cx(T0 + k * .25) : 0).toFixed(1)} ${(CB - l[i][k] * g).toFixed(1)}`; d += `L${W} ${CB}Z`; $$('.cp' + i).forEach(p => p.setAttribute('d', d)); }
}
function setDay(animate) {
  const l = crests(), items = onDay(HOY).filter(i => i.time), old = uno(D.items).find(i => i.k === 'rem' && !i.done && i.day && i.day < HOY), tone = i => ({ task: '--mint', ev: '--peach' })[i.k] || '--lilac';
  const pos = i => `translate(${cx(clamp(mins(i.time) / 60, T0, T1))}px,${crestAt(mins(i.time) / 60, l[0])}px)`;
  const dots = $('#cu-dots'); if (!dots) return;
  const had = new Map($$('g', dots).map(e => [e.dataset.d, e.style.transform]));
  dots.innerHTML = (old ? `<g data-d="${old.id}" class="dot" data-a="card:${old.id}" style="transform:translate(7px,${CB}px)"><circle r="20" fill="transparent"/><circle r="6" fill="var(--bad)" stroke="var(--bg)" stroke-width="2"/><text x="-7" y="19" font-size="12.5" fill="var(--bad)">${old.day === add(HOY, -1) ? 'ayer' : 'antes'}</text></g>` : '')
    + items.map(i => `<g data-d="${i.id}" class="dot" data-a="card:${i.id}" style="transform:${pos(i)};transition:transform 520ms var(--ease)"><circle r="20" fill="transparent"/>${fin(i) ? `<circle r="7.5" fill="var(--bg)" stroke="var(${tone(i)})" stroke-width="1.5"/><path d="M-3.2 .2l2.2 2.300 4.200-4.600" fill="none" stroke="var(${tone(i)})" stroke-width="1.6" stroke-linecap="round"/>` : `<circle r="7.5" fill="var(${tone(i)})" stroke="var(--bg)" stroke-width="1.5"/>`}</g>`).join('');
  $('#curtain').setAttribute('aria-label', `Tu día de 7 a 22 horas. Van ${count().join(' de ')}. Son las ${h12(hhmm(AHORA))}.`);
  if (animate && !still()) $$('g', dots).forEach(e => { const p = had.get(e.dataset.d); if (p && p !== e.style.transform) { const to = e.style.transform; e.animate([{ transform: p }, { transform: to }], { duration: 520, easing: EASE }); } });
  HO.pos = Object.fromEntries(items.map(i => [i.id, pos(i)])); if (old) HO.pos[old.id] = `translate(7px,${CB}px)`;
  if (!HO.now || !animate || still()) { HO.now = l; HO.from = null; paintCurtain(l, HO.grow); } else { HO.from = HO.now; HO.to = l; HO.t0 = performance.now(); }
  ring();
}
function ring() { const r = $('#cu-ring'), p = HO.pos && HO.pos[HO.sel]; if (!r) return; r.style.opacity = p ? 1 : 0; if (p) r.style.transform = p; }
function markCard() { $$('.card', $('#cards')).forEach(c => c.classList.toggle('on', c.dataset.card === HO.sel)); ring(); }
$('#cards').addEventListener('scroll', () => {
  const c = $('#cards'); if (HO.lock) return;
  let best = null, bd = 1e9; $$('.card', c).forEach(e => { const d = Math.abs(e.offsetLeft - 20 - c.scrollLeft); if (d < bd) { bd = d; best = e; } });
  if (c.scrollLeft + c.clientWidth > c.scrollWidth - 4) best = $$('.card', c).pop();
  if (best && best.dataset.card && best.dataset.card !== HO.sel) { HO.sel = best.dataset.card; hap('tac'); markCard(); }
}, { passive: true });
function toCard(id, smooth = true) {
  const e = $(`.card[data-card="${id}"]`); if (!e) return; HO.sel = id; markCard(); HO.lock = true;
  $('#cards').scrollTo({ left: e.offsetLeft - 20, behavior: smooth && !still() ? 'smooth' : 'instant' }); setTimeout(() => { HO.lock = false; }, smooth ? 520 : 30);
}
function buildHoy() {
  if (still()) { HO.grow = 1; paintCurtain(HO.now, 1); return; }
  HO.grow = 0; HO.t1 = performance.now() + 120; paintCurtain(HO.now, 0);
  stagger([...$$('#p-hoy .pad')[0].children, $('#cards'), ...$('#tiles').children], 18);
  $$('#cu-dots g').forEach((g, n) => anim(g.lastElementChild.tagName === 'text' ? g.children[1] : g, [{ opacity: 0 }, { opacity: 1 }], 260, EASE, { delay: 420 + n * 60 }));
}
function curtainFrame(t) {
  if (HO.grow < 1) { const k = clamp((t - HO.t1) / 820); HO.grow = 1 - Math.pow(1 - k, 3) * Math.cos(k * 5.2); if (k >= 1) HO.grow = 1; paintCurtain(HO.now, Math.max(0, HO.grow)); if (k >= 1) HO.grow = 1; }
  else if (HO.from) { const k = clamp((t - HO.t0) / 560), e = 1 - Math.pow(1 - k, 4); HO.now = HO.from.map((r, i) => r.map((v, j) => lerp(v, HO.to[i][j], e))); paintCurtain(HO.now); if (k >= 1) { HO.now = HO.to; HO.from = null; } }
}

// ---------------------------------------------------------------- Aurora
$('#p-aurora').innerHTML = `<div class="in" style="position:absolute;inset:0;display:flex;flex-direction:column;padding:calc(var(--st) + 10px) 20px calc(var(--dock) + 28px)">
  <button type="button" class="ib press" data-a="talks" aria-label="Lo que hemos hablado" style="position:absolute;right:12px;top:calc(var(--st) + 4px);z-index:2">${icon('chat', 24)}</button>
  <div id="spot-aurora" data-max="310" style="flex:1 1 0;min-height:120px"></div>
  <h1 class="serif hello" style="font-size:32px;line-height:41px;letter-spacing:-.01em;text-align:center;padding:10px 8px 28px;text-wrap:balance">¿En qué le ayudo, señor?</h1>
  <div class="asks">${[['talk', 'Mensajes', '¿Qué me escribieron?'], ['today', 'Mi día', '¿Cómo viene mi día?'], ['bell', 'Recordar', '']].map(([i, t, r]) => `<button type="button" class="b" data-a="${r ? 'say:' + esc(r) : 'start:Recuérdame '}">${icon(i, 21)}${t}</button>`).join('')}</div></div>`;

// ---------------------------------------------------------------- Coche
const CO = { on: false, shown: false };
/** Lo que falta para encenderlo (la voz de la palabra, un permiso) se dice y se resuelve aquí mismo. */
function renderCoche() {
  const c = D.car, get = c.need || c.pct >= 0, dl = c.pct >= 0, big = 'style="height:84px;border-radius:26px;font-size:22px"';
  $('#p-coche').innerHTML = `<div class="in" style="position:absolute;inset:0;display:flex;flex-direction:column;padding:calc(var(--st) + 10px) 24px calc(var(--dock) + 20px)">
  <div id="spot-coche" data-max="280" style="flex:1 1 0;min-height:110px"></div>
  <div id="co-say" style="text-align:center;padding:6px 0 28px"><h1 class="serif hello" style="font-size:32px;line-height:41px;letter-spacing:-.01em">Modo coche</h1>${c.err || get ? `<p class="mist" style="margin-top:6px;text-wrap:balance" id="co-why">${esc(c.err || 'Necesita 40 MB para oírte.')}</p>` : ''}</div>
  <div id="co-box">${get ? `<button type="button" class="b pri fillw" id="co-dl" data-a="car:get" style="height:84px;border-radius:26px;font-size:22px;position:relative;overflow:hidden${dl ? ';background:var(--surf2);color:var(--ink)' : ''}" ${dl ? 'disabled' : ''}><i style="position:absolute;inset:0;background:color-mix(in srgb, #5ED9B8 45%, var(--bg));transform:scaleX(${dl ? c.pct / 100 : 0});transform-origin:0 50%;transition:transform 600ms linear"></i><span style="position:relative" class="num">${dl ? c.pct + ' %' : 'Descargar'}</span></button>` : btn('Encender', 'car:on', 'pri fillw', big)}
  <div style="display:flex;align-items:center;justify-content:space-between;padding:12px 4px 0"><span>Resumen al subir</span>${sw('resumen', c.brief, 'Resumen al subir')}</div></div>
  <div id="co-on" hidden style="position:absolute;left:20px;right:20px;top:66%;bottom:calc(40px + var(--sb));display:flex;flex-direction:column;justify-content:space-between;text-align:center"><h1 class="serif" style="font-size:38px;line-height:48px;letter-spacing:-.01em" id="co-st" aria-live="polite">Diga «Aurora».</h1>${btn('Apagar', 'car:off', 'soft fillw', 'style="height:96px;border-radius:26px;font-size:23px"')}</div></div>`;
}

// ---------------------------------------------------------------- Tú y Aurora
$('#p-tu').innerHTML = `<div class="scroll"><div class="in pad" id="tuin"></div></div>`;
const CI = { hub: 'link', notif: 'bell', apps: 'bell', cal: 'cal', mic: 'mic', voz: 'voice', palabra: 'mic', oido: 'mic', encima: 'link', abaco: 'link', eureka: 'link', timbre: 'bell', shizuku: 'link', boton: 'mic' };
/** Lo que Aurora necesita de ti ahora: conexiones a las que les falta algo y que esta persona sí usa. */
const needs = () => D.con.filter(c => c.pide);
function renderTu(animate) {
  const L = needs(), n = L.length, ok = D.con.filter(c => c.s === 'on').length, line = 'display:flex;align-items:center;gap:14px;width:100%;min-height:62px;', top = 'border-top:1px solid var(--line)', ic = i => `<span style="color:var(--lilac)">${icon(i)}</span>`;
  const go = (a, i, t, v = '', first) => `<button type="button" class="press" data-a="${a}" style="${line}${first ? '' : top}">${ic(i)}<span class="grow">${t}</span><span class="mist num">${v}</span><span class="mist">${icon('chev', 20)}</span></button>`;
  flip($('#tuin'), () => {
    $('#tuin').innerHTML = `<h1 style="font-size:28px;line-height:36px;font-weight:500;margin-bottom:14px">Tú y Aurora</h1>
    ${n ? `<div data-key="need" style="margin-bottom:14px;padding:4px 16px;border-radius:22px;background:var(--surf)">${L.map((a, i) => `<div data-key="c-${a.id}" style="display:flex;align-items:center;gap:14px;min-height:64px;${i ? top : ''}"><span style="color:var(--warn)">${icon(CI[a.id] || 'link')}</span><span class="grow">${esc(a.n)}</span>${btn(a.b || 'Revisar', 'need:' + a.id, 'ghost', 'style="padding:0 14px"')}</div>`).join('')}</div>` : ''}
    ${go('cons', 'link', 'Conexiones', D.con.length ? `${ok} de ${D.con.length}` : '', true)}
    ${go('know', 'note', 'Lo que sé de ti', D.know.length || '')}
    ${go('talks', 'chat', 'Lo que hemos hablado')}
    ${go('vips', 'bell', 'Contactos prioritarios')}
    <div style="${line}${top}">${ic('vib')}<button type="button" class="grow press" data-a="haptics" style="height:60px;display:flex;align-items:center;gap:6px">Vibración<span class="mist">${icon('chev', 18)}</span></button>${sw('vib', prefs.vib, 'Vibración')}</div>
    <div style="${line}${top};flex-wrap:wrap;padding:8px 0">${ic('today')}<span class="grow">Apariencia</span>${seg('tema', [['noche', 'Noche'], ['dia', 'Día'], ['auto', 'Auto']], D.tema)}</div>
    <div style="${line}${top};flex-wrap:wrap;padding:8px 0">${ic('text')}<span class="grow">Letra</span>${seg('letra', [['0', 'Normal'], ['1', 'Grande'], ['2', 'Más']], String(D.letra))}</div>
    <p class="small mist" style="text-align:center;padding:26px 0 4px" id="sello">Aurora Assistant ${esc(D.version || '')}<br><b style="font-weight:500">Jean</b> Environment</p>`;
  }, animate);
  const b = $('#badge'); if (b.textContent !== String(n)) { b.textContent = n; b.hidden = !n; anim(b, [{ transform: 'scale(.4)' }, { transform: 'none' }], 320, SPRING); }
}
const seg = (a, L, on) => { const i = Math.max(0, L.findIndex(x => x[0] === on)); return `<div class="seg" style="flex:0 0 206px;height:44px" role="tablist"><i style="transform:translateX(${i * 100}%)"></i>${L.map(([k, t]) => `<button type="button" role="tab" aria-selected="${k === on}" data-a="${a}:${k}">${t}</button>`).join('')}</div>`; };

// ---------------------------------------------------------------- Agenda: cinco vistas de lado y una barra que las acompaña
const AG = window.AG = { tab: 'cal', filter: 'todos', store: 'todas', board: false, fold: {} };
const TABS = [['cal', 'Calendario'], ['rem', 'Recordatorios'], ['pen', 'Pendientes'], ['com', 'Compras'], ['not', 'Notas']];
$('#p-agenda').innerHTML = `<div id="agrail"><div id="agtop"><div class="tabs hs" role="tablist" aria-label="Agenda" style="overscroll-behavior-x:auto">${TABS.map(([k, n]) => `<button type="button" role="tab" class="press" data-a="tab:${k}">${n}</button>`).join('')}<span id="tabline"></span></div></div></div>` + TABS.map(([k, n]) => `<section class="page sub" id="ag-${k}" aria-label="${n}"><div class="scroll" id="ags-${k}"><div class="in" id="agb-${k}"></div></div></section>`).join('');
const agS = () => $('#ags-' + AG.tab), agB = () => $('#agb-' + AG.tab);
function tabMark() {
  const t = $('#agtop .tabs'); $$('[role=tab]', t).forEach(b => { const on = b.dataset.a === 'tab:' + AG.tab; b.setAttribute('aria-selected', on); if (on && t.scrollWidth > t.clientWidth + 2) t.scrollTo({ left: b.offsetLeft - 60, behavior: still() ? 'instant' : 'smooth' }); });
}
function setTab(k) { if (k === AG.tab && cur === 3) { agS().scrollTo({ top: 0, behavior: still() ? 'instant' : 'smooth' }); return; } go('agenda', { sub: SUB.indexOf(k) }); }
/** Dos cosas que parecen la misma (las encuentra el hub): Aurora pregunta, tú eliges. */
const pairs = k => D.pairs.filter(p => p.a.id[0] === k || p.b.id[0] === k).slice(0, 1).map(p => `<button type="button" class="late press" data-key="p-${esc(p.key)}" data-a="pair:${esc(p.key)}" style="width:calc(100% - 40px);padding-right:12px;background:var(--surf)"><span style="color:var(--lilac)">${icon('copy', 18, 2)}</span><span class="grow cut">¿Es lo mismo? ${esc(p.a.t)}</span><span class="mist">${icon('chev', 20)}</span></button>`).join('');
const lateRow = l => row({ id: l.id, t: l.t, sug: l.suggested, right: `${rel(l.day)}${l.time ? ' ' + h12(l.time) : ''}`, bad: true, doing: l.doing });
const none = t => `<p class="serif" data-key="nada" style="font-size:22px;line-height:30px;padding:56px 20px;text-align:center">${t}</p>`;
const VIEW = {
  cal: () => CAL.html(),
  rem() {
    const l = uno(D.items).filter(i => i.k === 'rem').sort(byTime), late = l.filter(isLate), rest = l.filter(i => !isLate(i) && !i.done), done = l.filter(i => i.done), end = add(monday(HOY), 6), tm = add(HOY, 1);
    const g = (t, a, day) => a.length ? group(t) + a.map(i => row({ id: i.id, t: i.t, rep: i.rep, right: (day ? rel(i.day) + ' ' : '') + h12(i.time) })).join('') : '';
    return `${pairs('r')}<div class="pad">${late.length ? `<div class="group badg" data-key="g-late" style="align-items:center;padding:8px 0 0"><h2>Sin marcar</h2>${btn('A mañana', 'latemove', 'text')}</div>${late.map(lateRow).join('')}` : ''}
      ${g('Hoy', rest.filter(i => i.day === HOY))}${g('Mañana', rest.filter(i => i.day === tm))}${g('Esta semana', rest.filter(i => i.day > tm && i.day <= end), true)}${g('Después', rest.filter(i => i.day > end), true)}
      ${done.length ? foldbox('rem', 'Hechos', done.length, done.map(i => row({ id: i.id, t: i.t, done: true, right: h12(i.time) })).join('')) : ''}${l.length ? '' : none('Nada que recordar, señor.')}</div>`;
  },
  pen() {
    const all = D.items.filter(i => i.k === 'task').sort(byTime), un = all.filter(i => !i.done), dn = all.filter(i => i.done), F = { todos: un, hoy: un.filter(i => i.day === HOY), prox: un.filter(i => i.day > HOY), sin: un.filter(i => !i.day) };
    const chips = `<div style="display:flex;align-items:center;padding:8px 10px 0 7px"><div class="chips hs grow">${[['todos', 'Todos'], ['hoy', 'Hoy'], ['prox', 'Próximos'], ['sin', 'Sin fecha']].map(([k, n]) => `<button type="button" class="chip" aria-pressed="${AG.filter === k && !AG.board}" data-a="filter:${k}"><span>${n}</span></button>`).join('')}</div><button type="button" class="ib press" data-a="board" aria-label="${AG.board ? 'Ver como lista' : 'Ver como tablero'}">${icon(AG.board ? 'list' : 'board', 24)}</button></div>`;
    if (AG.board) {
      const col = (k, n, l) => `<section class="bc" data-drop="col:${k}"><h2>${n}<span>${l.length}</span></h2>${l.map(i => `<button type="button" class="bcard press" data-key="${i.id}" data-drag="${i.id}" data-a="item:${i.id}" ${i.done ? 'style="color:var(--done)"' : ''}>${esc(i.t)}</button>`).join('')}</section>`;
      return `${chips}<div class="board">${col('todo', 'Por hacer', un.filter(i => !i.doing))}${col('doing', 'En curso', un.filter(i => i.doing))}${col('done', 'Hecho', dn)}</div>`;
    }
    const r = i => row({ id: i.id, t: i.t, done: i.done, doing: i.doing, sug: i.suggested && !i.done, right: i.done ? '' : i.day === HOY ? h12(i.time || '') || (i.suggested ? 'hoy' : '') : i.day ? rel(i.day) : '' }), list = F[AG.filter];
    if (AG.filter !== 'todos') return `${chips}<div class="pad" style="padding-top:6px">${list.map(r).join('') || none('Nada aquí, señor.')}</div>`;
    const top = list.filter(i => i.top), rest = list.filter(i => !i.top), g = (t, l, f = r, bad) => l.length ? group(t, '', bad) + l.map(f).join('') : '';
    return `${chips}${pairs('t')}<div class="pad">${top.length ? `<div class="inbox" data-key="g-top" style="margin-top:8px;padding:12px 16px 4px;border-radius:20px;background:var(--surf)"><h2 style="font-size:15px;line-height:20px;font-weight:500;color:var(--lilac)">Mis 3</h2>${top.map(r).join('')}</div>` : ''}
      ${g('Atrasado', rest.filter(i => i.day && i.day < HOY), lateRow, true)}${g('Hoy', rest.filter(i => i.day === HOY))}${g('Próximos', rest.filter(i => i.day > HOY))}${g('Sin fecha', rest.filter(i => !i.day))}${dn.length ? foldbox('pen', 'Hechos', dn.length, dn.map(r).join('')) : ''}${all.length ? '' : none('Sin pendientes, señor.')}</div>`;
  },
  com() {
    const all = D.shop, inn = all.filter(s => s.done), stores = [...new Set(all.filter(s => !s.done && s.s).map(s => s.s))].sort(), left = all.filter(s => !s.done && (AG.store === 'todas' || s.s === AG.store)).sort((a, b) => a.o - b.o || a.t.localeCompare(b.t));
    if (AG.store !== 'todas' && !stores.includes(AG.store)) { AG.store = 'todas'; return this.com(); }
    const r = s => row({ id: s.id, t: s.t, right: esc(s.q || ''), done: s.done, big: true, what: 'cart' });
    return !all.length && !D.usual.length ? none('La lista está vacía, señor.') : `<div class="pad"><div style="display:flex;align-items:center;gap:14px;padding-top:10px"><span class="num" style="font-size:17px;font-weight:500">${inn.length} de ${all.length}</span><div class="bar6 grow"><i id="cartbar" style="transform:scaleX(${all.length ? inn.length / all.length : 0})"></i></div><button type="button" class="ib press" data-a="share" aria-label="Compartir la lista" style="margin-right:-10px">${icon('share', 24)}</button></div></div>
      ${stores.length ? `<div class="chips hs" style="padding:2px 7px 4px">${['todas', ...stores].map(k => `<button type="button" class="chip" aria-pressed="${AG.store === k}" data-a="store:${esc(k)}"><span>${esc(cap(k))}</span></button>`).join('')}</div>` : ''}
      <div class="pad">${left.map(r).join('')}
      ${all.length && !all.some(s => !s.done) ? `<div data-key="allin" style="padding:36px 0 14px;text-align:center"><p class="serif" style="font-size:26px;line-height:35px">Ya está todo, señor.</p><div style="display:flex;justify-content:center;margin-top:18px">${btn('Terminar', 'endshop', 'pri big')}</div></div>` : ''}
      ${inn.length ? foldbox('com', 'En el carrito', inn.length, inn.map(r).join('')) : ''}
      ${D.usual.length ? `<div class="bag" style="padding:16px 0 0">${D.usual.map((u, k) => `<button type="button" class="pillx press" data-key="u-${esc(u.t)}" data-a="usual:${k}"><span style="color:var(--lilac)">${icon('plus', 18, 2.2)}</span>${esc(u.t)}</button>`).join('')}</div>` : ''}</div>`;
  },
  not: () => !D.notes.length ? none('Sin notas, señor.') : `${limpiaBtn()}<div class="notes">${[...D.notes].sort((a, b) => (b.pin ? 1 : 0) - (a.pin ? 1 : 0)).map(n => `<button type="button" class="note press ${n.pin ? 'pin' : ''}" data-key="${n.id}" data-drag="${n.id}" data-drop="note:${n.id}" data-a="note:${n.id}"><span class="nt">${esc(n.t)}</span>${n.pin ? `<small style="justify-content:flex-end;margin-top:4px;color:var(--peach)">${icon('pin', 17, 2)}</small>` : ''}</button>`).join('')}</div>`,
};
let cartWas = null;
function renderTab(k, animate) {
  const b = $('#agb-' + k); b.style.minHeight = b.offsetHeight + 'px'; flip(b, () => { b.innerHTML = VIEW[k](); }, animate); b.style.minHeight = '';
  if (k === 'com') { const n = D.shop.filter(s => s.done).length / Math.max(1, D.shop.length); if (animate && cartWas !== null && cartWas !== n) anim($('#cartbar'), [{ transform: `scaleX(${cartWas})` }, { transform: `scaleX(${n})` }], 440); cartWas = n; }
}
const renderAgenda = animate => TABS.forEach(([k]) => renderTab(k, animate && k === AG.tab));
function refresh() { renderHoy(cur === 2); renderAgenda(cur === 3); renderTu(cur === 4); hint(); fichaViva(); }
