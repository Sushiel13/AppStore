# BolNotes

Records any conversation and turns it into a full transcript (who said what, with timestamps) and AI notes: summary, key points, decisions, action items and important details. Understands English, Hindi and Marathi, including mixed speech.

- Records in the background with the screen off (foreground service), pause/resume.
- Imports existing audio files (call recordings, WhatsApp voice notes): MP3, M4A, AAC, WAV, OGG, FLAC.
- Transcript in Devanagari or Roman letters, with an optional English translation of every line.
- Speakers labelled by voice; rename them, tap a line to play it.
- Notes in English, हिंदी or मराठी. Search across everything. Share or copy.
- Long recordings are transcribed in 20-minute parts, so hour-long meetings work.

## How it works

No server. The app calls Google's Gemini API directly with the user's own free API key (from aistudio.google.com/apikey):
audio is uploaded with the Files API, transcribed with `generateContent`, the notes are written from the transcript, then the uploaded file is deleted. Everything is stored only on the phone (`recordings/<id>.m4a` + `<id>.json`).

The model is chosen automatically (`gemini-flash-latest`, falling back to the newest Flash model the key can use); it can be picked by hand in Settings.

## Build

`.github/workflows/bolnotes.yml` builds the APK on every push that touches `source/bolnotes/` and saves it to `apps/bolnotes/BolNotes.apk`. The Android project is generated in CI by `flutter create`, then patched by `tool/setup_android.py`. Build logs go to the `ci-log-bolnotes` branch.

Set the repository secret `BOLNOTES_KEYSTORE_B64` (base64 of a release keystore, password `bolnotes-store`, alias `bolnotes`) so updates install over earlier versions. Without it each build is signed with a temporary key.

## Limits

- Android doesn't let apps record the phone-call line. Put calls on speaker, or import the file from the phone's own call recorder.
- On Gemini's free tier there are per-minute and daily limits, and Google may use free-tier data to improve its products. Enabling billing on the key removes both.

The built-in key comes from the repository secret `GEMINI_API_KEY` (passed with `--dart-define=GEMINI_KEY`). Each build checks it and writes the result to `6-key.log` on the log branch.
