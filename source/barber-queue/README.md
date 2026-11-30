# Barber Queue

Live queue for barber shops. The barber marks chairs free / busy / on break and calls the next customer; customers scan the shop's QR code, see free chairs and the live waiting time, take a token and get a beep when it's their turn.

## Parts

- **Web app** – `barber/` at the top of this repo, served at https://appbucket.in/barber/
  - `index.html` + `customer.js` – customer page (`?s=SHOPCODE`), and TV display (`?s=SHOPCODE&tv=1`)
  - `app.html` + `barber.js` – barber sign-in, shop setup and dashboard (chairs, queue, walk-ins, share/QR, today's totals, settings)
  - `common.js` – wait-time estimate, formatting, chair drawing
  - `api.js` – Firebase Auth + Firestore; `firebase-config.js` holds the project's web settings
  - `mock-api.js` – local fake backend: add `?mock=1` to any page to try it without Firebase (data stays in that browser)
- **Android app** – this folder. A small Flutter app that opens the barber dashboard in a WebView, sends WhatsApp/phone/other links to their own apps and shows a retry screen when offline. Updates to the web app reach the Android app without a new APK.
- **Security rules** – `firestore.rules`. Paste into Firebase console → Firestore Database → Rules.

## Data

- `shops/{code}`: `ownerUid, name, area, open, chairs[{status, entryId, name, token, service, startedAt}], services[{id, name, mins, price}], nextToken, tokenDay`
- `shops/{code}/queue/{id}`: `name, service, uid, walkin, token, day, status (waiting|serving|done|noshow|left), joinedAt, calledAt, chair, doneAt`

Tokens restart from 1 each day. Wait time: each open chair is free when its current service ends; waiting people take the first chair to free up, in order.

## Firebase setup

1. Create a Firebase project (Spark, free).
2. Authentication → enable **Email/Password** and **Anonymous**.
3. Firestore Database → create (production mode, region asia-south1), then paste `firestore.rules`.
4. Project settings → add a **Web app** and copy its config into `barber/firebase-config.js`.

## Build

Pushing changes under `source/barber-queue/` runs `.github/workflows/barber-queue.yml`: creates the Flutter Android project, patches it with `tool/setup_android.py` (app id `com.appbucket.barberqueue`, Internet permission, icons), runs `flutter analyze` and the tests, builds the APK into `apps/barber-queue/BarberQueue.apk`, updates the size in `apps.json` and saves logs to the `ci-log-barber-queue` branch.

Signing uses the `BARBERQUEUE_KEYSTORE_B64` secret (base64 .jks, password `barberqueue-store`, alias `barberqueue`). Without it the build uses a throwaway key and warns; installed copies then can't update to later builds.

## Customer app and walk-ins (added)

- `barber/find.html` + `find.js` – customer home: listed shops (`listed == true`) with live free chairs, waiting count and wait, search, saved shops, and "Your tokens today" (kept on the phone).
- `barber/kiosk.html` + `kiosk.js` – walk-in token screen for a tablet at the counter, signed in as the barber. Customers tap a service, type a name (optional) and get a token. Press and hold "Exit" for 2 seconds to leave.
- `source/barber-token/` – the **Barber Token** customer Android app (Flutter WebView opening `find.html`), built by `.github/workflows/barber-token.yml` into `apps/barber-token/BarberToken.apk`. Signing secret: `BARBERTOKEN_KEYSTORE_B64` (password `barbertoken-store`, alias `barbertoken`).
