import 'package:flutter_test/flutter_test.dart';
import 'package:laterbox/links.dart';
import 'package:laterbox/meta.dart';

void main() {
  test('YouTube share', () {
    final s = parseShared('https://youtu.be/dQw4w9WgXcQ?si=abc123');
    expect(s.url, 'https://youtu.be/dQw4w9WgXcQ?si=abc123');
    expect(s.source, Source.youtube);
    expect(s.kind, Kind.watch);
    expect(youtubeId(s.url), 'dQw4w9WgXcQ');
    expect(s.title, 'YouTube video');
  });

  test('YouTube shorts and watch links', () {
    expect(youtubeId('https://www.youtube.com/shorts/abcDEF12345'), 'abcDEF12345');
    expect(youtubeId('https://m.youtube.com/watch?v=abcDEF12345&t=10'), 'abcDEF12345');
    expect(fallbackTitle('https://youtube.com/shorts/abcDEF12345'), 'YouTube Short');
  });

  test('Instagram reel with text', () {
    final s = parseShared('Check this out https://www.instagram.com/reel/C1abcXYZ/?igsh=MTc4');
    expect(s.source, Source.instagram);
    expect(s.kind, Kind.watch);
    expect(s.title, 'Check this out');
  });

  test('Facebook share link', () {
    final s = parseShared('https://www.facebook.com/share/r/1AbCdEf/');
    expect(s.source, Source.facebook);
    expect(s.kind, Kind.watch);
    expect(sourceOf('https://fb.watch/xyz/'), Source.facebook);
  });

  test('Browser share uses subject as title', () {
    final s = parseShared('https://example.com/article.', subject: 'Great article');
    expect(s.url, 'https://example.com/article');
    expect(s.source, Source.web);
    expect(s.kind, Kind.read);
    expect(s.title, 'Great article');
  });

  test('Plain text becomes a task', () {
    final s = parseShared('Call the bank\nabout the home loan');
    expect(s.url, isNull);
    expect(s.kind, Kind.task);
    expect(s.title, 'Call the bank');
    expect(s.note, 'about the home loan');
  });

  test('Link without https', () {
    expect(findUrl('see youtu.be/dQw4w9WgXcQ now'), 'https://youtu.be/dQw4w9WgXcQ');
  });

  test('Page title from html', () {
    const html = '<html><head><meta property="og:title" content="Tom &amp; Jerry&#39;s day">'
        '<meta property="og:image" content="/img.jpg"><title>x</title></head></html>';
    final m = parseHtmlMeta(html, 'https://example.com/a');
    expect(m.title, "Tom & Jerry's day");
    expect(m.image, 'https://example.com/img.jpg');
  });

  test('Placeholder titles are ignored', () {
    const html = '<title>Instagram</title>';
    expect(parseHtmlMeta(html, 'https://www.instagram.com/p/abc/').title, isNull);
  });
}
