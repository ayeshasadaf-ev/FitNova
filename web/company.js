/* AZITA Nexus console. One page per use case in "FitNova - Platform Management".
   AZITA Admin:  View Platform Analytics Report, Manage User Accounts, Manage Platform Settings (+ Enforce Data Privacy & Security),
                 Onboard & Manage Partner Brands (+ Manage Brand Contracts & Subscriptions).
   AZITA Tech:   Handle Booth Technical Support, Maintain Brand API Integration, Monitor ML Model Performance (+ Retrain ML Model),
                 Manage Infrastructure & Servers.   "Login to Admin Console" is the sign-in screen. */
'use strict';

const ADMIN = ['AZITA_ADMIN'], TECH = ['AZITA_TECH'];
const reload = () => window.dispatchEvent(new HashChangeEvent('hashchange'));
const todayIso = (plusDays = 0) => { const d = new Date(); d.setDate(d.getDate() + plusDays); return d.toLocaleDateString('en-CA'); };
const refreshNav = () => { if (window.panelRefreshCounts) window.panelRefreshCounts(); };

// ================================================================= AZITA ADMIN
async function pageAnalytics(el) {
  const d = await api('/company/analytics'), fb = d.fitFeedback, n = fb.TIGHT + fb.TRUE + fb.LOOSE;
  el.innerHTML = pageHead('Platform analytics', 'Usage, revenue and fit quality across every partner brand.') + `
  <div class="grid g4" style="margin-bottom:16px">
    ${stat(int(d.shoppers), 'Shoppers', `${int(d.newShoppers30)} joined in the last 30 days`)}
    ${stat(`${d.brandsActive}<span class="muted" style="font-size:16px"> / ${d.brandsTotal}</span>`, 'Active partner brands', `${int(d.products)} live products`)}
    ${stat(int(d.fitSuggestions), 'Fit suggestions', d.avgMatchPct != null ? `Average size match ${d.avgMatchPct}%` : 'No suggestions yet')}
    ${stat(money(d.monthlyRecurring), 'Monthly contract revenue', `${int(d.orders)} shop orders worth ${money(d.revenue)}`)}
  </div>
  <div class="grid g-side" style="margin-bottom:16px">
    <div class="card"><h3>Fit suggestions, last 30 days</h3><p class="sub">Across all brands.</p>${d.suggestionsTrend.length ? barChart(fillDays(d.suggestionsTrend)) : empty('No fit suggestions yet')}
      <h3 style="margin-top:22px">New shoppers, last 30 days</h3><p class="sub">Sign-ups per day.</p>${d.signups.length ? barChart(fillDays(d.signups)) : empty('No sign-ups in this period')}</div>
    <div class="card"><h3>Fit quality</h3><p class="sub">Shopper feedback on suggested sizes.</p>${n ? `<div class="bigpct">${pct(fb.TRUE, n)}%</div><p class="muted" style="margin:2px 0 14px">true to size (${n} responses)</p>${fitMeter(fb.TIGHT, fb.TRUE, fb.LOOSE)}${fitLegend(fb.TIGHT, fb.TRUE, fb.LOOSE)}` : empty('No feedback yet')}
      <h3 style="margin-top:22px">Most suggested sizes</h3><p class="sub" style="margin-bottom:10px">Platform wide.</p>${d.sizeDistribution.length ? bars(d.sizeDistribution.map(s => ({ label: 'Size ' + s.size, value: Number(s.count) })), int) : empty('Nothing yet')}</div>
  </div>
  <div class="card flat"><div class="card-head"><h3>Brand performance</h3></div>${table([
    { h: 'Brand', f: b => `<span class="t">${esc(b.name)}</span>` }, { h: 'Status', f: b => badge(b.status) }, { h: 'Plan', f: b => b.plan ? esc(b.plan) : '<span class="muted">No contract</span>' },
    { h: 'Products', cls: 'r', f: b => int(b.products) }, { h: 'Suggestions', cls: 'r', f: b => int(b.suggestions) }, { h: 'Orders', cls: 'r', f: b => int(b.orders) }, { h: 'Revenue', cls: 'r', f: b => money(b.revenue) },
    { h: 'True to size', cls: 'r', f: b => +b.feedback ? pct(+b.trueCount, +b.feedback) + '%' : '<span class="muted">No feedback</span>' }], d.brands, empty('No brands'))}</div>`;
}

async function pageUsers(el) {
  let q = '', role = '', status = '', data;
  const roleOpts = [['', 'All roles'], ['SHOPPER', 'Shoppers'], ['BRAND_ADMIN', 'Brand admins'], ['AZITA_ADMIN', 'AZITA admins'], ['AZITA_TECH', 'AZITA tech']];
  el.innerHTML = pageHead('User accounts', 'Every account on the platform. Suspend, change a role or reset a password.', '<button class="btn primary" id="nu">Add staff account</button>') + `
  <div class="toolbar"><input id="uq" type="search" placeholder="Search name or email" aria-label="Search users"><select id="ur" aria-label="Role">${roleOpts.map(o => `<option value="${o[0]}">${o[1]}</option>`).join('')}</select><select id="us" aria-label="Status"><option value="">Any status</option><option value="ACTIVE">Active</option><option value="SUSPENDED">Suspended</option></select><span class="muted small" id="uc"></span></div><div class="card flat" id="ul">${spinner}</div>`;
  async function draw() {
    data = await api(`/company/users?q=${encodeURIComponent(q)}&role=${role}&status=${status}`);
    $('#uc').textContent = Object.entries(data.counts).map(([k, v]) => `${v} ${STATUS[k][1].toLowerCase()}${v === 1 ? '' : 's'}`).join(' · ');
    $('#ul').innerHTML = table([
      { h: 'Account', f: u => `<div class="t">${esc(u.name)}</div><div class="small muted">${esc(u.email)}</div>` }, { h: 'Role', f: u => badge(u.role) + (u.brand ? `<div class="small muted">${esc(u.brand)}</div>` : '') },
      { h: 'Status', f: u => badge(u.status) }, { h: 'Activity', f: u => u.role === 'SHOPPER' ? `${int(u.suggestions)} suggestions · ${int(u.orders)} orders` : '<span class="muted">Staff</span>' },
      { h: 'Last sign-in', cls: 'nowrap', f: u => ago(u.lastLogin) }, { h: '', cls: 'r nowrap', f: u => u.id === user.id ? '<span class="muted small">You</span>' : `<button class="btn sm" data-a="${u.id}" data-k="${u.status === 'ACTIVE' ? 'suspend' : 'activate'}">${u.status === 'ACTIVE' ? 'Suspend' : 'Activate'}</button> <button class="btn sm" data-a="${u.id}" data-k="role">Role</button> <button class="btn sm" data-a="${u.id}" data-k="reset">Reset password</button> <button class="btn sm danger" data-a="${u.id}" data-k="delete">Delete</button>` }],
      data.users, empty('No accounts match', 'Try a different search.'));
    $$('[data-a]', el).forEach(b => b.onclick = () => userAction(data.users.find(u => u.id == b.dataset.a), b.dataset.k));
  }
  async function userAction(u, k) {
    const run = async extra => { try { const r = await post('/company/users/action', { id: u.id, action: k, ...extra }); if (r.tempPassword) secretModal('Password reset', esc(r.message), 'Temporary password', r.tempPassword); else toast(r.message); draw(); } catch (e) { toast(e.message, true); } };
    if (k === 'role') return formDialog('Change role for ' + u.name, [{ name: 'role', label: 'Role', type: 'select', value: u.role, options: [['SHOPPER', 'Shopper'], ['BRAND_ADMIN', 'Brand admin'], ['AZITA_ADMIN', 'AZITA admin'], ['AZITA_TECH', 'AZITA tech']] }, { name: 'brandId', label: 'Brand (for brand admins)', type: 'select', value: u.brandId || '', options: [['', 'None'], ...data.brands.map(b => [b.id, b.name])] }],
      async (v, m) => { const r = await post('/company/users/action', { id: u.id, action: 'role', role: v.role, brandId: +v.brandId || 0 }); m.close(); toast(r.message); draw(); }, 'Change role', 'They are signed out and see their new panel next time.');
    if (k === 'reset') return (await ask('Reset password?', `A temporary password is created for ${esc(u.email)} and they are signed out.`, 'Reset')) && run();
    if (k === 'delete') return (await ask('Delete ' + u.name + '?', `${esc(u.email)} and everything linked to the account is permanently removed.`, 'Delete account', true)) && run();
    run();
  }
  $('#uq').oninput = e => { q = e.target.value; clearTimeout(pageUsers.t); pageUsers.t = setTimeout(draw, 250); };
  $('#ur').onchange = e => { role = e.target.value; draw(); }; $('#us').onchange = e => { status = e.target.value; draw(); };
  $('#nu').onclick = () => formDialog('Add a staff account', [{ name: 'fullName', label: 'Full name' }, { name: 'email', label: 'Email', type: 'email' }, { name: 'role', label: 'Role', type: 'select', options: [['BRAND_ADMIN', 'Brand admin'], ['AZITA_ADMIN', 'AZITA admin'], ['AZITA_TECH', 'AZITA tech']] }, { name: 'brandId', label: 'Brand (brand admins only)', type: 'select', options: [['', 'Choose a brand'], ...data.brands.map(b => [b.id, b.name])] }],
    async (v, m) => { const r = await post('/company/users/create', { ...v, brandId: +v.brandId || 0 }); m.close(); secretModal('Account created', esc(r.message) + ' Share the temporary password privately; they should change it after signing in.', 'Temporary password', r.tempPassword); draw(); }, 'Create account');
  await draw();
}

async function pageBrands(el) {
  const list = await api('/company/brands');
  const editBrand = b => formDialog('Edit ' + b.name, [{ name: 'status', label: 'Status', type: 'select', value: b.status, options: [['ONBOARDING', 'Onboarding'], ['ACTIVE', 'Active: products visible to shoppers'], ['SUSPENDED', 'Suspended: products hidden']], help: 'A brand can only go active with a running contract.' }, { name: 'description', label: 'About', type: 'textarea', value: b.description || '' }, { name: 'contactEmail', label: 'Contact email', value: b.contactEmail || '' }, { name: 'website', label: 'Website', value: b.website || '', placeholder: 'https://' }],
    async (v, m) => { const r = await post('/company/brands/update', { id: b.id, ...v }); m.close(); toast(r.message); reload(); }, 'Save');
  el.innerHTML = pageHead('Partner brands', 'Onboard a brand, then give it a contract and activate it. Brand admins work in their own panel.', '<a class="btn" href="#/contracts">Contracts</a><button class="btn primary" id="nb">Onboard a brand</button>') + `<div class="card flat">${table([
    { h: 'Brand', f: b => `<div class="t">${esc(b.name)}</div><div class="small muted">${b.website ? esc(b.website) : 'No website yet'}</div>` }, { h: 'Status', f: b => badge(b.status) },
    { h: 'Plan', f: b => b.plan ? `${esc(b.plan)}<div class="small muted">until ${dateOf(b.contractEnd)}</div>` : '<span class="muted">No active contract</span>' },
    { h: 'Brand admin', f: b => b.admins ? esc(b.admins) : '<span class="muted">None</span>' }, { h: 'Catalogue', f: b => `${b.products} products<div class="small muted">${b.booths} booth${b.booths == 1 ? '' : 's'}</div>` }, { h: 'Integration', f: b => b.integration ? badge(b.integration) : '' },
    { h: '', cls: 'r nowrap', f: b => `<button class="btn sm" data-e="${b.id}">Manage</button>` }], list, empty('No brands yet'))}</div>`;
  $$('[data-e]', el).forEach(b => b.onclick = () => editBrand(list.find(x => x.id == b.dataset.e)));
  $('#nb').onclick = () => formDialog('Onboard a partner brand', [{ name: 'name', label: 'Brand name' }, { name: 'description', label: 'About the brand', type: 'textarea' }, { name: 'website', label: 'Website', placeholder: 'https://' }, { name: 'contactEmail', label: 'Brand contact email', type: 'email' },
    { name: 'adminName', label: 'Brand admin: full name' }, { name: 'adminEmail', label: 'Brand admin: email', type: 'email' }],
    async (v, m) => { const r = await post('/company/brands', { ...v }); m.close(); secretModal('Brand onboarded', `${esc(r.message)} A brand admin account was created for ${esc(r.adminEmail)}.`, 'Temporary password', r.tempPassword); reload(); }, 'Onboard', 'This creates the brand in onboarding status, its admin account and an API key.');
}

async function pageContracts(el) {
  const d = await api('/company/contracts'), brands = await api('/company/brands');
  const addContract = () => {
    const m = formDialog('New contract', [{ name: 'brandId', label: 'Brand', type: 'select', options: brands.map(b => [b.id, b.name]) }, { name: 'plan', label: 'Plan', type: 'select', options: d.plans.map(p => [p.plan, `${p.plan} (${money(p.fee)} / month, ${p.booths} booth${p.booths > 1 ? 's' : ''})`]) },
      { name: 'monthlyFee', label: 'Monthly fee (Rs.)', type: 'number', min: 0, value: d.plans[0].fee }, { name: 'boothLimit', label: 'Booths included', type: 'number', min: 0, value: d.plans[0].booths },
      { name: 'startDate', label: 'Starts', type: 'date', value: todayIso() }, { name: 'endDate', label: 'Ends', type: 'date', value: todayIso(365) }, { name: 'notes', label: 'Notes', type: 'textarea' }],
      async (v, mm) => { const r = await post('/company/contracts', { ...v, brandId: +v.brandId, monthlyFee: +v.monthlyFee, boothLimit: +v.boothLimit }); mm.close(); toast(r.message); reload(); }, 'Add contract', 'A new contract closes the brand\'s previous active one.');
    $('#ff_plan', m.el).onchange = e => { const p = d.plans.find(x => x.plan === e.target.value); $('#ff_monthlyFee', m.el).value = p.fee; $('#ff_boothLimit', m.el).value = p.booths; };
  };
  const live = d.contracts.filter(c => c.status === 'ACTIVE');
  el.innerHTML = pageHead('Contracts & subscriptions', 'Each brand\'s plan, fee and booth allowance. Brands can only add booths up to their contract limit.', '<a class="btn" href="#/brands">Partner brands</a><button class="btn primary" id="nc">New contract</button>') + `
  <div class="grid g3" style="margin-bottom:16px">${stat(int(live.length), 'Running contracts')}${stat(money(live.reduce((a, c) => a + Number(c.fee), 0)), 'Monthly contract revenue')}${stat(int(live.filter(c => c.daysLeft <= 30).length), 'Ending within 30 days', '', live.some(c => c.daysLeft <= 30) ? 'warn' : '')}</div>
  <div class="card flat">${table([{ h: 'Brand', f: c => `<span class="t">${esc(c.brand)}</span>` }, { h: 'Plan', f: c => esc(c.plan) }, { h: 'Fee', f: c => money(c.fee) + ' / month' }, { h: 'Booths', cls: 'r', f: c => c.boothLimit },
    { h: 'Period', f: c => `${dateOf(c.startDate)} to ${dateOf(c.endDate)}${c.status === 'ACTIVE' ? `<div class="small muted">${c.daysLeft} day${c.daysLeft == 1 ? '' : 's'} left</div>` : ''}` }, { h: 'Status', f: c => badge(c.status) },
    { h: '', cls: 'r nowrap', f: c => `<button class="btn sm" data-x="${c.id}">Extend</button> ${c.status === 'ACTIVE' ? `<button class="btn sm danger" data-c="${c.id}">Cancel</button>` : c.status === 'CANCELLED' || c.status === 'EXPIRED' ? `<button class="btn sm" data-r="${c.id}">Reactivate</button>` : ''}` }], d.contracts, empty('No contracts yet', 'Add one so a brand can go live.'))}</div>`;
  $('#nc').onclick = addContract;
  const upd = async (id, status, endDate) => { try { const r = await post('/company/contracts/update', { id, status, endDate: endDate || '' }); toast(r.message); reload(); } catch (e) { toast(e.message, true); } };
  $$('[data-x]', el).forEach(b => b.onclick = () => { const c = d.contracts.find(x => x.id == b.dataset.x); formDialog('Extend ' + c.brand + ' contract', [{ name: 'endDate', label: 'New end date', type: 'date', value: c.endDate }], async (v, m) => { await post('/company/contracts/update', { id: c.id, status: 'ACTIVE', endDate: v.endDate }); m.close(); toast('Contract extended.'); reload(); }, 'Extend'); });
  $$('[data-c]', el).forEach(b => b.onclick = async () => { const c = d.contracts.find(x => x.id == b.dataset.c); if (await ask('Cancel this contract?', `${esc(c.brand)} loses booth allowance and cannot be activated without a contract.`, 'Cancel contract', true)) upd(c.id, 'CANCELLED'); });
  $$('[data-r]', el).forEach(b => b.onclick = () => upd(+b.dataset.r, 'ACTIVE'));
}

async function pageSettings(el) {
  const list = await api('/company/settings');
  el.innerHTML = pageHead('Platform settings', 'Rules that apply to every shopper and brand. Each setting takes effect immediately.', '<a class="btn" href="#/privacy">Data privacy &amp; security</a>') + `<div class="card"><form id="sf">${list.map(s => `<div class="setting"><div><div class="nm">${esc(s.label)}</div><div class="help">${esc(s.help)}</div></div>${s.type === 'bool' ? `<label class="toggle"><input type="checkbox" data-k="${s.key}" ${s.value === 'true' ? 'checked' : ''} aria-label="${esc(s.label)}"><span></span></label>` : `<input type="number" data-k="${s.key}" value="${esc(s.value)}" min="${s.min}" max="${s.max}" aria-label="${esc(s.label)}">`}</div>`).join('')}
    <div class="actions" style="margin-top:18px"><button class="btn primary">Save settings</button><span class="msg" id="sm" role="status"></span></div></form></div>`;
  $('#sf').onsubmit = async e => {
    e.preventDefault(); const values = {}; $$('[data-k]', el).forEach(i => values[i.dataset.k] = i.type === 'checkbox' ? String(i.checked) : i.value);
    const m = $('#sm'); try { const r = await post('/company/settings', { values }); m.className = 'msg ok'; m.textContent = r.message; } catch (err) { m.className = 'msg err'; m.textContent = err.message; }
  };
}

async function pagePrivacy(el) {
  const d = await api('/company/privacy');
  el.innerHTML = pageHead('Data privacy & security', 'Enforces how long shopper data is kept, who is signed in, and what staff have done. Retention length is set in Platform settings.', '<a class="btn" href="#/settings">Platform settings</a>') + `
  <div class="grid g4" style="margin-bottom:16px">${stat(int(d.photoConsentGiven), 'Photo consents given', `of ${int(d.shoppers)} shoppers`)}${stat(int(d.fitSuggestions), 'Fit suggestions stored', `${int(d.feedbackRows)} feedback entries · ${int(d.fitProfiles)} saved profiles`)}
    ${stat(int(d.staleSuggestions + d.staleFeedback), 'Past retention', `older than ${d.retentionDays} days`, d.staleSuggestions + d.staleFeedback ? 'warn' : 'ok')}${stat(int(d.activeSessions), 'Active sign-ins', `${d.staffAccounts} staff accounts · ${d.suspended} suspended`)}</div>
  <div class="grid g2" style="margin-bottom:16px">
    <div class="card"><h3>Retention</h3><p class="sub">Fit suggestions and feedback older than ${d.retentionDays} days.</p><p style="margin:0 0 14px">${int(d.staleSuggestions)} suggestions and ${int(d.staleFeedback)} feedback entries are past the limit.</p><button class="btn danger" id="purge" ${d.staleSuggestions + d.staleFeedback ? '' : 'disabled'}>Delete data past retention</button></div>
    <div class="card"><h3>Sessions</h3><p class="sub">End every other sign-in on the platform, for example after a staff change.</p><p style="margin:0 0 14px">${int(d.activeSessions)} sign-in${d.activeSessions == 1 ? '' : 's'} active right now.</p><button class="btn" id="sout">Sign out everyone else</button></div></div>
  <div class="card flat"><div class="card-head"><h3>Audit log</h3><span class="muted small">Latest 60 staff actions</span></div>${table([{ h: 'When', cls: 'nowrap', f: a => ago(a.createdAt) }, { h: 'Who', f: a => esc(a.actor || 'Unknown') + `<div class="small muted">${esc((a.role || '').toLowerCase().replace('_', ' '))}</div>` }, { h: 'Action', f: a => `<span class="t">${esc(a.action.replace(/_/g, ' ').toLowerCase())}</span>` }, { h: 'Detail', f: a => esc(a.detail) }], d.audit, empty('No staff activity recorded yet'))}</div>`;
  $('#purge').onclick = async () => { if (await ask('Delete data past retention?', `${int(d.staleSuggestions)} fit suggestions and ${int(d.staleFeedback)} feedback entries older than ${d.retentionDays} days are permanently deleted.`, 'Delete', true)) { try { const r = await post('/company/privacy/purge', { confirm: true }); toast(r.message); reload(); } catch (e) { toast(e.message, true); } } };
  $('#sout').onclick = async () => { if (await ask('Sign out everyone else?', 'Every other shopper and staff member has to sign in again.', 'Sign them out')) { try { const r = await post('/company/privacy/signout-all'); toast(r.message); reload(); } catch (e) { toast(e.message, true); } } };
}

// ================================================================= AZITA TECH
async function pageTechHome(el) {
  const d = await api('/tech/overview');
  const notes = [];
  if (d.alert) notes.push(`<div class="notice warn"><div><b>Fit model below target</b>True-to-size is ${d.trueRate30}% over the last 30 days (alert under ${d.thresholdPct}%).${d.readyToRetrain ? ' New feedback is available to retrain on.' : ''}</div><a class="btn sm" href="#/ml" style="margin-left:auto">Open monitor</a></div>`);
  if (d.ticketsHigh) notes.push(`<div class="notice bad"><div><b>${d.ticketsHigh} high priority booth issue${d.ticketsHigh > 1 ? 's' : ''}</b>Booths may be unusable.</div><a class="btn sm" href="#/tickets" style="margin-left:auto">Open</a></div>`);
  el.innerHTML = pageHead('Tech overview', 'What needs the tech team right now.') + notes.join('') + `
  <div class="grid g4" style="margin-bottom:16px">
    ${stat(int(d.ticketsOpen + d.ticketsInProgress), 'Open booth issues', `${d.ticketsOpen} new · ${d.ticketsInProgress} in progress`, d.ticketsOpen ? 'warn' : 'ok')}
    ${stat(`${d.integrationsConnected}<span class="muted" style="font-size:16px"> / ${d.integrationsTotal}</span>`, 'Brands connected', 'Website or app integrations')}
    ${stat(d.trueRate30 != null ? d.trueRate30 + '%' : 'n/a', 'True to size, 30 days', `Model v${d.modelVersion} · calibration ${d.calibrationCm >= 0 ? '+' : ''}${d.calibrationCm} cm`, d.alert ? 'warn' : '')}
    ${stat(d.dbMs + ' ms', 'Database response', `Server up ${uptime(d.uptimeSeconds)} · ${d.errors} error${d.errors == 1 ? '' : 's'} logged`, d.errors ? 'warn' : 'ok')}</div>
  <div class="grid g-side"><div class="card flat"><div class="card-head"><h3>Booth issues to handle</h3><a class="btn sm" href="#/tickets">All issues</a></div>${table([{ h: 'Issue', f: t => `<div class="t">${esc(t.subject)}</div><div class="small muted">${esc(t.brand)}</div>` }, { h: 'Priority', f: t => badge(t.priority) }, { h: 'Status', f: t => badge(t.status) }], d.urgent, empty('Nothing open', 'Booth problems reported by brands appear here.'))}</div>
  <div class="card"><h3>Booths</h3><p class="sub">Across all brands.</p><dl class="kv"><dt>Active</dt><dd>${d.boothsActive}</dd><dt>In maintenance</dt><dd>${d.boothsMaintenance}</dd></dl><div class="actions" style="margin-top:16px"><a class="btn sm" href="#/integrations">Integrations</a><a class="btn sm" href="#/infra">Infrastructure</a></div></div></div>`;
}

async function pageTickets(el) {
  let status = 'OPEN';
  const booths = await api('/tech/booths');
  async function draw() {
    const r = await api('/tech/tickets' + (status ? '?status=' + status : ''));
    $('#tk-tabs').innerHTML = [['OPEN', 'New'], ['IN_PROGRESS', 'In progress'], ['RESOLVED', 'Resolved'], ['', 'All']].map(t => `<button data-s="${t[0]}" class="${t[0] === status ? 'on' : ''}">${t[1]}${t[0] ? `<span class="c">${r.counts[t[0]]}</span>` : ''}</button>`).join('');
    $$('#tk-tabs button').forEach(b => b.onclick = () => { status = b.dataset.s; draw(); });
    $('#tk-list').innerHTML = table([{ h: 'Issue', f: t => `<div class="t">${esc(t.subject)}</div><div class="small muted">${esc(t.description || '')}</div>` }, { h: 'Where', f: t => `${esc(t.brand)}<div class="small muted">${t.booth ? esc(t.booth) + ' · ' + esc(t.boothCode) : 'General'}</div>` },
      { h: 'Priority', f: t => badge(t.priority) }, { h: 'Status', f: t => badge(t.status) + (t.resolution ? `<div class="small muted" style="max-width:220px">${esc(t.resolution)}</div>` : '') }, { h: 'Raised', cls: 'nowrap', f: t => ago(t.createdAt) + (t.raisedBy ? `<div class="small muted">${esc(t.raisedBy)}</div>` : '') },
      { h: '', cls: 'r nowrap', f: t => t.status === 'OPEN' ? `<button class="btn sm" data-st="${t.id}" data-to="IN_PROGRESS">Start</button> <button class="btn sm primary" data-rs="${t.id}">Resolve</button>` : t.status === 'IN_PROGRESS' ? `<button class="btn sm primary" data-rs="${t.id}">Resolve</button>` : `<button class="btn sm" data-st="${t.id}" data-to="OPEN">Reopen</button>` }],
      r.items, empty('No issues here', 'Brands report booth problems from their panel.'));
    $$('#tk-list [data-st]').forEach(b => b.onclick = async () => { try { await post('/tech/tickets/update', { id: +b.dataset.st, status: b.dataset.to }); draw(); refreshNav(); } catch (e) { toast(e.message, true); } });
    $$('#tk-list [data-rs]').forEach(b => b.onclick = () => formDialog('Resolve ticket #' + b.dataset.rs, [{ name: 'resolution', label: 'What was done?', type: 'textarea', placeholder: 'The brand sees this' }], async (v, m) => { await post('/tech/tickets/update', { id: +b.dataset.rs, status: 'RESOLVED', resolution: v.resolution }); m.close(); toast('Resolved.'); draw(); refreshNav(); }, 'Mark resolved'));
  }
  el.innerHTML = pageHead('Booth support', 'Problems brands report about their in-store booths. Take them through to resolved and keep booth status accurate.') + '<div class="tabs" id="tk-tabs"></div><div class="card flat" id="tk-list" style="margin-bottom:22px"></div>' + `
  <div class="card flat"><div class="card-head"><h3>All booths</h3><span class="muted small">Set a booth to maintenance while you work on it</span></div>${table([{ h: 'Booth', f: b => `<div class="t">${esc(b.name)}</div><div class="small muted">${esc(b.code)} · ${esc(b.city)}</div>` }, { h: 'Brand', f: b => esc(b.brand) }, { h: 'Open issues', cls: 'r', f: b => b.openTickets }, { h: 'Status', f: b => badge(b.status) },
    { h: '', cls: 'r', f: b => `<select data-b="${b.id}" aria-label="Status for ${esc(b.name)}" style="width:auto">${['ACTIVE', 'INACTIVE', 'MAINTENANCE'].map(s => `<option value="${s}"${s === b.status ? ' selected' : ''}>${STATUS[s][1]}</option>`).join('')}</select>` }], booths, empty('No booths yet'))}</div>`;
  $$('[data-b]', el).forEach(s => s.onchange = async () => { try { const r = await post('/tech/booths/status', { id: +s.dataset.b, status: s.value }); toast(r.message); reload(); } catch (e) { toast(e.message, true); } });
  await draw();
}

async function pageIntegrations(el) {
  const list = await api('/tech/integrations'), shown = new Set();
  const draw = () => {
    el.innerHTML = pageHead('Brand API integration', 'Connect each brand\'s website or app to FitNova. Brands call the API with their key; you configure, test and rotate it here.') + `<div class="grid g2">${list.map(i => `<div class="card"><div class="card-head" style="margin:-20px -20px 14px;border:0;padding-bottom:0"><div><h3>${esc(i.brand)}</h3><div class="small muted">${esc(i.platform || 'Website')} · ${i.siteUrl ? esc(i.siteUrl) : 'No address yet'}</div></div>${badge(i.status || 'NOT_CONNECTED')}</div>
      <dl class="kv"><dt>API key</dt><dd><span class="key">${shown.has(i.brandId) ? esc(i.apiKey) : '•'.repeat(10) + esc((i.apiKey || '').slice(-6))}</span> <button class="btn sm" data-sh="${i.brandId}">${shown.has(i.brandId) ? 'Hide' : 'Show'}</button></dd><dt>API calls</dt><dd>${int(i.calls)} · last ${ago(i.lastCall)}</dd><dt>Last test</dt><dd>${ago(i.lastCheck)}${i.checkNote ? `<div class="small muted">${esc(i.checkNote)}</div>` : ''}</dd></dl>
      <div class="actions" style="margin-top:14px"><button class="btn sm" data-cf="${i.brandId}">Configure</button><button class="btn sm primary" data-ts="${i.brandId}">Test connection</button><button class="btn sm danger" data-rk="${i.brandId}">Rotate key</button></div></div>`).join('')}</div>`;
    $$('[data-sh]', el).forEach(b => b.onclick = () => { const id = +b.dataset.sh; shown.has(id) ? shown.delete(id) : shown.add(id); draw(); });
    $$('[data-cf]', el).forEach(b => b.onclick = () => { const i = list.find(x => x.brandId == b.dataset.cf); formDialog('Configure ' + i.brand, [{ name: 'platform', label: 'Installed on', type: 'select', value: i.platform || 'Website', options: ['Website', 'Shopify', 'WooCommerce', 'Mobile app', 'Custom'] }, { name: 'siteUrl', label: 'Address', value: i.siteUrl || '', placeholder: 'https://brand.example' }],
      async (v, m) => { await post('/tech/integrations/save', { brandId: i.brandId, ...v }); m.close(); toast('Saved.'); reload(); }, 'Save'); });
    $$('[data-ts]', el).forEach(b => b.onclick = async () => { b.disabled = true; b.textContent = 'Testing…'; try { const r = await post('/tech/integrations/test', { brandId: +b.dataset.ts }); toast(r.message, r.status === 'ERROR'); } catch (e) { toast(e.message, true); } reload(); });
    $$('[data-rk]', el).forEach(b => b.onclick = async () => { const i = list.find(x => x.brandId == b.dataset.rk); if (await ask('Rotate the key for ' + i.brand + '?', 'The old key stops working immediately. Give the new key to the brand\'s developers.', 'Rotate key', true)) { try { await post('/tech/integrations/key', { brandId: i.brandId }); toast('New key issued.'); reload(); } catch (e) { toast(e.message, true); } } });
  };
  draw();
}

async function pageMl(el) {
  const d = await api('/tech/ml'), a = d.allTime, n = a.tight + a.trueToSize + a.loose, wk = d.weekly.map(w => ({ label: String(w.startDay).slice(5), value: pct(+w.trueN, +w.n) }));
  const active = d.models.find(m => m.status === 'ACTIVE');
  el.innerHTML = pageHead('Fit model', 'Monitor how well suggested sizes fit, and retrain the calibration when shoppers say sizes run tight or loose.') +
    (d.alert ? `<div class="notice warn"><div><b>True-to-size is ${d.trueRate30}% over the last 30 days</b>The alert level is ${d.thresholdPct}%. ${d.readyToRetrain ? 'Retraining on the new feedback below should help.' : 'Wait for more feedback before retraining.'}</div></div>` : '') + `
  <div class="grid g4" style="margin-bottom:16px">${stat(d.trueRate30 != null ? d.trueRate30 + '%' : 'n/a', 'True to size, 30 days', `${d.last30.total} response${d.last30.total == 1 ? '' : 's'}`, d.alert ? 'warn' : '')}${stat(int(d.feedbackTotal), 'Feedback collected', d.trueRateAll != null ? `${d.trueRateAll}% true to size overall` : 'None yet')}
    ${stat(d.avgMatchPct != null ? d.avgMatchPct + '%' : 'n/a', 'Average size match', d.lowMatchShare != null ? `${d.lowMatchShare}% of suggestions under 70%` : '')}${stat((d.calibrationCm >= 0 ? '+' : '') + d.calibrationCm + ' cm', 'Live calibration', `Model v${active ? active.version : 1}`)}</div>
  <div class="grid g-side" style="margin-bottom:16px"><div class="card"><h3>True to size by week</h3><p class="sub">Share of feedback saying the suggested size fit, last 8 weeks.</p>${wk.length ? lineChart(wk, { threshold: d.thresholdPct, label: 'True to size by week' }) : empty('No feedback yet', 'The chart fills in as shoppers rate their fit.')}</div>
    <div class="card"><h3>All feedback</h3><p class="sub">Since launch.</p>${n ? fitMeter(a.tight, a.trueToSize, a.loose) + fitLegend(a.tight, a.trueToSize, a.loose) : empty('No feedback yet')}
      <div class="notice info" style="margin:18px 0 0"><div class="small"><b>What retraining changes</b>${esc(d.pose)}</div></div></div></div>
  <div class="card" style="margin-bottom:16px"><div class="card-head" style="margin:-20px -20px 14px"><div><h3>Retrain calibration</h3><p class="sub" style="margin:2px 0 0">${d.newSinceModel} new feedback ${d.newSinceModel == 1 ? 'entry' : 'entries'} since model v${active ? active.version : 1} was trained.</p></div><div class="actions"><button class="btn" id="rt-pre">Preview</button><button class="btn primary" id="rt-go" ${d.readyToRetrain ? '' : 'disabled'}>Retrain &amp; activate</button></div></div>
    <p class="muted" style="margin:0" id="rt-out">${d.readyToRetrain ? 'Preview shows the new calibration before anything changes.' : 'At least 5 new feedback entries are needed. Each retrain moves the calibration by at most 2 cm.'}</p></div>
  <div class="grid g-side"><div class="card flat"><div class="card-head"><h3>Model versions</h3></div>${table([{ h: 'Version', f: m => `<span class="t">v${m.version}</span> ${m.status === 'ACTIVE' ? badge('ACTIVE').replace('Active', 'Live') : ''}` }, { h: 'Calibration', f: m => (m.adjustCm >= 0 ? '+' : '') + Number(m.adjustCm).toFixed(1) + ' cm' }, { h: 'Learned from', f: m => m.samples ? `${m.samples} entries<div class="small muted">${esc(m.note || '')}</div>` : '<span class="muted">Baseline</span>' }, { h: 'Trained', cls: 'nowrap', f: m => dateOf(m.createdAt) }, { h: '', cls: 'r nowrap', f: m => m.status === 'ACTIVE' ? '' : `<button class="btn sm" data-av="${m.id}">Make live</button>` }], d.models)}</div>
  <div class="card flat"><div class="card-head"><h3>By brand</h3></div>${table([{ h: 'Brand', f: b => esc(b.brand) }, { h: 'Responses', cls: 'r', f: b => b.n }, { h: 'True to size', cls: 'r', f: b => pct(+b.trueN, +b.n) + '%' }], d.byBrand, empty('No feedback yet'))}</div></div>`;
  const run = async preview => {
    try { const r = await post('/tech/ml/retrain', { preview }); if (preview) { $('#rt-out').innerHTML = `<b>Preview:</b> calibration ${r.previousCm >= 0 ? '+' : ''}${r.previousCm} cm &rarr; <b>${r.nextCm >= 0 ? '+' : ''}${r.nextCm} cm</b>. ${esc(r.note)}`; } else { toast(r.message); reload(); } }
    catch (e) { $('#rt-out').textContent = e.message; }
  };
  $('#rt-pre').onclick = () => run(true);
  $('#rt-go').onclick = async () => { if (await ask('Retrain and activate?', 'The new calibration applies to every size suggestion straight away. You can switch back to an earlier version.', 'Retrain')) run(false); };
  $$('[data-av]', el).forEach(b => b.onclick = async () => { try { const r = await post('/tech/ml/activate', { id: +b.dataset.av }); toast(r.message); reload(); } catch (e) { toast(e.message, true); } });
}

async function pageInfra(el) {
  const d = await api('/tech/infra'), j = d.jvm, memPct = Math.round(j.memUsedMb * 100 / j.memMaxMb), diskPct = Math.round((d.disk.totalGb - d.disk.freeGb) * 100 / d.disk.totalGb);
  el.innerHTML = pageHead('Infrastructure & servers', 'Live state of the FitNova server and database. Numbers are read when you open or refresh this page.', '<button class="btn" id="rf">Refresh</button>') + `
  <div class="card" style="margin-bottom:16px"><div class="grid g4">${d.services.map(s => `<div><div class="t"><span class="dot ${s.up ? 'up' : 'down'}"></span>${esc(s.name)}</div><div class="small muted" style="margin-left:17px">${esc(s.detail)}</div></div>`).join('')}</div></div>
  <div class="grid g4" style="margin-bottom:16px">${stat(uptime(d.server.uptimeSeconds), 'Server uptime', `Port ${esc(d.server.port)}`)}${stat(int(d.server.requests), 'Requests served', `${d.server.errors} error${d.server.errors == 1 ? '' : 's'} (${d.server.requests ? pct(d.server.errors, d.server.requests) : 0}%)`, d.server.errors ? 'warn' : 'ok')}${stat(int(d.server.sessions), 'Active sign-ins')}${stat(d.database.up ? d.database.latencyMs + ' ms' : 'Down', 'Database response', d.database.up ? esc(d.database.version) : 'Not reachable', d.database.up ? '' : 'warn')}</div>
  <div class="grid g2" style="margin-bottom:16px"><div class="card"><h3>Resources</h3><p class="sub">Java ${esc(j.java)} on ${esc(j.os)}</p>
    <div class="bar" style="grid-template-columns:80px 1fr 90px"><span>Memory</span><div class="track"><i style="width:${memPct}%"></i></div><b>${j.memUsedMb} / ${j.memMaxMb} MB</b></div><div class="bar" style="grid-template-columns:80px 1fr 90px;margin-top:10px"><span>Disk</span><div class="track"><i style="width:${diskPct}%"></i></div><b>${d.disk.freeGb} GB free</b></div>
    <dl class="kv" style="margin-top:16px"><dt>CPU cores</dt><dd>${j.cpus}</dd><dt>Threads</dt><dd>${j.threads}</dd><dt>System load</dt><dd>${j.load == null ? 'n/a' : j.load}</dd></dl></div>
  <div class="card flat"><div class="card-head"><h3>Database tables</h3></div>${d.database.up ? table([{ h: 'Table', f: r => `<code>${esc(r[0])}</code>` }, { h: 'Rows', cls: 'r', f: r => int(r[1]) }], Object.entries(d.database.tables)) : empty('Database not reachable')}</div></div>
  <div class="card flat"><div class="card-head"><h3>Recent server errors</h3><span class="muted small">Since the server started</span></div>${table([{ h: 'When', cls: 'nowrap', f: e => ago(e.at) }, { h: 'Endpoint', f: e => `<code>${esc(e.path)}</code>` }, { h: 'Message', f: e => esc(e.message) }], d.recentErrors, empty('No errors', 'The server has not logged a failure since it started.'))}</div>`;
  $('#rf').onclick = reload;
}

// -------------------------------------------------------------------- start
startPanel({
  theme: 'company', brandName: 'AZITA Nexus', panelName: 'AZITA Nexus Console', roles: ['AZITA_ADMIN', 'AZITA_TECH'],
  headline: 'Run FitNova,<br><em>end to end.</em>', intro: 'Partner brands, platform rules and user accounts for AZITA admins. Booths, integrations, the fit model and servers for the tech team.',
  points: ['Brand onboarding with contracts and booth limits', 'Privacy controls with an audit trail', 'Fit model monitoring and retraining'], loginHelp: 'For AZITA staff only.', footer: 'Shoppers and brand admins sign in elsewhere.',
  tag: u => [u.role === 'AZITA_ADMIN' ? 'Administration' : 'Technical operations', u.fullName], roleLabel: u => u.role === 'AZITA_ADMIN' ? 'AZITA admin' : 'AZITA tech', home: u => u.role === 'AZITA_ADMIN' ? 'analytics' : 'tech-home',
  pages: [
    { id: 'analytics', label: 'Platform analytics', group: 'Platform', icon: 'chart', roles: ADMIN, render: pageAnalytics },
    { id: 'users', label: 'User accounts', group: 'Platform', icon: 'users', roles: ADMIN, render: pageUsers },
    { id: 'brands', label: 'Partner brands', group: 'Partners', icon: 'building', roles: ADMIN, render: pageBrands },
    { id: 'contracts', label: 'Contracts', group: 'Partners', icon: 'doc', roles: ADMIN, render: pageContracts },
    { id: 'settings', label: 'Platform settings', group: 'Governance', icon: 'gear', roles: ADMIN, render: pageSettings },
    { id: 'privacy', label: 'Privacy & security', group: 'Governance', icon: 'shield', roles: ADMIN, render: pagePrivacy },
    { id: 'tech-home', label: 'Overview', group: 'Operations', icon: 'home', roles: TECH, render: pageTechHome },
    { id: 'tickets', label: 'Booth support', group: 'Operations', icon: 'ticket', roles: TECH, render: pageTickets, count: () => api('/tech/tickets?status=OPEN').then(r => r.items.length) },
    { id: 'integrations', label: 'Brand API integration', group: 'Platform tech', icon: 'plug', roles: TECH, render: pageIntegrations },
    { id: 'ml', label: 'Fit model', group: 'Platform tech', icon: 'cpu', roles: TECH, render: pageMl },
    { id: 'infra', label: 'Infrastructure', group: 'Platform tech', icon: 'server', roles: TECH, render: pageInfra }
  ]
});
