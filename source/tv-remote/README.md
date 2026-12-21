# WiFi TV Remote

Turns an Android phone into a full remote for Android TV and Google TV over Wi-Fi. No server, no account, nothing to install on the TV.

- `core/` – the Android TV Remote v2 protocol in plain Java: `Pairing` (port 6467), `RemoteClient` (port 6466), `Identity` (this phone's key and certificate), `Pb` (protobuf)
- `Finder.java` – finds TVs by their announcements, and by checking each address on the network when the router blocks those
- `Net.java` – uses Wi-Fi even when the phone prefers mobile data; Wake-on-LAN
- `Voice.java` – streams the microphone to the TV while the talk button is held
- `assets/index.html` – everything on the screen

## Tests

- `sh tests/run.sh` – the protocol against a pretend TV (needs a JDK)
- `python3 tests/screens.py out/` – every key on the screen (needs Playwright)
- `tests/emulator.sh` – the real APK against the pretend TV; runs in CI

Built by `.github/workflows/tv-remote.yml`. The APK, screenshots and logs go to the `ci-log-tv-remote` branch. Builds on `main` also update `apps/tv-remote/WiFiTVRemote.apk`, but only once the permanent signing key below is set.

Set the `TVREMOTE_KEYSTORE_B64` secret (base64 of a .jks with store/key password `tvremote-store`, alias `tvremote`) so updates install over the old version.
