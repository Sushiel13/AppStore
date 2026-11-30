import { loadApi, isMock } from './api.js';
import { $, esc, today, fmtWait, serviceOf, waitingOf, estimate, friendlyError, toast, myTokens, favourites, toggleFavourite, recentShops } from './common.js';

const keep = isMock() ? '&mock=1' : '';
const shopLink = (code) => `index.html?s=${encodeURIComponent(code)}${keep}`;
if (isMock()) $('#barberLink').href = 'app.html?mock=1';

let api, shops = [], loaded = false;
const queues = new Map(); // code -> { entries, unsub }
const extraShops = new Map(); // shops opened by code that aren't listed

$('#codeForm').addEventListener('submit', (e) => {
  e.preventDefault();
  const c = $('#codeIn').value.trim().toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (c) location.href = shopLink(c);
});
$('#q').addEventListener('input', render);
try { $('#q').value = sessionStorage.getItem('bq-q') || ''; } catch {}

(async () => {
  const timer = setTimeout(() => { if (!loaded) setStatus('Still connecting… check your internet.'); }, 10000);
  try {
    api = await loadApi();
  } catch (e) {
    clearTimeout(timer);
    setStatus(friendlyError(e));
    $('#shops').innerHTML = '';
    return;
  }
  api.watchShops((list) => { shops = list; loaded = true; clearTimeout(timer); setStatus(''); render(); }, (e) => setStatus(friendlyError(e)));
  // Shops the customer has a token at, saved, or visited, even if not listed
  const codes = new Set([...myTokens().map((t) => t.code), ...favourites(), ...recentShops()]);
  codes.forEach((c) => api.watchShop(c, (s) => { if (s) extraShops.set(c, s); else extraShops.delete(c); render(); }));
  setInterval(render, 30000);
})();

function setStatus(t) { $('#status').hidden = !t; $('#status').textContent = t || ''; }

function allShops() {
  const m = new Map(shops.map((s) => [s.id, s]));
  for (const [c, s] of extraShops) if (!m.has(c)) m.set(c, s);
  return m;
}

// Keep live queue listeners only for the shops on screen (max 40).
function watchQueues(codes) {
  const want = new Set(codes.slice(0, 40));
  for (const [c, q] of queues) if (!want.has(c)) { q.unsub?.(); queues.delete(c); }
  for (const c of want) {
    if (queues.has(c)) continue;
    const q = { entries: null };
    queues.set(c, q);
    q.unsub = api.watchQueue(c, today(), (list) => { q.entries = list; render(); }, () => {});
  }
}

function info(shop) {
  const chairs = shop.chairs || [];
  const free = chairs.filter((c) => c.status === 'free').length;
  const entries = queues.get(shop.id)?.entries;
  const waiting = entries ? waitingOf(entries) : null;
  const est = waiting ? estimate(shop, waiting) : null;
  return { chairs, free, entries, waiting, est };
}

function shopCard(shop, fav) {
  const { chairs, free, waiting, est } = info(shop);
  const wait = !shop.open ? 'Closed now' : !est ? '…' : est.next == null ? 'Chairs on break' : est.next < 60000 ? 'No wait' : `~${fmtWait(est.next)} wait`;
  return `<article class="shop">
    <div class="shop-top">
      <div><h3>${esc(shop.name)}</h3><p class="s">${esc(shop.area || 'Code ' + shop.id)}</p></div>
      <button class="star" data-fav="${esc(shop.id)}" aria-pressed="${fav}" aria-label="${fav ? 'Remove from saved shops' : 'Save shop'}">${fav ? '★' : '☆'}</button>
    </div>
    <div class="shop-stats">
      <span class="pill ${shop.open ? 'open' : 'closed'}">${shop.open ? 'Open' : 'Closed'}</span>
      <span class="${free ? 'avail' : 'none'}"><b>${free}</b> of ${chairs.length} chairs free</span>
      <span><b>${waiting ? waiting.length : '…'}</b> waiting</span>
    </div>
    <p class="big-wait${shop.open && est && est.next != null && est.next < 60000 ? ' go' : ''}">${esc(wait)}</p>
    <a class="b red" href="${shopLink(shop.id)}">${shop.open ? 'See queue & book token' : 'See shop'}</a>
  </article>`;
}

function render() {
  if (!api) return;
  const m = allShops();
  const favs = favourites();
  const q = $('#q').value.trim().toLowerCase();
  try { sessionStorage.setItem('bq-q', q); } catch {}

  // Your tokens
  const mine = myTokens().filter((t) => m.has(t.code));
  const mineCards = mine.map((t) => {
    const shop = m.get(t.code);
    const { waiting, est, entries } = info(shop);
    const e = entries?.find((x) => x.id === t.id);
    let line = 'Loading…', sub = '';
    if (e) {
      if (e.status === 'serving') { line = `It’s your turn: chair ${e.chair || ''}`; sub = 'Please go to the chair now.'; }
      else if (e.status === 'waiting') {
        const ahead = waiting.findIndex((x) => x.id === e.id);
        const ms = est?.map[e.id] ?? 0;
        line = ahead <= 0 ? 'You’re next' : `${ahead} ahead of you`;
        sub = ms < 60000 ? 'A chair is free now, please come in' : `About ${fmtWait(ms)} wait`;
      } else if (e.status === 'done') { line = 'Done. Thanks for visiting!'; }
      else if (e.status === 'noshow') { line = 'You missed your turn'; sub = 'You can book again.'; }
      else { line = 'You left the queue'; }
    }
    if (e && (e.status === 'left')) return '';
    return `<a class="shop mytoken" href="${shopLink(t.code)}"><div class="shop-top"><div><h3>${esc(shop.name)}</h3><p class="s">${esc(line)}${sub ? ' · ' + esc(sub) : ''}</p></div><span class="tok">#${esc(e?.token ?? t.token ?? '')}</span></div></a>`;
  }).filter(Boolean);
  $('#mineBox').hidden = !mineCards.length;
  $('#mine').innerHTML = mineCards.join('');

  const match = (s) => !q || [s.name, s.area, s.id].some((v) => String(v || '').toLowerCase().includes(q));
  const favList = favs.map((c) => m.get(c)).filter((s) => s && match(s));
  $('#favBox').hidden = !favList.length;
  $('#favs').innerHTML = favList.map((s) => shopCard(s, true)).join('');

  const rest = [...m.values()].filter((s) => s.listed && !favs.includes(s.id) && match(s)).sort((a, b) => {
    if (!!b.open - !!a.open) return !!b.open - !!a.open;
    const fa = (a.chairs || []).filter((c) => c.status === 'free').length, fb = (b.chairs || []).filter((c) => c.status === 'free').length;
    return fb - fa || String(a.name).localeCompare(String(b.name));
  });
  $('#allTitle').textContent = q ? `Shops matching “${$('#q').value.trim()}”` : favList.length ? 'More shops' : 'Shops';
  $('#shops').innerHTML = !loaded
    ? '<p class="empty">Loading shops…</p>'
    : rest.length
      ? rest.map((s) => shopCard(s, false)).join('')
      : `<p class="empty">${q ? 'No shops match your search. Try another name or area, or enter the shop code.' : 'No shops listed yet. Ask your barber for their shop code.'}</p>`;

  watchQueues([...mine.map((t) => t.code), ...favList.map((s) => s.id), ...rest.map((s) => s.id)]);
}

document.addEventListener('click', (e) => {
  const b = e.target.closest('[data-fav]');
  if (!b) return;
  e.preventDefault();
  toast(toggleFavourite(b.dataset.fav) ? 'Shop saved.' : 'Removed from saved shops.');
  if (!allShops().has(b.dataset.fav)) return;
  render();
});
