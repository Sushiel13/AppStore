/// Works out what was shared: the link in it, which app it came from,
/// and a first title, without going online.
library;

enum Source { youtube, instagram, facebook, x, web, none }

enum Kind { watch, read, task }

extension SourceInfo on Source {
  String get label => switch (this) {
        Source.youtube => 'YouTube',
        Source.instagram => 'Instagram',
        Source.facebook => 'Facebook',
        Source.x => 'X',
        Source.web => 'Link',
        Source.none => 'Task',
      };
}

extension KindInfo on Kind {
  String get label => switch (this) {
        Kind.watch => 'Watch',
        Kind.read => 'Read',
        Kind.task => 'To do',
      };
}

class Shared {
  final String? url;
  final Source source;
  final Kind kind;
  final String title; // a guess; may be replaced by the page's real title
  final String note; // any text that came with the link
  const Shared({this.url, required this.source, required this.kind, required this.title, this.note = ''});
}

final _urlRe = RegExp(r'''(https?://[^\s<>"']+)|((?:www\.)?(?:youtu\.be|youtube\.com|instagram\.com|facebook\.com|fb\.watch|x\.com|twitter\.com)/[^\s<>"']+)''',
    caseSensitive: false);

/// First link in [text], with https:// added when missing and trailing punctuation removed.
String? findUrl(String text) {
  final m = _urlRe.firstMatch(text);
  if (m == null) return null;
  var u = m.group(0)!;
  while (u.isNotEmpty && '.,;:!?)]}>»'.contains(u[u.length - 1])) {
    u = u.substring(0, u.length - 1);
  }
  if (!u.toLowerCase().startsWith('http')) u = 'https://$u';
  return u;
}

String _host(String url) {
  final h = Uri.tryParse(url)?.host.toLowerCase() ?? '';
  return h.startsWith('www.') ? h.substring(4) : h.startsWith('m.') ? h.substring(2) : h;
}

Source sourceOf(String? url) {
  if (url == null) return Source.none;
  final h = _host(url);
  bool on(String d) => h == d || h.endsWith('.$d');
  if (on('youtube.com') || h == 'youtu.be' || on('youtube-nocookie.com')) return Source.youtube;
  if (on('instagram.com') || h == 'instagr.am') return Source.instagram;
  if (on('facebook.com') || h == 'fb.watch' || h == 'fb.com' || h == 'fb.me') return Source.facebook;
  if (on('x.com') || on('twitter.com')) return Source.x;
  return Source.web;
}

/// YouTube video id from watch, youtu.be, shorts, live and embed links.
String? youtubeId(String? url) {
  if (url == null || sourceOf(url) != Source.youtube) return null;
  final u = Uri.tryParse(url);
  if (u == null) return null;
  String? id;
  if (_host(url) == 'youtu.be') {
    id = u.pathSegments.isNotEmpty ? u.pathSegments.first : null;
  } else if (u.queryParameters['v'] != null) {
    id = u.queryParameters['v'];
  } else {
    final s = u.pathSegments;
    if (s.length >= 2 && ['shorts', 'live', 'embed', 'v'].contains(s[0])) id = s[1];
  }
  if (id == null || !RegExp(r'^[A-Za-z0-9_-]{6,}$').hasMatch(id)) return null;
  return id;
}

bool isVideoLink(String? url) {
  if (url == null) return false;
  final s = sourceOf(url);
  if (s == Source.youtube) return true;
  final p = (Uri.tryParse(url)?.path ?? '').toLowerCase();
  if (s == Source.instagram) return p.contains('/reel') || p.contains('/tv/') || p.contains('/p/');
  if (s == Source.facebook) {
    return _host(url) == 'fb.watch' || p.contains('/watch') || p.contains('/videos') || p.contains('/reel') || p.contains('/share/v') || p.contains('/share/r');
  }
  if (s == Source.x) return false;
  return RegExp(r'\.(mp4|mkv|webm|m3u8)$').hasMatch(p) || ['vimeo.com', 'dailymotion.com', 'twitch.tv'].any((d) => _host(url).endsWith(d));
}

Kind kindOf(String? url) {
  if (url == null) return Kind.task;
  return isVideoLink(url) || sourceOf(url) == Source.youtube ? Kind.watch : Kind.read;
}

/// A title to show before the real one is fetched.
String fallbackTitle(String? url) {
  if (url == null) return '';
  final s = sourceOf(url);
  final p = (Uri.tryParse(url)?.path ?? '').toLowerCase();
  switch (s) {
    case Source.youtube:
      return p.startsWith('/shorts') ? 'YouTube Short' : 'YouTube video';
    case Source.instagram:
      return p.contains('/reel') ? 'Instagram reel' : 'Instagram post';
    case Source.facebook:
      return isVideoLink(url) ? 'Facebook video' : 'Facebook post';
    case Source.x:
      return 'Post on X';
    case Source.web:
      return _host(url);
    case Source.none:
      return '';
  }
}

/// Reads what another app shared. [subject] is the share's subject line, which
/// browsers fill with the page title.
Shared parseShared(String? text, {String? subject}) {
  final t = (text ?? '').trim();
  final sub = (subject ?? '').trim();
  final url = findUrl(t) ?? (sub.isNotEmpty ? findUrl(sub) : null);
  if (url == null) {
    // Plain text: a task. First line is the title, the rest is the note.
    final all = [sub, t].where((e) => e.isNotEmpty).join('\n');
    final lines = all.split('\n');
    final title = lines.first.trim();
    final note = lines.skip(1).join('\n').trim();
    return Shared(source: Source.none, kind: Kind.task, title: title, note: note);
  }
  // Words around the link, e.g. "Watch this! https://..." or a page title.
  var rest = t.replaceFirst(_urlRe, ' ').replaceAll(RegExp(r'\s+'), ' ').trim();
  rest = rest.replaceAll(RegExp(r'^[-–—:|]+|[-–—:|]+$'), '').trim();
  var title = sub.isNotEmpty && findUrl(sub) == null ? sub : '';
  var note = '';
  if (rest.isNotEmpty) {
    if (title.isEmpty && rest.length <= 120) {
      title = rest;
    } else if (rest != title) {
      note = rest;
    }
  }
  if (title.isEmpty) title = fallbackTitle(url);
  return Shared(url: url, source: sourceOf(url), kind: kindOf(url), title: title, note: note);
}

/// True when [title] is only a placeholder, so a fetched title should replace it.
bool isPlaceholderTitle(String title, String? url) {
  final t = title.trim().toLowerCase();
  if (t.isEmpty) return true;
  if (url != null && t == fallbackTitle(url).toLowerCase()) return true;
  return const {'youtube', 'instagram', 'facebook', 'x', 'login • instagram', 'log in to facebook', 'facebook - log in or sign up'}.contains(t);
}
