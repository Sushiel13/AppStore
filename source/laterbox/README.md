# LaterBox

Share any YouTube video, Instagram reel, Facebook post, web page or plain text to LaterBox and it goes into one list: Watch, Read or To do. Tap an entry to open it in its own app. Add notes and reminders, tick items off when done.

- `lib/links.dart` – works out the link, source (YouTube/Instagram/Facebook/X/web) and type from what was shared
- `lib/meta.dart` – fetches the real title and thumbnail (YouTube oEmbed, page og: tags)
- `android-config/ShareActivity.kt` – receives Android Share (ACTION_SEND text/plain) and saves it at once, with no screen
- `lib/share_in.dart` – moves those saved shares into the list when the app opens
- `tool/setup_android.py` – patches the project `flutter create` makes in CI

Built by `.github/workflows/laterbox.yml`; the APK lands in `apps/laterbox/LaterBox.apk`. Build logs go to the `ci-log-laterbox` branch.

Set the `LATERBOX_KEYSTORE_B64` secret (base64 of a .jks with store/key password `laterbox-store`, alias `laterbox`) so every build is signed with the same key and updates install over the old version.
