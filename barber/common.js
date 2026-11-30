// Shared helpers for the Barber Queue customer page and barber dashboard.

export const DEFAULT_SERVICES = [
  { id: 'cut', name: 'Haircut', mins: 20, price: 150 },
  { id: 'beard', name: 'Beard trim', mins: 10, price: 80 },
  { id: 'combo', name: 'Haircut + beard', mins: 30, price: 200 },
  { id: 'shave', name: 'Clean shave', mins: 15, price: 70 },
  { id: 'kids', name: 'Kids haircut', mins: 15, price: 100 },
  { id: 'colour', name: 'Hair colour', mins: 40, price: 300 },
];

export const STORE_URL = 'https://appbucket.in/#/app/barber-queue';

export const $ = (s, r = document) => r.querySelector(s);
export const $$ = (s, r = document) => [...r.querySelectorAll(s)];

export const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

// Local calendar day, e.g. 2026-11-30. Tokens and the queue restart each day.
export const today = (d = new Date()) => {
  const p = (n) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}`;
};

export const fmtWait = (ms) => {
  const m = Math.max(0, Math.round(ms / 60000));
  if (m < 1) return 'Now';
  if (m < 60) return `${m} min`;
  return `${Math.floor(m / 60)} h ${m % 60} min`;
};

export const approx = (ms) => (ms < 60000 ? 'Now' : '~' + fmtWait(ms));

export const fmtTime = (t) => (t ? new Date(t).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit' }) : '');

export const rupees = (n) => '₹' + Math.round(n || 0).toLocaleString('en-IN');

export function serviceOf(shop, id) {
  const list = shop?.services?.length ? shop.services : DEFAULT_SERVICES;
  return list.find((s) => s.id === id) || list[0] || DEFAULT_SERVICES[0];
}

export const shopUrl = (code) => `${location.origin}${location.pathname.replace(/[^/]*$/, '')}?s=${encodeURIComponent(code)}`;

// People still waiting today, in the order they joined.
export const waitingOf = (entries) =>
  entries.filter((e) => e.status === 'waiting').sort((a, b) => a.joinedAt - b.joinedAt || a.token - b.token);

/**
 * Works out how long each waiting person will wait.
 * Each open chair is free when its current service ends (or now, if it's free).
 * Waiting people go, in order, to whichever chair frees up first.
 * Returns { map: {entryId: ms}, next: ms for someone joining now, or null if no chair is open }.
 */
export function estimate(shop, waiting, now = Date.now()) {
  const open = (shop?.chairs || []).filter((c) => c.status !== 'break');
  if (!open.length) return { map: {}, next: null };
  const free = open.map((c) =>
    c.status === 'busy' ? Math.max(60000, (c.startedAt || now) + serviceOf(shop, c.service).mins * 60000 - now) : 0
  );
  const map = {};
  for (const e of waiting) {
    let i = 0;
    for (let k = 1; k < free.length; k++) if (free[k] < free[i]) i = k;
    map[e.id] = free[i];
    free[i] += serviceOf(shop, e.service).mins * 60000;
  }
  return { map, next: Math.min(...free) };
}

// Barber chair picture; colour shows the chair's status.
export function chairSVG(status) {
  const seat = status === 'free' ? 'var(--green)' : status === 'busy' ? 'var(--red)' : 'var(--gray)';
  const person = status === 'busy'
    ? '<circle cx="62" cy="30" r="10" fill="currentColor" opacity=".8"/><rect x="51" y="41" width="24" height="22" rx="9" fill="currentColor" opacity=".8"/>'
    : '';
  return `<svg viewBox="0 0 160 120" aria-hidden="true">
  <ellipse cx="80" cy="112" rx="46" ry="6" fill="currentColor" opacity=".12"/>
  <rect x="74" y="78" width="12" height="30" fill="currentColor" opacity=".55"/>
  <rect x="52" y="104" width="56" height="6" rx="3" fill="currentColor" opacity=".7"/>
  <rect x="36" y="16" width="16" height="9" rx="4.5" fill="${seat}" opacity=".85"/>
  <rect x="40" y="26" width="24" height="46" rx="8" fill="${seat}"/>
  <rect x="44" y="60" width="74" height="20" rx="8" fill="${seat}"/>
  <rect x="44" y="60" width="74" height="5" rx="2.5" fill="#fff" opacity=".3"/>
  <rect x="60" y="48" width="56" height="7" rx="3.5" fill="currentColor" opacity=".55"/>
  <rect x="112" y="80" width="6" height="18" fill="currentColor" opacity=".45"/>
  <rect x="104" y="96" width="24" height="5" rx="2.5" fill="currentColor" opacity=".55"/>
  ${person}</svg>`;
}

export function qrSVG(text) {
  try {
    const q = window.qrcode(0, 'M');
    q.addData(text);
    q.make();
    return q.createSvgTag({ cellSize: 4, margin: 2, scalable: true });
  } catch {
    return '';
  }
}

export function toast(msg, ms = 3200) {
  let t = $('#toast');
  if (!t) {
    t = document.createElement('div');
    t.id = 'toast';
    t.setAttribute('role', 'status');
    document.body.appendChild(t);
  }
  t.textContent = msg;
  t.classList.add('on');
  clearTimeout(t._h);
  t._h = setTimeout(() => t.classList.remove('on'), ms);
}

export function friendlyError(e) {
  const c = e?.code || '';
  const map = {
    'auth/invalid-email': 'That email address doesn’t look right.',
    'auth/email-already-in-use': 'An account with this email already exists. Sign in instead.',
    'auth/weak-password': 'Use a password with at least 6 characters.',
    'auth/invalid-credential': 'Wrong email or password.',
    'auth/wrong-password': 'Wrong email or password.',
    'auth/user-not-found': 'No account with this email. Create one instead.',
    'auth/too-many-requests': 'Too many tries. Wait a minute and try again.',
    'auth/network-request-failed': 'No internet connection.',
    'permission-denied': 'Not allowed. The shop may be closed.',
    unavailable: 'No internet connection. Trying again…',
  };
  return map[c] || e?.message || 'Something went wrong.';
}

// Short sound + vibration for "your turn" alerts.
export function chime() {
  try { navigator.vibrate?.([300, 120, 300]); } catch {}
  try {
    const A = window.AudioContext || window.webkitAudioContext;
    if (!A) return;
    const ctx = chime.ctx || (chime.ctx = new A());
    [0, 0.22].forEach((t, i) => {
      const o = ctx.createOscillator(), g = ctx.createGain();
      o.frequency.value = i ? 988 : 784;
      g.gain.setValueAtTime(0.0001, ctx.currentTime + t);
      g.gain.exponentialRampToValueAtTime(0.3, ctx.currentTime + t + 0.02);
      g.gain.exponentialRampToValueAtTime(0.0001, ctx.currentTime + t + 0.35);
      o.connect(g).connect(ctx.destination);
      o.start(ctx.currentTime + t);
      o.stop(ctx.currentTime + t + 0.4);
    });
  } catch {}
}

// ---- Customer's own tokens and favourite shops (kept on this phone) ----
const readJSON = (k, d) => { try { return JSON.parse(localStorage.getItem(k)) ?? d; } catch { return d; } };
const writeJSON = (k, v) => { try { localStorage.setItem(k, JSON.stringify(v)); } catch {} };

export function myTokens() {
  const day = today();
  return readJSON('bq-my', []).filter((t) => t.day === day);
}
export function saveMyToken(code, id, token) {
  const list = myTokens().filter((t) => t.code !== code);
  list.unshift({ code, id, token, day: today() });
  writeJSON('bq-my', list.slice(0, 10));
}
export function forgetMyToken(code) { writeJSON('bq-my', myTokens().filter((t) => t.code !== code)); }

export const favourites = () => readJSON('bq-fav', []);
export function toggleFavourite(code) {
  const f = favourites();
  const i = f.indexOf(code);
  if (i >= 0) f.splice(i, 1); else f.unshift(code);
  writeJSON('bq-fav', f.slice(0, 30));
  return i < 0;
}
export function rememberVisit(code) {
  const r = readJSON('bq-recent', []).filter((c) => c !== code);
  r.unshift(code);
  writeJSON('bq-recent', r.slice(0, 10));
}
export const recentShops = () => readJSON('bq-recent', []);
