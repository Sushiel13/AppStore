import { loadApi, isMock } from './api.js';
import { $, esc, approx, today, saveMyToken, forgetMyToken, favourites, toggleFavourite, rememberVisit, fmtWait, serviceOf, waitingOf, estimate, chairSVG, qrSVG, toast, friendlyError, chime, shopUrl } from './common.js';

const params = new URLSearchParams(location.search);
const code = (params.get('s') || '').trim().toUpperCase();
const tvMode = params.has('tv');
const keep = isMock() ? '&mock=1' : '';
if (isMock()) {
  $('#barberLink').href = 'app.html?mock=1';
  $('#findLink').href = $('#allShops').href = 'find.html?mock=1';
}

let api, shop, entries = [], me = null, loadedShop = false, loadedQueue = false, busy = false;
let lastStatus = null, lastAhead = null;
const entryKey = () => `bq-entry-${code}-${today()}`;
const myEntryId = () => localStorage.getItem(entryKey());

function setStatus(text) {
  const s = $('#status');
  s.hidden = !text;
  s.textContent = text || '';
}

if (!code && !params.has('enter')) {
  location.replace('find.html' + (isMock() ? '?mock=1' : ''));
} else if (!code) {
  $('#codeForm').hidden = false;
  setStatus('');
  $('#shopSub').textContent = 'See free chairs and the live wait at your barber shop, and join the queue from your phone.';
  $('#codeForm').addEventListener('submit', (e) => {
    e.preventDefault();
    const c = $('#codeIn').value.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
    if (c) location.search = '?s=' + encodeURIComponent(c) + keep;
  });
} else {
  start();
}

async function start() {
  if (tvMode) {
    document.body.classList.add('tv');
    $('#page').hidden = true;
    $('#tv').hidden = false;
    $('#tv').innerHTML = '<div class="tvwrap"><p style="font-size:3vh">Loading…</p></div>';
    try { await navigator.wakeLock?.request('screen'); } catch {}
  }
  const timer = setTimeout(() => { if (!loadedShop) setStatus('Still connecting… check your internet.'); }, 10000);
  try {
    api = await loadApi();
  } catch (e) {
    clearTimeout(timer);
    setStatus(friendlyError(e));
    return;
  }
  api.onUser((u) => { me = u; render(); });
  api.watchShop(code, (s) => { shop = s; loadedShop = true; clearTimeout(timer); render(); }, (e) => setStatus(friendlyError(e)));
  api.watchQueue(code, today(), (list) => { entries = list; loadedQueue = true; render(); }, (e) => setStatus(friendlyError(e)));
  setInterval(render, 30000);
}

function mine() {
  const id = myEntryId();
  const list = entries.filter((e) => (me ? e.uid === me.uid && !e.walkin : id && e.id === id));
  return list.sort((a, b) => b.joinedAt - a.joinedAt)[0] || null;
}

function render() {
  if (!loadedShop) return;
  if (!shop) {
    setStatus(`No shop found with code ${code}. Check the code and try again.`);
    $('#codeForm').hidden = false;
    $('#codeIn').value = code;
    if (tvMode) $('#tv').innerHTML = '<div class="tvwrap"><p style="font-size:3vh">Shop not found.</p></div>';
    return;
  }
  if (tvMode) return renderTV();
  document.title = shop.name + ' · Queue';
  $('#shopName').textContent = shop.name;
  $('#shopSub').textContent = shop.area ? shop.area + ' · live chairs and waiting time' : 'Live chairs and waiting time';
  rememberVisit(code);
  const fav = favourites().includes(code);
  $('#favBtn').hidden = false;
  $('#favBtn').textContent = fav ? '★ Saved' : '☆ Save shop';
  $('#favBtn').setAttribute('aria-pressed', fav);
  const pill = $('#openPill');
  pill.hidden = false;
  pill.className = 'pill ' + (shop.open ? 'open' : 'closed');
  pill.textContent = shop.open ? 'Open now' : 'Closed';
  setStatus('');
  $('#codeForm').hidden = true;
  $('#board').hidden = false;
  $('#main').hidden = false;

  const chairs = shop.chairs || [];
  const waiting = waitingOf(entries);
  const { map, next } = estimate(shop, waiting);
  $('#sFree').textContent = chairs.filter((c) => c.status === 'free').length;
  $('#sWait').textContent = loadedQueue ? waiting.length : '–';
  $('#sEta').textContent = !shop.open ? 'Closed' : next == null ? 'On break' : next < 60000 ? 'No wait' : fmtWait(next);
  $('#chairs').innerHTML = chairs.map((c, i) => {
    const label = c.status === 'free' ? 'Free' : c.status === 'busy' ? 'Busy' : 'On break';
    const left = c.status === 'busy' ? (c.startedAt || 0) + serviceOf(shop, c.service).mins * 60000 - Date.now() : 0;
    const who = c.status === 'busy' ? `Token #${esc(c.token)} · about ${esc(fmtWait(Math.max(60000, left)))} left` : c.status === 'free' ? 'Ready now' : 'Back soon';
    return `<div class="chair">${chairSVG(c.status)}<div class="nm"><span>Chair ${i + 1}</span><span class="pill ${c.status}">${label}</span></div><div class="who">${who}</div></div>`;
  }).join('');

  // Services list for the join form (keep the user's choice)
  const sel = $('#jSvc');
  const cur = sel.value;
  sel.innerHTML = (shop.services || []).map((s) => `<option value="${esc(s.id)}">${esc(s.name)} · ${esc(s.mins)} min${s.price ? ' · ₹' + esc(s.price) : ''}</option>`).join('');
  if (cur && [...sel.options].some((o) => o.value === cur)) sel.value = cur;

  const my = mine();
  const active = my && (my.status === 'waiting' || my.status === 'serving');
  const finished = my && !active && my.status !== 'left';
  $('#tokenCard').hidden = !active;
  $('#doneCard').hidden = !finished;
  $('#joinCard').hidden = active || finished || !shop.open;
  $('#closedCard').hidden = active || finished || shop.open;

  if (active) {
    $('#tNum').textContent = '#' + my.token;
    if (my.status === 'serving') {
      $('#tLine').textContent = `It’s your turn: chair ${my.chair || ''}`;
      $('#tSub').textContent = 'Please go to the chair now.';
      $('#leaveBtn').hidden = true;
    } else {
      const ahead = waiting.findIndex((e) => e.id === my.id);
      $('#tLine').textContent = ahead <= 0 ? 'You’re next' : `${ahead} ${ahead === 1 ? 'person' : 'people'} ahead of you`;
      const wt = map[my.id] ?? 0;
      $('#tSub').textContent = (wt < 60000 ? 'A chair is free now, please come in' : `About ${fmtWait(wt)} wait`) + ` · ${serviceOf(shop, my.service).name}`;
      $('#leaveBtn').hidden = false;
      if (lastAhead !== null && ahead === 0 && lastAhead > 0) alertMe('You’re next!', `Token #${my.token}: please come to ${shop.name}.`);
      lastAhead = ahead;
    }
    if (lastStatus === 'waiting' && my.status === 'serving') alertMe('It’s your turn!', `Token #${my.token}: chair ${my.chair || ''} at ${shop.name}.`);
    lastStatus = my.status;
  } else if (finished) {
    $('#doneTitle').textContent = my.status === 'noshow' ? 'You missed your turn' : 'Thanks for visiting';
    $('#doneText').textContent = my.status === 'noshow'
      ? `Token #${my.token} was called but you weren’t there. You can join again.`
      : `Token #${my.token} is done. See you next time!`;
  }

  $('#queue').innerHTML = !loadedQueue
    ? '<li class="empty">Loading…</li>'
    : waiting.length
      ? waiting.map((e) => {
          const isMe = my && e.id === my.id;
          const name = isMe ? esc(e.name) + ' (you)' : esc((e.name || '?').slice(0, 1).toUpperCase()) + '•••';
          return `<li class="${isMe ? 'mine' : ''}"><span class="t">#${esc(e.token)}</span><span><b>${name}</b><br><span class="s">${esc(serviceOf(shop, e.service).name)}</span></span><span class="w">${esc(approx(map[e.id] ?? 0))}</span></li>`;
        }).join('')
      : '<li class="empty">No one waiting. Walk right in.</li>';
}

function alertMe(title, body) {
  chime();
  toast(title + ' ' + body, 8000);
  const t = document.title;
  document.title = '🔔 ' + title;
  setTimeout(() => (document.title = t), 15000);
  try {
    if ('Notification' in window && Notification.permission === 'granted') new Notification(title, { body, icon: 'icon.svg' });
  } catch {}
}

$('#joinForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  if (busy || !api) return;
  const name = $('#jName').value.trim().slice(0, 30);
  if (!name) return;
  busy = true;
  $('#joinBtn').disabled = true;
  $('#joinErr').textContent = '';
  try {
    try { if ('Notification' in window && Notification.permission === 'default') Notification.requestPermission(); } catch {}
    chime.ctx?.resume?.();
    const u = await api.ensureUser();
    me = u;
    const r = await api.joinQueue(code, { name, service: $('#jSvc').value, uid: u.uid, walkin: false });
    localStorage.setItem(entryKey(), r.id);
    saveMyToken(code, r.id, r.token);
    localStorage.setItem('bq-name', name);
    lastStatus = 'waiting';
    lastAhead = null;
    toast(`You’re in! Token #${r.token}`);
    render();
  } catch (err) {
    $('#joinErr').textContent = friendlyError(err);
  } finally {
    busy = false;
    $('#joinBtn').disabled = false;
  }
});
try { $('#jName').value = localStorage.getItem('bq-name') || ''; } catch {}

$('#leaveBtn').addEventListener('click', async () => {
  const my = mine();
  if (!my || busy) return;
  busy = true;
  try {
    await api.updateEntry(code, my.id, { status: 'left' });
    localStorage.removeItem(entryKey());
    forgetMyToken(code);
    toast('You’ve left the queue.');
  } catch (err) {
    toast(friendlyError(err));
  } finally {
    busy = false;
  }
});

$('#favBtn').addEventListener('click', () => {
  toast(toggleFavourite(code) ? 'Shop saved. Find it at the top of All shops.' : 'Removed from saved shops.');
  render();
});

$('#againBtn').addEventListener('click', () => {
  localStorage.removeItem(entryKey());
  forgetMyToken(code);
  const my = mine();
  if (my) my.status = 'left';
  render();
});

function renderTV() {
  const chairs = shop.chairs || [];
  const waiting = waitingOf(entries);
  const { map, next } = estimate(shop, waiting);
  const link = shopUrl(code) + keep;
  $('#tv').innerHTML = `<div class="tvwrap">
    <div class="tvhead"><h1>${esc(shop.name)}</h1><div style="font-size:3vh;text-align:right">${shop.open ? (next == null ? 'All chairs on break' : next < 60000 ? '<b>No wait</b>: walk in' : `Wait now: <b>${esc(fmtWait(next))}</b>`) : 'Closed'}<br><span style="opacity:.7">${esc(new Date().toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' }))}</span></div></div>
    <div class="tvgrid">
      <div class="tvchairs">${chairs.map((c, i) => `<div class="tvc ${c.status}"><div class="l">Chair ${i + 1}</div><div class="tk">${c.status === 'busy' ? '#' + esc(c.token) : c.status === 'free' ? 'Free' : '—'}</div><div class="st">${c.status === 'busy' ? esc(serviceOf(shop, c.service).name) : c.status === 'free' ? 'Ready' : 'On break'}</div></div>`).join('')}</div>
      <div class="tvnext"><h2>Next up</h2><ol>${waiting.slice(0, 6).map((e) => `<li>#${esc(e.token)}<span>${esc(approx(map[e.id] ?? 0))}</span></li>`).join('') || '<li style="font-size:3vh">No one waiting</li>'}</ol>${waiting.length > 6 ? `<p style="font-size:2.4vh;opacity:.75">+${waiting.length - 6} more waiting</p>` : ''}</div>
    </div>
    <div class="tvfoot"><div>Scan to join the queue from your phone<br><b style="font-size:4vh;letter-spacing:.05em">Code ${esc(code)}</b></div><div class="qr">${qrSVG(link)}</div></div>
  </div>`;
}
