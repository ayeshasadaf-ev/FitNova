/* FitNova Brand Admin panel. One page per use case in "FitNova - Brand Admin Panel":
   View Analytics Reports (+ View Customer Fit Feedback), Manage Colours & Design Options, Manage Products,
   Upload Brand Size Charts (+ Validate Size Chart Data), Manage Exchange Requests, Manage Booth Locations,
   and the FitNova integration that the AZITA tech team sets up. "Login to Admin Panel" is the sign-in screen. */
'use strict';

const CATS = ['Tops', 'Bottoms', 'Dresses', 'Outerwear'];
const prodThumb = p => `<img class="pimg" src="${esc(p.imageUrl || '/images/fallback.svg')}" alt="" onerror="this.src='/images/fallback.svg'">`;
const pendingExchanges = () => api('/brand/exchanges?status=PENDING').then(r => r.items.length);

// ---------------------------------------------------------------- analytics
async function pageOverview(el) {
  const d = await api('/brand/overview'), fb = d.fitFeedback, n = fb.TIGHT + fb.TRUE + fb.LOOSE, trueRate = pct(fb.TRUE, n);
  const notes = [];
  if (d.brand.status !== 'ACTIVE') notes.push(`<div class="notice warn"><div><b>${esc(d.brand.name)} is ${esc(d.brand.status.toLowerCase())}</b>Your products are hidden from shoppers until AZITA activates the brand.</div></div>`);
  if (d.exchangesPending) notes.push(`<div class="notice info"><div><b>${d.exchangesPending} exchange request${d.exchangesPending > 1 ? 's' : ''} waiting</b>Shoppers are waiting for a decision.</div><a class="btn sm" href="#/exchanges" style="margin-left:auto">Review</a></div>`);
  if (!d.integration || d.integration.status !== 'CONNECTED') notes.push(`<div class="notice info"><div><b>FitNova is not connected to your website or app yet</b>The AZITA tech team sets this up. Your API details are on the Integration page.</div><a class="btn sm" href="#/integration" style="margin-left:auto">View</a></div>`);
  el.innerHTML = pageHead('Analytics', `How shoppers are using FitNova with ${esc(d.brand.name)}.`, '<a class="btn" href="#/feedback">Customer fit feedback</a>') + notes.join('') + `
  <div class="grid g4" style="margin-bottom:16px">
    ${stat(int(d.productsLive), 'Live products', `${d.productsTotal} in your catalogue`)}
    ${stat(int(d.fitSuggestions), 'Fit suggestions', `${int(d.shoppers)} shopper${d.shoppers === 1 ? '' : 's'}`)}
    ${stat(int(d.orders), 'Orders', d.orders ? `${pct(d.exchangesTotal, d.orders)}% exchanged` : 'No orders yet')}
    ${stat(money(d.revenue), 'Revenue', d.avgMatchPct != null ? `Average size match ${d.avgMatchPct}%` : 'Demo orders, no payment taken')}
  </div>
  <div class="grid g-side" style="margin-bottom:16px">
    <div class="card"><h3>Fit suggestions, last 30 days</h3><p class="sub">Every time a shopper asks FitNova for a size in one of your products.</p>${d.trend.length ? barChart(fillDays(d.trend)) : empty('No fit suggestions yet', 'They appear here as soon as shoppers use the Fit Finder.')}</div>
    <div class="card"><h3>How the sizes fit</h3><p class="sub">Shopper feedback after receiving a suggestion.</p>
      ${n ? `<div class="bigpct">${trueRate}%</div><p class="muted" style="margin:2px 0 14px">said the size was true to fit (${n} response${n > 1 ? 's' : ''})</p>${fitMeter(fb.TIGHT, fb.TRUE, fb.LOOSE)}${fitLegend(fb.TIGHT, fb.TRUE, fb.LOOSE)}` : empty('No feedback yet', 'Shoppers rate the fit from their Account page.')}</div>
  </div>
  <div class="grid g-side">
    <div class="card flat"><div class="card-head"><h3>Most viewed products</h3></div>${table([{ h: 'Product', f: r => `<span class="t">${esc(r.name)}</span>` }, { h: 'Fit suggestions', cls: 'r', f: r => int(r.suggestions) }, { h: 'Orders', cls: 'r', f: r => int(r.orders) }], d.topProducts, empty('No products yet'))}</div>
    <div class="card"><h3>Most suggested sizes</h3><p class="sub">Across all your products.</p>${d.sizeDistribution.length ? bars(d.sizeDistribution.map(s => ({ label: 'Size ' + s.size, value: Number(s.count) })), int) : empty('Nothing yet')}</div>
  </div>`;
}

// extension of analytics: customer fit feedback
async function pageFeedback(el) {
  let fit = '', pid = '';
  async function draw() {
    const r = await api(`/brand/feedback?fit=${fit}&productId=${pid}`);
    $('#fb-sum').innerHTML = table([{ h: 'Product', f: p => `<span class="t">${esc(p.product)}</span>` }, { h: 'Responses', cls: 'r', f: p => int(p.total) },
      { h: 'Fit', f: p => `<div style="min-width:180px">${fitMeter(+p.tight, +p.trueToSize, +p.loose)}</div>` }, { h: 'True to size', cls: 'r', f: p => pct(+p.trueToSize, +p.total) + '%' }], r.summary, empty('No feedback yet', 'Shoppers rate the fit after trying a suggested size.'));
    $('#fb-list').innerHTML = table([{ h: 'When', cls: 'nowrap', f: f => ago(f.createdAt) }, { h: 'Shopper', f: f => esc(f.name) }, { h: 'Product', f: f => esc(f.product) }, { h: 'Size', f: f => esc(f.size || '') }, { h: 'Fit', f: f => fitPill(f.fit) }, { h: 'Comment', f: f => f.comment ? esc(f.comment) : '<span class="muted">No comment</span>' }], r.items, empty('No feedback for this filter'));
  }
  const prods = await api('/brand/products');
  el.innerHTML = pageHead('Customer fit feedback', 'What shoppers said after trying the size FitNova suggested. Names are shortened to protect privacy.', '<a class="btn" href="#/overview">Back to analytics</a>') + `
    <div class="card flat" style="margin-bottom:16px"><div class="card-head"><h3>By product</h3></div><div id="fb-sum"></div></div>
    <div class="toolbar"><div class="tabs" id="fb-tabs" style="margin:0">${[['', 'All'], ['TIGHT', 'Too tight'], ['TRUE', 'True to size'], ['LOOSE', 'Too loose']].map(t => `<button data-f="${t[0]}" class="${t[0] === '' ? 'on' : ''}">${t[1]}</button>`).join('')}</div>
      <select id="fb-prod" aria-label="Product"><option value="">All products</option>${prods.map(p => `<option value="${p.id}">${esc(p.name)}</option>`).join('')}</select></div>
    <div class="card flat" id="fb-list"></div>`;
  $$('#fb-tabs button').forEach(b => b.onclick = () => { fit = b.dataset.f; $$('#fb-tabs button').forEach(x => x.classList.toggle('on', x === b)); draw(); });
  $('#fb-prod').onchange = e => { pid = e.target.value; draw(); };
  draw();
}

// -------------------------------------------------- colours & design options
async function pageOptions(el) {
  const items = await api('/brand/options'), col = items.filter(o => o.kind === 'COLOUR'), des = items.filter(o => o.kind === 'DESIGN');
  const colField = kind => kind === 'COLOUR' ? { name: 'value', label: 'Colour', type: 'color', value: '#9c785c' } : { name: 'value', label: 'Short description', placeholder: 'For example: plain fronts, no prints' };
  const edit = (o, kind) => formDialog(o ? 'Edit ' + o.name : kind === 'COLOUR' ? 'Add a colour' : 'Add a design option', [{ name: 'name', label: 'Name', value: o ? o.name : '', placeholder: kind === 'COLOUR' ? 'For example: Olive' : 'For example: Minimal' }, { ...colField(kind), value: o ? o.value : colField(kind).value }],
    async (v, m) => { await post('/brand/options', { action: o ? 'update' : 'add', id: o && o.id, kind, name: v.name, value: v.value }); m.close(); toast('Saved.'); reload(); }, 'Save');
  const reload = () => pageOptions(el);
  el.innerHTML = pageHead('Colours & design options', 'The palette and design styles you offer. Active options appear on your product pages in the FitNova shop.') + `
  <div class="card" style="margin-bottom:16px"><div class="card-head" style="margin:-20px -20px 16px"><h3>Colours</h3><button class="btn primary sm" id="add-col">Add colour</button></div>
    ${col.length ? `<div class="swatches">${col.map(o => `<div class="swatch ${o.active ? '' : 'off'}"><div class="chip" style="background:${esc(o.value)}"></div><div class="body"><div class="t">${esc(o.name)}</div><div class="small muted">${esc(o.value)} · ${o.active ? 'Offered' : 'Hidden'}</div>
      <div class="tag-row" style="margin-top:8px"><button class="btn sm" data-tg="${o.id}" data-on="${o.active ? 0 : 1}">${o.active ? 'Hide' : 'Offer'}</button><button class="btn sm" data-ed="${o.id}">Edit</button><button class="btn sm danger" data-rm="${o.id}">Remove</button></div></div></div>`).join('')}</div>` : empty('No colours yet', 'Add the colours your pieces come in.')}</div>
  <div class="card flat"><div class="card-head"><h3>Design options</h3><button class="btn primary sm" id="add-des">Add design option</button></div>
    ${table([{ h: 'Option', f: o => `<span class="t">${esc(o.name)}</span>` }, { h: 'Description', f: o => esc(o.value || '') }, { h: 'Status', f: o => o.active ? badge('ACTIVE') : badge('INACTIVE') },
      { h: '', cls: 'r nowrap', f: o => `<button class="btn sm" data-tg="${o.id}" data-on="${o.active ? 0 : 1}">${o.active ? 'Hide' : 'Offer'}</button> <button class="btn sm" data-ed="${o.id}">Edit</button> <button class="btn sm danger" data-rm="${o.id}">Remove</button>` }], des, empty('No design options yet', 'Describe styles such as minimal, tailored or layered.'))}</div>`;
  $('#add-col').onclick = () => edit(null, 'COLOUR'); $('#add-des').onclick = () => edit(null, 'DESIGN');
  $$('[data-tg]', el).forEach(b => b.onclick = async () => { try { await post('/brand/options', { action: 'toggle', id: +b.dataset.tg, active: b.dataset.on === '1' }); reload(); } catch (e) { toast(e.message, true); } });
  $$('[data-ed]', el).forEach(b => b.onclick = () => { const o = items.find(x => x.id == b.dataset.ed); edit(o, o.kind); });
  $$('[data-rm]', el).forEach(b => b.onclick = async () => { const o = items.find(x => x.id == b.dataset.rm); if (await ask('Remove ' + o.name + '?', 'Shoppers will no longer see it.', 'Remove', true)) { try { await post('/brand/options', { action: 'delete', id: o.id }); reload(); } catch (e) { toast(e.message, true); } } });
}

// ----------------------------------------------------------------- products
async function productForm(p) {
  const imgs = await api('/brand/images');
  const fields = [{ name: 'name', label: 'Product name', value: p ? p.name : '' },
    { name: 'category', label: 'Category', type: 'select', options: CATS, value: p ? p.category : 'Tops' },
    { name: 'audience', label: 'For', type: 'select', options: ['Women', 'Men'], value: p ? p.audience : 'Women' },
    { name: 'price', label: 'Price (Rs.)', type: 'number', min: 1, value: p ? p.price : '' },
    { name: 'imageUrl', label: 'Illustration', type: 'select', options: [['', p ? 'Keep current image' : 'Default image'], ...imgs.map(i => [i, i.split('/').pop().replace(/\.\w+$/, '')])] },
    { name: 'description', label: 'Description', type: 'textarea', value: p ? p.description : '' }];
  if (!p) fields.push({ name: 'chart', label: 'Size chart (version 1)', type: 'textarea', value: 'S,84,66,90\nM,90,72,96\nL,96,78,102', help: 'One size per line: size, bust or chest, waist, hips in cm. You can validate and replace it later on the Size charts page.' });
  formDialog(p ? 'Edit ' + p.name : 'Add a product', fields, async (v, m) => {
    const body = { ...v, price: +v.price }; if (p) body.id = p.id;
    const r = await post(p ? '/brand/products/update' : '/brand/products', body); m.close(); toast(r.message); route();
  }, p ? 'Save changes' : 'Add product');
}
async function pageProducts(el) {
  const list = await api('/brand/products');
  el.innerHTML = pageHead('Products', 'Everything you sell through FitNova. Hidden products stay in your catalogue but shoppers cannot see them.', '<button class="btn primary" id="np">Add product</button>') + `<div class="card flat">${table([
    { h: 'Product', f: p => `<div class="prod">${prodThumb(p)}<div><div class="t">${esc(p.name)}</div><div class="small muted">${esc(p.category)} · ${esc(p.audience)}</div></div></div>` },
    { h: 'Price', f: p => money(p.price) }, { h: 'Chart', f: p => 'v' + p.chartVersion }, { h: 'Suggestions', cls: 'r', f: p => int(p.suggestions) }, { h: 'Orders', cls: 'r', f: p => int(p.orders) },
    { h: 'Status', f: p => p.active ? badge('ACTIVE') : badge('INACTIVE') },
    { h: '', cls: 'r nowrap', f: p => `<button class="btn sm" data-ed="${p.id}">Edit</button> <button class="btn sm" data-ch="${p.id}">Size chart</button> <button class="btn sm" data-tg="${p.id}" data-on="${p.active ? 0 : 1}">${p.active ? 'Hide' : 'Show'}</button> <button class="btn sm danger" data-rm="${p.id}">Delete</button>` }],
    list, empty('No products yet', 'Add your first product with its size chart.'))}</div>`;
  $('#np').onclick = () => productForm(null);
  $$('[data-ed]', el).forEach(b => b.onclick = () => productForm(list.find(p => p.id == b.dataset.ed)));
  $$('[data-ch]', el).forEach(b => b.onclick = () => { sessionStorage.setItem('chartProduct', b.dataset.ch); location.hash = '#/sizecharts'; });
  $$('[data-tg]', el).forEach(b => b.onclick = async () => { try { const r = await post('/brand/products/toggle', { id: +b.dataset.tg, active: b.dataset.on === '1' }); toast(r.message); route(); } catch (e) { toast(e.message, true); } });
  $$('[data-rm]', el).forEach(b => b.onclick = async () => { const p = list.find(x => x.id == b.dataset.rm); if (await ask('Delete ' + p.name + '?', 'This removes the product and its size charts. Products with orders can only be hidden.', 'Delete', true)) { try { const r = await post('/brand/products/delete', { id: p.id }); toast(r.message); route(); } catch (e) { toast(e.message, true); } } });
}

// -------------------------------------------- size charts (+ validate)
async function pageCharts(el) {
  const list = await api('/brand/products');
  if (!list.length) { el.innerHTML = pageHead('Size charts', '') + empty('Add a product first'); return; }
  let pid = +sessionStorage.getItem('chartProduct') || list[0].id; if (!list.some(p => p.id === pid)) pid = list[0].id;
  el.innerHTML = pageHead('Size charts', 'Upload a chart as text or a CSV file. Every upload is validated before it can go live, and earlier versions stay available for rollback.') + `
  <div class="grid g-side">
    <div class="card"><label class="f">Product<select id="ch-p">${list.map(p => `<option value="${p.id}"${p.id === pid ? ' selected' : ''}>${esc(p.name)}</option>`).join('')}</select></label>
      <label class="f" style="margin-top:14px">Size chart <span class="small muted" style="font-weight:400">size, bust or chest, waist, hips (cm), one size per line</span><textarea id="ch-t" rows="9" spellcheck="false" style="min-height:190px"></textarea></label>
      <div class="actions" style="margin-top:12px"><label class="btn" style="cursor:pointer">Upload CSV<input id="ch-f" type="file" accept=".csv,.txt,text/csv,text/plain" hidden></label><button class="btn" id="ch-v">Validate</button><button class="btn primary" id="ch-pub">Validate &amp; publish</button></div>
      <div class="msg" id="ch-m" role="status" style="margin-top:12px"></div></div>
    <div class="card"><h3>Versions</h3><p class="sub">The live version is what shoppers and fit suggestions use.</p><div id="ch-vs">${spinner}</div></div>
  </div>`;
  const msg = (html, ok) => { $('#ch-m').className = 'msg ' + (ok ? 'ok' : 'err'); $('#ch-m').innerHTML = html; };
  async function loadVersions(fillText) {
    const c = await api('/brand/sizechart?productId=' + pid), cur = c.versions.find(v => v.current);
    if (fillText && cur) $('#ch-t').value = cur.rows.map(r => [r.size, r.bust, r.waist, r.hips].join(',')).join('\n');
    $('#ch-vs').innerHTML = c.versions.map(v => `<div class="list-item"><div><div class="t">Version ${v.version} ${v.current ? badge('ACTIVE').replace('Active', 'Live') : ''}</div><div class="small muted">${v.rows.map(r => esc(r.size)).join(', ')}</div></div>${v.current ? '' : `<div class="actions"><button class="btn sm" data-view="${v.version}">Load</button><button class="btn sm" data-rb="${v.version}">Make live</button></div>`}</div>`).join('');
    $$('[data-view]', el).forEach(b => b.onclick = () => { const v = c.versions.find(x => x.version == b.dataset.view); $('#ch-t').value = v.rows.map(r => [r.size, r.bust, r.waist, r.hips].join(',')).join('\n'); msg('Version ' + v.version + ' loaded into the editor. Publish to make it a new version.', true); });
    $$('[data-rb]', el).forEach(b => b.onclick = async () => { try { const r = await post('/brand/sizechart/rollback', { productId: pid, version: +b.dataset.rb }); toast(r.message); loadVersions(true); } catch (e) { toast(e.message, true); } });
  }
  $('#ch-p').onchange = e => { pid = +e.target.value; sessionStorage.setItem('chartProduct', pid); msg('', true); loadVersions(true); };
  $('#ch-f').onchange = async e => { const f = e.target.files[0]; if (!f) return; $('#ch-t').value = (await f.text()).trim(); msg(esc(f.name) + ' loaded. Validate it before publishing.', true); e.target.value = ''; };
  $('#ch-v').onclick = async () => {
    try { const r = await post('/brand/sizechart/validate', { chart: $('#ch-t').value }); msg(esc(r.message) + `<ul>${r.rows.map(x => `<li>${esc(x.size)}: bust ${x.bust}, waist ${x.waist}, hips ${x.hips}</li>`).join('')}</ul>`, true); }
    catch (e) { msg(errorsHtml(e)); }
  };
  $('#ch-pub').onclick = async () => { try { const r = await post('/brand/sizechart', { productId: pid, chart: $('#ch-t').value }); msg(esc(r.message), true); loadVersions(false); } catch (e) { msg(errorsHtml(e)); } };
  loadVersions(true);
}

// ---------------------------------------------------------------- exchanges
async function pageExchanges(el) {
  let status = 'PENDING';
  async function draw() {
    const r = await api('/brand/exchanges' + (status ? '?status=' + status : ''));
    $('#ex-tabs').innerHTML = [['PENDING', 'Waiting'], ['APPROVED', 'Approved'], ['COMPLETED', 'Completed'], ['REJECTED', 'Declined'], ['', 'All']].map(t => `<button data-s="${t[0]}" class="${t[0] === status ? 'on' : ''}">${t[1]}${t[0] ? `<span class="c">${r.counts[t[0]]}</span>` : ''}</button>`).join('');
    $$('#ex-tabs button').forEach(b => b.onclick = () => { status = b.dataset.s; draw(); });
    $('#ex-list').innerHTML = table([
      { h: 'Request', f: x => `<div class="t">${esc(x.product)}</div><div class="small muted">#${x.orderId} · ${esc(x.customer)} · ${ago(x.createdAt)}</div>` },
      { h: 'Swap', cls: 'nowrap', f: x => `<span class="t">${esc(x.currentSize)}</span> &rarr; <span class="t">${esc(x.requestedSize)}</span>` },
      { h: 'Reason', f: x => esc(x.reason) + (x.note ? `<div class="small muted">Your note: ${esc(x.note)}</div>` : '') },
      { h: 'Status', f: x => badge(x.status) },
      { h: '', cls: 'r nowrap', f: x => x.status === 'PENDING' ? `<button class="btn sm primary" data-ap="${x.id}">Approve</button> <button class="btn sm danger" data-rj="${x.id}">Decline</button>` : x.status === 'APPROVED' ? `<button class="btn sm primary" data-cp="${x.id}">Mark exchanged</button>` : '' }],
      r.items, empty('No requests here', status === 'PENDING' ? 'New exchange requests from shoppers appear here.' : ''));
    const act = async (id, decision, note) => { try { await post('/brand/exchanges/decide', { id, decision, note }); toast('Saved.'); draw(); refreshCountsSafe(); } catch (e) { toast(e.message, true); } };
    $$('[data-ap]').forEach(b => b.onclick = () => formDialog('Approve exchange', [{ name: 'note', label: 'Note for the shopper (optional)', placeholder: 'For example: post the item back to our Lahore store' }], async (v, m) => { await post('/brand/exchanges/decide', { id: +b.dataset.ap, decision: 'APPROVED', note: v.note }); m.close(); toast('Approved.'); draw(); refreshCountsSafe(); }, 'Approve'));
    $$('[data-rj]').forEach(b => b.onclick = () => formDialog('Decline exchange', [{ name: 'note', label: 'Why? The shopper will see this', placeholder: 'For example: the item has been worn' }], async (v, m) => { await post('/brand/exchanges/decide', { id: +b.dataset.rj, decision: 'REJECTED', note: v.note }); m.close(); toast('Declined.'); draw(); refreshCountsSafe(); }, 'Decline'));
    $$('[data-cp]').forEach(b => b.onclick = async () => { if (await ask('Mark as exchanged?', 'The order will show the new size.', 'Mark exchanged')) act(+b.dataset.cp, 'COMPLETED', ''); });
  }
  el.innerHTML = pageHead('Exchange requests', 'Shoppers ask to swap the size of an order. Approve it, then mark it exchanged once the swap is done.') + '<div class="tabs" id="ex-tabs"></div><div class="card flat" id="ex-list"></div>';
  await draw();
}
const refreshCountsSafe = () => { if (window.panelRefreshCounts) window.panelRefreshCounts(); };

// ------------------------------------------------------------------- booths
async function pageBooths(el) {
  const d = await api('/brand/booths');
  const boothForm = b => formDialog(b ? 'Edit ' + b.name : 'Add a booth location', [{ name: 'name', label: 'Booth name', value: b ? b.name : '', placeholder: 'For example: Packages Mall booth' }, { name: 'city', label: 'City', value: b ? b.city : '' }, { name: 'address', label: 'Address', value: b ? b.address : '' }],
    async (v, m) => { const r = await post('/brand/booths', { action: b ? 'update' : 'add', id: b && b.id, ...v }); m.close(); toast(r.message); route(); }, b ? 'Save' : 'Add booth');
  const issue = b => formDialog('Report a booth problem', [{ name: 'boothId', label: 'Booth', type: 'select', options: [['', 'Not about one booth'], ...d.booths.map(x => [x.id, x.name + ' (' + x.code + ')'])], value: b ? b.id : '' }, { name: 'subject', label: 'What is wrong?', placeholder: 'For example: camera not detecting people' }, { name: 'description', label: 'Details', type: 'textarea' }, { name: 'priority', label: 'How urgent?', type: 'select', options: [['NORMAL', 'Normal'], ['HIGH', 'High: the booth is unusable'], ['LOW', 'Low']] }],
    async (v, m) => { const r = await post('/brand/booths/issue', { ...v, boothId: +v.boothId || 0 }); m.close(); toast(r.message); route(); }, 'Send to AZITA tech');
  el.innerHTML = pageHead('Booth locations', `In-store FitNova booths. Your ${esc(d.plan || 'current')} plan includes ${d.limit} booth${d.limit === 1 ? '' : 's'}; you use ${d.booths.length}.`, '<button class="btn" id="rep">Report a problem</button><button class="btn primary" id="nb">Add booth</button>') + `
  <div class="card flat" style="margin-bottom:16px">${table([
    { h: 'Booth', f: b => `<div class="t">${esc(b.name)}</div><div class="small muted">${esc(b.code)}</div>` }, { h: 'Location', f: b => `${esc(b.city)}<div class="small muted">${esc(b.address || '')}</div>` },
    { h: 'Status', f: b => badge(b.status) + (+b.openTickets ? ` <span class="small muted">${b.openTickets} open issue${b.openTickets > 1 ? 's' : ''}</span>` : '') },
    { h: '', cls: 'r nowrap', f: b => `<button class="btn sm" data-ed="${b.id}">Edit</button> ${b.status === 'MAINTENANCE' ? '' : `<button class="btn sm" data-st="${b.id}" data-to="${b.status === 'ACTIVE' ? 'INACTIVE' : 'ACTIVE'}">${b.status === 'ACTIVE' ? 'Switch off' : 'Switch on'}</button>`} <button class="btn sm" data-rp="${b.id}">Report</button> <button class="btn sm danger" data-rm="${b.id}">Remove</button>` }],
    d.booths, empty('No booths yet', 'Add the stores where FitNova booths are installed.'))}</div>
  <div class="card flat"><div class="card-head"><h3>Support requests to AZITA tech</h3></div>${table([{ h: 'Issue', f: t => `<div class="t">${esc(t.subject)}</div><div class="small muted">${esc(t.booth || 'General')} · ${ago(t.createdAt)}</div>` }, { h: 'Priority', f: t => badge(t.priority) }, { h: 'Status', f: t => badge(t.status) }, { h: 'Resolution', f: t => t.resolution ? esc(t.resolution) : '<span class="muted">Waiting for the tech team</span>' }], d.tickets, empty('No support requests', 'If a booth misbehaves, report it and the AZITA tech team picks it up.'))}</div>`;
  $('#nb').onclick = () => boothForm(null); $('#rep').onclick = () => issue(null);
  $$('[data-ed]', el).forEach(b => b.onclick = () => boothForm(d.booths.find(x => x.id == b.dataset.ed)));
  $$('[data-rp]', el).forEach(b => b.onclick = () => issue(d.booths.find(x => x.id == b.dataset.rp)));
  $$('[data-st]', el).forEach(b => b.onclick = async () => { try { const r = await post('/brand/booths', { action: 'status', id: +b.dataset.st, status: b.dataset.to }); toast(r.message); route(); } catch (e) { toast(e.message, true); } });
  $$('[data-rm]', el).forEach(b => b.onclick = async () => { const x = d.booths.find(v => v.id == b.dataset.rm); if (await ask('Remove ' + x.name + '?', 'Its support history is removed with it.', 'Remove', true)) { try { await post('/brand/booths', { action: 'delete', id: x.id }); route(); } catch (e) { toast(e.message, true); } } });
}

// -------------------------------------------------------------- integration
async function pageIntegration(el, ctx) {
  const i = await api('/brand/integration'), connected = i.status === 'CONNECTED', host = location.origin;
  const snippet = `// Call this from your product page (server side keeps the key private)
const res = await fetch("${host}/api/v1/recommend", {
  method: "POST",
  headers: { "Content-Type": "application/json", "X-Api-Key": "${i.apiKey || 'YOUR_API_KEY'}" },
  body: JSON.stringify({ productId: 1, bustCm: 92, waistCm: 76, hipsCm: 100, fitPreference: "REGULAR" })
});
const { size, altSize, matchPct } = await res.json();`;
  el.innerHTML = pageHead('Integration', 'FitNova connects to your website or app through an API key. The AZITA tech team sets this up and keeps it running; you can see its state here.') + `
  <div class="notice ${connected ? 'ok' : 'info'}"><div><b>${connected ? 'FitNova is connected' : 'Not connected yet'}</b>${esc(i.checkNote || (connected ? '' : 'Ask the AZITA tech team to complete the integration, or send the sample call below to your developers.'))}</div><span style="margin-left:auto">${badge(i.status)}</span></div>
  <div class="grid g2"><div class="card"><h3>Connection</h3><p class="sub">Set by AZITA tech.</p><dl class="kv"><dt>Installed on</dt><dd>${esc(i.platform || 'Not set')}</dd><dt>Address</dt><dd>${i.siteUrl ? esc(i.siteUrl) : '<span class="muted">Not set</span>'}</dd><dt>API calls</dt><dd>${int(i.calls)}</dd><dt>Last call</dt><dd>${ago(i.lastCall)}</dd><dt>Last check</dt><dd>${ago(i.lastCheck)}</dd></dl></div>
  <div class="card"><h3>Your API key</h3><p class="sub">Keep it private. Only your server should use it.</p>${i.apiKey ? `<span class="key" id="k">${'•'.repeat(12)}${esc(i.apiKey.slice(-6))}</span><div class="actions" style="margin-top:12px"><button class="btn sm" id="kshow">Show</button><button class="btn sm" id="kcopy">Copy</button></div>` : '<p class="muted">No key issued yet.</p>'}</div></div>
  <div class="card" style="margin-top:16px"><h3>Sample call</h3><p class="sub">Send a shopper's measurements for one of your products and get the size back.</p><pre class="code">${esc(snippet)}</pre></div>`;
  if (i.apiKey) {
    let shown = false;
    $('#kshow').onclick = e => { shown = !shown; $('#k').textContent = shown ? i.apiKey : '•'.repeat(12) + i.apiKey.slice(-6); e.target.textContent = shown ? 'Hide' : 'Show'; };
    $('#kcopy').onclick = async () => { try { await navigator.clipboard.writeText(i.apiKey); toast('API key copied.'); } catch (e) { toast('Show the key and copy it by hand.', true); } };
  }
}

// ------------------------------------------------------- brand & plan
async function pageProfile(el) {
  const d = await api('/brand/profile'), b = d.brand, live = d.contracts.find(c => c.status === 'ACTIVE' && new Date(c.endDate) >= new Date(new Date().toDateString()));
  el.innerHTML = pageHead('Brand & plan', 'Keep your details current so AZITA can reach you. Contracts and plans are managed by the AZITA team.') + `
  <div class="grid g-side"><div class="card"><h3>${esc(b.name)} ${badge(b.status)}</h3><p class="sub">Shown to AZITA staff.</p>
    <form class="form" id="pf"><label class="f">About the brand<textarea id="pd" style="font-family:inherit;font-size:14px">${esc(b.description || '')}</textarea></label>
    <div class="row2"><label class="f">Contact email<input id="pe" type="email" value="${esc(b.contactEmail || '')}"></label><label class="f">Website<input id="pw" value="${esc(b.website || '')}" placeholder="https://"></label></div><p class="msg" id="pm" role="status"></p><div><button class="btn primary">Save details</button></div></form></div>
  <div class="card"><h3>Subscription</h3>${live ? `<p class="sub">Active plan</p><div class="bigpct" style="font-size:36px">${esc(live.plan)}</div><dl class="kv" style="margin-top:14px"><dt>Monthly fee</dt><dd>${money(live.fee)}</dd><dt>Booths included</dt><dd>${live.boothLimit}</dd><dt>Runs until</dt><dd>${dateOf(live.endDate)}</dd></dl>` : '<div class="notice warn" style="margin:0"><div><b>No active contract</b>Contact AZITA to renew your plan.</div></div>'}</div></div>
  <div class="card flat" style="margin-top:16px"><div class="card-head"><h3>Contract history</h3></div>${table([{ h: 'Plan', f: c => `<span class="t">${esc(c.plan)}</span>` }, { h: 'Fee', f: c => money(c.fee) + ' / month' }, { h: 'Booths', f: c => c.boothLimit }, { h: 'Period', f: c => dateOf(c.startDate) + ' to ' + dateOf(c.endDate) }, { h: 'Status', f: c => badge(c.status === 'ACTIVE' && new Date(c.endDate) < new Date() ? 'EXPIRED' : c.status) }], d.contracts, empty('No contracts yet'))}</div>`;
  $('#pf').onsubmit = async e => { e.preventDefault(); const m = $('#pm'); try { const r = await post('/brand/profile', { description: $('#pd').value, contactEmail: $('#pe').value, website: $('#pw').value }); m.className = 'msg ok'; m.textContent = r.message; } catch (err) { m.className = 'msg err'; m.textContent = err.message; } };
}

// -------------------------------------------------------------------- start
const route = () => { location.hash = location.hash || '#/overview'; window.dispatchEvent(new HashChangeEvent('hashchange')); };
startPanel({
  theme: 'brand', brandName: 'FitNova', panelName: 'Brand Admin Panel', roles: ['BRAND_ADMIN'],
  headline: 'Your brand,<br><em>fitted properly.</em>', intro: 'See how shoppers experience your sizes, keep your catalogue and size charts accurate, and handle exchanges and in-store booths in one place.',
  points: ['Fit feedback from real shoppers', 'Size charts with validation and rollback', 'Exchange requests and booth support'], loginHelp: 'For partner brand administrators.',
  footer: 'Need access? Ask your AZITA account manager.',
  tag: u => ['Signed in for', u.brandName || 'No brand linked'], roleLabel: () => 'Brand admin', home: () => 'overview',
  pages: [
    { id: 'overview', label: 'Analytics', group: 'Insights', icon: 'chart', render: pageOverview },
    { id: 'feedback', label: 'Fit feedback', group: 'Insights', icon: 'msg', render: pageFeedback },
    { id: 'products', label: 'Products', group: 'Catalogue', icon: 'box', render: pageProducts },
    { id: 'sizecharts', label: 'Size charts', group: 'Catalogue', icon: 'ruler', render: pageCharts },
    { id: 'options', label: 'Colours & design', group: 'Catalogue', icon: 'palette', render: pageOptions },
    { id: 'exchanges', label: 'Exchange requests', group: 'Operations', icon: 'swap', render: pageExchanges, count: pendingExchanges },
    { id: 'booths', label: 'Booth locations', group: 'Operations', icon: 'pin', render: pageBooths },
    { id: 'integration', label: 'Integration', group: 'Account', icon: 'plug', render: pageIntegration },
    { id: 'profile', label: 'Brand & plan', group: 'Account', icon: 'building', render: pageProfile }
  ]
});
