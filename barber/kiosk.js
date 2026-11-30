// Walk-in token screen. Runs on a tablet or phone at the shop counter, signed in as the barber.
import { loadApi, isMock } from './api.js';
import { $, esc, today, fmtWait, serviceOf, waitingOf, estimate, qrSVG, friendlyError, shopUrl, chime } from './common.js';

const keep = isMock() ? '?mock=1' : '';
let api, user, shop, shopId, entries = [], svc = '', busy = false, resetTimer = 0, lastShown = null;

const msg = (html) => { $('#kMsg').hidden = false; $('#kMsg').innerHTML = html; $('#kForm').hidden = true; $('#kRes').hidden = true; };

(async () => {
  try { await navigator.wakeLock?.request('screen'); } catch {}
  document.addEventListener('visibilitychange', async () => { if (document.visibilityState === 'visible') try { await navigator.wakeLock?.request('screen'); } catch {} });
  try { api = await loadApi(); } catch (e) { msg(`<p class="big">${esc(friendlyError(e))}</p>`); return; }
  api.onUser(async (u) => {
    user = u && !u.anon ? u : null;
    if (!user) { msg(`<h2>Sign in first</h2><p class="big">The walk-in screen runs on the barber’s account.</p><a class="b red kbig" href="app.html${keep}">Sign in</a>`); return; }
    const s = await api.findMyShop(user.uid).catch(() => null);
    if (!s) { msg(`<h2>No shop yet</h2><p class="big">Set up your shop first.</p><a class="b red kbig" href="app.html${keep}">Set up my shop</a>`); return; }
    if (shopId) return;
    shopId = s.id;
    $('#kQr').innerHTML = qrSVG(shopUrl(shopId).replace('kiosk.html', ''));
    api.watchShop(shopId, (x) => { shop = x; render(); }, (e) => msg(`<p class="big">${esc(friendlyError(e))}</p>`));
    api.watchQueue(shopId, today(), (l) => { entries = l; render(); }, () => {});
  });
  setInterval(render, 30000);
})();

function render() {
  if (!shop) return;
  const chairs = shop.chairs || [];
  const waiting = waitingOf(entries);
  const { next } = estimate(shop, waiting);
  $('#kName').textContent = shop.name;
  $('#kSub').textContent = 'Walk-in tokens' + (shop.area ? ' · ' + shop.area : '');
  $('#kFree').textContent = chairs.filter((c) => c.status === 'free').length;
  $('#kWait').textContent = waiting.length;
  $('#kEta').textContent = !shop.open ? 'Closed' : next == null ? 'Break' : next < 60000 ? 'No wait' : fmtWait(next);

  if (!$('#kRes').hidden) return updateResult();
  if (!shop.open) { msg('<h2>Sorry, we’re closed</h2><p class="big">Not taking new tokens right now.</p>'); return; }
  $('#kMsg').hidden = true;
  $('#kForm').hidden = false;
  const list = shop.services || [];
  if (!list.some((s) => s.id === svc)) svc = list[0]?.id || '';
  const html = list.map((s) => `<button type="button" class="tile" data-svc="${esc(s.id)}" aria-pressed="${s.id === svc}">${esc(s.name)}<small>${esc(s.mins)} min${s.price ? ' · ₹' + esc(s.price) : ''}</small></button>`).join('');
  if ($('#kTiles').dataset.html !== html) { $('#kTiles').innerHTML = html; $('#kTiles').dataset.html = html; }
}

function updateResult() {
  if (!lastShown) return;
  const waiting = waitingOf(entries);
  const { map } = estimate(shop, waiting);
  const e = entries.find((x) => x.id === lastShown.id);
  if (!e) return;
  if (e.status === 'serving') { $('#kLine').textContent = `Please go to chair ${e.chair || ''}`; return; }
  const ahead = waiting.findIndex((x) => x.id === e.id);
  const ms = map[e.id] ?? 0;
  $('#kLine').textContent = (ahead <= 0 ? 'You’re next' : `${ahead} ${ahead === 1 ? 'person' : 'people'} ahead`) + (ms < 60000 ? ' · a chair is free now' : ` · about ${fmtWait(ms)}`);
}

$('#kTiles').addEventListener('click', (e) => {
  const t = e.target.closest('[data-svc]');
  if (!t) return;
  svc = t.dataset.svc;
  $('#kTiles').querySelectorAll('[data-svc]').forEach((b) => b.setAttribute('aria-pressed', b.dataset.svc === svc));
});

$('#kForm').addEventListener('submit', async (e) => {
  e.preventDefault();
  if (busy || !shop) return;
  if (!svc) { $('#kErr').textContent = 'Choose a service.'; return; }
  const name = $('#kNameIn').value.trim().slice(0, 30) || 'Guest';
  busy = true;
  $('#kBtn').disabled = true;
  $('#kErr').textContent = '';
  try {
    const r = await api.joinQueue(shopId, { name, service: svc, uid: user.uid, walkin: true });
    lastShown = r;
    $('#kNum').textContent = '#' + r.token;
    $('#kLine').textContent = '';
    $('#kForm').hidden = true;
    $('#kRes').hidden = false;
    $('#kNameIn').value = '';
    chime();
    updateResult();
    clearTimeout(resetTimer);
    resetTimer = setTimeout(backToForm, 15000);
  } catch (err) {
    $('#kErr').textContent = friendlyError(err);
  } finally {
    busy = false;
    $('#kBtn').disabled = false;
  }
});

function backToForm() { clearTimeout(resetTimer); lastShown = null; $('#kRes').hidden = true; render(); }
$('#kDone').addEventListener('click', backToForm);

// Press and hold for 2 seconds to leave, so customers don't exit by accident.
const exit = $('#kExit');
let holdT = 0;
const startHold = (e) => { e.preventDefault(); exit.classList.add('on'); holdT = setTimeout(() => (location.href = 'app.html' + keep), 2000); };
const stopHold = () => { exit.classList.remove('on'); clearTimeout(holdT); };
exit.addEventListener('pointerdown', startHold);
['pointerup', 'pointerleave', 'pointercancel'].forEach((ev) => exit.addEventListener(ev, stopHold));
exit.addEventListener('contextmenu', (e) => e.preventDefault());
