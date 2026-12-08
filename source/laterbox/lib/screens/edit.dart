import 'dart:async';

import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../links.dart';
import '../meta.dart';
import '../models.dart';
import '../reminders.dart';
import '../store.dart';
import '../ui.dart';

/// What happened on the edit screen.
enum EditResult { saved, savedStay, cancelled }

/// Adds a new entry (from Share or the + button) or edits one.
class EditScreen extends StatefulWidget {
  final Item? item; // editing this one
  final Shared? shared; // came from Share
  final bool fromShare;
  const EditScreen({super.key, this.item, this.shared, this.fromShare = false});

  @override
  State<EditScreen> createState() => _EditScreenState();
}

class _EditScreenState extends State<EditScreen> {
  late final TextEditingController _url;
  late final TextEditingController _title;
  late final TextEditingController _note;
  late Kind _kind;
  late Source _source;
  bool _kindPicked = false;
  String? _thumb;
  String? _channel;
  DateTime? _remindAt;
  bool _fetching = false;
  Future<void>? _fetch;
  String? _lastFetched;
  String _autoTitle = '';
  Item? _existing; // the same link is already saved
  bool _saving = false;

  bool get _isNew => widget.item == null;

  @override
  void initState() {
    super.initState();
    final it = widget.item;
    final sh = widget.shared;
    _url = TextEditingController(text: it?.url ?? sh?.url ?? '');
    _title = TextEditingController(text: it?.title ?? sh?.title ?? '');
    _note = TextEditingController(text: it?.note ?? sh?.note ?? '');
    _kind = it?.kind ?? sh?.kind ?? Kind.task;
    _source = it?.source ?? sh?.source ?? Source.none;
    _kindPicked = it != null;
    _thumb = it?.thumb;
    _channel = it?.channel;
    _remindAt = it?.remindAt;
    _autoTitle = _title.text;
    final u = _url.text.trim();
    if (u.isNotEmpty) {
      if (_isNew) _checkDuplicate(u);
      if (isPlaceholderTitle(_title.text, u) || (_thumb == null && youtubeId(u) == null && _isNew)) {
        _startFetch(u);
      }
    }
  }

  @override
  void dispose() {
    _url.dispose();
    _title.dispose();
    _note.dispose();
    super.dispose();
  }

  Future<void> _checkDuplicate(String url) async {
    final e = await Store.findByUrl(url);
    if (mounted) setState(() => _existing = e);
  }

  void _startFetch(String url) {
    if (_lastFetched == url) return;
    _lastFetched = url;
    setState(() => _fetching = true);
    _fetch = fetchMeta(url).then((m) {
      if (!mounted || _url.text.trim() != url) return;
      setState(() {
        _fetching = false;
        // Only replace the title if you haven't typed your own.
        final typed = _title.text.trim();
        if (m.title != null && (typed.isEmpty || typed == _autoTitle.trim() || isPlaceholderTitle(typed, url))) {
          _title.text = m.title!;
          _autoTitle = m.title!;
        }
        if (m.image != null) _thumb = m.image;
        if (m.author != null) _channel = m.author;
      });
    }).catchError((_) {
      if (mounted) setState(() => _fetching = false);
    });
  }

  void _urlChanged(String v) {
    final u = findUrl(v);
    setState(() {
      _source = sourceOf(u);
      if (!_kindPicked) _kind = kindOf(u);
      _thumb = null;
      _channel = null;
      _existing = null;
    });
    if (u != null) {
      if (_title.text.trim().isEmpty || _title.text == _autoTitle) {
        _title.text = fallbackTitle(u);
        _autoTitle = _title.text;
      }
      if (_isNew) _checkDuplicate(u);
      _startFetch(u);
    }
  }

  Future<void> _paste() async {
    final d = await Clipboard.getData(Clipboard.kTextPlain);
    final t = d?.text?.trim() ?? '';
    if (t.isEmpty) {
      _snack('Nothing to paste. Copy a link first.');
      return;
    }
    final s = parseShared(t);
    if (s.url == null) {
      if (_title.text.trim().isEmpty) _title.text = s.title;
      return;
    }
    _url.text = s.url!;
    if (s.title != fallbackTitle(s.url) && _title.text.trim().isEmpty) {
      _title.text = s.title;
      _autoTitle = s.title;
    }
    _urlChanged(s.url!);
  }

  void _snack(String m) => ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(m)));

  Future<void> _pickReminder() async {
    final now = DateTime.now();
    final base = _remindAt ?? now.add(const Duration(hours: 1));
    final d = await showDatePicker(
      context: context,
      initialDate: base.isBefore(now) ? now : base,
      firstDate: DateTime(now.year, now.month, now.day),
      lastDate: now.add(const Duration(days: 730)),
    );
    if (d == null || !mounted) return;
    final t = await showTimePicker(context: context, initialTime: TimeOfDay.fromDateTime(base));
    if (t == null) return;
    final at = DateTime(d.year, d.month, d.day, t.hour, t.minute);
    if (at.isBefore(DateTime.now())) {
      _snack('Pick a time in the future.');
      return;
    }
    setState(() => _remindAt = at);
  }

  List<(String, DateTime)> _quickTimes() {
    final now = DateTime.now();
    DateTime at(DateTime day, int h) => DateTime(day.year, day.month, day.day, h);
    final today = DateTime(now.year, now.month, now.day);
    final tomorrow = today.add(const Duration(days: 1));
    final out = <(String, DateTime)>[];
    out.add(('In 1 hour', now.add(const Duration(hours: 1))));
    if (now.hour < 20) out.add(('Tonight 9 PM', at(today, 21)));
    out.add(('Tomorrow 9 AM', at(tomorrow, 9)));
    out.add(('Tomorrow 8 PM', at(tomorrow, 20)));
    var sat = today.add(Duration(days: (DateTime.saturday - now.weekday + 7) % 7));
    if (!at(sat, 10).isAfter(now)) sat = sat.add(const Duration(days: 7));
    out.add(('Weekend', at(sat, 10)));
    return out;
  }

  Future<void> _save({bool stay = false}) async {
    if (_saving) return;
    final url = findUrl(_url.text.trim());
    var title = _title.text.trim();
    if (url == null && title.isEmpty) {
      _snack('Type what you want to do, or add a link.');
      return;
    }
    setState(() => _saving = true);
    // Give the title lookup a moment to finish so the list shows the real title.
    if (_fetching && _fetch != null) {
      await _fetch!.timeout(const Duration(seconds: 4), onTimeout: () {});
      title = _title.text.trim();
    }
    if (title.isEmpty) title = fallbackTitle(url);
    final base = widget.item ?? _existing;
    final item = Item(
      id: base?.id ?? Store.newId(),
      title: title,
      url: url,
      note: _note.text.trim(),
      kind: _kind,
      source: sourceOf(url),
      thumb: _thumb,
      channel: _channel,
      done: widget.item?.done ?? false,
      created: base?.created ?? DateTime.now(),
      doneAt: widget.item?.doneAt,
      remindAt: _remindAt,
    );
    await Store.put(item);
    if (_remindAt != null) {
      try {
        await Reminders.askPermission();
      } catch (_) {}
    }
    try {
      await Reminders.schedule(item);
    } catch (_) {}
    if (!mounted) return;
    Navigator.pop(context, stay ? EditResult.savedStay : EditResult.saved);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final url = findUrl(_url.text.trim());
    final picture = (_thumb != null && _thumb!.isNotEmpty)
        ? _thumb
        : (youtubeId(url) != null ? 'https://i.ytimg.com/vi/${youtubeId(url)}/hqdefault.jpg' : null);
    return Scaffold(
      appBar: AppBar(
        title: Text(_isNew ? (widget.fromShare ? 'Save to LaterBox' : 'Add') : 'Edit'),
        actions: [
          if (url != null)
            IconButton(
              tooltip: 'Open link',
              icon: const Icon(Icons.open_in_new_rounded),
              onPressed: () => openLink(url),
            ),
        ],
      ),
      body: ListView(
        padding: const EdgeInsets.fromLTRB(16, 4, 16, 24),
        children: [
          if (_existing != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 12),
              child: Material(
                color: cs.tertiaryContainer,
                borderRadius: BorderRadius.circular(12),
                child: ListTile(
                  leading: Icon(Icons.info_outline_rounded, color: cs.onTertiaryContainer),
                  title: Text('Already in your list', style: TextStyle(color: cs.onTertiaryContainer, fontWeight: FontWeight.w600)),
                  subtitle: Text(
                    'Saved ${ago(_existing!.created)}${_existing!.done ? ' and marked done' : ''}. Saving updates that entry.',
                    style: TextStyle(color: cs.onTertiaryContainer),
                  ),
                ),
              ),
            ),
          if (url != null) ...[
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                ThumbBox(url: picture, source: _source, width: 128, height: 72),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Row(children: [
                        Icon(sourceIcon(_source), size: 16, color: sourceColor(_source)),
                        const SizedBox(width: 4),
                        Text(_source.label, style: TextStyle(color: sourceColor(_source), fontWeight: FontWeight.w700)),
                      ]),
                      if (_channel != null)
                        Text(_channel!, maxLines: 1, overflow: TextOverflow.ellipsis, style: TextStyle(color: cs.onSurfaceVariant)),
                      if (_fetching)
                        Padding(
                          padding: const EdgeInsets.only(top: 6),
                          child: Row(children: [
                            const SizedBox(width: 12, height: 12, child: CircularProgressIndicator(strokeWidth: 2)),
                            const SizedBox(width: 8),
                            Text('Getting title…', style: TextStyle(color: cs.onSurfaceVariant, fontSize: 13)),
                          ]),
                        ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 16),
          ],
          TextField(
            controller: _title,
            autofocus: _isNew && !widget.fromShare && url == null,
            textCapitalization: TextCapitalization.sentences,
            minLines: 1,
            maxLines: 3,
            decoration: const InputDecoration(labelText: 'What is it?', hintText: 'e.g. Watch the Kubernetes video, call the bank'),
          ),
          const SizedBox(height: 12),
          TextField(
            controller: _url,
            keyboardType: TextInputType.url,
            onChanged: _urlChanged,
            decoration: InputDecoration(
              labelText: 'Link (optional)',
              hintText: 'YouTube, Instagram, Facebook or any link',
              suffixIcon: IconButton(
                tooltip: 'Paste',
                icon: const Icon(Icons.content_paste_rounded),
                onPressed: _paste,
              ),
            ),
          ),
          const SizedBox(height: 16),
          Text('Type', style: Theme.of(context).textTheme.labelLarge),
          const SizedBox(height: 8),
          SegmentedButton<Kind>(
            segments: [
              for (final k in Kind.values) ButtonSegment(value: k, label: Text(k.label), icon: Icon(kindIcon(k))),
            ],
            selected: {_kind},
            showSelectedIcon: false,
            onSelectionChanged: (s) => setState(() {
              _kind = s.first;
              _kindPicked = true;
            }),
          ),
          const SizedBox(height: 16),
          TextField(
            controller: _note,
            textCapitalization: TextCapitalization.sentences,
            minLines: 2,
            maxLines: 6,
            decoration: const InputDecoration(labelText: 'Note (optional)', alignLabelWithHint: true),
          ),
          const SizedBox(height: 20),
          Row(children: [
            Icon(Icons.notifications_active_outlined, size: 20, color: cs.primary),
            const SizedBox(width: 8),
            Text('Remind me', style: Theme.of(context).textTheme.labelLarge),
            const Spacer(),
            if (_remindAt != null)
              TextButton(onPressed: () => setState(() => _remindAt = null), child: const Text('Remove')),
          ]),
          const SizedBox(height: 6),
          if (_remindAt != null)
            Padding(
              padding: const EdgeInsets.only(bottom: 8),
              child: Text(whenText(_remindAt!), style: TextStyle(color: cs.primary, fontWeight: FontWeight.w700, fontSize: 16)),
            ),
          Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final (label, at) in _quickTimes())
                ChoiceChip(
                  label: Text(label),
                  selected: _remindAt == at,
                  onSelected: (_) => setState(() => _remindAt = at),
                ),
              ActionChip(
                avatar: const Icon(Icons.edit_calendar_rounded, size: 18),
                label: const Text('Pick date & time'),
                onPressed: _pickReminder,
              ),
            ],
          ),
        ],
      ),
      bottomNavigationBar: SafeArea(
        child: Padding(
          padding: const EdgeInsets.fromLTRB(16, 8, 16, 12),
          child: Row(children: [
            if (widget.fromShare) ...[
              Expanded(
                child: OutlinedButton(
                  onPressed: _saving ? null : () => _save(stay: true),
                  style: OutlinedButton.styleFrom(minimumSize: const Size.fromHeight(52)),
                  child: const Text('Save & open list'),
                ),
              ),
              const SizedBox(width: 12),
            ],
            Expanded(
              child: FilledButton.icon(
                onPressed: _saving ? null : () => _save(),
                style: FilledButton.styleFrom(minimumSize: const Size.fromHeight(52)),
                icon: _saving
                    ? const SizedBox(width: 18, height: 18, child: CircularProgressIndicator(strokeWidth: 2, color: Colors.white))
                    : const Icon(Icons.check_rounded),
                label: Text(_existing != null && _isNew ? 'Update' : 'Save'),
              ),
            ),
          ]),
        ),
      ),
    );
  }
}
