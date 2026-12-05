import 'dart:io';

import 'package:audioplayers/audioplayers.dart';
import 'package:file_picker/file_picker.dart';
import 'package:flutter/material.dart';
import 'package:intl/intl.dart';

import '../json_util.dart';
import '../models.dart';
import '../processor.dart';
import '../store.dart';
import 'detail.dart';
import 'record.dart';
import 'settings.dart';

const audioMimes = {
  'aac': 'audio/aac',
  'm4a': 'audio/mp4',
  'mp4': 'audio/mp4',
  'mp3': 'audio/mp3',
  'wav': 'audio/wav',
  'ogg': 'audio/ogg',
  'opus': 'audio/ogg',
  'oga': 'audio/ogg',
  'flac': 'audio/flac',
  'aiff': 'audio/aiff',
  'aif': 'audio/aiff',
  'webm': 'audio/webm',
};

class HomeScreen extends StatefulWidget {
  const HomeScreen({super.key});
  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> {
  final store = Store.instance;
  String query = '';
  bool searching = false;

  @override
  void initState() {
    super.initState();
    store.addListener(_changed);
  }

  @override
  void dispose() {
    store.removeListener(_changed);
    super.dispose();
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  List<Recording> get _visible {
    final q = query.trim().toLowerCase();
    if (q.isEmpty) return store.items;
    return store.items.where((r) {
      if (r.title.toLowerCase().contains(q)) return true;
      if (r.notes?.summary.toLowerCase().contains(q) ?? false) return true;
      return r.segments.any((s) => s.text.toLowerCase().contains(q) || s.english.toLowerCase().contains(q));
    }).toList();
  }

  Future<void> _record() async {
    final id = await Navigator.push<String>(context, MaterialPageRoute(builder: (_) => const RecordScreen()));
    if (id == null || !mounted) return;
    final r = store.byId(id);
    if (r == null) return;
    if (Settings.autoProcess && Settings.apiKey.isNotEmpty) Processor.run(r);
    await Navigator.push(context, MaterialPageRoute(builder: (_) => DetailScreen(id: id)));
  }

  Future<void> _import() async {
    final res = await FilePicker.platform.pickFiles(type: FileType.audio);
    final path = res?.files.single.path;
    if (path == null || !mounted) return;
    final name = res!.files.single.name;
    final ext = name.contains('.') ? name.split('.').last.toLowerCase() : '';
    final mime = audioMimes[ext];
    if (mime == null) {
      _snack('“.$ext” files can\'t be transcribed. Use MP3, M4A, AAC, WAV, OGG or FLAC.');
      return;
    }
    final id = Store.newId();
    final fileName = '$id.$ext';
    await File(path).copy('${store.dir.path}/$fileName');
    var dur = 0;
    final player = AudioPlayer();
    try {
      await player.setSourceDeviceFile('${store.dir.path}/$fileName');
      final d = await player.getDuration();
      dur = d?.inSeconds ?? 0;
    } catch (_) {
    } finally {
      await player.dispose();
    }
    final title = name.contains('.') ? name.substring(0, name.lastIndexOf('.')) : name;
    final r = Recording(
      id: id,
      title: title,
      createdAt: DateTime.now(),
      durationSec: dur,
      audioFile: fileName,
      mime: mime,
      source: 'imported',
    );
    await store.save(r);
    if (Settings.apiKey.isNotEmpty) Processor.run(r);
    if (!mounted) return;
    await Navigator.push(context, MaterialPageRoute(builder: (_) => DetailScreen(id: id)));
  }

  void _snack(String m) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final items = _visible;
    return Scaffold(
      appBar: AppBar(
        title: searching
            ? TextField(
                autofocus: true,
                decoration: const InputDecoration(hintText: 'Search transcripts and notes', border: InputBorder.none),
                onChanged: (v) => setState(() => query = v),
              )
            : const Text('BolNotes', style: TextStyle(fontWeight: FontWeight.w700)),
        actions: [
          IconButton(
            tooltip: searching ? 'Close search' : 'Search',
            icon: Icon(searching ? Icons.close : Icons.search),
            onPressed: () => setState(() {
              searching = !searching;
              query = '';
            }),
          ),
          IconButton(tooltip: 'Import audio file', icon: const Icon(Icons.upload_file), onPressed: _import),
          IconButton(
            tooltip: 'Settings',
            icon: const Icon(Icons.settings_outlined),
            onPressed: () async {
              await Navigator.push(context, MaterialPageRoute(builder: (_) => const SettingsScreen()));
              setState(() {});
            },
          ),
        ],
      ),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _record,
        icon: const Icon(Icons.mic),
        label: const Text('Record'),
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 8, 16, 100),
        children: [
          if (Settings.apiKey.isEmpty) _keyBanner(cs),
          if (store.items.isEmpty) _empty(cs),
          if (store.items.isNotEmpty && items.isEmpty)
            Padding(
              padding: const EdgeInsets.all(32),
              child: Center(child: Text('Nothing matches “$query”.', style: TextStyle(color: cs.onSurfaceVariant))),
            ),
          for (final r in items) ...[
            _tile(r, cs),
            const SizedBox(height: 10),
          ],
        ],
      ),
    );
  }

  Widget _keyBanner(ColorScheme cs) => Padding(
        padding: const EdgeInsets.only(bottom: 12),
        child: Material(
          color: cs.tertiaryContainer,
          borderRadius: BorderRadius.circular(16),
          child: InkWell(
            borderRadius: BorderRadius.circular(16),
            onTap: () async {
              await Navigator.push(context, MaterialPageRoute(builder: (_) => const SettingsScreen()));
              setState(() {});
            },
            child: Padding(
              padding: const EdgeInsets.all(16),
              child: Row(children: [
                Icon(Icons.key, color: cs.onTertiaryContainer),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    'One-time setup: add your free Gemini API key so BolNotes can write transcripts and notes.',
                    style: TextStyle(color: cs.onTertiaryContainer),
                  ),
                ),
                Icon(Icons.chevron_right, color: cs.onTertiaryContainer),
              ]),
            ),
          ),
        ),
      );

  Widget _empty(ColorScheme cs) => Padding(
        padding: const EdgeInsets.symmetric(vertical: 48, horizontal: 16),
        child: Column(children: [
          Icon(Icons.record_voice_over_outlined, size: 72, color: cs.primary),
          const SizedBox(height: 16),
          Text('Record any conversation', style: Theme.of(context).textTheme.titleLarge),
          const SizedBox(height: 8),
          Text(
            'Meetings, calls on speaker, interviews, family talks — in English, हिंदी or मराठी, even mixed. '
            'You get the full transcript with who said what, plus notes, decisions and to-dos.',
            textAlign: TextAlign.center,
            style: TextStyle(color: cs.onSurfaceVariant),
          ),
          const SizedBox(height: 12),
          Text(
            'Already have a call recording? Tap the upload button at the top.',
            textAlign: TextAlign.center,
            style: TextStyle(color: cs.onSurfaceVariant, fontSize: 13),
          ),
        ]),
      );

  Widget _tile(Recording r, ColorScheme cs) {
    final date = DateFormat('d MMM, h:mm a').format(r.createdAt);
    final sub = r.notes?.summary.isNotEmpty == true
        ? r.notes!.summary
        : (r.segments.isNotEmpty ? r.segments.first.text : '');
    return Material(
      color: cs.surfaceContainerLow,
      borderRadius: BorderRadius.circular(16),
      child: InkWell(
        borderRadius: BorderRadius.circular(16),
        onTap: () => Navigator.push(context, MaterialPageRoute(builder: (_) => DetailScreen(id: r.id))),
        child: Padding(
          padding: const EdgeInsets.all(14),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Row(children: [
              Expanded(
                child: Text(r.title, maxLines: 1, overflow: TextOverflow.ellipsis, style: const TextStyle(fontWeight: FontWeight.w600, fontSize: 16)),
              ),
              const SizedBox(width: 8),
              StatusChip(r),
            ]),
            const SizedBox(height: 4),
            Text(
              [date, formatDuration(r.durationSec), if (r.languages.isNotEmpty) r.languages.map(langLabel).join(' · ')]
                  .where((e) => e.isNotEmpty && e != '0s')
                  .join('  •  '),
              style: TextStyle(color: cs.onSurfaceVariant, fontSize: 12.5),
            ),
            if (sub.isNotEmpty) ...[
              const SizedBox(height: 6),
              Text(sub, maxLines: 2, overflow: TextOverflow.ellipsis, style: TextStyle(color: cs.onSurfaceVariant)),
            ],
          ]),
        ),
      ),
    );
  }
}

String langLabel(String code) => switch (code) {
      'en' => 'English',
      'hi' => 'हिंदी',
      'mr' => 'मराठी',
      'mixed' => 'Mixed',
      _ => code,
    };

class StatusChip extends StatelessWidget {
  final Recording r;
  const StatusChip(this.r, {super.key});

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final (String text, Color bg, Color fg) = switch (r.status) {
      Status.done => ('Ready', cs.primaryContainer, cs.onPrimaryContainer),
      Status.failed => ('Needs retry', cs.errorContainer, cs.onErrorContainer),
      Status.recorded => ('Not transcribed', cs.surfaceContainerHighest, cs.onSurfaceVariant),
      _ => ('Working…', cs.secondaryContainer, cs.onSecondaryContainer),
    };
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(20)),
      child: Text(text, style: TextStyle(color: fg, fontSize: 11.5, fontWeight: FontWeight.w600)),
    );
  }
}
