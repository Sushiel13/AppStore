import 'dart:async';
import 'dart:convert';
import 'dart:io';

import 'package:http/http.dart' as http;

import 'json_util.dart';
import 'store.dart';

class GeminiException implements Exception {
  final String message;
  final int status;
  GeminiException(this.message, [this.status = 0]);
  @override
  String toString() => message;
}

/// Talks to the Gemini API directly from the phone with the user's own key.
/// There's no server in between.
class Gemini {
  static const _base = 'https://generativelanguage.googleapis.com';
  static const _defaultModel = 'gemini-flash-latest';

  final String key;
  Gemini(this.key);

  Map<String, String> get _h => {'x-goog-api-key': key};

  // ---------- Files API ----------

  /// Uploads an audio file and waits until Gemini can use it.
  /// Returns {uri, name}.
  Future<Map<String, String>> upload(File file, String mime, {void Function(double)? onProgress}) async {
    final length = await file.length();
    final start = await _send(() => http.post(
          Uri.parse('$_base/upload/v1beta/files'),
          headers: {
            ..._h,
            'X-Goog-Upload-Protocol': 'resumable',
            'X-Goog-Upload-Command': 'start',
            'X-Goog-Upload-Header-Content-Length': '$length',
            'X-Goog-Upload-Header-Content-Type': mime,
            'Content-Type': 'application/json',
          },
          body: jsonEncode({
            'file': {'display_name': file.uri.pathSegments.last}
          }),
        ));
    final url = start.headers['x-goog-upload-url'];
    if (url == null) throw GeminiException('Upload could not start. Try again.');

    final req = http.StreamedRequest('POST', Uri.parse(url));
    req.headers.addAll({
      'X-Goog-Upload-Offset': '0',
      'X-Goog-Upload-Command': 'upload, finalize',
    });
    req.contentLength = length;
    var sent = 0;
    final client = http.Client();
    try {
      final respFuture = client.send(req);
      await for (final chunk in file.openRead()) {
        req.sink.add(chunk);
        sent += chunk.length;
        onProgress?.call(sent / length);
      }
      await req.sink.close();
      final resp = await http.Response.fromStream(await respFuture.timeout(const Duration(minutes: 15)));
      _check(resp);
      final f = (jsonDecode(resp.body) as Map)['file'] as Map;
      var state = f['state']?.toString() ?? 'ACTIVE';
      final name = f['name'].toString();
      final uri = f['uri'].toString();
      // Audio is usually ready at once; wait if it's still processing.
      for (var i = 0; state == 'PROCESSING' && i < 60; i++) {
        await Future.delayed(const Duration(seconds: 3));
        final r = await _send(() => http.get(Uri.parse('$_base/v1beta/$name'), headers: _h));
        state = (jsonDecode(r.body) as Map)['state']?.toString() ?? 'ACTIVE';
      }
      if (state == 'FAILED') throw GeminiException('Gemini could not read this audio file.');
      return {'uri': uri, 'name': name};
    } finally {
      client.close();
    }
  }

  /// True if an uploaded file is still on Gemini's side (they're kept ~48 hours).
  Future<bool> fileAlive(String name) async {
    if (name.isEmpty) return false;
    try {
      final r = await http.get(Uri.parse('$_base/v1beta/$name'), headers: _h).timeout(const Duration(seconds: 20));
      return r.statusCode == 200 && (jsonDecode(r.body) as Map)['state'] == 'ACTIVE';
    } catch (_) {
      return false;
    }
  }

  Future<void> deleteFile(String name) async {
    if (name.isEmpty) return;
    try {
      await http.delete(Uri.parse('$_base/v1beta/$name'), headers: _h).timeout(const Duration(seconds: 20));
    } catch (_) {}
  }

  // ---------- generateContent ----------

  /// Sends a prompt (optionally with an uploaded audio file) and returns the
  /// JSON object the model replied with.
  Future<Map<String, dynamic>> json(String prompt, {String? fileUri, String? mime, int maxTokens = 65536}) async {
    final parts = <Map<String, dynamic>>[
      if (fileUri != null)
        {
          'file_data': {'mime_type': mime, 'file_uri': fileUri}
        },
      {'text': prompt},
    ];
    final body = {
      'contents': [
        {'role': 'user', 'parts': parts}
      ],
      'generationConfig': {
        'responseMimeType': 'application/json',
        'temperature': 0.2,
        'maxOutputTokens': maxTokens,
      },
    };
    final reply = await _generate(body);
    final j = parseModelJson(reply.text);
    if (j == null) {
      throw GeminiException(reply.finishReason == 'SAFETY'
          ? 'Gemini blocked this audio for safety reasons.'
          : 'Gemini sent back something unreadable. Tap Retry.');
    }
    j['_finishReason'] = reply.finishReason;
    return j;
  }

  Future<({String text, String finishReason})> _generate(Map<String, dynamic> body) async {
    final picked = Settings.model;
    var model = picked.isNotEmpty ? picked : (Settings.autoModel.isNotEmpty ? Settings.autoModel : _defaultModel);
    for (var attempt = 0;; attempt++) {
      try {
        final r = await _send(
          () => http.post(
            Uri.parse('$_base/v1beta/models/$model:generateContent'),
            headers: {..._h, 'Content-Type': 'application/json'},
            body: jsonEncode(body),
          ),
          timeout: const Duration(minutes: 10),
        );
        final j = jsonDecode(utf8.decode(r.bodyBytes)) as Map<String, dynamic>;
        final cands = j['candidates'] as List?;
        if (cands == null || cands.isEmpty) {
          final block = (j['promptFeedback'] as Map?)?['blockReason'];
          throw GeminiException(block != null ? 'Gemini refused this request ($block).' : 'Gemini sent an empty reply. Tap Retry.');
        }
        final c = cands.first as Map;
        final ps = ((c['content'] as Map?)?['parts'] as List?) ?? [];
        final text = ps.where((p) => p is Map && p['thought'] != true && p['text'] != null).map((p) => p['text']).join();
        return (text: text, finishReason: (c['finishReason'] ?? '').toString());
      } on GeminiException catch (e) {
        // The model name isn't available to this key: pick one that is.
        if ((e.status == 404 || (e.status == 400 && e.message.contains('model'))) && picked.isEmpty && attempt == 0) {
          final m = await _findModel(exclude: model);
          if (m != null) {
            model = m;
            Settings.autoModel = m;
            continue;
          }
        }
        rethrow;
      }
    }
  }

  /// Lists the models this key can use and picks the newest stable Flash one.
  Future<String?> _findModel({String exclude = ''}) async {
    final names = await listModels();
    names.remove(exclude);
    if (names.isEmpty) return null;
    int score(String n) {
      var s = 0;
      final v = RegExp(r'(\d+(?:\.\d+)?)').firstMatch(n);
      if (v != null) s += (double.parse(v.group(1)!) * 100).round();
      if (n.contains('preview') || n.contains('exp')) s -= 1000;
      if (n.contains('latest')) s += 5000;
      if (n.contains('flash')) s += 2000;
      return s;
    }

    names.sort((a, b) => score(b).compareTo(score(a)));
    return names.first;
  }

  /// Models that can transcribe audio and write notes (Flash family).
  Future<List<String>> listModels() async {
    final r = await _send(() => http.get(Uri.parse('$_base/v1beta/models?pageSize=1000'), headers: _h));
    final models = ((jsonDecode(r.body) as Map)['models'] as List?) ?? [];
    final out = <String>[];
    for (final m in models) {
      final name = m['name'].toString().replaceFirst('models/', '');
      final methods = (m['supportedGenerationMethods'] as List?)?.map((e) => e.toString()) ?? [];
      if (!methods.contains('generateContent')) continue;
      if (!name.contains('flash') && !name.contains('pro')) continue;
      const skip = ['image', 'tts', 'live', 'audio', 'transcribe', 'embedding', 'vision', 'lite', 'robotics', 'computer'];
      if (skip.any(name.contains)) continue;
      if (!name.startsWith('gemini')) continue;
      out.add(name);
    }
    out.sort();
    return out;
  }

  /// Quick check that the key works. Returns null when fine, else the problem.
  Future<String?> test() async {
    try {
      final r = await json('Reply with {"ok": true}', maxTokens: 256);
      r.remove('_finishReason');
      return null;
    } on GeminiException catch (e) {
      return e.message;
    } catch (e) {
      return friendly(e);
    }
  }

  // ---------- plumbing ----------

  Future<http.Response> _send(Future<http.Response> Function() call, {Duration timeout = const Duration(minutes: 2)}) async {
    for (var attempt = 0;; attempt++) {
      http.Response r;
      try {
        r = await call().timeout(timeout);
      } on TimeoutException {
        if (attempt < 2) continue;
        throw GeminiException('Gemini took too long to answer. Check your internet and tap Retry.');
      } on SocketException {
        if (attempt < 2) {
          await Future.delayed(Duration(seconds: 3 * (attempt + 1)));
          continue;
        }
        throw GeminiException('No internet connection. Connect and tap Retry.');
      }
      // Busy or overloaded: wait and try again.
      if ((r.statusCode == 503 || r.statusCode == 500 || r.statusCode == 502) && attempt < 3) {
        await Future.delayed(Duration(seconds: 5 * (attempt + 1)));
        continue;
      }
      _check(r);
      return r;
    }
  }

  void _check(http.Response r) {
    if (r.statusCode >= 200 && r.statusCode < 300) return;
    var msg = '';
    try {
      msg = ((jsonDecode(utf8.decode(r.bodyBytes)) as Map)['error'] as Map)['message'].toString();
    } catch (_) {}
    switch (r.statusCode) {
      case 400:
        if (msg.contains('API key') || msg.contains('API_KEY')) {
          throw GeminiException('Your Gemini API key isn\'t valid. Check it in Settings.', 400);
        }
        throw GeminiException(msg.isEmpty ? 'Gemini could not handle this request.' : msg, 400);
      case 401:
      case 403:
        throw GeminiException('Your Gemini API key was refused. Check it in Settings.', r.statusCode);
      case 404:
        throw GeminiException(msg.isEmpty ? 'Model not found.' : msg, 404);
      case 429:
        throw GeminiException(
            'Gemini\'s free limit is used up for now. Wait a minute (or until tomorrow for the daily limit) and tap Retry.', 429);
      default:
        throw GeminiException('Gemini error ${r.statusCode}${msg.isEmpty ? '' : ': $msg'}', r.statusCode);
    }
  }
}

String friendly(Object e) {
  if (e is GeminiException) return e.message;
  if (e is SocketException) return 'No internet connection. Connect and tap Retry.';
  if (e is TimeoutException) return 'It took too long. Check your internet and tap Retry.';
  return e.toString();
}
