/// Which links stay inside the app and which open in another app.
const appHost = 'appbucket.in';
const startUrl = 'https://appbucket.in/barber/find.html';

/// True for Barber Queue pages and the Firebase sign-in pages they need.
bool staysInApp(Uri u) {
  if (u.scheme == 'about' || u.scheme == 'data' || u.scheme == 'blob') return true;
  if (u.scheme != 'https' && u.scheme != 'http') return false;
  final h = u.host.toLowerCase();
  if (h == appHost || h == 'www.$appHost') return u.path.startsWith('/barber/') || u.path.startsWith('/apps/barber-queue/');
  return h.endsWith('.firebaseapp.com') || h.endsWith('.web.app');
}
