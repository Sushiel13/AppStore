import 'dart:convert';

import 'package:flutter/services.dart';

import 'links.dart';
import 'models.dart';
import 'store.dart';

class Incoming {
  final String text;
  final String subject;
  final DateTime at;
  const Incoming(this.text, this.subject, this.at);
}

/// Moves what was sent with Share → LaterBox into the list. Android saves each
/// share by itself (ShareActivity.kt); the app picks them up when it opens.
class ShareIn {
  static const _ch = MethodChannel('laterbox/share');

  /// Returns the ids of the entries that were added or changed.
  static Future<Set<int>> collect() async {
    final raw = await _ch.invokeMethod<String>('inbox');
    final waiting = parseInbox(raw ?? '[]');
    if (waiting.isEmpty) return {};
    final items = await Store.load();
    final ids = mergeInbox(items, waiting);
    await Store.replaceAll(items);
    // Only now is it safe to forget them.
    await _ch.invokeMethod('inboxDone', waiting.length);
    return ids;
  }
}

List<Incoming> parseInbox(String raw) => [
      for (final e in jsonDecode(raw) as List)
        Incoming(e['text'] as String, e['subject'] as String, DateTime.fromMillisecondsSinceEpoch(e['at'] as int)),
    ];

/// Adds [waiting] to [items]. A link that is already there isn't added twice;
/// if it was done, it goes back on the list.
Set<int> mergeInbox(List<Item> items, List<Incoming> waiting) {
  final ids = <int>{};
  for (final inc in waiting) {
    final s = parseShared(inc.text, subject: inc.subject);
    if (s.url == null && s.title.isEmpty) continue;
    final old = s.url == null ? -1 : items.indexWhere((e) => e.url == s.url);
    if (old >= 0) {
      items[old].done = false;
      items[old].doneAt = null;
      ids.add(items[old].id);
      continue;
    }
    var id = Store.idFor(inc.at);
    while (items.any((e) => e.id == id)) {
      id++;
    }
    items.add(Item(id: id, title: s.title, url: s.url, note: s.note, kind: s.kind, source: s.source, created: inc.at));
    ids.add(id);
  }
  return ids;
}
