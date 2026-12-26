import 'dart:convert';

import 'package:shared_preferences/shared_preferences.dart';

import 'models.dart';

/// Saves the list on the phone. Always re-reads before a change, because the
/// list can change while a screen is open.
class Store {
  static const _key = 'items_v1';

  static Future<List<Item>> load() async {
    final p = await SharedPreferences.getInstance();
    await p.reload();
    final raw = p.getString(_key);
    if (raw == null || raw.isEmpty) return [];
    try {
      final list = jsonDecode(raw) as List;
      return list.map((e) => Item.fromJson(Map<String, dynamic>.from(e as Map))).toList();
    } catch (_) {
      return [];
    }
  }

  static Future<void> _save(List<Item> items) async {
    final p = await SharedPreferences.getInstance();
    await p.setString(_key, jsonEncode(items.map((e) => e.toJson()).toList()));
  }

  static Future<void> replaceAll(List<Item> items) => _save(items);

  /// Adds or replaces [item] by id.
  static Future<void> put(Item item) async {
    final items = await load();
    final i = items.indexWhere((e) => e.id == item.id);
    if (i >= 0) {
      items[i] = item;
    } else {
      items.add(item);
    }
    await _save(items);
  }

  static Future<void> remove(int id) async {
    final items = await load();
    items.removeWhere((e) => e.id == id);
    await _save(items);
  }

  static Future<void> clearDone() async {
    final items = await load();
    items.removeWhere((e) => e.done);
    await _save(items);
  }

  static Future<Item?> findByUrl(String url) async {
    final items = await load();
    for (final e in items) {
      if (e.url == url) return e;
    }
    return null;
  }

  /// A new id that also fits a notification id (31-bit).
  static int newId() => idFor(DateTime.now());
  static int idFor(DateTime t) => t.millisecondsSinceEpoch % 2000000000;
}
