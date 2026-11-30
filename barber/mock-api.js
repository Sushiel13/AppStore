// Local stand-in for Firebase, used with ?mock=1. Data lives in this browser's localStorage
// and updates live across tabs; each tab has its own signed-in user (sessionStorage).
import { today } from './common.js';
import { newCode } from './api.js';

const KEY = 'bq-mock-db';
const load = () => { try { return JSON.parse(localStorage.getItem(KEY)) || {}; } catch { return {}; } };
const fail = (code, message) => Promise.reject(Object.assign(new Error(message), { code }));
const rid = () => Math.random().toString(36).slice(2, 12);

export function mockApi() {
  const subs = new Set();
  const notify = () => subs.forEach((f) => f());
  window.addEventListener('storage', (e) => { if (e.key === KEY) notify(); });
  const commit = (fn) => {
    const d = load();
    d.users ||= {}; d.shops ||= {}; d.queue ||= {};
    const r = fn(d);
    localStorage.setItem(KEY, JSON.stringify(d));
    setTimeout(notify, 0);
    return r;
  };
  const sub = (f) => { subs.add(f); setTimeout(f, 30); return () => subs.delete(f); };

  let user = null;
  try { user = JSON.parse(sessionStorage.getItem('bq-mock-user')); } catch {}
  const userSubs = new Set();
  const setUser = (u) => {
    user = u;
    sessionStorage.setItem('bq-mock-user', JSON.stringify(u));
    userSubs.forEach((f) => f(u));
    return u;
  };
  const later = (v) => new Promise((r) => setTimeout(() => r(v), 60));

  return {
    mock: true,
    onUser(cb) { userSubs.add(cb); setTimeout(() => cb(user), 20); return () => userSubs.delete(cb); },
    currentUser: () => user,
    signUp(email, pw) {
      if (!/^\S+@\S+\.\S+$/.test(email)) return fail('auth/invalid-email', 'bad email');
      if ((pw || '').length < 6) return fail('auth/weak-password', 'weak');
      const u = commit((d) => {
        if (d.users[email]) return null;
        d.users[email] = { uid: 'u' + rid(), pw };
        return { uid: d.users[email].uid, email, anon: false };
      });
      return u ? later(setUser(u)) : fail('auth/email-already-in-use', 'exists');
    },
    signIn(email, pw) {
      const r = load().users?.[email];
      if (!r || r.pw !== pw) return fail('auth/invalid-credential', 'bad');
      return later(setUser({ uid: r.uid, email, anon: false }));
    },
    signOut: () => later(setUser(null)),
    resetPassword: () => later(true),
    ensureUser: () => later(user || setUser({ uid: 'a' + rid(), email: '', anon: true })),

    watchShop(id, cb) {
      return sub(() => { const s = load().shops?.[id]; cb(s ? { id, ...s } : null); });
    },
    watchQueue(shopId, day, cb) {
      return sub(() => {
        const q = load().queue?.[shopId] || {};
        cb(Object.entries(q).map(([id, e]) => ({ id, ...e })).filter((e) => e.day === day));
      });
    },
    watchShops(cb) {
      return sub(() => cb(Object.entries(load().shops || {}).filter(([, v]) => v.listed === true).map(([id, v]) => ({ id, ...v }))));
    },
    findMyShop(uid) {
      const s = Object.entries(load().shops || {}).find(([, v]) => v.ownerUid === uid);
      return later(s ? { id: s[0], ...s[1] } : null);
    },
    createShop(data) {
      return later(commit((d) => { let id; do id = newCode(); while (d.shops[id]); d.shops[id] = { ...data, createdAt: Date.now() }; return id; }));
    },
    updateShop(id, patch) { return later(commit((d) => Object.assign(d.shops[id], patch))); },
    joinQueue(shopId, data) {
      const day = today();
      try {
        return later(commit((d) => {
          const shop = d.shops[shopId];
          if (!shop) throw new Error('Shop not found.');
          if (!shop.open && !data.walkin) throw Object.assign(new Error('The shop is closed right now.'), { code: 'closed' });
          const token = shop.tokenDay === day ? (shop.nextToken || 0) + 1 : 1;
          shop.nextToken = token; shop.tokenDay = day;
          const id = 'e' + rid();
          (d.queue[shopId] ||= {})[id] = { ...data, token, day, status: 'waiting', joinedAt: Date.now() };
          return { id, token };
        }));
      } catch (e) { return Promise.reject(e); }
    },
    updateEntry(shopId, id, patch) { return later(commit((d) => Object.assign(d.queue[shopId][id], patch))); },
    save({ shop, entries = [] }) {
      return later(commit((d) => {
        if (shop) Object.assign(d.shops[shop.id], shop.patch);
        for (const e of entries) Object.assign(d.queue[e.shopId][e.id], e.patch);
      }));
    },
  };
}
