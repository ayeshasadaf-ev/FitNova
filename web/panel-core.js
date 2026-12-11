/* FitNova panel framework. Used by brand.html (Brand Admin panel) and company.html (AZITA Nexus console).
   Each panel supplies its pages; this file supplies sign-in, role checks, the shell, routing and small UI helpers. */
'use strict';
const $ = (s, r = document) => r.querySelector(s);
const $$ = (s, r = document) => [...r.querySelectorAll(s)];
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const money = v => 'Rs. ' + Number(v || 0).toLocaleString('en-PK', { maximumFractionDigits: 0 });
const int = v => Number(v || 0).toLocaleString('en-PK');
const dateOf = iso => iso ? new Date(iso.length === 10 ? iso + 'T00:00:00' : iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }) : '';
const ago = iso => {
  if (!iso) return 'never';
  const s = (Date.now() - new Date(iso).getTime()) / 1000;
  if (s < 60) return 'just now'; if (s < 3600) return Math.floor(s / 60) + ' min ago';
  if (s < 86400) return Math.floor(s / 3600) + ' h ago'; if (s < 86400 * 30) return Math.floor(s / 86400) + ' d ago';
  return dateOf(iso);
};
const uptime = sec => { const d = Math.floor(sec / 86400), h = Math.floor(sec % 86400 / 3600), m = Math.floor(sec % 3600 / 60); return (d ? d + 'd ' : '') + (h || d ? h + 'h ' : '') + m + 'm'; };
const pct = (a, b) => b ? Math.round(a * 1000 / b) / 10 : null;

// ------------------------------------------------------------------ session
const KEY = 'fitnova_panel_token', UKEY = 'fitnova_panel_user';
let token = localStorage.getItem(KEY) || '';
let user = null;
try { user = JSON.parse(localStorage.getItem(UKEY) || 'null'); } catch (e) { user = null; }
let onSignedOut = () => {};

async function api(path, opts = {}) {
  const res = await fetch('/api' + path, { ...opts, headers: { 'Content-Type': 'application/json', ...(token ? { Authorization: 'Bearer ' + token } : {}), ...(opts.headers || {}) } });
  let data = {};
  try { data = await res.json(); } catch (e) { /* empty body */ }
  if (res.status === 401 && token && !path.startsWith('/auth/')) { endSession(); onSignedOut(true); throw new Error(data.error || 'Session ended.'); }
  if (!res.ok) { const err = new Error(data.error || 'Something went wrong.'); err.details = data.details; throw err; }
  return data;
}
const post = (path, body) => api(path, { method: 'POST', body: JSON.stringify(body || {}) });
function endSession() { token = ''; user = null; localStorage.removeItem(KEY); localStorage.removeItem(UKEY); }
const errorsHtml = err => esc(err.message) + (err.details && err.details.length ? `<ul>${err.details.map(d => `<li>${esc(d)}</li>`).join('')}</ul>` : '');

// ----------------------------------------------------------------- UI helpers
let toastTimer;
function toast(msg, bad) {
  let t = $('#toast'); if (!t) { t = document.createElement('div'); t.id = 'toast'; t.className = 'toast'; t.setAttribute('role', 'status'); document.body.appendChild(t); }
  t.textContent = msg; t.className = 'toast show' + (bad ? ' err' : '');
  clearTimeout(toastTimer); toastTimer = setTimeout(() => t.classList.remove('show'), 3800);
}
function openModal(html, wide) {
  const m = document.createElement('div'); m.className = 'modal'; m.setAttribute('role', 'dialog'); m.setAttribute('aria-modal', 'true');
  m.innerHTML = `<div class="modal-card${wide ? ' wide' : ''}">${html}</div>`;
  const close = () => { m.remove(); document.removeEventListener('keydown', onKey); };
  const onKey = e => { if (e.key === 'Escape') close(); };
  m.addEventListener('mousedown', e => { if (e.target === m) close(); });
  document.addEventListener('keydown', onKey); document.body.appendChild(m);
  const first = $('input,select,textarea,button', m); if (first) first.focus();
  return { el: m, close };
}
/** A confirmation dialog of our own (published pages and some browsers block window.confirm). */
function ask(title, message, okLabel = 'Confirm', danger = false) {
  return new Promise(res => {
    const m = openModal(`<h2>${esc(title)}</h2><p class="muted" style="margin:0">${message}</p><div class="modal-foot"><button class="btn" data-no>Cancel</button><button class="btn ${danger ? 'danger' : 'primary'}" data-yes>${esc(okLabel)}</button></div>`);
    $('[data-no]', m.el).onclick = () => { m.close(); res(false); };
    $('[data-yes]', m.el).onclick = () => { m.close(); res(true); };
  });
}
/** A form in a dialog. fields: [{name,label,type,value,options,placeholder,help}]. The dialog stays open and shows server errors until `submit(values)` succeeds. */
function formDialog(title, fields, submit, okLabel = 'Save', note = '') {
  const f = fields.map(x => {
    const id = 'ff_' + x.name, v = x.value ?? '';
    let input;
    if (x.type === 'select') input = `<select id="${id}" name="${x.name}">${x.options.map(o => { const [val, lab] = Array.isArray(o) ? o : [o, o]; return `<option value="${esc(val)}"${String(val) === String(v) ? ' selected' : ''}>${esc(lab)}</option>`; }).join('')}</select>`;
    else if (x.type === 'textarea') input = `<textarea id="${id}" name="${x.name}" placeholder="${esc(x.placeholder || '')}">${esc(v)}</textarea>`;
    else input = `<input id="${id}" name="${x.name}" type="${x.type || 'text'}" value="${esc(v)}" placeholder="${esc(x.placeholder || '')}"${x.step ? ` step="${x.step}"` : ''}${x.min != null ? ` min="${x.min}"` : ''}>`;
    return `<label class="f">${esc(x.label)}${input}${x.help ? `<span class="small muted" style="font-weight:400">${esc(x.help)}</span>` : ''}</label>`;
  }).join('');
  const m = openModal(`<h2>${esc(title)}</h2>${note ? `<p class="muted" style="margin:-6px 0 14px">${note}</p>` : ''}<form class="form" novalidate>${f}<p class="msg err" role="alert"></p><div class="modal-foot" style="margin-top:0"><button type="button" class="btn" data-no>Cancel</button><button class="btn primary">${esc(okLabel)}</button></div></form>`);
  $('[data-no]', m.el).onclick = m.close;
  $('form', m.el).onsubmit = async e => {
    e.preventDefault();
    const out = {}; fields.forEach(x => { out[x.name] = $('#ff_' + x.name, m.el).value; });
    const btn = $('.btn.primary', m.el); btn.disabled = true;
    try { await submit(out, m); } catch (err) { $('.msg', m.el).innerHTML = errorsHtml(err); btn.disabled = false; }
  };
  return m;
}
function secretModal(title, intro, label, value) {
  const m = openModal(`<h2>${esc(title)}</h2><p class="muted" style="margin-top:0">${intro}</p><p class="small muted" style="margin:14px 0 4px">${esc(label)}</p><span class="key">${esc(value)}</span><div class="modal-foot"><button class="btn" data-copy>Copy</button><button class="btn primary" data-ok>Done</button></div>`);
  $('[data-copy]', m.el).onclick = async () => { try { await navigator.clipboard.writeText(value); toast('Copied.'); } catch (e) { toast('Select the text and copy it manually.', true); } };
  $('[data-ok]', m.el).onclick = m.close;
}

const STATUS = {
  ACTIVE: ['ok', 'Active'], INACTIVE: ['mute', 'Inactive'], MAINTENANCE: ['warn', 'Maintenance'], SUSPENDED: ['bad', 'Suspended'], ONBOARDING: ['info', 'Onboarding'],
  PENDING: ['warn', 'Pending'], APPROVED: ['info', 'Approved'], REJECTED: ['bad', 'Declined'], COMPLETED: ['ok', 'Completed'],
  OPEN: ['warn', 'Open'], IN_PROGRESS: ['info', 'In progress'], RESOLVED: ['ok', 'Resolved'],
  CONNECTED: ['ok', 'Connected'], NOT_CONNECTED: ['mute', 'Not connected'], ERROR: ['bad', 'Error'],
  EXPIRED: ['bad', 'Expired'], CANCELLED: ['mute', 'Cancelled'], HIGH: ['bad', 'High'], NORMAL: ['mute', 'Normal'], LOW: ['mute', 'Low'],
  SHOPPER: ['mute', 'Shopper'], BRAND_ADMIN: ['info', 'Brand admin'], AZITA_ADMIN: ['ok', 'AZITA admin'], AZITA_TECH: ['warn', 'AZITA tech']
};
const badge = s => { const [c, t] = STATUS[s] || ['mute', s]; return `<span class="badge b-${c}">${esc(t)}</span>`; };
const fitPill = f => `<span class="fit-pill fit-${esc(f)}">${{ TIGHT: 'Too tight', TRUE: 'True to size', LOOSE: 'Too loose' }[f] || esc(f)}</span>`;

function table(cols, rows, empty) {
  if (!rows.length) return empty || '<div class="empty"><b>Nothing here yet</b></div>';
  return `<div class="tbl-wrap"><table class="tbl"><thead><tr>${cols.map(c => `<th class="${c.cls || ''}">${esc(c.h)}</th>`).join('')}</tr></thead><tbody>${rows.map(r => `<tr>${cols.map(c => `<td class="${c.cls || ''}">${c.f(r)}</td>`).join('')}</tr>`).join('')}</tbody></table></div>`;
}
const empty = (t, s) => `<div class="empty"><b>${esc(t)}</b>${s ? esc(s) : ''}</div>`;
const stat = (v, l, d, cls) => `<div class="card stat ${cls || ''}"><div class="v">${v}</div><div class="l">${esc(l)}</div>${d ? `<div class="d">${d}</div>` : ''}</div>`;
const pageHead = (title, sub, actions) => `<div class="page-head"><div><h1>${esc(title)}</h1>${sub ? `<p>${sub}</p>` : ''}</div>${actions ? `<div class="actions">${actions}</div>` : ''}</div>`;
const spinner = '<div class="spin">Loading&hellip;</div>';

/** Segmented tight / true / loose meter. */
function fitMeter(t, ok, l) {
  const n = t + ok + l; if (!n) return '<div class="meter"></div>';
  return `<div class="meter" role="img" aria-label="${t} too tight, ${ok} true to size, ${l} too loose"><i class="m-t" style="width:${t * 100 / n}%"></i><i class="m-ok" style="width:${ok * 100 / n}%"></i><i class="m-l" style="width:${l * 100 / n}%"></i></div>`;
}
const fitLegend = (t, ok, l) => `<div class="legend"><span><i style="background:#c9772e"></i>Too tight ${t}</span><span><i style="background:#2f8a5b"></i>True to size ${ok}</span><span><i style="background:#4f7fb4"></i>Too loose ${l}</span></div>`;

/** Fill the last `days` days so a quiet day shows as zero instead of disappearing. */
function fillDays(rows, days = 30, key = 'n') {
  const map = {}; rows.forEach(r => { map[String(r.day).slice(0, 10)] = Number(r[key]); });
  const out = [], now = new Date(); now.setHours(0, 0, 0, 0);
  for (let i = days - 1; i >= 0; i--) { const d = new Date(now); d.setDate(d.getDate() - i); const k = d.toLocaleDateString('en-CA'); out.push({ label: k.slice(5), value: map[k] || 0 }); }
  return out;
}
function barChart(data, h = 120) {
  const w = 600, max = Math.max(1, ...data.map(d => d.value)), bw = w / data.length;
  return `<svg class="chart" viewBox="0 0 ${w} ${h + 18}" role="img" aria-label="Daily counts">${data.map((d, i) => { const bh = Math.max(d.value ? 3 : 1, d.value / max * h); return `<rect x="${i * bw + 2}" y="${h - bh}" width="${bw - 4}" height="${bh}" rx="2" fill="${d.value ? 'var(--accent)' : 'var(--line)'}"><title>${d.label}: ${d.value}</title></rect>`; }).join('')}<text x="0" y="${h + 14}">${data[0].label}</text><text x="${w}" y="${h + 14}" text-anchor="end">${data[data.length - 1].label}</text><text x="0" y="9">peak ${max}</text></svg>`;
}
function lineChart(points, opts = {}) {      // points: [{label, value|null}]
  const w = 600, h = 150, pad = 26, min = 0, max = opts.max || 100;
  if (!points.length) return empty('No data yet');
  const x = i => pad + (points.length === 1 ? (w - pad * 2) / 2 : i * (w - pad * 2) / (points.length - 1)), y = v => h - 8 - (v - min) / (max - min) * (h - 24);
  const valid = points.map((p, i) => p.value == null ? null : [x(i), y(p.value)]).filter(Boolean);
  const path = valid.map((p, i) => (i ? 'L' : 'M') + p[0].toFixed(1) + ' ' + p[1].toFixed(1)).join(' ');
  const th = opts.threshold != null ? `<line x1="${pad}" x2="${w - pad}" y1="${y(opts.threshold)}" y2="${y(opts.threshold)}" stroke="#c0392b" stroke-dasharray="4 4"/><text x="${w - pad}" y="${y(opts.threshold) - 4}" text-anchor="end" fill="#c0392b" style="fill:#c0392b">alert ${opts.threshold}%</text>` : '';
  return `<svg class="chart" viewBox="0 0 ${w} ${h + 18}" role="img" aria-label="${esc(opts.label || 'Trend')}"><line x1="${pad}" x2="${w - pad}" y1="${y(0)}" y2="${y(0)}" stroke="var(--line)"/><line x1="${pad}" x2="${w - pad}" y1="${y(100)}" y2="${y(100)}" stroke="var(--line)"/><text x="0" y="${y(100) + 3}">100</text><text x="0" y="${y(0) + 3}">0</text>${th}<path d="${path}" fill="none" stroke="var(--accent)" stroke-width="2.5" stroke-linejoin="round"/>${valid.map(p => `<circle cx="${p[0]}" cy="${p[1]}" r="4" fill="var(--surface)" stroke="var(--accent)" stroke-width="2"/>`).join('')}${points.map((p, i) => `<text x="${x(i)}" y="${h + 14}" text-anchor="middle">${esc(p.label)}</text>`).join('')}</svg>`;
}
const bars = (items, fmt = v => v) => { const max = Math.max(1, ...items.map(i => i.value)); return `<div class="bars">${items.map(i => `<div class="bar"><span>${esc(i.label)}</span><div class="track"><i style="width:${i.value / max * 100}%"></i></div><b>${fmt(i.value)}</b></div>`).join('')}</div>`; };

const ICONS = {
  dash: 'M3 13h8V3H3zm0 8h8v-6H3zm10 0h8V11h-8zm0-18v6h8V3z', box: 'M21 8l-9-5-9 5v8l9 5 9-5zM3.3 7.7L12 12.5l8.7-4.8M12 12.5V21', ruler: 'M3 17L17 3l4 4L7 21zm4-2l2 2m1-5l2 2m1-5l2 2', palette: 'M12 3a9 9 0 100 18c1.4 0 2-1 1.6-2.2-.4-1.2.4-2.3 1.7-2.3H17a4 4 0 004-4c0-5-4-9.5-9-9.5z',
  swap: 'M7 7h13l-3-3m3 13H7l3 3', pin: 'M12 22s7-6.5 7-12a7 7 0 10-14 0c0 5.5 7 12 7 12zm0-9a3 3 0 110-6 3 3 0 010 6z', plug: 'M9 2v6m6-6v6M6 8h12v4a6 6 0 01-12 0zm6 10v4', user: 'M12 12a4 4 0 100-8 4 4 0 000 8zm-8 9a8 8 0 0116 0',
  users: 'M9 11a4 4 0 100-8 4 4 0 000 8zm-7 10a7 7 0 0114 0m1-17a4 4 0 010 7.5M22 21a7 7 0 00-4-6.3', gear: 'M12 15a3 3 0 100-6 3 3 0 000 6zm7.4-3l2 1.5-2 3.5-2.4-.8a7 7 0 01-1.6.9L15 19h-4l-.4-2.9a7 7 0 01-1.6-.9l-2.4.8-2-3.5 2-1.5a7 7 0 010-1.8l-2-1.5 2-3.5 2.4.8a7 7 0 011.6-.9L11 3h4l.4 2.9a7 7 0 011.6.9l2.4-.8 2 3.5-2 1.5a7 7 0 010 1.8z',
  shield: 'M12 3l8 3v6c0 5-3.5 8-8 9-4.5-1-8-4-8-9V6zm-3 9l2.2 2.2L15.5 10', building: 'M4 21V4h10v17M14 9h6v12M8 8h2m-2 4h2m-2 4h2M17 13h0m0 4h0M2 21h20', doc: 'M7 3h8l5 5v13H7zm8 0v5h5M10 13h7m-7 4h7',
  chart: 'M4 20V4m0 16h16M8 16v-5m4 5V8m4 8v-3', wrench: 'M14.7 6.3a4 4 0 005 5L21 13l-8 8-9-9 8-8zM7 17l-2 2', cpu: 'M9 3v3m6-3v3M9 18v3m6-3v3M3 9h3m12 0h3M3 15h3m12 0h3M7 6h10v12H7zm3 3h4v6h-4z', server: 'M4 4h16v6H4zm0 10h16v6H4zM8 7h0m0 10h0', ticket: 'M3 9a2 2 0 002-2h14a2 2 0 002 2v1a2 2 0 000 4v1a2 2 0 00-2 2H5a2 2 0 00-2-2v-1a2 2 0 000-4zm10-2v10',
  home: 'M3 11l9-8 9 8v10h-6v-6H9v6H3z', msg: 'M4 5h16v11H9l-5 4z'
};
const icon = k => `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${ICONS[k] || ICONS.dash}"/></svg>`;

// ---------------------------------------------------------------- panel shell
function startPanel(cfg) {
  document.body.classList.add('theme-' + cfg.theme);
  const app = $('#app');
  let page = null;

  onSignedOut = expired => { showLogin(expired ? 'Your session ended. Please sign in again.' : ''); };

  function showLogin(msg, wrongRole) {
    app.innerHTML = `<div class="login">
      <div class="login-art"><div><div class="logo"><i></i>${esc(cfg.brandName)}</div><h1>${cfg.headline}</h1><p>${cfg.intro}</p><ul class="login-points">${cfg.points.map(p => `<li>${esc(p)}</li>`).join('')}</ul></div><p class="small" style="margin:0;color:var(--side-muted)">${cfg.footer}</p></div>
      <div class="login-form"><div class="login-card"><p class="eyebrow">${esc(cfg.panelName)}</p><h2>Sign in</h2><p class="muted" style="margin:0">${esc(cfg.loginHelp)}</p>
        <form id="lf" novalidate><label class="f">Email<input id="le" type="email" autocomplete="username" required></label><label class="f">Password<input id="lp" type="password" autocomplete="current-password" required></label><button class="btn primary" style="justify-content:center;padding:11px">Sign in</button><p class="msg ${wrongRole ? '' : 'err'}" id="lm" role="alert">${msg || ''}</p></form>
        <div><a href="/" class="small" style="display:inline-block;margin-top:8px">&larr; Back to the FitNova shop</a></div></div></div></div>`;
    $('#lf').onsubmit = async e => {
      e.preventDefault(); const lm = $('#lm'); lm.className = 'msg err'; lm.textContent = '';
      try {
        const r = await api('/auth/login', { method: 'POST', body: JSON.stringify({ email: $('#le').value, password: $('#lp').value }) });
        if (!cfg.roles.includes(r.user.role)) {
          try { await api('/auth/logout', { method: 'POST', headers: { Authorization: 'Bearer ' + r.token } }); } catch (x) { /* ignore */ }
          lm.className = 'msg'; lm.innerHTML = r.user.role === 'SHOPPER' ? `This is the ${esc(cfg.panelName)}. Shoppers sign in on the <a href="/">FitNova shop</a>.` : `This account belongs to a different panel. <a href="${r.user.panel}">Open the right one</a>.`;
          return;
        }
        token = r.token; user = r.user; localStorage.setItem(KEY, token); localStorage.setItem(UKEY, JSON.stringify(user));
        location.hash = ''; showShell();
      } catch (err) { lm.textContent = err.message; }
    };
    $('#le').focus();
  }

  const visible = () => cfg.pages.filter(p => !p.roles || p.roles.includes(user.role));

  function showShell() {
    const pages = visible(); let group = '';
    const nav = pages.map(p => { const g = p.group && p.group !== group ? `<div class="nav-group">${esc(group = p.group)}</div>` : ''; return `${g}<a href="#/${p.id}" data-p="${p.id}">${icon(p.icon)}<span>${esc(p.label)}</span><b class="n hidden" data-c="${p.id}"></b></a>`; }).join('');
    const tag = cfg.tag(user);
    app.innerHTML = `<div class="shell"><aside class="side" id="side"><div class="logo"><i></i>${esc(cfg.brandName)}</div><div class="side-tag">${esc(tag[0])}<b>${esc(tag[1])}</b></div><nav class="nav" aria-label="Panel navigation">${nav}</nav><div class="side-foot"><a href="/">&larr; FitNova shop</a></div></aside>
      <div class="main"><header class="top"><button class="menu" id="menu" aria-label="Open menu">Menu</button><strong>${esc(cfg.panelName)}</strong><div class="who"><span class="role-chip">${esc(cfg.roleLabel(user))}</span><span class="nm">${esc(user.fullName)}</span><span class="avatar" aria-hidden="true">${esc(user.fullName.trim()[0] || '?').toUpperCase()}</span><button class="btn sm" id="so">Sign out</button></div></header><main class="page" id="view" tabindex="-1"></main></div></div>`;
    $('#menu').onclick = () => $('#side').classList.toggle('open');
    $('#so').onclick = async () => { try { await post('/auth/logout'); } catch (e) { /* already ended */ } endSession(); showLogin(); };
    $('#side').addEventListener('click', e => { if (e.target.closest('a')) $('#side').classList.remove('open'); });
    route(); refreshCounts();
  }

  window.panelRefreshCounts = () => refreshCounts();
  async function refreshCounts() {
    for (const p of visible()) if (p.count) p.count().then(n => { const b = $(`[data-c="${p.id}"]`); if (b) { b.textContent = n; b.classList.toggle('hidden', !n); } }).catch(() => {});
  }

  async function route() {
    if (!user) return;
    const pages = visible(), id = (location.hash.match(/^#\/([\w-]+)/) || [])[1];
    page = pages.find(p => p.id === id) || pages.find(p => p.id === cfg.home(user)) || pages[0];
    $$('.nav a').forEach(a => a.classList.toggle('on', a.dataset.p === page.id));
    document.title = page.label + ' · ' + cfg.panelName;
    const el = $('#view'); el.innerHTML = spinner;
    const mine = page;
    try { await page.render(el, { user, reload: route, refreshCounts, go: pid => { location.hash = '#/' + pid; } }); }
    catch (err) { if (mine === page && user) el.innerHTML = `<div class="notice bad"><div><b>This page could not load</b>${esc(err.message)}</div><button class="btn sm" id="retry" style="margin-left:auto">Try again</button></div>`, $('#retry').onclick = route; }
    if (mine === page) { window.scrollTo(0, 0); }
  }
  window.addEventListener('hashchange', route);

  (async () => {
    if (token) {
      try {
        const me = await api('/me');
        if (cfg.roles.includes(me.role)) { user = me; localStorage.setItem(UKEY, JSON.stringify(me)); showShell(); return; }
        endSession();
      } catch (e) { endSession(); }
    }
    showLogin();
  })();
}
