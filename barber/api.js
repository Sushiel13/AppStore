// Data layer for Barber Queue. Uses Firebase (Auth + Firestore).
// Add ?mock=1 to a page URL to use a local fake instead (for testing and demos).
import { FIREBASE_CONFIG } from './firebase-config.js';
import { today } from './common.js';

const SDK = 'https://www.gstatic.com/firebasejs/11.0.2/';
const CODE_CHARS = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
export const newCode = () => Array.from({ length: 6 }, () => CODE_CHARS[Math.floor(Math.random() * CODE_CHARS.length)]).join('');

export const isMock = () => new URLSearchParams(location.search).has('mock');
export const configured = () => isMock() || !!FIREBASE_CONFIG.apiKey;

export async function loadApi() {
  if (isMock()) return (await import('./mock-api.js')).mockApi();
  if (!FIREBASE_CONFIG.apiKey) throw Object.assign(new Error('Barber Queue is being set up. Please try again later.'), { code: 'not-configured' });

  const [{ initializeApp }, A, F] = await Promise.all([
    import(SDK + 'firebase-app.js'),
    import(SDK + 'firebase-auth.js'),
    import(SDK + 'firebase-firestore.js'),
  ]);
  const app = initializeApp(FIREBASE_CONFIG);
  const auth = A.getAuth(app);
  const db = F.getFirestore(app);
  const shopRef = (id) => F.doc(db, 'shops', id);
  const entryRef = (shopId, id) => F.doc(db, 'shops', shopId, 'queue', id);
  const userOf = (u) => (u ? { uid: u.uid, email: u.email || '', anon: u.isAnonymous } : null);

  return {
    mock: false,
    onUser(cb) { return A.onAuthStateChanged(auth, (u) => cb(userOf(u))); },
    currentUser() { return userOf(auth.currentUser); },
    signUp: (email, pw) => A.createUserWithEmailAndPassword(auth, email, pw).then((r) => userOf(r.user)),
    signIn: (email, pw) => A.signInWithEmailAndPassword(auth, email, pw).then((r) => userOf(r.user)),
    signOut: () => A.signOut(auth),
    resetPassword: (email) => A.sendPasswordResetEmail(auth, email),
    async ensureUser() {
      if (auth.currentUser) return userOf(auth.currentUser);
      return userOf((await A.signInAnonymously(auth)).user);
    },

    watchShop(id, cb, onErr) {
      return F.onSnapshot(shopRef(id), (s) => cb(s.exists() ? { id: s.id, ...s.data() } : null), onErr);
    },
    watchQueue(shopId, day, cb, onErr) {
      const q = F.query(F.collection(db, 'shops', shopId, 'queue'), F.where('day', '==', day));
      return F.onSnapshot(q, (s) => cb(s.docs.map((d) => ({ id: d.id, ...d.data() }))), onErr);
    },
    // Shops listed in the customer app, live.
    watchShops(cb, onErr) {
      const q = F.query(F.collection(db, 'shops'), F.where('listed', '==', true), F.limit(300));
      return F.onSnapshot(q, (s) => cb(s.docs.map((d) => ({ id: d.id, ...d.data() }))), onErr);
    },
    async findMyShop(uid) {
      const s = await F.getDocs(F.query(F.collection(db, 'shops'), F.where('ownerUid', '==', uid), F.limit(1)));
      return s.empty ? null : { id: s.docs[0].id, ...s.docs[0].data() };
    },
    async createShop(data) {
      for (let i = 0; i < 6; i++) {
        const id = newCode();
        const ok = await F.runTransaction(db, async (tx) => {
          const cur = await tx.get(shopRef(id));
          if (cur.exists()) return false;
          tx.set(shopRef(id), { ...data, createdAt: Date.now() });
          return true;
        });
        if (ok) return id;
      }
      throw new Error('Could not create a shop code. Try again.');
    },
    updateShop: (id, patch) => F.updateDoc(shopRef(id), patch),

    // Gives the next token number for today and adds the person to the queue.
    async joinQueue(shopId, data) {
      const ref = F.doc(F.collection(db, 'shops', shopId, 'queue'));
      const day = today();
      const token = await F.runTransaction(db, async (tx) => {
        const s = await tx.get(shopRef(shopId));
        if (!s.exists()) throw new Error('Shop not found.');
        const shop = s.data();
        if (!shop.open && !data.walkin) throw Object.assign(new Error('The shop is closed right now.'), { code: 'closed' });
        const t = shop.tokenDay === day ? (shop.nextToken || 0) + 1 : 1;
        tx.update(shopRef(shopId), { nextToken: t, tokenDay: day });
        tx.set(ref, { ...data, token: t, day, status: 'waiting', joinedAt: Date.now() });
        return t;
      });
      return { id: ref.id, token };
    },
    updateEntry: (shopId, id, patch) => F.updateDoc(entryRef(shopId, id), patch),

    // Several changes saved together: { shop: {id, patch}, entries: [{shopId, id, patch}] }
    async save({ shop, entries = [] }) {
      const b = F.writeBatch(db);
      if (shop) b.update(shopRef(shop.id), shop.patch);
      for (const e of entries) b.update(entryRef(e.shopId, e.id), e.patch);
      await b.commit();
    },
  };
}
