import 'dart:io';

import 'gemini.dart';
import 'json_util.dart';
import 'background.dart';
import 'models.dart';
import 'store.dart';

/// Turns a recording into a transcript and notes:
/// upload audio → transcribe (in 20-minute parts for long audio) → write notes.
class Processor {
  static final Set<String> _running = {};
  static bool isRunning(String id) => _running.contains(id);

  /// Audio longer than this is transcribed in parts, so no reply gets too long.
  static const _window = 20 * 60;

  static const _langNames = {'en': 'English', 'hi': 'Hindi', 'mr': 'Marathi'};

  static Future<void> run(Recording r, {bool fresh = false}) async {
    if (_running.contains(r.id)) return;
    final store = Store.instance;
    if (Settings.apiKey.isEmpty) {
      r.status = Status.failed;
      r.error = 'Add your free Gemini API key in Settings, then tap Retry.';
      await store.save(r);
      return;
    }
    _running.add(r.id);
    await Background.processing(true);
    final g = Gemini(Settings.apiKey);
    try {
      r.error = '';
      if (fresh) {
        r.segments.clear();
        r.transcribedUntil = 0;
        r.notes = null;
      }
      final transcriptDone = r.segments.isNotEmpty && r.transcribedUntil >= r.durationSec && r.durationSec > 0;
      if (!transcriptDone) {
        await _upload(g, r);
        await _transcribe(g, r);
      }
      await _notes(g, r);
      r.status = Status.done;
      r.progress = '';
      await store.save(r);
      // Don't leave the audio on Google's side longer than needed.
      await g.deleteFile(r.fileName);
      r.fileName = '';
      r.fileUri = '';
      await store.save(r);
    } catch (e) {
      r.status = Status.failed;
      r.error = friendly(e);
      r.progress = '';
      await store.save(r);
    } finally {
      _running.remove(r.id);
      await Background.processing(false);
    }
  }

  /// Writes the notes again from the existing transcript (e.g. in another language).
  static Future<void> redoNotes(Recording r) async {
    if (_running.contains(r.id) || r.segments.isEmpty) return;
    _running.add(r.id);
    await Background.processing(true);
    try {
      r.error = '';
      await _notes(Gemini(Settings.apiKey), r);
      r.status = Status.done;
      r.progress = '';
      await Store.instance.save(r);
    } catch (e) {
      r.status = Status.failed;
      r.error = friendly(e);
      r.progress = '';
      await Store.instance.save(r);
    } finally {
      _running.remove(r.id);
      await Background.processing(false);
    }
  }

  static Future<void> _step(Recording r, Status s, String text) async {
    r.status = s;
    r.progress = text;
    Store.instance.touch();
    await Background.updateText(text);
  }

  static Future<void> _upload(Gemini g, Recording r) async {
    final fresh = r.fileUploadedAt != null && DateTime.now().difference(r.fileUploadedAt!).inHours < 40;
    if (r.fileUri.isNotEmpty && fresh && await g.fileAlive(r.fileName)) return;
    await _step(r, Status.uploading, 'Uploading audio…');
    final file = File(Store.instance.audioPath(r));
    if (!await file.exists()) throw GeminiException('The audio file is missing.');
    var last = -1;
    final f = await g.upload(file, r.mime, onProgress: (p) {
      final pct = (p * 100).round();
      if (pct != last && pct % 5 == 0) {
        last = pct;
        r.progress = 'Uploading audio… $pct%';
        Store.instance.touch();
      }
    });
    r.fileUri = f['uri']!;
    r.fileName = f['name']!;
    r.fileUploadedAt = DateTime.now();
    await Store.instance.save(r);
  }

  static Future<void> _transcribe(Gemini g, Recording r) async {
    final dur = r.durationSec;
    if (r.transcribedUntil == 0) r.segments.clear();
    var pos = r.transcribedUntil;
    // Short audio goes in one request; long audio in time-range parts.
    var single = pos == 0 && (dur <= 0 || dur <= _window + 5 * 60);
    var guard = 0;
    while (true) {
      final end = single ? dur : (pos + _window).clamp(0, dur);
      await _step(
        r,
        Status.transcribing,
        single
            ? 'Listening and writing the transcript…'
            : 'Transcribing ${formatTime(pos)} – ${formatTime(end)} of ${formatTime(dur)}…',
      );
      final j = await g.json(
        _transcriptPrompt(r, single ? null : pos, single ? null : end),
        fileUri: r.fileUri,
        mime: r.mime,
      );
      final finish = j['_finishReason']?.toString() ?? '';
      var segs = ((j['segments'] as List?) ?? [])
          .whereType<Map>()
          .map((e) => Segment.fromJson(Map<String, dynamic>.from(e)))
          .where((s) => s.text.isNotEmpty)
          .toList();
      if (!single) segs = segs.where((s) => s.start >= pos - 2 && s.start <= end + 5).toList();

      for (final l in ((j['languages'] as List?) ?? [])) {
        final code = l.toString().toLowerCase();
        if (code.isNotEmpty && !r.languages.contains(code)) r.languages.add(code);
      }
      for (final sp in ((j['speakers'] as List?) ?? []).whereType<Map>()) {
        final id = (sp['id'] ?? '').toString().trim();
        final name = (sp['name'] ?? '').toString().trim();
        if (id.isNotEmpty && name.isNotEmpty && (r.speakerNames[id] ?? '').isEmpty) {
          r.speakerNames[id] = name;
        }
      }

      if (finish == 'MAX_TOKENS' && segs.length > 2 && dur > 0) {
        // The reply was cut off: keep the complete lines and carry on from
        // where it stopped, in time-range mode.
        final cut = segs.removeLast();
        r.segments.addAll(segs);
        pos = cut.start > pos ? cut.start : end;
        single = false;
      } else {
        r.segments.addAll(segs);
        pos = single ? dur : end;
      }
      r.transcribedUntil = pos;
      await Store.instance.save(r);
      if (single || dur <= 0 || pos >= dur || ++guard > 80) break;
    }
    r.segments.sort((a, b) => a.start.compareTo(b.start));
    r.transcribedUntil = dur;
    await Store.instance.save(r);
  }

  static String _transcriptPrompt(Recording r, int? from, int? to) {
    final roman = Settings.script == 'roman';
    final b = StringBuffer()
      ..writeln('You are an expert transcriber of Indian conversations in English, Hindi and Marathi, '
          'including code-mixed speech (Hinglish, Marathi mixed with English or Hindi) and switches mid-sentence.')
      ..writeln();
    if (from != null && to != null) {
      b.writeln('Transcribe ONLY the part of the audio from ${formatTime(from)} to ${formatTime(to)}. '
          'Timestamps must be measured from the very start of the whole file.');
    } else {
      b.writeln('Transcribe the ENTIRE audio from the first word to the last.');
    }
    b
      ..writeln()
      ..writeln('Rules:')
      ..writeln('- Write every word that is spoken. Do not summarise, shorten, skip, correct or tidy up what people said.')
      ..writeln('- Separate speakers by voice and label them "Speaker 1", "Speaker 2" and so on, in order of first speaking. '
          'Start a new segment whenever the speaker changes, and split long turns into segments of a few sentences.')
      ..writeln(roman
          ? '- Write everything in Roman (Latin) letters, Hindi and Marathi too, the way people type on WhatsApp (e.g. "kal meeting aahe").'
          : '- Write Hindi and Marathi words in Devanagari, and English words in English (Latin) letters exactly as spoken, '
              'even inside a Hindi or Marathi sentence. Use correct Marathi spelling for Marathi and Hindi spelling for Hindi.')
      ..writeln('- Write numbers, amounts, dates and phone numbers as digits (₹500, 9 December, 98xxxxxx).')
      ..writeln('- If a word can\'t be understood, write [unclear]. Mark long silence or background noise only if it matters, e.g. [phone rings].')
      ..writeln('- "lang" is the main language of the segment: "en", "hi", "mr", or "mixed".')
      ..writeln(Settings.translate
          ? '- "english": an accurate natural English translation of the segment. Leave it empty when the segment is already English.'
          : '- "english": always an empty string.')
      ..writeln('- "start": when the segment starts, as "mm:ss" or "h:mm:ss".')
      ..writeln('- "speakers": every speaker label you used. Set "name" only if the person\'s name is clearly said in the audio (e.g. someone calls them by name); otherwise "".')
      ..writeln('- If nobody speaks, return an empty "segments" list.');
    if (Settings.vocabulary.isNotEmpty) {
      b.writeln('- These names and words may appear; spell them like this: ${Settings.vocabulary}');
    }
    if (from != null && r.segments.isNotEmpty) {
      final known = <String>[];
      for (final sp in r.speakers) {
        final sample = r.segments.lastWhere((s) => s.speaker == sp).text;
        final shortSample = sample.length > 80 ? '${sample.substring(0, 80)}…' : sample;
        final n = r.speakerNames[sp];
        known.add('$sp${n != null && n.isNotEmpty ? ' ($n)' : ''} — said: "$shortSample"');
      }
      b
        ..writeln()
        ..writeln('This continues an earlier part. Keep the SAME labels for the same voices. Speakers so far:')
        ..writeln(known.join('\n'));
    }
    b
      ..writeln()
      ..writeln('Reply with JSON only, in this shape:')
      ..writeln('{"languages":["mr","hi","en"],"speakers":[{"id":"Speaker 1","name":""}],'
          '"segments":[{"speaker":"Speaker 1","start":"00:00","lang":"mr","text":"...","english":"..."}]}');
    return b.toString();
  }

  static Future<void> _notes(Gemini g, Recording r) async {
    await _step(r, Status.writingNotes, 'Writing notes…');
    if (r.segments.isEmpty) {
      r.notes = Notes(title: r.title, summary: 'No speech was found in this recording.');
      await Store.instance.save(r);
      return;
    }
    // Keep the prompt a sensible size for very long conversations.
    var transcript = r.transcriptText(english: false);
    const maxChars = 400000;
    if (transcript.length > maxChars) transcript = transcript.substring(0, maxChars);
    final lang = _langNames[Settings.notesLang] ?? 'English';
    final prompt = '''
Below is the transcript of a conversation (it may mix English, Hindi and Marathi). Write clear, useful notes about it in $lang.
${lang == 'English' ? '' : 'Use Devanagari script for $lang. Keep names, numbers and English technical terms as they are.'}

Rules:
- Use only what is in the transcript. Don't invent facts, names, dates or amounts.
- Use people's names where they are known (from the labels below); otherwise "Speaker 1" etc.
- "title": a short title (max 8 words) for what the conversation was about.
- "summary": 3–6 sentences covering what was discussed and the outcome.
- "keyPoints": the main points, one short sentence each.
- "decisions": what was agreed or decided. Empty if none.
- "actionItems": tasks someone has to do, with "owner" (who, or "") and "due" (when, or ""). Empty if none.
- "importantInfo": exact numbers, amounts, dates, times, phone numbers, addresses and names that were mentioned.
- "followUps": open questions or things to follow up on. Empty if none.

Reply with JSON only:
{"title":"","summary":"","keyPoints":[],"decisions":[],"actionItems":[{"task":"","owner":"","due":""}],"importantInfo":[],"followUps":[]}

Transcript:
$transcript''';
    final j = await g.json(prompt, maxTokens: 16384);
    final old = r.notes;
    final n = Notes.fromJson(j);
    // Keep ticks on action items that are still there.
    if (old != null) {
      for (final a in n.actionItems) {
        if (old.actionItems.any((o) => o.done && o.task == a.task)) a.done = true;
      }
    }
    r.notes = n;
    if (!r.titleFromUser && n.title.isNotEmpty) r.title = n.title;
    await Store.instance.save(r);
  }
}
