import 'dart:convert';

import 'package:http/http.dart' as http;

import 'links.dart';

class Meta {
  final String? title;
  final String? image;
  final String? author;
  const Meta({this.title, this.image, this.author});
}

/// Looks up a link's real title and picture. Returns empty Meta on any problem.
Future<Meta> fetchMeta(String url) async {
  try {
    if (sourceOf(url) == Source.youtube) {
      final m = await _youtube(url);
      if (m.title != null) return m;
    }
    return await _page(url);
  } catch (_) {
    return const Meta();
  }
}

Future<Meta> _youtube(String url) async {
  final id = youtubeId(url);
  final watch = id != null ? 'https://www.youtube.com/watch?v=$id' : url;
  final r = await http
      .get(Uri.parse('https://www.youtube.com/oembed?format=json&url=${Uri.encodeComponent(watch)}'))
      .timeout(const Duration(seconds: 8));
  if (r.statusCode != 200) return const Meta();
  final j = jsonDecode(utf8.decode(r.bodyBytes)) as Map<String, dynamic>;
  return Meta(
    title: (j['title'] as String?)?.trim(),
    author: (j['author_name'] as String?)?.trim(),
    image: id != null ? 'https://i.ytimg.com/vi/$id/hqdefault.jpg' : j['thumbnail_url'] as String?,
  );
}

Future<Meta> _page(String url) async {
  final s = sourceOf(url);
  // Instagram and Facebook only show titles to link-preview bots.
  final ua = (s == Source.instagram || s == Source.facebook)
      ? 'facebookexternalhit/1.1 (+http://www.facebook.com/externalhit_uatext.php)'
      : 'Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36';
  final client = http.Client();
  try {
    final req = http.Request('GET', Uri.parse(url))
      ..headers['User-Agent'] = ua
      ..headers['Accept-Language'] = 'en-IN,en;q=0.9'
      ..followRedirects = true
      ..maxRedirects = 8;
    final res = await client.send(req).timeout(const Duration(seconds: 8));
    if (res.statusCode >= 400) return const Meta();
    final type = res.headers['content-type'] ?? '';
    if (type.isNotEmpty && !type.contains('html')) return const Meta();
    // Only the head of the page is needed.
    final bytes = <int>[];
    await for (final chunk in res.stream.timeout(const Duration(seconds: 8))) {
      bytes.addAll(chunk);
      if (bytes.length > 400000) break;
    }
    return parseHtmlMeta(utf8.decode(bytes, allowMalformed: true), url);
  } finally {
    client.close();
  }
}

String _unescape(String s) => s
    .replaceAllMapped(RegExp(r'&#x([0-9a-fA-F]+);'), (m) => String.fromCharCode(int.parse(m[1]!, radix: 16)))
    .replaceAllMapped(RegExp(r'&#(\d+);'), (m) => String.fromCharCode(int.parse(m[1]!)))
    .replaceAll('&quot;', '"')
    .replaceAll('&#39;', "'")
    .replaceAll('&apos;', "'")
    .replaceAll('&lt;', '<')
    .replaceAll('&gt;', '>')
    .replaceAll('&nbsp;', ' ')
    .replaceAll('&amp;', '&')
    .replaceAll(RegExp(r'\s+'), ' ')
    .trim();

String? _metaTag(String html, String name) {
  final tags = RegExp(r'<meta\s[^>]*>', caseSensitive: false).allMatches(html);
  for (final t in tags) {
    final tag = t.group(0)!;
    final key = RegExp('(?:property|name)\\s*=\\s*["\']${RegExp.escape(name)}["\']', caseSensitive: false);
    if (!key.hasMatch(tag)) continue;
    final c = RegExp(r'''content\s*=\s*(?:"([^"]*)"|'([^']*)')''', caseSensitive: false).firstMatch(tag);
    final v = c?.group(1) ?? c?.group(2);
    if (v != null && v.trim().isNotEmpty) return _unescape(v);
  }
  return null;
}

/// Pulls og:title / <title> and og:image out of a page.
Meta parseHtmlMeta(String html, String url) {
  var title = _metaTag(html, 'og:title') ?? _metaTag(html, 'twitter:title');
  if (title == null) {
    final m = RegExp(r'<title[^>]*>([\s\S]*?)</title>', caseSensitive: false).firstMatch(html);
    if (m != null) title = _unescape(m.group(1)!);
  }
  final desc = _metaTag(html, 'og:description');
  // Instagram's og:title is often just "Name on Instagram"; its description has the caption.
  if (sourceOf(url) == Source.instagram && desc != null) {
    final q = RegExp(r'[:：]\s*"([\s\S]+)"').firstMatch(desc);
    if (q != null && q.group(1)!.trim().isNotEmpty) {
      final who = title?.replaceAll(RegExp(r'\s+on Instagram.*$', caseSensitive: false), '').trim();
      title = _short(q.group(1)!.trim());
      return Meta(title: title, image: _metaTag(html, 'og:image'), author: who);
    }
  }
  if (title != null && isPlaceholderTitle(title, url)) title = null;
  var image = _metaTag(html, 'og:image') ?? _metaTag(html, 'twitter:image');
  if (image != null && image.startsWith('/')) {
    final u = Uri.parse(url);
    image = '${u.scheme}://${u.host}$image';
  }
  return Meta(title: title == null ? null : _short(title), image: image);
}

String _short(String s) {
  final one = s.replaceAll(RegExp(r'\s+'), ' ').trim();
  return one.length <= 140 ? one : '${one.substring(0, 137)}…';
}
