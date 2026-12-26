import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:share_plus/share_plus.dart';

import '../links.dart';
import '../meta.dart';
import '../models.dart';
import '../reminders.dart';
import '../share_in.dart';
import '../store.dart';
import '../ui.dart';
import 'edit.dart';

enum Filter { all, watch, read, task, done }

extension on Filter {
  String get label => switch (this) {
        Filter.all => 'All',
        Filter.watch => 'Watch',
        Filter.read => 'Read',
        Filter.task => 'To do',
        Filter.done => 'Done',
      };
}

class HomeScreen extends StatefulWidget {
  final String? launchPayload;
  const HomeScreen({super.key, this.launchPayload});

  @override
  State<HomeScreen> createState() => _HomeScreenState();
}

class _HomeScreenState extends State<HomeScreen> with WidgetsBindingObserver {
  List<Item> _items = [];
  bool _loaded = false;
  Filter _filter = Filter.all;
  bool _searching = false;
  final _search = TextEditingController();
  bool _syncing = false;
  final _looked = <int>{}; // titles already looked up since the app opened

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    Reminders.onTap = _openFromReminder;
    _start();
  }

  Future<void> _start() async {
    await _sync();
    if (widget.launchPayload != null) _openFromReminder(widget.launchPayload!);
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    _search.dispose();
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed) return;
    _reload();
    _sync();
  }

  Future<void> _reload() async {
    final items = await Store.load();
    if (!mounted) return;
    setState(() {
      _items = items;
      _loaded = true;
    });
  }

  /// Brings in anything shared since last time, then looks up real titles and pictures.
  Future<void> _sync() async {
    if (_syncing) return;
    _syncing = true;
    try {
      var fresh = <int>{};
      try {
        fresh = await ShareIn.collect();
      } catch (_) {}
      await _reload();
      final todo = _items
          .where((e) =>
              e.url != null &&
              !e.done &&
              !_looked.contains(e.id) &&
              (isPlaceholderTitle(e.title, e.url) || (fresh.contains(e.id) && e.picture == null)))
          .toList();
      for (final it in todo) {
        _looked.add(it.id);
        final m = await fetchMeta(it.url!);
        // Read it again: it may have been edited or deleted meanwhile.
        final now = (await Store.load()).where((e) => e.id == it.id && e.url == it.url).firstOrNull;
        if (now == null) continue;
        if (m.title != null && isPlaceholderTitle(now.title, now.url)) now.title = m.title!;
        now.thumb ??= m.image;
        now.channel ??= m.author;
        await Store.put(now);
        await _reload();
      }
    } finally {
      _syncing = false;
    }
  }

  Future<void> _openFromReminder(String payload) async {
    final id = int.tryParse(payload);
    final items = await Store.load();
    Item? it;
    for (final e in items) {
      if (e.id == id) it = e;
    }
    if (it == null || !mounted) return;
    if (it.url != null) {
      await openLink(it.url!);
    } else {
      await _edit(it);
    }
  }

  Future<void> _add() async {
    final r = await Navigator.of(context).push<EditResult>(MaterialPageRoute(builder: (_) => const EditScreen()));
    if (r != null) await _reload();
  }

  Future<void> _edit(Item it) async {
    await Navigator.of(context).push<EditResult>(MaterialPageRoute(builder: (_) => EditScreen(item: it)));
    await _reload();
  }

  Future<void> _toggleDone(Item it) async {
    it.done = !it.done;
    it.doneAt = it.done ? DateTime.now() : null;
    await Store.put(it);
    try {
      if (it.done) {
        await Reminders.cancel(it.id);
      } else {
        await Reminders.schedule(it);
      }
    } catch (_) {}
    await _reload();
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(
        content: Text(it.done ? 'Marked done' : 'Moved back to your list'),
        action: SnackBarAction(label: 'Undo', onPressed: () => _toggleDone(it)),
      ));
  }

  Future<void> _delete(Item it) async {
    await Store.remove(it.id);
    try {
      await Reminders.cancel(it.id);
    } catch (_) {}
    await _reload();
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(
        content: const Text('Deleted'),
        action: SnackBarAction(
          label: 'Undo',
          onPressed: () async {
            await Store.put(it);
            try {
              await Reminders.schedule(it);
            } catch (_) {}
            await _reload();
          },
        ),
      ));
  }

  Future<void> _open(Item it) async {
    if (it.url == null) {
      await _edit(it);
      return;
    }
    final ok = await openLink(it.url!);
    if (!ok && mounted) {
      ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text("Couldn't open this link")));
    }
  }

  void _menu(Item it) {
    showModalBottomSheet(
      context: context,
      showDragHandle: true,
      builder: (c) => SafeArea(
        child: Column(mainAxisSize: MainAxisSize.min, children: [
          Padding(
            padding: const EdgeInsets.fromLTRB(20, 0, 20, 8),
            child: Text(it.title, maxLines: 2, overflow: TextOverflow.ellipsis, style: Theme.of(c).textTheme.titleMedium),
          ),
          if (it.url != null)
            ListTile(
              leading: const Icon(Icons.open_in_new_rounded),
              title: Text('Open in ${it.source == Source.web ? 'browser' : it.source.label}'),
              onTap: () {
                Navigator.pop(c);
                _open(it);
              },
            ),
          ListTile(
            leading: Icon(it.done ? Icons.undo_rounded : Icons.check_circle_outline_rounded),
            title: Text(it.done ? 'Mark not done' : 'Mark done'),
            onTap: () {
              Navigator.pop(c);
              _toggleDone(it);
            },
          ),
          ListTile(
            leading: const Icon(Icons.edit_outlined),
            title: const Text('Edit, note or reminder'),
            onTap: () {
              Navigator.pop(c);
              _edit(it);
            },
          ),
          ListTile(
            leading: const Icon(Icons.share_outlined),
            title: const Text('Share'),
            onTap: () {
              Navigator.pop(c);
              Share.share([it.title, if (it.url != null) it.url!, if (it.note.isNotEmpty) it.note].join('\n'));
            },
          ),
          if (it.url != null)
            ListTile(
              leading: const Icon(Icons.copy_rounded),
              title: const Text('Copy link'),
              onTap: () {
                Navigator.pop(c);
                Clipboard.setData(ClipboardData(text: it.url!));
                ScaffoldMessenger.of(context).showSnackBar(const SnackBar(content: Text('Link copied')));
              },
            ),
          ListTile(
            leading: Icon(Icons.delete_outline_rounded, color: Theme.of(c).colorScheme.error),
            title: Text('Delete', style: TextStyle(color: Theme.of(c).colorScheme.error)),
            onTap: () {
              Navigator.pop(c);
              _delete(it);
            },
          ),
        ]),
      ),
    );
  }

  List<Item> _visible() {
    final q = _search.text.trim().toLowerCase();
    Iterable<Item> list = _items;
    list = switch (_filter) {
      Filter.all => list.where((e) => !e.done),
      Filter.watch => list.where((e) => !e.done && e.kind == Kind.watch),
      Filter.read => list.where((e) => !e.done && e.kind == Kind.read),
      Filter.task => list.where((e) => !e.done && e.kind == Kind.task),
      Filter.done => list.where((e) => e.done),
    };
    if (q.isNotEmpty) {
      list = list.where((e) =>
          e.title.toLowerCase().contains(q) ||
          e.note.toLowerCase().contains(q) ||
          (e.url ?? '').toLowerCase().contains(q) ||
          (e.channel ?? '').toLowerCase().contains(q) ||
          e.source.label.toLowerCase().contains(q));
    }
    final out = list.toList();
    if (_filter == Filter.done) {
      out.sort((a, b) => (b.doneAt ?? b.created).compareTo(a.doneAt ?? a.created));
    } else {
      out.sort((a, b) => b.created.compareTo(a.created));
    }
    return out;
  }

  int _count(Filter f) => switch (f) {
        Filter.all => _items.where((e) => !e.done).length,
        Filter.watch => _items.where((e) => !e.done && e.kind == Kind.watch).length,
        Filter.read => _items.where((e) => !e.done && e.kind == Kind.read).length,
        Filter.task => _items.where((e) => !e.done && e.kind == Kind.task).length,
        Filter.done => _items.where((e) => e.done).length,
      };

  Future<void> _clearDone() async {
    final n = _count(Filter.done);
    if (n == 0) return;
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Clear done items?'),
        content: Text('$n done ${n == 1 ? 'item' : 'items'} will be deleted.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, true), child: const Text('Clear')),
        ],
      ),
    );
    if (ok != true) return;
    await Store.clearDone();
    await _reload();
  }

  void _exportList() {
    final pending = _items.where((e) => !e.done).toList()..sort((a, b) => b.created.compareTo(a.created));
    if (pending.isEmpty) return;
    final b = StringBuffer('My LaterBox list\n');
    for (final k in Kind.values) {
      final group = pending.where((e) => e.kind == k).toList();
      if (group.isEmpty) continue;
      b.writeln('\n${k.label}:');
      for (final e in group) {
        b.writeln('• ${e.title}${e.url != null ? '\n  ${e.url}' : ''}');
      }
    }
    Share.share(b.toString());
  }

  void _help() {
    showModalBottomSheet(
      context: context,
      showDragHandle: true,
      isScrollControlled: true,
      builder: (c) => const SafeArea(child: Padding(padding: EdgeInsets.fromLTRB(20, 0, 20, 20), child: _HowTo())),
    );
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final visible = _visible();
    return Scaffold(
      appBar: AppBar(
        title: _searching
            ? TextField(
                controller: _search,
                autofocus: true,
                onChanged: (_) => setState(() {}),
                decoration: const InputDecoration(hintText: 'Search', filled: false, border: InputBorder.none),
              )
            : const Text('LaterBox', style: TextStyle(fontWeight: FontWeight.w800)),
        actions: [
          IconButton(
            tooltip: _searching ? 'Close search' : 'Search',
            icon: Icon(_searching ? Icons.close_rounded : Icons.search_rounded),
            onPressed: () => setState(() {
              _searching = !_searching;
              if (!_searching) _search.clear();
            }),
          ),
          PopupMenuButton<String>(
            onSelected: (v) {
              if (v == 'help') _help();
              if (v == 'export') _exportList();
              if (v == 'clear') _clearDone();
            },
            itemBuilder: (_) => const [
              PopupMenuItem(value: 'help', child: Text('How to add from apps')),
              PopupMenuItem(value: 'export', child: Text('Share my list')),
              PopupMenuItem(value: 'clear', child: Text('Clear done items')),
            ],
          ),
        ],
      ),
      body: Column(children: [
        SizedBox(
          height: 52,
          child: ListView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
            children: [
              for (final f in Filter.values)
                Padding(
                  padding: const EdgeInsets.only(right: 8),
                  child: ChoiceChip(
                    label: Text('${f.label}  ${_count(f)}'),
                    selected: _filter == f,
                    onSelected: (_) => setState(() => _filter = f),
                  ),
                ),
            ],
          ),
        ),
        Expanded(
          child: !_loaded
              ? const SizedBox()
              : visible.isEmpty
                  ? _empty(cs)
                  : RefreshIndicator(
                      onRefresh: _reload,
                      child: ListView.separated(
                        padding: const EdgeInsets.fromLTRB(12, 4, 12, 96),
                        itemCount: visible.length,
                        separatorBuilder: (_, __) => const SizedBox(height: 8),
                        itemBuilder: (_, i) => _tile(visible[i], cs),
                      ),
                    ),
        ),
      ]),
      floatingActionButton: FloatingActionButton.extended(
        onPressed: _add,
        icon: const Icon(Icons.add_rounded),
        label: const Text('Add'),
      ),
    );
  }

  Widget _empty(ColorScheme cs) {
    if (_items.isEmpty) {
      return ListView(padding: const EdgeInsets.all(24), children: const [_HowTo()]);
    }
    final text = _search.text.isNotEmpty
        ? 'Nothing matches your search.'
        : _filter == Filter.done
            ? 'Nothing done yet.'
            : 'All clear here. 🎉';
    return Center(child: Text(text, style: TextStyle(color: cs.onSurfaceVariant, fontSize: 16)));
  }

  Widget _tile(Item it, ColorScheme cs) {
    final hasPic = it.picture != null;
    final sub = <String>[
      it.source == Source.none ? it.kind.label : it.source.label,
      if (it.channel != null && it.channel!.isNotEmpty) it.channel!,
      ago(it.created),
    ].join(' · ');
    return Dismissible(
      key: ValueKey('${it.id}-${it.done}'),
      background: _swipeBg(cs.primaryContainer, cs.onPrimaryContainer, it.done ? Icons.undo_rounded : Icons.check_rounded,
          it.done ? 'Not done' : 'Done', Alignment.centerLeft),
      secondaryBackground:
          _swipeBg(cs.errorContainer, cs.onErrorContainer, Icons.delete_outline_rounded, 'Delete', Alignment.centerRight),
      confirmDismiss: (dir) async {
        if (dir == DismissDirection.startToEnd) {
          await _toggleDone(it);
          return false;
        }
        return true;
      },
      onDismissed: (_) => _delete(it),
      child: Card(
        elevation: 0,
        margin: EdgeInsets.zero,
        color: cs.surfaceContainerLow,
        shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: () => _open(it),
          onLongPress: () => _menu(it),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(10, 10, 4, 10),
            child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
              hasPic
                  ? Stack(alignment: Alignment.center, children: [
                      ThumbBox(url: it.picture, source: it.source),
                      if (it.kind == Kind.watch)
                        Container(
                          decoration: const BoxDecoration(color: Colors.black45, shape: BoxShape.circle),
                          padding: const EdgeInsets.all(4),
                          child: const Icon(Icons.play_arrow_rounded, color: Colors.white, size: 22),
                        ),
                    ])
                  : SourceBadge(it.source),
              const SizedBox(width: 12),
              Expanded(
                child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  Text(
                    it.title.isEmpty ? (it.url ?? '') : it.title,
                    maxLines: 3,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontWeight: FontWeight.w600,
                      fontSize: 15,
                      height: 1.25,
                      decoration: it.done ? TextDecoration.lineThrough : null,
                      color: it.done ? cs.onSurfaceVariant : cs.onSurface,
                    ),
                  ),
                  const SizedBox(height: 4),
                  Text(sub,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: TextStyle(fontSize: 12.5, color: cs.onSurfaceVariant)),
                  if (it.note.isNotEmpty)
                    Padding(
                      padding: const EdgeInsets.only(top: 4),
                      child: Text(it.note,
                          maxLines: 2, overflow: TextOverflow.ellipsis, style: TextStyle(fontSize: 13, color: cs.onSurfaceVariant)),
                    ),
                  if (it.remindAt != null && !it.done)
                    Padding(
                      padding: const EdgeInsets.only(top: 6),
                      child: _reminderChip(it.remindAt!, cs),
                    ),
                ]),
              ),
              IconButton(
                tooltip: it.done ? 'Mark not done' : 'Mark done',
                onPressed: () => _toggleDone(it),
                icon: Icon(
                  it.done ? Icons.check_circle_rounded : Icons.radio_button_unchecked_rounded,
                  color: it.done ? cs.primary : cs.outline,
                ),
              ),
            ]),
          ),
        ),
      ),
    );
  }

  Widget _reminderChip(DateTime at, ColorScheme cs) {
    final late = at.isBefore(DateTime.now());
    final c = late ? cs.error : cs.primary;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 3),
      decoration: BoxDecoration(color: c.withValues(alpha: 0.12), borderRadius: BorderRadius.circular(20)),
      child: Row(mainAxisSize: MainAxisSize.min, children: [
        Icon(Icons.alarm_rounded, size: 14, color: c),
        const SizedBox(width: 4),
        Text(whenText(at), style: TextStyle(fontSize: 12, color: c, fontWeight: FontWeight.w600)),
      ]),
    );
  }

  Widget _swipeBg(Color bg, Color fg, IconData icon, String label, Alignment align) {
    return Container(
      decoration: BoxDecoration(color: bg, borderRadius: BorderRadius.circular(16)),
      alignment: align,
      padding: const EdgeInsets.symmetric(horizontal: 20),
      child: Row(mainAxisSize: MainAxisSize.min, children: [
        Icon(icon, color: fg),
        const SizedBox(width: 6),
        Text(label, style: TextStyle(color: fg, fontWeight: FontWeight.w600)),
      ]),
    );
  }
}

class _HowTo extends StatelessWidget {
  const _HowTo();

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    Widget step(String n, String title, String text) => Padding(
          padding: const EdgeInsets.only(bottom: 14),
          child: Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
            CircleAvatar(radius: 14, backgroundColor: cs.primaryContainer, child: Text(n, style: TextStyle(color: cs.onPrimaryContainer, fontWeight: FontWeight.w700))),
            const SizedBox(width: 12),
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Text(title, style: const TextStyle(fontWeight: FontWeight.w700, fontSize: 15)),
                const SizedBox(height: 2),
                Text(text, style: TextStyle(color: cs.onSurfaceVariant)),
              ]),
            ),
          ]),
        );
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Icon(Icons.inbox_rounded, size: 48, color: cs.primary),
      const SizedBox(height: 8),
      Text('Save it now, do it later', style: Theme.of(context).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.w800)),
      const SizedBox(height: 6),
      Text('Videos, reels, posts, links and tasks, all in one list.', style: TextStyle(color: cs.onSurfaceVariant)),
      const SizedBox(height: 20),
      step('1', 'Tap Share', 'On any YouTube video, Instagram reel, Facebook post or web page, tap Share.'),
      step('2', 'Pick LaterBox', 'Choose LaterBox in the share list. (Tap "More" if you don\'t see it.)'),
      step('3', 'That\'s it', 'It saves by itself and you stay on the video. Press and hold an entry here to add a note or a reminder.'),
      step('4', 'Open it later', 'Tap an entry to open it right in YouTube, Instagram or Facebook. Tick it when done.'),
      const SizedBox(height: 4),
      Text('For tasks, tap + Add and type what you need to do.', style: TextStyle(color: cs.onSurfaceVariant)),
    ]);
  }
}
