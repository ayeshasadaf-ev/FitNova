/* FitNova front end. Plain JavaScript, served by the Java server. */
const API = '/api';
const FALLBACK_IMG = '/images/fallback.svg';
let token = localStorage.getItem('fitnova_token') || '';
let currentUser = JSON.parse(localStorage.getItem('fitnova_user') || 'null');
let productCache = [];
let sizeByProduct = {};     // productId -> latest suggested size (shown as a badge)
let lastRec = null;         // latest fit suggestion shown in the Fit Finder
let scanFailures = 0;
const $ = id => document.getElementById(id);
const money = v => 'Rs. ' + Number(v || 0).toLocaleString('en-PK');
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const dateOf = iso => iso ? new Date(iso).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', year: 'numeric' }) : '';
let photoMap = {};          // product-name slug -> real photo in /images/photos (optional)
const PHOTOS_ONLY = true;   // true = show only products that have a real photo in web/images/photos; false = also show the drawings
const slug = n => String(n || '').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-+|-+$/g, '');
const imgTag = (url, alt, cls = '') => `<img class="${cls}" src="${esc(photoMap[slug(alt)] || url || FALLBACK_IMG)}" alt="${esc(alt)}" onerror="this.onerror=null;this.src='${esc(url || FALLBACK_IMG)}'">`;

async function request(path, options = {}) {
  const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) };
  if (token) headers.Authorization = 'Bearer ' + token;
  const response = await fetch(API + path, { ...options, headers });
  const data = await response.json().catch(() => ({}));
  if (!response.ok) {
    if (response.status === 401 && token) signOut(true);
    const err = new Error(data.error || 'Request failed.');
    err.details = data.details || [];
    throw err;
  }
  return data;
}
const post = (path, body) => request(path, { method: 'POST', body: JSON.stringify(body) });
function toast(message) { const el = $('toast'); el.textContent = message; el.classList.add('show'); setTimeout(() => el.classList.remove('show'), 2800); }
function needLogin(msg) { showAuth(); toast(msg); }

// ------------------------------------------------------------------ session

function updateAccount() {
  $('user-label').textContent = currentUser ? currentUser.fullName.split(' ')[0] : 'Guest';
  $('auth-button').textContent = currentUser ? 'Sign out' : 'Sign in';
  $('account-guest').classList.toggle('hidden', !!currentUser);
  $('account-body').classList.toggle('hidden', !currentUser);
}
function signOut(expired) {
  if (token && !expired) request('/auth/logout', { method: 'POST' }).catch(() => {});
  token = ''; currentUser = null; sizeByProduct = {};
  localStorage.removeItem('fitnova_token'); localStorage.removeItem('fitnova_user');
  updateAccount(); afterAuthChange(); location.hash = '#home'; window.scrollTo(0, 0);
  toast(expired ? 'Your session ended. Please sign in again.' : 'You have signed out.');
}
function afterAuthChange() {
  loadSaved(); loadLooks(); loadSizeBadges();
  if (currentUser) loadAccountPane();
  if (!currentUser) syncScanLock();
}
function showAuth() { $('auth-modal').classList.remove('hidden'); setAuthMode(false); }
function closeAuth() { $('auth-modal').classList.add('hidden'); }
function setAuthMode(register) {
  $('auth-title').textContent = register ? 'Create your account' : 'Sign in';
  $('auth-submit').textContent = register ? 'Create account' : 'Sign in';
  $('name-wrap').classList.toggle('hidden', !register); $('auth-name').required = register;
  $('login-tab').classList.toggle('active', !register); $('register-tab').classList.toggle('active', register);
  $('auth-error').textContent = ''; $('auth-form').dataset.mode = register ? 'register' : 'login';
}
$('auth-button').addEventListener('click', () => currentUser ? signOut(false) : showAuth());
$('modal-close').addEventListener('click', closeAuth);
$('login-tab').addEventListener('click', () => setAuthMode(false));
$('register-tab').addEventListener('click', () => setAuthMode(true));
$('auth-form').addEventListener('submit', async e => {
  e.preventDefault();
  const register = e.currentTarget.dataset.mode === 'register';
  const payload = { email: $('auth-email').value, password: $('auth-password').value };
  if (register) payload.fullName = $('auth-name').value;
  try {
    const data = await post(register ? '/auth/register' : '/auth/login', payload);
    if (data.user.role !== 'SHOPPER') {      // brand and AZITA staff work in their own panels
      localStorage.setItem('fitnova_panel_token', data.token); localStorage.setItem('fitnova_panel_user', JSON.stringify(data.user));
      location.href = data.user.panel; return;
    }
    token = data.token; currentUser = data.user;
    localStorage.setItem('fitnova_token', token); localStorage.setItem('fitnova_user', JSON.stringify(currentUser));
    updateAccount(); closeAuth(); afterAuthChange(); location.hash = '#home'; window.scrollTo(0, 0);
    toast(register ? 'Your account is ready.' : 'Welcome back.');
  } catch (err) { $('auth-error').textContent = err.message; }
});

// ----------------------------------------------------------------- products
async function loadProducts() {
  try {
    const q = new URLSearchParams({ search: $('product-search').value || '', category: $('category-filter').value || 'All', audience: $('audience-filter').value || 'All' });
    productCache = await request('/products?' + q);
    if (PHOTOS_ONLY) productCache = productCache.filter(p => photoMap[slug(p.name)]);   // hide products that only have a drawing
    renderProducts(); populateFitProducts();
  } catch (e) { $('product-grid').innerHTML = '<p class="muted">' + esc(e.message) + '</p>'; }
}
function renderProducts() {
  const grid = $('product-grid');
  if (!productCache.length) { grid.innerHTML = '<p class="muted">No products match your search.</p>'; return; }
  grid.innerHTML = productCache.map(p => `<article class="product-card">
    <div class="product-image" onclick="openProduct(${p.id})">${imgTag(p.imageUrl, p.name)}${sizeByProduct[p.id] ? `<span class="badge">YOUR SIZE ${esc(sizeByProduct[p.id])}</span>` : ''}</div>
    <div class="product-info"><span class="category">${esc(p.category)} · ${esc(p.audience)} · ${esc(p.brand)}</span>
    <h3 onclick="openProduct(${p.id})">${esc(p.name)}</h3><p>${esc(p.description || 'A considered piece for your wardrobe.')}</p>
    <span class="product-price">${money(p.price)}</span>
    <div class="product-actions"><button class="mini-btn" onclick="saveProduct(${p.id})">♡ Save</button><button class="mini-btn" onclick="chooseFit(${p.id})">Find my size</button></div></div></article>`).join('');
}
function populateFitProducts() {
  const s = $('fit-product'), old = s.value;
  s.innerHTML = productCache.map(p => `<option value="${p.id}">${esc(p.name)} (${esc(p.brand)})</option>`).join('');
  if (old) s.value = old;
}
function chooseFit(id) { closeProduct(); $('fit-product').value = String(id); showPane('manual-pane'); location.hash = '#fit'; }
async function saveProduct(id) {
  if (!token) return needLogin('Sign in to save products.');
  try { await post('/saved', { productId: id }); toast('Added to your saved pieces.'); loadSaved(); } catch (e) { toast(e.message); }
}
async function removeSaved(id) { try { await request('/saved?productId=' + id, { method: 'DELETE' }); loadSaved(); } catch (e) { toast(e.message); } }
async function loadSaved() {
  if (!token) { $('saved-grid').innerHTML = '<p class="muted">Sign in to view your saved pieces.</p>'; return; }
  try {
    const list = await request('/saved');
    $('saved-grid').innerHTML = list.length ? list.map(p => `<article class="product-card"><div class="product-image" onclick="openProduct(${p.id})">${imgTag(p.imageUrl, p.name)}</div>
      <div class="product-info"><span class="category">${esc(p.category)} · ${esc(p.audience)}</span><h3>${esc(p.name)}</h3><span class="product-price">${money(p.price)}</span>
      <div class="product-actions"><button class="mini-btn" onclick="openProduct(${p.id})">View</button><button class="mini-btn" onclick="removeSaved(${p.id})">Remove</button></div></div></article>`).join('')
      : '<p class="muted">Your saved collection is empty. Explore pieces you love.</p>';
  } catch (e) { $('saved-grid').innerHTML = '<p class="muted">' + esc(e.message) + '</p>'; }
}
async function loadSizeBadges() {
  sizeByProduct = {};
  if (token) { try { (await request('/recommendations')).slice().reverse().forEach(r => { sizeByProduct[r.productId] = r.size; }); } catch (e) {} }
  renderProducts();
}
['input', 'change'].forEach(ev => { $('product-search').addEventListener(ev, debounce(loadProducts, 300)); });
$('category-filter').addEventListener('change', loadProducts);
$('audience-filter').addEventListener('change', loadProducts);

// ------------------------------------------------------------ product modal
function closeProduct() { $('product-modal').classList.add('hidden'); }
$('pm-close').addEventListener('click', closeProduct);
$('product-modal').addEventListener('click', e => { if (e.target.id === 'product-modal') closeProduct(); });
function optionsHtml(p) {
  const col = (p.colours || []).map(c => `<span class="pill" style="display:inline-flex;align-items:center;gap:6px"><i style="width:12px;height:12px;border-radius:50%;background:${/^#[0-9a-f]{6}$/i.test(c.value) ? c.value : '#ccc'};border:1px solid rgba(0,0,0,.2)"></i>${esc(c.name)}</span>`).join(' ');
  const des = (p.designOptions || []).map(d => `<span class="pill" title="${esc(d.value)}">${esc(d.name)}</span>`).join(' ');
  return (col ? `<p class="eyebrow" style="margin:14px 0 6px">COLOURS FROM ${esc(p.brand).toUpperCase()}</p><div>${col}</div>` : '') + (des ? `<p class="eyebrow" style="margin:12px 0 6px">DESIGN OPTIONS</p><div>${des}</div>` : '');
}
async function openProduct(id, panel) {
  try {
    const p = await request('/products/detail?id=' + id);
    const mine = sizeByProduct[id];
    $('pm-body').innerHTML = `<div class="pm"><div>${imgTag(p.imageUrl, p.name)}</div><div>
      <span class="category">${esc(p.category)} · ${esc(p.audience)} · ${esc(p.brand)}</span><h2>${esc(p.name)}</h2><div class="price">${money(p.price)}</div>
      <p class="desc">${esc(p.description || '')}</p>
      <table class="size-table"><thead><tr><th>Size</th><th>Bust/chest</th><th>Waist</th><th>Hips</th></tr></thead><tbody>${p.sizes.map(s => `<tr${s.size === mine ? ' style="background:#eee8df"' : ''}><td><strong>${esc(s.size)}</strong></td><td>${s.bust}</td><td>${s.waist}</td><td>${s.hips}</td></tr>`).join('')}</tbody></table>
      ${optionsHtml(p)}<small class="tiny-note">Size chart v${p.chartVersion}, in cm.${mine ? ` Your last suggestion: <strong>${esc(mine)}</strong>.` : ''}</small>
      <div class="product-actions" style="margin-top:14px"><button class="mini-btn" onclick="saveProduct(${p.id})">♡ Save</button><button class="mini-btn" onclick="chooseFit(${p.id})">Find my size</button><button class="mini-btn" onclick="showPm('order')">Order</button><button class="mini-btn" onclick="showPm('gift')">Send as a gift</button></div>
      <div id="pm-panel"></div></div></div>`;
    window._pm = p;
    $('product-modal').classList.remove('hidden');
    if (panel) showPm(panel, arguments[2]);
  } catch (e) { toast(e.message); }
}
function showPm(kind, giftId) {
  const p = window._pm; if (!token) return needLogin('Sign in to order or send a gift.');
  const sizeOpts = p.sizes.map(s => `<option${(sizeByProduct[p.id] === s.size) ? ' selected' : ''}>${esc(s.size)}</option>`).join('');
  if (kind === 'order') {
    $('pm-panel').innerHTML = `<form id="order-form" class="pm-panel"><div class="two"><label>Size<select id="o-size">${sizeOpts}</select></label><label>Quantity<input id="o-qty" type="number" min="1" max="10" value="1"></label></div>
      <label>Delivery name<input id="o-name" value="${esc(currentUser.fullName)}" required></label><label>Phone<input id="o-phone"></label><label>Address<input id="o-address" required></label><label>City<input id="o-city"></label>
      <label>Payment<select id="o-pay"><option value="COD">Cash on delivery</option><option value="CARD_DEMO">Card (demo, nothing is charged)</option></select></label>
      <button class="btn btn-dark" type="submit">Place demo order ↗</button><p id="o-msg" class="small-message"></p></form>`;
    $('order-form').addEventListener('submit', async e => {
      e.preventDefault();
      try {
        const r = await post('/orders', { productId: p.id, size: $('o-size').value, quantity: +$('o-qty').value, name: $('o-name').value, phone: $('o-phone').value, address: $('o-address').value, city: $('o-city').value, payment: $('o-pay').value, giftId: giftId || 0 });
        $('o-msg').textContent = r.message + ' Total ' + money(r.total) + '.'; loadOrders();
      } catch (err) { $('o-msg').textContent = err.message; }
    });
  } else {
    $('pm-panel').innerHTML = `<form id="gift-form" class="pm-panel"><p class="desc">FitNova sends the recipient a private link (valid for 72 hours). They enter their own measurements and you only receive the resulting size.</p>
      <label>Recipient's name<input id="g-name" required></label><button class="btn btn-dark" type="submit">Create gift link ↗</button><div id="g-out"></div></form>`;
    $('gift-form').addEventListener('submit', async e => {
      e.preventDefault();
      try {
        const g = await post('/gifts', { productId: p.id, recipientName: $('g-name').value });
        const link = location.origin + g.path;
        $('g-out').innerHTML = `<div class="copy-box"><input id="g-link" readonly value="${esc(link)}"><button type="button" class="mini-btn" onclick="copyText('g-link')">Copy</button></div><p class="small-message">Share this link with ${esc($('g-name').value)}. It expires in ${g.hours} hours. Track it under Account → Gifts.</p>`;
        loadGifts();
      } catch (err) { $('g-out').textContent = err.message; }
    });
  }
}
function copyText(id) { const el = $(id); el.select(); (navigator.clipboard ? navigator.clipboard.writeText(el.value) : Promise.resolve(document.execCommand('copy'))).then(() => toast('Link copied.')); }

// ---------------------------------------------------------------- Fit Finder
function showPane(id) {
  ['scan-pane', 'manual-pane'].forEach(p => $(p).classList.toggle('hidden', p !== id));
  $('tab-scan').classList.toggle('active', id === 'scan-pane'); $('tab-manual').classList.toggle('active', id === 'manual-pane');
}
$('tab-scan').addEventListener('click', () => showPane('scan-pane'));
$('tab-manual').addEventListener('click', () => showPane('manual-pane'));

function syncScanLock() { $('scan-photo').disabled = $('scan-photo-side').disabled = !$('photo-consent').checked; }
$('photo-consent').addEventListener('change', async () => {
  syncScanLock();
  if (token) { try { await post('/privacy/consent', { photoConsent: $('photo-consent').checked }); } catch (e) {} }
});

/** Quality check done entirely in the browser. The photo is never sent anywhere. */
function checkPhoto(file) {
  return new Promise((resolve, reject) => {
    const url = URL.createObjectURL(file), img = new Image();
    img.onload = () => {
      try {
        const w = img.naturalWidth, h = img.naturalHeight, ratio = h / w, cw = 120, ch = Math.round(120 * ratio);
        const cv = document.createElement('canvas'); cv.width = cw; cv.height = ch;
        const ctx = cv.getContext('2d'); ctx.drawImage(img, 0, 0, cw, ch);
        const px = ctx.getImageData(0, 0, cw, ch).data; let sum = 0, sq = 0, n = px.length / 4;
        for (let i = 0; i < px.length; i += 4) { const v = .299 * px[i] + .587 * px[i + 1] + .114 * px[i + 2]; sum += v; sq += v * v; }
        const mean = sum / n, std = Math.sqrt(Math.max(0, sq / n - mean * mean));
        const clamp = x => Math.max(0, Math.min(1, x));
        const quality = .3 * clamp((ratio - 1.1) / .6) + .3 * (1 - Math.min(1, Math.abs(mean - 135) / 90)) + .2 * clamp(std / 50) + .2 * clamp(h / 1200);
        const problems = [];
        if (ratio < 1.2) problems.push('Use a portrait photo that shows you from head to feet.');
        if (h < 400) problems.push('The photo is too small. Use a higher-resolution photo.');
        if (mean < 50) problems.push('The photo is too dark. Stand in good light.');
        if (mean > 220) problems.push('The photo is too bright. Avoid strong backlight.');
        if (std < 18) problems.push('The photo looks flat. Use a plain background that contrasts with your clothes.');
        resolve({ quality, problems });
      } catch (e) { reject(e); } finally { URL.revokeObjectURL(url); img.src = ''; }
    };
    img.onerror = () => { URL.revokeObjectURL(url); reject(new Error('That file could not be read as an image.')); };
    img.src = url;
  });
}

$('scan-go').addEventListener('click', async () => {
  const height = +$('scan-height').value, file = $('scan-photo').files[0], st = $('scan-status');
  st.textContent = '';
  if (!height) { st.textContent = 'Enter your height first.'; return; }
  let quality = null, photo = null, poseNote = '';
  const sideFile = $('scan-photo-side').files[0];
  if (file) {
    if (!$('photo-consent').checked) { st.textContent = 'Please tick the consent box to use a photo.'; return; }
    const fail = problems => {
      scanFailures++;
      st.innerHTML = problems.map(esc).join('<br>') + '<br>' + (scanFailures >= 3
        ? 'After three tries, try the <a href="#" class="text-link" id="go-manual">Enter measurements</a> tab instead.' : `Attempt ${scanFailures} of 3. Retake the photo and try again.`);
      const g = $('go-manual'); if (g) g.addEventListener('click', e => { e.preventDefault(); showPane('manual-pane'); });
    };
    try {
      const res = await checkPhoto(file);
      if (res.problems.length) { $('scan-photo').value = ''; $('scan-photo-side').value = ''; fail(res.problems); return; }
      quality = res.quality;
      st.textContent = 'Finding your body points on this device (the first time can take a few seconds)…';
      $('scan-go').disabled = true;
      try {
        const m = await FitPose.measure(file, sideFile || null, { heightCm: height, audience: $('scan-audience').value, build: $('scan-build').value });
        if (m.problems.length) { $('scan-photo').value = ''; $('scan-photo-side').value = ''; fail(m.problems); return; }
        photo = { bustCm: m.bustCm, waistCm: m.waistCm, hipsCm: m.hipsCm, quality: m.quality, usedSide: m.usedSide, flags: m.flags };
        scanFailures = 0;
      } catch (e) {
        poseNote = 'The body-detection model could not run here, so only height, build and photo quality were used.';
      } finally { $('scan-go').disabled = false; }
      $('scan-photo').value = ''; $('scan-photo-side').value = '';   // photos discarded immediately
      st.textContent = '';
    } catch (e) { st.textContent = e.message; $('scan-go').disabled = false; return; }
  }
  try {
    const r = await post('/fit/estimate', { heightCm: height, audience: $('scan-audience').value, build: $('scan-build').value, photoQuality: quality, looseClothes: $('scan-loose').checked, photo });
    $('bust').value = r.bustCm; $('waist').value = r.waistCm; $('hips').value = r.hipsCm;
    const src = r.photoUsed ? `Measured from your photo${r.usedSide ? 's (front and side)' : ''} with an on-device pose model, then blended with your height and build.` : (file ? 'Your photo passed the quality check and was discarded from this page.' : 'Based on height and build only.');
    const detail = r.photoUsed ? `<br><small>From photo: bust ${r.fromPhoto.bustCm}, waist ${r.fromPhoto.waistCm}, hips ${r.fromPhoto.hipsCm} cm. Photo weight ${Math.round(r.photoWeight * 100)}%.</small>` : '';
    const notes = [...(r.notes || []), poseNote].filter(Boolean).map(n => `<br><small>${esc(n)}</small>`).join('');
    $('estimate-banner').innerHTML = `<strong>Estimated measurements</strong> (±${r.marginCm} cm, confidence ${r.confidencePct}%). ${src}${detail}${notes}<br>${esc(r.advice)}<br><small>${esc(r.method)}</small>`;
    $('estimate-banner').classList.remove('hidden'); showPane('manual-pane');
    const aud = $('scan-audience').value; const first = productCache.find(p => p.audience === aud); if (first) $('fit-product').value = String(first.id);
  } catch (e) { st.textContent = e.message; }
});

$('use-profile').addEventListener('click', async () => {
  if (!token) return needLogin('Sign in to use your saved profile.');
  try {
    const p = await request('/profile');
    if (!p.bustCm) { toast('No saved profile yet. Calculate once and tick "Save these measurements".'); return; }
    $('bust').value = p.bustCm; $('waist').value = p.waistCm; $('hips').value = p.hipsCm; $('fit-preference').value = p.fitPreference || 'REGULAR';
    toast('Saved profile loaded.');
  } catch (e) { toast(e.message); }
});

$('fit-form').addEventListener('submit', async e => {
  e.preventDefault();
  if (!token) return needLogin('Please sign in before requesting a fit recommendation.');
  const body = { productId: +$('fit-product').value, bustCm: +$('bust').value, waistCm: +$('waist').value, hipsCm: +$('hips').value, fitPreference: $('fit-preference').value, saveToProfile: $('save-profile').checked, heightCm: +$('scan-height').value || 0 };
  const box = $('fit-result');
  try {
    const r = await post('/fit/recommend', body);
    lastRec = { ...r, productId: body.productId };
    sizeByProduct[body.productId] = r.size; renderProducts(); loadHistory();
    const d = r.diffs, fmt = v => (v > 0 ? '+' : '') + v;
    box.innerHTML = `<span class="eyebrow">YOUR SIZE SUGGESTION</span><strong>${esc(r.size)}${r.altSize ? ` <small style="font-size:14px;color:var(--muted)">or ${esc(r.altSize)}</small>` : ''}</strong>
      <div class="meta"><span>Match ${r.matchPct}%</span><span>Chart v${r.chartVersion}</span>${r.altSize ? `<span>Size range ${esc(r.range)}</span>` : ''}</div>
      <p style="font-size:11px;line-height:1.7">${esc(r.note)}</p>
      <table><thead><tr><th>You vs size ${esc(r.size)}</th><th>Bust</th><th>Waist</th><th>Hips</th></tr></thead><tbody><tr><td>Difference (cm)</td><td>${fmt(d.bust)}</td><td>${fmt(d.waist)}</td><td>${fmt(d.hips)}</td></tr></tbody></table>
      ${r.brandSizes.length > 1 ? `<table><thead><tr><th>Your size by brand</th><th>Size</th><th>Match</th></tr></thead><tbody>${r.brandSizes.map(b => `<tr><td>${esc(b.brand)}</td><td><strong>${esc(b.range)}</strong></td><td>${b.matchPct}%</td></tr>`).join('')}</tbody></table>` : ''}
      <div class="result-actions"><button class="mini-btn" onclick="openProduct(${body.productId},'order')">Order size ${esc(r.size)}</button><button class="mini-btn" onclick="openProduct(${body.productId},'gift')">Send as a gift</button></div>
      <p style="font-size:10px;margin:14px 0 4px;font-weight:700;letter-spacing:.8px">LATER, HOW DID IT FIT?</p><div class="fb"><button class="mini-btn" onclick="sendFit('TIGHT')">Too tight</button><button class="mini-btn" onclick="sendFit('TRUE')">True to size</button><button class="mini-btn" onclick="sendFit('LOOSE')">Too loose</button></div>
      <small>${esc(r.method)}</small>`;
    box.classList.remove('hidden');
  } catch (err) { box.textContent = err.message; box.classList.remove('hidden'); }
});
async function sendFit(result) {
  if (!lastRec) return;
  try { await post('/feedback', { productId: lastRec.productId, recommendationId: lastRec.recommendationId, fitResult: result }); toast('Thanks! Your feedback helps improve size suggestions.'); loadHistory(); }
  catch (e) { toast(e.message); }
}

// ------------------------------------------------------------- Color Studio
const colors = { Olive: '#7c8061', Mustard: '#c39a36', Terracotta: '#b86f52', Cream: '#e9ddc8', 'Warm brown': '#79543d', Coral: '#d77b69', Navy: '#283d5b', Lavender: '#aaa0c8', Emerald: '#39745c', Berry: '#87475c', 'Icy blue': '#b8d0dc', Rose: '#c58c98', Teal: '#3e7778', 'Dusty rose': '#b77d82', 'Soft white': '#eeeae2', Sage: '#9aa68b', Mauve: '#9b7f91', Charcoal: '#44464a' };
$('color-form').addEventListener('submit', async e => {
  e.preventDefault();
  try {
    const r = await post('/color/advice', { undertone: $('undertone').value });
    $('palette-swatches').innerHTML = r.palette.map(c => `<div class="swatch" style="background:${colors[c] || '#aaa'}"><span>${esc(c)}</span></div>`).join('');
    $('palette-caption').textContent = r.palette.join(' · '); toast('Your color palette is ready.');
  } catch (err) { toast(err.message); }
});
$('quiz-go').addEventListener('click', () => {
  const votes = {}; document.querySelectorAll('.q').forEach(s => { votes[s.value] = (votes[s.value] || 0) + 1; });
  const top = Object.entries(votes).sort((a, b) => b[1] - a[1]);
  $('undertone').value = (top.length > 1 && top[0][1] === top[1][1]) ? 'neutral' : top[0][0];
  $('color-form').requestSubmit();
});

// ------------------------------------------------------------- Style Studio
const colorMap = { Ivory: '#e9dfcf', Black: '#292a2b', Olive: '#758064', Blush: '#d4a7a3', Blue: '#7c9ab0', Terracotta: '#b86f52', Denim: '#52616c', Beige: '#c7b59d', White: '#eeeae2', Charcoal: '#44464a', Camel: '#b58f62', Navy: '#283d5b', 'Dusty rose': '#b77d82' };
const SKINS = ['#f3d9c3', '#e2b48f', '#c98d63', '#9a6542', '#6b4430'];
let skin = SKINS[1];
function figureHtml(mood, fig, top, bottom, layer, skinColor, cls = 'look-figure') {
  const svg = (window.FIGURES || {})[mood + '|' + fig] || '';
  return `<div class="${cls}" style="--top:${colorMap[top] || '#ddd'};--bottom:${colorMap[bottom] || '#aaa'};--outer:${colorMap[layer] || '#75836b'};--skin:${skinColor || SKINS[1]}">${svg}</div>`;
}
function updateLook() {
  const el = $('look-figure'), svg = (window.FIGURES || {})[$('style-name').value + '|' + $('look-figure-type').value] || '';
  el.innerHTML = svg;
  el.style.setProperty('--top', colorMap[$('top-color').value] || '#ddd'); el.style.setProperty('--bottom', colorMap[$('bottom-color').value] || '#aaa');
  el.style.setProperty('--outer', colorMap[$('layer-color').value] || '#75836b'); el.style.setProperty('--skin', skin);
}
$('skins').innerHTML = SKINS.map((c, i) => `<button type="button" style="background:${c}" class="${i === 1 ? 'on' : ''}" data-skin="${c}" aria-label="Skin tone ${i + 1}"></button>`).join('');
$('skins').addEventListener('click', e => { const b = e.target.closest('button'); if (!b) return; skin = b.dataset.skin; document.querySelectorAll('#skins button').forEach(x => x.classList.toggle('on', x === b)); updateLook(); });
['top-color', 'bottom-color', 'layer-color', 'style-name', 'look-figure-type'].forEach(id => $(id).addEventListener('change', updateLook));
$('design-form').addEventListener('submit', async e => {
  e.preventDefault();
  if (!token) return needLogin('Sign in to save your style board.');
  try {
    await post('/designs', { designName: $('design-name').value, topColor: $('top-color').value, bottomColor: $('bottom-color').value, layerColor: $('layer-color').value, figure: $('look-figure-type').value, styleName: $('style-name').value, notes: $('design-notes').value });
    $('design-message').textContent = 'Your look has been saved.'; toast('Style board saved.'); loadLooks();
  } catch (err) { $('design-message').textContent = err.message; }
});
let looks = [];
async function loadLooks() {
  if (!token) { $('looks-wrap').classList.add('hidden'); return; }
  try { looks = await request('/designs'); } catch (e) { return; }
  $('looks-wrap').classList.toggle('hidden', !looks.length);
  $('looks-grid').innerHTML = looks.map(l => `<div class="look-item">${figureHtml(l.styleName, l.figure || 'f', l.topColor, l.bottomColor, l.layerColor, SKINS[1])}<h4>${esc(l.designName)}</h4><small>${esc(l.styleName)} · ${esc(l.topColor)} + ${esc(l.bottomColor)}</small><div class="product-actions"><button class="mini-btn" onclick="loadLook(${l.id})">Open</button><button class="mini-btn" onclick="deleteLook(${l.id})">Delete</button></div></div>`).join('');
}
function loadLook(id) {
  const l = looks.find(x => x.id === id); if (!l) return;
  $('design-name').value = l.designName; $('style-name').value = l.styleName; $('top-color').value = l.topColor; $('bottom-color').value = l.bottomColor;
  if (l.layerColor) $('layer-color').value = l.layerColor; $('look-figure-type').value = l.figure || 'f'; $('design-notes').value = l.notes || ''; updateLook(); location.hash = '#style';
}
async function deleteLook(id) { try { await request('/designs?id=' + id, { method: 'DELETE' }); loadLooks(); } catch (e) { toast(e.message); } }

// -------------------------------------------------------------- Account area
function accTabs(root, attr) {
  document.querySelectorAll(`${root} .tab`).forEach(t => t.addEventListener('click', () => {
    document.querySelectorAll(`${root} .tab`).forEach(x => x.classList.toggle('active', x === t));
    document.querySelectorAll('.acc-pane').forEach(p => p.classList.toggle('hidden', p.id !== t.dataset[attr]));
    if (attr === 'acc') loadAccountPane();      // always show fresh numbers
  }));
}
accTabs('#account-body', 'acc');

function loadAccountPane() { loadProfile(); loadHistory(); loadOrders(); loadGifts(); loadPrivacy(); }
async function loadProfile() {
  try {
    const p = await request('/profile');
    $('p-height').value = p.heightCm ?? ''; $('p-bust').value = p.bustCm ?? ''; $('p-waist').value = p.waistCm ?? ''; $('p-hips').value = p.hipsCm ?? '';
    $('p-audience').value = p.audience || 'Women'; $('p-build').value = p.build || 'average'; $('p-pref').value = p.fitPreference || 'REGULAR';
  } catch (e) {}
}
$('profile-form').addEventListener('submit', async e => {
  e.preventDefault();
  try {
    await post('/profile', { heightCm: +$('p-height').value, bustCm: +$('p-bust').value, waistCm: +$('p-waist').value, hipsCm: +$('p-hips').value, audience: $('p-audience').value, build: $('p-build').value, fitPreference: $('p-pref').value });
    $('profile-msg').textContent = 'Profile saved. Use it from the Fit Finder with "Use my saved profile".';
  } catch (err) { $('profile-msg').textContent = err.message; }
});
const fitLabel = { TIGHT: 'Too tight', TRUE: 'True to size', LOOSE: 'Too loose' };
async function loadHistory() {
  if (!token) return;
  try {
    const h = await request('/recommendations');
    $('acc-history').innerHTML = h.length ? `<div class="list">${h.map(r => `<div class="item"><div class="item-left">${imgTag(r.imageUrl, r.product, 'thumb')}<div><div class="t">${esc(r.product)}</div><small>${esc(r.brand)} · ${dateOf(r.createdAt)} · match ${r.matchPct ?? '–'}% · chart v${r.chartVersion}</small></div></div>
      <div><span class="pill">SIZE ${esc(r.size)}${r.altSize ? ' / ' + esc(r.altSize) : ''}</span> ${r.fitResult ? `<span class="pill">${fitLabel[r.fitResult]}</span>` : ''}</div></div>`).join('')}</div>` : '<p class="muted">No fit suggestions yet. Try the Fit Finder.</p>';
  } catch (e) {}
}
const exLabel = { PENDING: 'Exchange requested', APPROVED: 'Exchange approved: send it back', REJECTED: 'Exchange declined', COMPLETED: 'Exchanged' };
async function loadOrders() {
  if (!token) return;
  try {
    const o = await request('/orders');
    $('acc-orders').innerHTML = o.length ? `<div class="list">${o.map(r => `<div class="item" style="flex-wrap:wrap"><div class="item-left">${imgTag(r.imageUrl, r.product, 'thumb')}<div><div class="t">${esc(r.product)}</div><small>#${r.id} &middot; ${dateOf(r.createdAt)} &middot; size ${esc(r.size)} &middot; ${r.quantity} &middot; to ${esc(r.shipTo)} ${r.isGift ? '&middot; gift' : ''}</small>${r.exchangeStatus ? `<small style="display:block;margin-top:4px"><strong>${exLabel[r.exchangeStatus]}</strong>${r.exchangeStatus !== 'COMPLETED' ? ' (to ' + esc(r.exchangeSize) + ')' : ''}${r.exchangeNote ? ' &mdash; ' + esc(r.exchangeNote) : ''}</small>` : ''}</div></div><div><strong>${money(r.total)}</strong> <span class="pill">${esc(r.status)}</span>${(!r.exchangeStatus || ['REJECTED', 'COMPLETED'].includes(r.exchangeStatus)) ? ` <button class="mini-btn" onclick="requestExchange(${r.id},${r.productId},'${esc(r.size)}')">Exchange</button>` : ''}</div></div>`).join('')}</div>` : '<p class="muted">No orders yet. Orders here are a demo and no payment is taken.</p>';
  } catch (e) {}
}
async function requestExchange(orderId, pid, current) {
  try {
    const p = await request('/products/detail?id=' + pid);
    const others = p.sizes.map(s => s.size).filter(x => x !== current);
    const size = prompt('Exchange size ' + current + ' for which size? Options: ' + others.join(', '));
    if (!size) return;
    const reason = prompt('Why do you want to exchange it? (for example: too tight at the hips)');
    if (!reason) return;
    const r = await post('/exchanges', { orderId, size: size.trim(), reason: reason.trim() });
    toast(r.message); loadOrders();
  } catch (e) { toast(e.message); }
}
const giftLabel = { PENDING: 'Waiting for recipient', SIZE_SHARED: 'Size shared', MANUAL: 'Size chosen by you', EXPIRED: 'Link expired' };
async function loadGifts() {
  if (!token) return;
  try {
    const g = await request('/gifts');
    $('acc-gifts').innerHTML = g.length ? `<div class="list">${g.map(r => `<div class="item"><div class="item-left">${imgTag(r.imageUrl, r.product, 'thumb')}<div><div class="t">${esc(r.product)} for ${esc(r.recipient)}</div><small>${giftLabel[r.status] || r.status}${r.size ? ' · size ' + esc(r.size) : ''} · link until ${dateOf(r.expiresAt)}</small></div></div>
      <div class="row" style="margin:0">${r.status === 'PENDING' ? `<button class="mini-btn" onclick="copyGift('${esc(r.token)}')">Copy link</button><button class="mini-btn" onclick="manualGift(${r.id},${r.productId})">Choose size myself</button>` : ''}
      ${(r.status === 'SIZE_SHARED' || r.status === 'MANUAL') ? `<button class="mini-btn" onclick="orderGift(${r.id},${r.productId},'${esc(r.size)}')">Order size ${esc(r.size)}</button>` : ''}${r.status === 'EXPIRED' ? `<button class="mini-btn" onclick="openProduct(${r.productId},'gift')">New link</button>` : ''}</div></div>`).join('')}</div>` : '<p class="muted">No gifts yet. Open any product and choose "Send as a gift".</p>';
  } catch (e) {}
}
function copyGift(t) { const tmp = document.createElement('input'); tmp.value = location.origin + '/gift.html?t=' + t; document.body.appendChild(tmp); tmp.select(); (navigator.clipboard ? navigator.clipboard.writeText(tmp.value) : Promise.resolve(document.execCommand('copy'))).then(() => toast('Gift link copied.')); tmp.remove(); }
async function manualGift(id, pid) {
  const p = await request('/products/detail?id=' + pid);
  const size = prompt('Which size should be gifted? Options: ' + p.sizes.map(s => s.size).join(', '));
  if (!size) return;
  try { await post('/gifts/manual', { giftId: id, size: size.trim() }); toast('Size saved.'); loadGifts(); } catch (e) { toast(e.message); }
}
async function orderGift(id, pid, size) { await openProduct(pid); sizeByProduct[pid] = size; showPm('order', id); }
async function loadPrivacy() {
  if (!token) return;
  try {
    const p = await request('/privacy');
    $('privacy-consent').checked = p.photoConsent; $('photo-consent').checked = p.photoConsent; syncScanLock();
    $('privacy-summary').textContent = `We hold: ${p.hasProfile ? 'a saved fit profile, ' : ''}${p.recommendations} fit suggestions, ${p.designs} saved looks and ${p.saved} saved pieces.${p.consentedAt ? ' Photo consent given on ' + dateOf(p.consentedAt) + '.' : ''}`;
  } catch (e) {}
}
$('privacy-consent').addEventListener('change', async () => {
  try { await post('/privacy/consent', { photoConsent: $('privacy-consent').checked }); $('photo-consent').checked = $('privacy-consent').checked; syncScanLock(); loadPrivacy(); toast('Privacy choice saved.'); } catch (e) { toast(e.message); }
});
$('delete-fit').addEventListener('click', async () => {
  if (!confirm('Delete your fit profile, fit history, feedback, saved looks and saved pieces? This cannot be undone.')) return;
  try { const r = await post('/privacy/delete-data', { scope: 'fit', confirm: true }); toast(r.message); sizeByProduct = {}; renderProducts(); loadAccountPane(); loadSaved(); loadLooks(); } catch (e) { toast(e.message); }
});
$('delete-account').addEventListener('click', async () => {
  if (!confirm('Delete your whole account, including orders and gifts? This cannot be undone.')) return;
  try { const r = await post('/privacy/delete-data', { scope: 'account', confirm: true }); token = ''; currentUser = null; localStorage.removeItem('fitnova_token'); localStorage.removeItem('fitnova_user'); updateAccount(); afterAuthChange(); toast(r.message); } catch (e) { toast(e.message); }
});

// ------------------------------------------------------------------- startup
function debounce(fn, wait) { let t; return (...a) => { clearTimeout(t); t = setTimeout(() => fn(...a), wait); }; }
$('menu-toggle').addEventListener('click', () => $('nav').classList.toggle('open'));
document.querySelectorAll('#nav a').forEach(a => a.addEventListener('click', () => $('nav').classList.remove('open')));
$('auth-modal').addEventListener('click', e => { if (e.target.id === 'auth-modal') closeAuth(); });

async function boot() {
  updateLook(); syncScanLock(); updateAccount();
  if (token) {
    try { currentUser = await request('/me');
      if (currentUser.role !== 'SHOPPER') { localStorage.setItem('fitnova_panel_token', token); localStorage.setItem('fitnova_panel_user', JSON.stringify(currentUser)); token = ''; currentUser = null; localStorage.removeItem('fitnova_token'); localStorage.removeItem('fitnova_user'); }
      else localStorage.setItem('fitnova_user', JSON.stringify(currentUser));
      updateAccount(); }
    catch (e) { /* request() already signed us out on a 401 */ }
  }
  try { photoMap = await request('/photos'); } catch (e) { photoMap = {}; }
  await loadProducts();
  afterAuthChange();
}
boot();
