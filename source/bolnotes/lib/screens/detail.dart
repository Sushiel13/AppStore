import 'dart:async';

import 'package:audioplayers/audioplayers.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:intl/intl.dart';
import 'package:share_plus/share_plus.dart';

import '../json_util.dart';
import '../models.dart';
import '../processor.dart';
import '../store.dart';
import 'home.dart' show langLabel;
import 'settings.dart';

const _speakerColors = [
  Color(0xFF5B3FD6),
  Color(0xFF00897B),
  Color(0xFFE65100),
  Color(0xFFC2185B),
  Color(0xFF1565C0),
  Color(0xFF6D4C41),
  Color(0xFF558B2F),
  Color(0xFF8E24AA),
];

String _initial(String name) {
  final t = name.trim();
  if (t.isEmpty) return '?';
  if (t.startsWith('Speaker ')) return t.substring(8).trim().isEmpty ? 'S' : t.substring(8).trim().characters.first;
  return t.characters.first.toUpperCase();
}

class DetailScreen extends StatefulWidget {
  final String id;
  const DetailScreen({super.key, required this.id});
  @override
  State<DetailScreen> createState() => _DetailScreenState();
}

class _DetailScreenState extends State<DetailScreen> {
  final store = Store.instance;
  final player = AudioPlayer();
  final List<StreamSubscription> _subs = [];
  Duration pos = Duration.zero;
  Duration total = Duration.zero;
  bool playing = false;
  bool sourceSet = false;
  bool english = Settings.showEnglish;

  Recording? get r => store.byId(widget.id);

  @override
  void initState() {
    super.initState();
    store.addListener(_changed);
    _subs.add(player.onPositionChanged.listen((p) => setState(() => pos = p)));
    _subs.add(player.onDurationChanged.listen((d) => setState(() => total = d)));
    _subs.add(player.onPlayerStateChanged.listen((s) => setState(() => playing = s == PlayerState.playing)));
    _subs.add(player.onPlayerComplete.listen((_) => setState(() => pos = Duration.zero)));
  }

  @override
  void dispose() {
    store.removeListener(_changed);
    for (final s in _subs) {
      s.cancel();
    }
    player.dispose();
    super.dispose();
  }

  void _changed() {
    if (mounted) setState(() {});
  }

  Future<void> _ensureSource() async {
    if (sourceSet || r == null) return;
    await player.setSource(DeviceFileSource(store.audioPath(r!)));
    sourceSet = true;
  }

  Future<void> _playPause() async {
    try {
      await _ensureSource();
      if (playing) {
        await player.pause();
      } else {
        await player.resume();
      }
    } catch (e) {
      _snack('Can\'t play this audio: $e');
    }
  }

  Future<void> _seek(int seconds) async {
    try {
      await _ensureSource();
      await player.seek(Duration(seconds: seconds));
      if (!playing) await player.resume();
    } catch (_) {}
  }

  void _snack(String m) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));

  @override
  Widget build(BuildContext context) {
    final rec = r;
    if (rec == null) {
      return Scaffold(appBar: AppBar(), body: const Center(child: Text('This recording was deleted.')));
    }
    final cs = Theme.of(context).colorScheme;
    return DefaultTabController(
      length: 2,
      child: Scaffold(
        appBar: AppBar(
          title: Text(rec.title, maxLines: 1, overflow: TextOverflow.ellipsis),
          actions: [_menu(rec)],
          bottom: const TabBar(tabs: [Tab(text: 'Notes'), Tab(text: 'Transcript')]),
        ),
        body: Column(children: [
          _player(rec, cs),
          if (rec.status != Status.done) _statusCard(rec, cs),
          Expanded(
            child: TabBarView(children: [
              _notesTab(rec, cs),
              _transcriptTab(rec, cs),
            ]),
          ),
        ]),
      ),
    );
  }

  // ---------- player ----------

  Widget _player(Recording rec, ColorScheme cs) {
    final max = total.inMilliseconds > 0 ? total.inMilliseconds.toDouble() : (rec.durationSec * 1000.0).clamp(1, double.infinity);
    final value = pos.inMilliseconds.toDouble().clamp(0, max).toDouble();
    return Container(
      color: cs.surfaceContainerLow,
      padding: const EdgeInsets.fromLTRB(8, 6, 16, 6),
      child: Row(children: [
        IconButton(
          iconSize: 34,
          icon: Icon(playing ? Icons.pause_circle_filled : Icons.play_circle_fill, color: cs.primary),
          onPressed: _playPause,
        ),
        Text(formatTime(pos.inSeconds), style: const TextStyle(fontSize: 12, fontFeatures: [FontFeature.tabularFigures()])),
        Expanded(
          child: Slider(
            value: value,
            max: max.toDouble(),
            onChanged: (v) => setState(() => pos = Duration(milliseconds: v.round())),
            onChangeEnd: (v) => _seek(v ~/ 1000),
          ),
        ),
        Text(
          formatTime(total.inSeconds > 0 ? total.inSeconds : rec.durationSec),
          style: const TextStyle(fontSize: 12, fontFeatures: [FontFeature.tabularFigures()]),
        ),
      ]),
    );
  }

  // ---------- status ----------

  Widget _statusCard(Recording rec, ColorScheme cs) {
    final running = Processor.isRunning(rec.id) || rec.busy;
    final failed = rec.status == Status.failed;
    final noKey = Settings.apiKey.isEmpty;
    final Color bg = failed ? cs.errorContainer : cs.secondaryContainer;
    final Color fg = failed ? cs.onErrorContainer : cs.onSecondaryContainer;
    String text;
    if (running) {
      text = rec.progress.isEmpty ? 'Working…' : rec.progress;
    } else if (failed) {
      text = rec.error;
    } else if (noKey) {
      text = 'Add your free Gemini API key in Settings to get the transcript and notes.';
    } else {
      text = 'Not transcribed yet.';
    }
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.fromLTRB(12, 10, 12, 0),
      padding: const EdgeInsets.all(14),
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(14)),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        Row(children: [
          if (running) ...[
            SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2.5, color: fg)),
            const SizedBox(width: 12),
          ] else ...[
            Icon(failed ? Icons.error_outline : Icons.info_outline, color: fg),
            const SizedBox(width: 12),
          ],
          Expanded(child: Text(text, style: TextStyle(color: fg))),
        ]),
        if (running)
          Padding(
            padding: const EdgeInsets.only(top: 8),
            child: Text(
              'You can leave this screen or lock the phone. A 1-hour talk takes a few minutes.',
              style: TextStyle(color: fg, fontSize: 12),
            ),
          ),
        if (!running)
          Padding(
            padding: const EdgeInsets.only(top: 10),
            child: Wrap(spacing: 8, children: [
              if (noKey)
                FilledButton.tonal(
                  onPressed: () async {
                    await Navigator.push(context, MaterialPageRoute(builder: (_) => const SettingsScreen()));
                    setState(() {});
                  },
                  child: const Text('Open Settings'),
                )
              else
                FilledButton(
                  onPressed: () => Processor.run(rec),
                  child: Text(failed ? 'Retry' : 'Transcribe now'),
                ),
            ]),
          ),
      ]),
    );
  }

  // ---------- notes ----------

  Widget _notesTab(Recording rec, ColorScheme cs) {
    final n = rec.notes;
    if (n == null) {
      return _placeholder(cs, Icons.sticky_note_2_outlined, 'Notes appear here once the transcript is ready.');
    }
    final date = DateFormat('EEE, d MMM y · h:mm a').format(rec.createdAt);
    return ListView(padding: const EdgeInsets.fromLTRB(16, 16, 16, 40), children: [
      Text(n.title.isNotEmpty ? n.title : rec.title, style: Theme.of(context).textTheme.titleLarge),
      const SizedBox(height: 4),
      Text(
        [date, formatDuration(rec.durationSec), if (rec.speakers.isNotEmpty) '${rec.speakers.length} speaker${rec.speakers.length == 1 ? '' : 's'}',
                if (rec.languages.isNotEmpty) rec.languages.map(langLabel).join(', ')]
            .join('  •  '),
        style: TextStyle(color: cs.onSurfaceVariant, fontSize: 12.5),
      ),
      if (n.summary.isNotEmpty) _section('Summary', Icons.subject, cs, [Text(n.summary, style: const TextStyle(height: 1.45))]),
      if (n.keyPoints.isNotEmpty) _section('Key points', Icons.lightbulb_outline, cs, n.keyPoints.map((t) => _bullet(t)).toList()),
      if (n.decisions.isNotEmpty) _section('Decisions', Icons.gavel_outlined, cs, n.decisions.map((t) => _bullet(t)).toList()),
      if (n.actionItems.isNotEmpty)
        _section('Action items', Icons.checklist, cs, [
          for (final a in n.actionItems)
            CheckboxListTile(
              contentPadding: EdgeInsets.zero,
              controlAffinity: ListTileControlAffinity.leading,
              dense: true,
              value: a.done,
              onChanged: (v) {
                a.done = v ?? false;
                store.save(rec);
              },
              title: Text(a.task, style: TextStyle(decoration: a.done ? TextDecoration.lineThrough : null)),
              subtitle: (a.owner.isEmpty && a.due.isEmpty)
                  ? null
                  : Text([if (a.owner.isNotEmpty) '👤 ${a.owner}', if (a.due.isNotEmpty) '📅 ${a.due}'].join('   ')),
            ),
        ]),
      if (n.importantInfo.isNotEmpty) _section('Important details', Icons.push_pin_outlined, cs, n.importantInfo.map((t) => _bullet(t)).toList()),
      if (n.followUps.isNotEmpty) _section('Follow-ups', Icons.help_outline, cs, n.followUps.map((t) => _bullet(t)).toList()),
      const SizedBox(height: 16),
      Wrap(spacing: 8, runSpacing: 8, children: [
        OutlinedButton.icon(
          icon: const Icon(Icons.share, size: 18),
          label: const Text('Share notes'),
          onPressed: () => Share.share(rec.notesText(), subject: rec.title),
        ),
        OutlinedButton.icon(
          icon: const Icon(Icons.copy, size: 18),
          label: const Text('Copy'),
          onPressed: () {
            Clipboard.setData(ClipboardData(text: rec.notesText()));
            _snack('Notes copied');
          },
        ),
      ]),
    ]);
  }

  Widget _section(String title, IconData icon, ColorScheme cs, List<Widget> children) => Padding(
        padding: const EdgeInsets.only(top: 22),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Row(children: [
            Icon(icon, size: 18, color: cs.primary),
            const SizedBox(width: 8),
            Text(title, style: TextStyle(fontWeight: FontWeight.w700, color: cs.primary)),
          ]),
          const SizedBox(height: 8),
          ...children,
        ]),
      );

  Widget _bullet(String t) => Padding(
        padding: const EdgeInsets.only(bottom: 6),
        child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
          const Padding(padding: EdgeInsets.only(top: 1), child: Text('•  ')),
          Expanded(child: SelectableText(t, style: const TextStyle(height: 1.4))),
        ]),
      );

  Widget _placeholder(ColorScheme cs, IconData icon, String text) => Center(
        child: Padding(
          padding: const EdgeInsets.all(32),
          child: Column(mainAxisSize: MainAxisSize.min, children: [
            Icon(icon, size: 56, color: cs.outline),
            const SizedBox(height: 12),
            Text(text, textAlign: TextAlign.center, style: TextStyle(color: cs.onSurfaceVariant)),
          ]),
        ),
      );

  // ---------- transcript ----------

  Widget _transcriptTab(Recording rec, ColorScheme cs) {
    if (rec.segments.isEmpty) {
      return _placeholder(cs, Icons.notes, 'The full transcript, with who said what, appears here.');
    }
    final hasEnglish = rec.segments.any((s) => s.english.isNotEmpty);
    final speakers = rec.speakers;
    final current = pos.inSeconds;
    var activeIndex = -1;
    if (playing || pos > Duration.zero) {
      for (var i = 0; i < rec.segments.length; i++) {
        if (rec.segments[i].start <= current) activeIndex = i;
      }
    }
    return Column(children: [
      Padding(
        padding: const EdgeInsets.fromLTRB(12, 10, 12, 4),
        child: Row(children: [
          if (hasEnglish)
            SegmentedButton<bool>(
              showSelectedIcon: false,
              style: const ButtonStyle(visualDensity: VisualDensity.compact),
              segments: const [
                ButtonSegment(value: false, label: Text('Original')),
                ButtonSegment(value: true, label: Text('English')),
              ],
              selected: {english},
              onSelectionChanged: (v) => setState(() {
                english = v.first;
                Settings.showEnglish = english;
              }),
            ),
          const Spacer(),
          TextButton.icon(
            icon: const Icon(Icons.badge_outlined, size: 18),
            label: const Text('Names'),
            onPressed: () => _renameSpeakers(rec),
          ),
        ]),
      ),
      Expanded(
        child: ListView.builder(
          padding: const EdgeInsets.fromLTRB(12, 4, 12, 40),
          itemCount: rec.segments.length,
          itemBuilder: (_, i) {
            final s = rec.segments[i];
            final color = _speakerColors[speakers.indexOf(s.speaker).clamp(0, 99) % _speakerColors.length];
            final showName = i == 0 || rec.segments[i - 1].speaker != s.speaker;
            final text = english && s.english.isNotEmpty ? s.english : s.text;
            final active = i == activeIndex;
            return InkWell(
              borderRadius: BorderRadius.circular(10),
              onTap: () => _seek(s.start),
              onLongPress: () {
                Clipboard.setData(ClipboardData(text: text));
                _snack('Line copied');
              },
              child: Container(
                padding: const EdgeInsets.fromLTRB(10, 6, 10, 6),
                margin: EdgeInsets.only(top: showName ? 10 : 0),
                decoration: BoxDecoration(
                  color: active ? cs.primaryContainer.withValues(alpha: 0.5) : null,
                  borderRadius: BorderRadius.circular(10),
                ),
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  if (showName)
                    Padding(
                      padding: const EdgeInsets.only(bottom: 3),
                      child: Row(children: [
                        CircleAvatar(
                          radius: 9,
                          backgroundColor: color,
                          child: Text(
                            _initial(rec.nameOf(s.speaker)),
                            style: const TextStyle(fontSize: 10, color: Colors.white, fontWeight: FontWeight.w700),
                          ),
                        ),
                        const SizedBox(width: 6),
                        Text(rec.nameOf(s.speaker), style: TextStyle(color: color, fontWeight: FontWeight.w700)),
                        const SizedBox(width: 8),
                        Text(formatTime(s.start), style: TextStyle(color: cs.onSurfaceVariant, fontSize: 12)),
                      ]),
                    ),
                  Text(text, style: const TextStyle(fontSize: 15.5, height: 1.45)),
                ]),
              ),
            );
          },
        ),
      ),
    ]);
  }

  Future<void> _renameSpeakers(Recording rec) async {
    final ctrls = {for (final s in rec.speakers) s: TextEditingController(text: rec.speakerNames[s] ?? '')};
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Who is who?'),
        content: SingleChildScrollView(
          child: Column(mainAxisSize: MainAxisSize.min, children: [
            const Text('Tap a line in the transcript to hear it, then type the person\'s name.', style: TextStyle(fontSize: 13)),
            const SizedBox(height: 8),
            for (final e in ctrls.entries)
              Padding(
                padding: const EdgeInsets.only(top: 8),
                child: TextField(
                  controller: e.value,
                  textCapitalization: TextCapitalization.words,
                  decoration: InputDecoration(labelText: e.key, hintText: 'Name', border: const OutlineInputBorder()),
                ),
              ),
          ]),
        ),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, true), child: const Text('Save')),
        ],
      ),
    );
    if (ok != true) return;
    for (final e in ctrls.entries) {
      rec.speakerNames[e.key] = e.value.text.trim();
    }
    await store.save(rec);
    if (!mounted) return;
    if (rec.notes != null && Settings.apiKey.isNotEmpty) {
      final redo = await showDialog<bool>(
        context: context,
        builder: (c) => AlertDialog(
          content: const Text('Update the notes with these names too?'),
          actions: [
            TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('No')),
            FilledButton(onPressed: () => Navigator.pop(c, true), child: const Text('Update notes')),
          ],
        ),
      );
      if (redo == true) Processor.redoNotes(rec);
    }
  }

  // ---------- menu ----------

  Widget _menu(Recording rec) {
    final busy = Processor.isRunning(rec.id);
    return PopupMenuButton<String>(
      onSelected: (v) => _action(v, rec),
      itemBuilder: (_) => [
        const PopupMenuItem(value: 'rename', child: ListTile(leading: Icon(Icons.edit_outlined), title: Text('Rename'))),
        if (rec.segments.isNotEmpty) ...[
          const PopupMenuItem(value: 'shareAll', child: ListTile(leading: Icon(Icons.share), title: Text('Share notes + transcript'))),
          const PopupMenuItem(value: 'copyTranscript', child: ListTile(leading: Icon(Icons.copy), title: Text('Copy transcript'))),
        ],
        const PopupMenuItem(value: 'shareAudio', child: ListTile(leading: Icon(Icons.audio_file_outlined), title: Text('Share audio'))),
        if (!busy && rec.segments.isNotEmpty && Settings.apiKey.isNotEmpty)
          const PopupMenuItem(value: 'redoNotes', child: ListTile(leading: Icon(Icons.auto_awesome), title: Text('Rewrite notes'))),
        if (!busy && Settings.apiKey.isNotEmpty)
          const PopupMenuItem(value: 'redoAll', child: ListTile(leading: Icon(Icons.refresh), title: Text('Transcribe again'))),
        const PopupMenuItem(value: 'delete', child: ListTile(leading: Icon(Icons.delete_outline), title: Text('Delete'))),
      ],
    );
  }

  Future<void> _action(String v, Recording rec) async {
    switch (v) {
      case 'rename':
        final c = TextEditingController(text: rec.title);
        final t = await showDialog<String>(
          context: context,
          builder: (d) => AlertDialog(
            title: const Text('Rename'),
            content: TextField(controller: c, autofocus: true, textCapitalization: TextCapitalization.sentences),
            actions: [
              TextButton(onPressed: () => Navigator.pop(d), child: const Text('Cancel')),
              FilledButton(onPressed: () => Navigator.pop(d, c.text.trim()), child: const Text('Save')),
            ],
          ),
        );
        if (t != null && t.isNotEmpty) {
          rec.title = t;
          rec.titleFromUser = true;
          await store.save(rec);
        }
      case 'shareAll':
        final text = StringBuffer();
        if (rec.notes != null) {
          text
            ..writeln(rec.notesText())
            ..writeln()
            ..writeln('— Transcript —')
            ..writeln();
        }
        text.write(rec.transcriptText(english: english));
        await Share.share(text.toString(), subject: rec.title);
      case 'copyTranscript':
        await Clipboard.setData(ClipboardData(text: rec.transcriptText(english: english)));
        _snack('Transcript copied');
      case 'shareAudio':
        await Share.shareXFiles([XFile(store.audioPath(rec), mimeType: rec.mime)], subject: rec.title);
      case 'redoNotes':
        Processor.redoNotes(rec);
      case 'redoAll':
        final ok = await showDialog<bool>(
          context: context,
          builder: (d) => AlertDialog(
            title: const Text('Transcribe again?'),
            content: const Text('The current transcript and notes will be replaced (speaker names are kept).'),
            actions: [
              TextButton(onPressed: () => Navigator.pop(d, false), child: const Text('Cancel')),
              FilledButton(onPressed: () => Navigator.pop(d, true), child: const Text('Transcribe')),
            ],
          ),
        );
        if (ok == true) Processor.run(rec, fresh: true);
      case 'delete':
        final ok = await showDialog<bool>(
          context: context,
          builder: (d) => AlertDialog(
            title: const Text('Delete this recording?'),
            content: const Text('The audio, transcript and notes will be deleted from this phone.'),
            actions: [
              TextButton(onPressed: () => Navigator.pop(d, false), child: const Text('Cancel')),
              FilledButton(onPressed: () => Navigator.pop(d, true), child: const Text('Delete')),
            ],
          ),
        );
        if (ok == true) {
          await player.stop();
          await store.delete(rec);
          if (mounted) Navigator.pop(context);
        }
    }
  }
}
