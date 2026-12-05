import 'dart:convert';
import 'dart:io';

import 'package:flutter/foundation.dart';
import 'package:path_provider/path_provider.dart';
import 'package:shared_preferences/shared_preferences.dart';

import 'models.dart';

class Settings {
  static late SharedPreferences _p;
  static Future<void> load() async => _p = await SharedPreferences.getInstance();

  /// Key built into the app by CI (GitHub secret GEMINI_API_KEY), so users don't need their own.
  static const builtInKey = String.fromEnvironment('GEMINI_KEY');

  /// The key to use: the user's own if they entered one, else the built-in one.
  static String get key => apiKey.isNotEmpty ? apiKey : builtInKey;

  static String get apiKey => _p.getString('apiKey') ?? '';
  static set apiKey(String v) => _p.setString('apiKey', v.trim());

  /// Model the user picked, or empty to choose automatically.
  static String get model => _p.getString('model') ?? '';
  static set model(String v) => _p.setString('model', v.trim());

  /// The model that worked last time when choosing automatically.
  static String get autoModel => _p.getString('autoModel') ?? '';
  static set autoModel(String v) => _p.setString('autoModel', v);

  /// original = Devanagari for Hindi/Marathi, roman = Roman letters.
  static String get script => _p.getString('script') ?? 'original';
  static set script(String v) => _p.setString('script', v);

  static bool get translate => _p.getBool('translate') ?? true;
  static set translate(bool v) => _p.setBool('translate', v);

  /// en | hi | mr
  static String get notesLang => _p.getString('notesLang') ?? 'en';
  static set notesLang(String v) => _p.setString('notesLang', v);

  static bool get autoProcess => _p.getBool('autoProcess') ?? true;
  static set autoProcess(bool v) => _p.setBool('autoProcess', v);

  static bool get showEnglish => _p.getBool('showEnglish') ?? false;
  static set showEnglish(bool v) => _p.setBool('showEnglish', v);

  /// Words the AI should spell correctly: names, places, company terms.
  static String get vocabulary => _p.getString('vocabulary') ?? '';
  static set vocabulary(String v) => _p.setString('vocabulary', v.trim());

  static bool get consentShown => _p.getBool('consentShown') ?? false;
  static set consentShown(bool v) => _p.setBool('consentShown', v);
}

/// Every recording is two files in the app's private folder:
/// `<id>.m4a` (or the imported file) and `<id>.json` (transcript + notes).
class Store extends ChangeNotifier {
  Store._();
  static final Store instance = Store._();

  late Directory dir;
  final List<Recording> items = [];

  Future<void> load() async {
    final docs = await getApplicationDocumentsDirectory();
    dir = Directory('${docs.path}/recordings');
    await dir.create(recursive: true);
    items.clear();
    for (final f in dir.listSync().whereType<File>().where((f) => f.path.endsWith('.json'))) {
      try {
        items.add(Recording.fromJson(jsonDecode(await f.readAsString())));
      } catch (e) {
        debugPrint('Skipping ${f.path}: $e');
      }
    }
    items.sort((a, b) => b.createdAt.compareTo(a.createdAt));
    notifyListeners();
  }

  String audioPath(Recording r) => '${dir.path}/${r.audioFile}';

  Recording? byId(String id) {
    for (final r in items) {
      if (r.id == id) return r;
    }
    return null;
  }

  Future<void> save(Recording r) async {
    if (!items.contains(r)) {
      items.insert(0, r);
      items.sort((a, b) => b.createdAt.compareTo(a.createdAt));
    }
    final f = File('${dir.path}/${r.id}.json');
    final tmp = File('${f.path}.tmp');
    await tmp.writeAsString(jsonEncode(r.toJson()));
    await tmp.rename(f.path);
    notifyListeners();
  }

  /// Tells the screens to redraw without writing to disk (progress text).
  void touch() => notifyListeners();

  Future<void> delete(Recording r) async {
    items.remove(r);
    for (final p in ['${dir.path}/${r.id}.json', audioPath(r)]) {
      final f = File(p);
      if (await f.exists()) await f.delete();
    }
    notifyListeners();
  }

  static String newId() => DateTime.now().millisecondsSinceEpoch.toString();
}
