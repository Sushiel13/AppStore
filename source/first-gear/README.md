# First Gear

A 3D driving school for people learning to drive a real car: right-hand drive, Indian roads, 15 lessons. Works offline, no permissions.

- `app/src/main/assets/` – the game. `world.js` (3D world, car geometry, distances), `lessons.js` (all lessons and tips), `game.js` (physics, mirrors, controls, screens). three.js and the Overpass font are bundled with their licences
- `MainActivity.java` – shows it full screen, speaks the coaching with the phone's voice
- `tests/emulator.py` – installs an APK on an emulator and drives lesson 1; runs in CI on the store's APK and on the new build

Built by `.github/workflows/first-gear.yml`. APK, screenshots and logs go to the `ci-log-first-gear` branch. Builds on `main` update `apps/first-gear/FirstGear.apk` only when the `FIRSTGEAR_KEYSTORE_B64` secret is set (base64 of the .jks, store/key password `firstgear-store`, alias `firstgear`).
