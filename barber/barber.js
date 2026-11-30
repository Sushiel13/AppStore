import { loadApi, isMock } from './api.js';
import { $, $$, esc, approx, today, fmtWait, fmtTime, rupees, serviceOf, waitingOf, estimate, chairSVG, qrSVG, toast, friendlyError, shopUrl, DEFAULT_SERVICES } from './common.js';

const keep = isMock() ? '&mock=1' : '';
if (isMock()) { $('#custLink').href = 'index.html?mock=1'; $('#kioskLink').href = 'kiosk.html?mock=1'; }
const views = ['loadView', 'authView', 'setupView', 'dash'];
const show = (id) => views.forEach((v) => ($('#' + v).hidden = v !== id));

let api, user = null, shop = null, shopId = null, entries = [], unsub = [], busy = false, signUpMode = false, tab = 'queue';

const chairOpts = (sel, n) => { sel.innerHTML = Array.from({ length: 12 }, (_, i) => `<option value="${i + 1}">${i + 1}</option>`).join(''); sel.value = String(n); };

// ---------- service editor (setup + settings) ----------
function svcRow(s = { name: '', mins: 15, price: '' }) {
  const d = document.createElement('div');
  d.className = 'svc';
  d.dataset.id = s.id || '';
  d.innerHTML = `<input aria-label="Service name" maxlength="30" value="${esc(s.name)}" placeholder="Service">
    <input aria-label="Minutes" type="number" inputmode="numeric" min="1" max="240" value="${esc(s.mins)}">
    <input aria-label="Price in rupees" type="number" inputmode="numeric" min="0" max="100000" value="${esc(s.price)}">
    <button type="button" class="x" aria-label="Remove service">×</button>`;
  d.querySelector('.x').onclick = () => d.remove();
  return d;
}
function fillSvcs(box, list) { box.innerHTML = ''; list.forEach((s) => box.appendChild(svcRow(s))); }
function readSvcs(box) {
  const used = new Set();
  const out = [];
  for (const r of $$('.svc', box)) {
    const [n, m, p] = $$('input', r).map((i) => i.value.trim());
    if (!n) continue;
    let id = r.dataset.id || n.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 20) || 's';
    while (used.has(id)) id += '2';
    used.add(id);
    out.push({ id, name: n.slice(0, 30), mins: Math.min(240, Math.max(1, Math.round(+m || 15))), price: Math.max(0, Math.round(+p || 0)) });
  }
  if (!out.length) throw new Error('Add at least one service.');
  return out;
}
$('#setupAdd').onclick = () => $('#setupSvcs').appendChild(svcRow());
$('#setAdd').onclick = () => $('#setSvcs').appendChild(svcRow());

// ---------- start ----------
(async () => {
  try {
    api = await loadApi();
  } catch (e) {
    $('#loadMsg').textContent = friendlyError(e);
    return;
  }
  api.onUser(async (u) => {
    user = u && !u.anon ? u : null;
    stopWatching();
    if (!user) { setAuthMode(false); show('authView'); return; }
    show('loadView');
    $('#loadMsg').textContent = 'Opening your shop…';
    try {
      const s = await api.findMyShop(user.uid);
      if (s) watch(s.id);
      else openSetup();
    } catch (e) {
      $('#loadMsg').textContent = friendlyError(e);
    }
  });
  setInterval(() => shop && renderDash(), 30000);
})();

function stopWatching() { unsub.forEach((f) => f && f()); unsub = []; shop = null; shopId = null; entries = []; }

function watch(id) {
  shopId = id;
  unsub.push(api.watchShop(id, (s) => {
    shop = s;
    if (!s) return;
    if (s.listed === undefined) api.updateShop(id, { listed: true }).catch(() => {});
    show('dash');
    renderDash();
  }, (e) => toast(friendlyError(e))));
  unsub.push(api.watchQueue(id, today(), (list) => { entries = list; if (shop) renderDash(); }, (e) => toast(friendlyError(e))));
}

// ---------- auth ----------
function setAuthMode(up) {
  signUpMode = up;
  $('#tabIn').setAttribute('aria-selected', !up);
  $('#tabUp').setAttribute('aria-selected', up);
  $('#authBtn').textContent = up ? 'Create account' : 'Sign in';
  $('#aPw').autocomplete = up ? 'new-password' : 'current-password';
  $('#forgot').hidden = up;
  $('#authErr').textContent = '';
}
$('#tabIn').onclick = () => setAuthMode(false);
$('#tabUp').onclick = () => setAuthMode(true);
$('#authForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  if (busy) return;
  busy = true;
  $('#authBtn').disabled = true;
  $('#authErr').textContent = '';
  const email = $('#aEmail').value.trim(), pw = $('#aPw').value;
  try {
    if (signUpMode) await api.signUp(email, pw);
    else await api.signIn(email, pw);
  } catch (err) {
    $('#authErr').textContent = friendlyError(err);
  } finally {
    busy = false;
    $('#authBtn').disabled = false;
  }
});
$('#forgot').onclick = async (e) => {
  e.preventDefault();
  const email = $('#aEmail').value.trim();
  if (!email) { $('#authErr').textContent = 'Type your email above first.'; return; }
  try { await api.resetPassword(email); toast('Password reset email sent. Check your inbox.'); }
  catch (err) { $('#authErr').textContent = friendlyError(err); }
};
$$('.signout').forEach((b) => (b.onclick = async (e) => { e.preventDefault(); await api.signOut(); toast('Signed out.'); }));

// ---------- setup ----------
function openSetup() {
  show('setupView');
  chairOpts($('#sChairs'), 2);
  fillSvcs($('#setupSvcs'), DEFAULT_SERVICES);
}
$('#setupForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  if (busy) return;
  $('#setupErr').textContent = '';
  try {
    const services = readSvcs($('#setupSvcs'));
    busy = true;
    const n = +$('#sChairs').value;
    const id = await api.createShop({
      ownerUid: user.uid,
      name: $('#sName').value.trim().slice(0, 40),
      area: $('#sArea').value.trim().slice(0, 40),
      open: true,
      listed: true,
      chairs: Array.from({ length: n }, () => ({ status: 'free' })),
      services,
      nextToken: 0,
      tokenDay: today(),
    });
    toast('Your shop is ready and open.');
    tab = 'share';
    watch(id);
  } catch (err) {
    $('#setupErr').textContent = friendlyError(err);
  } finally {
    busy = false;
  }
});

// ---------- dashboard ----------
function renderDash() {
  const chairs = shop.chairs || [];
  const waiting = waitingOf(entries);
  const { map, next } = estimate(shop, waiting);
  const freeIdx = chairs.findIndex((c) => c.status === 'free');

  $('#dName').textContent = shop.name;
  $('#dSub').textContent = `Shop code ${shopId}${shop.area ? ' · ' + shop.area : ''}`;
  $('#openSw').setAttribute('aria-checked', !!shop.open);
  $('#openTxt').textContent = shop.open ? 'Open' : 'Closed';
  $('#sFree').textContent = chairs.filter((c) => c.status === 'free').length;
  $('#sWait').textContent = waiting.length;
  $('#sEta').textContent = next == null ? 'All on break' : next < 60000 ? 'No wait' : fmtWait(next);

  $('#chairs').innerHTML = chairs.map((c, i) => {
    const label = c.status === 'free' ? 'Free' : c.status === 'busy' ? 'Busy' : 'On break';
    let who, acts;
    if (c.status === 'busy') {
      const left = (c.startedAt || 0) + serviceOf(shop, c.service).mins * 60000 - Date.now();
      who = `#${esc(c.token)} ${esc(c.name)} · ${esc(serviceOf(shop, c.service).name)} · ${left > 0 ? '~' + esc(fmtWait(left)) + ' left' : 'over time'}`;
      acts = `<button class="b red" data-a="done" data-i="${i}">Done</button>`;
    } else {
      who = c.status === 'free' ? (waiting.length ? `Next: #${esc(waiting[0].token)} ${esc(waiting[0].name)}` : 'No one waiting') : 'On break';
      acts = `<button class="b" data-a="next" data-i="${i}" ${c.status !== 'free' || !waiting.length ? 'disabled' : ''}>Call next</button>
              <button class="b ghost sm" data-a="brk" data-i="${i}">${c.status === 'break' ? 'Back' : 'Break'}</button>`;
    }
    return `<div class="chair">${chairSVG(c.status)}<div class="nm"><span>Chair ${i + 1}</span><span class="pill ${c.status}">${label}</span></div><div class="who">${who}</div><div class="acts">${acts}</div></div>`;
  }).join('');

  const wsel = $('#wSvc'), cur = wsel.value;
  wsel.innerHTML = (shop.services || []).map((s) => `<option value="${esc(s.id)}">${esc(s.name)} · ${esc(s.mins)} min</option>`).join('');
  if (cur && [...wsel.options].some((o) => o.value === cur)) wsel.value = cur;

  $('#queue').innerHTML = waiting.length
    ? waiting.map((e) => `<li><span class="t">#${esc(e.token)}</span><span><b>${esc(e.name)}</b><br><span class="s">${esc(serviceOf(shop, e.service).name)} · ${e.walkin ? 'walk-in' : 'joined online'} ${esc(fmtTime(e.joinedAt))}</span></span><span class="w">${esc(approx(map[e.id] ?? 0))}</span>
        <div class="acts"><button class="b sm" data-a="serve" data-id="${esc(e.id)}" ${freeIdx < 0 ? 'disabled' : ''}>Serve</button><button class="b ghost sm" data-a="noshow" data-id="${esc(e.id)}">No-show</button></div></li>`).join('')
    : '<li class="empty">No one waiting.</li>';

  // Share
  const link = shopUrl(shopId) + keep;
  if ($('#link').textContent !== link) {
    $('#link').textContent = link;
    $('#qr').innerHTML = qrSVG(shopUrl(shopId));
    $('#code').textContent = shopId;
    $('#waShare').href = 'https://wa.me/?text=' + encodeURIComponent(`See the live queue at ${shop.name} and get your token: ${shopUrl(shopId)}`);
    $('#tvLink').href = link + '&tv=1';
  }

  // Today
  const fin = entries.filter((e) => e.status === 'done').sort((a, b) => (b.doneAt || 0) - (a.doneAt || 0));
  const waits = fin.filter((e) => e.calledAt).map((e) => e.calledAt - e.joinedAt);
  const avgWait = waits.length ? waits.reduce((a, b) => a + b, 0) / waits.length : 0;
  const revenue = fin.reduce((s, e) => s + (serviceOf(shop, e.service).price || 0), 0);
  const noshow = entries.filter((e) => e.status === 'noshow').length;
  const online = entries.filter((e) => !e.walkin && e.status !== 'left').length;
  $('#kpis').innerHTML = [
    [fin.length, 'customers served'],
    [rupees(revenue), 'estimated takings'],
    [waits.length ? (avgWait < 60000 ? 'Under 1 min' : fmtWait(avgWait)) : '–', 'average wait'],
    [online, 'joined online'],
    [noshow, 'no-shows'],
  ].map(([v, l]) => `<div class="kpi"><b>${esc(v)}</b><span>${l}</span></div>`).join('');
  $('#doneRows').innerHTML = fin.length
    ? fin.map((e) => `<tr><td>#${esc(e.token)}</td><td>${esc(e.name)}</td><td>${esc(serviceOf(shop, e.service).name)}</td><td class="n">${e.calledAt ? esc(e.calledAt - e.joinedAt < 60000 ? 'Under 1 min' : fmtWait(e.calledAt - e.joinedAt)) : '–'}</td><td class="n">${esc(fmtTime(e.doneAt))}</td></tr>`).join('')
    : '<tr><td colspan="5" class="empty">No one finished yet today.</td></tr>';

  // Settings form: fill once per open of the tab
  if (tab !== 'settings' || !$('#setForm').dataset.filled) fillSettings();
  showTab(tab);
}

function fillSettings() {
  $('#eName').value = shop.name || '';
  $('#eArea').value = shop.area || '';
  $('#eListed').checked = shop.listed !== false;
  chairOpts($('#eChairs'), (shop.chairs || []).length || 1);
  fillSvcs($('#setSvcs'), shop.services || DEFAULT_SERVICES);
  $('#who').textContent = user?.email || '';
  $('#setForm').dataset.filled = tab === 'settings' ? '1' : '';
}

function showTab(t) {
  tab = t;
  $$('#dTabs button').forEach((b) => b.setAttribute('aria-selected', b.dataset.tab === t));
  $$('[data-panel]').forEach((p) => (p.hidden = p.dataset.panel !== t));
}
$('#dTabs').addEventListener('click', (e) => {
  const b = e.target.closest('button[data-tab]');
  if (!b) return;
  if (b.dataset.tab === 'settings') { tab = 'settings'; fillSettings(); }
  else $('#setForm').dataset.filled = '';
  showTab(b.dataset.tab);
});

async function run(fn, ok) {
  if (busy) return;
  busy = true;
  try { await fn(); if (ok) toast(ok); }
  catch (e) { toast(friendlyError(e)); }
  finally { busy = false; }
}

function assign(i, e) {
  const chairs = [...shop.chairs];
  const now = Date.now();
  chairs[i] = { status: 'busy', entryId: e.id, name: e.name, token: e.token, service: e.service, startedAt: now };
  return api.save({ shop: { id: shopId, patch: { chairs } }, entries: [{ shopId, id: e.id, patch: { status: 'serving', chair: i + 1, calledAt: now } }] });
}

document.addEventListener('click', (ev) => {
  const b = ev.target.closest('button[data-a]');
  if (!b || !shop) return;
  const a = b.dataset.a, i = +b.dataset.i;
  const waiting = waitingOf(entries);
  if (a === 'next') return run(() => waiting[0] && assign(i, waiting[0]), waiting[0] && `Calling #${waiting[0].token} ${waiting[0].name} to chair ${i + 1}`);
  if (a === 'serve') {
    const e = entries.find((x) => x.id === b.dataset.id);
    const f = shop.chairs.findIndex((c) => c.status === 'free');
    if (e && f >= 0) return run(() => assign(f, e), `Calling #${e.token} ${e.name} to chair ${f + 1}`);
    return;
  }
  if (a === 'done') {
    const c = shop.chairs[i];
    const chairs = [...shop.chairs];
    chairs[i] = { status: 'free' };
    const list = c.entryId && entries.some((x) => x.id === c.entryId) ? [{ shopId, id: c.entryId, patch: { status: 'done', doneAt: Date.now() } }] : [];
    return run(() => api.save({ shop: { id: shopId, patch: { chairs } }, entries: list }), `#${c.token} done`);
  }
  if (a === 'brk') {
    const chairs = [...shop.chairs];
    chairs[i] = { status: chairs[i].status === 'break' ? 'free' : 'break' };
    return run(() => api.updateShop(shopId, { chairs }));
  }
  if (a === 'noshow') {
    const e = entries.find((x) => x.id === b.dataset.id);
    if (e) return run(() => api.updateEntry(shopId, e.id, { status: 'noshow' }), `#${e.token} marked no-show`);
  }
});

$('#openSw').onclick = () => run(() => api.updateShop(shopId, { open: !shop.open }), shop.open ? 'Shop closed: no one new can join online.' : 'Shop open: customers can join.');

$('#walkForm').addEventListener('submit', (e) => {
  e.preventDefault();
  const name = $('#wName').value.trim().slice(0, 30);
  if (!name) return;
  run(async () => {
    const r = await api.joinQueue(shopId, { name, service: $('#wSvc').value, uid: user.uid, walkin: true });
    $('#wName').value = '';
    toast(`${name} added: token #${r.token}`);
  });
});

$('#setForm').addEventListener('submit', (e) => {
  e.preventDefault();
  $('#setErr').textContent = '';
  let services;
  try { services = readSvcs($('#setSvcs')); } catch (err) { $('#setErr').textContent = err.message; return; }
  const n = +$('#eChairs').value;
  let chairs = [...(shop.chairs || [])];
  if (n < chairs.length) {
    if (chairs.slice(n).some((c) => c.status === 'busy')) { $('#setErr').textContent = 'Finish the customers in the chairs you’re removing first.'; return; }
    chairs = chairs.slice(0, n);
  }
  while (chairs.length < n) chairs.push({ status: 'free' });
  run(() => api.updateShop(shopId, { name: $('#eName').value.trim().slice(0, 40), area: $('#eArea').value.trim().slice(0, 40), listed: $('#eListed').checked, services, chairs }), 'Settings saved.');
});

$('#copyLink').onclick = async () => {
  const link = shopUrl(shopId);
  try { await navigator.clipboard.writeText(link); toast('Link copied.'); }
  catch {
    const r = document.createRange();
    r.selectNodeContents($('#link'));
    getSelection().removeAllRanges();
    getSelection().addRange(r);
    toast('Press and hold to copy the link.');
  }
};
