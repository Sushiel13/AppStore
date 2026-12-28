# Reminder Call

Calls you about a reminder. The phone rings like an incoming call, and a voice says what it's about when you answer. Works offline: no server, no account, no internet permission.

- `core/` – plain Java: `Parse` (reads "meeting today at 3 pm"), `Plan` (when to call), `Say` (what is spoken)
- `Alarms.java` – one alarm-clock alarm per reminder; restores them after a restart, update or clock change
- `CallService.java` – rings, speaks, redials 2 minutes after a missed call (up to 3 times), snoozes
- `CallActivity.java` – the call screen, shown over the lock screen
- `assets/index.html` – the list, the form and settings

## Tests

- `sh tests/run.sh` – the core logic (needs a JDK)
- `python3 tests/screens.py out/` – the screens in a browser with a pretend phone (needs Playwright)
- `tests/emulator.py` – the real APK: sets reminders, answers, snoozes, misses, declines; runs in CI

Built by `.github/workflows/reminder-call.yml`. APK, screenshots and logs go to the `ci-log-reminder-call` branch. Builds on `main` update `apps/reminder-call/ReminderCall.apk` only when the `REMINDERCALL_KEYSTORE_B64` secret is set (base64 of the .jks, store/key password `remindercall-store`, alias `remindercall`).
