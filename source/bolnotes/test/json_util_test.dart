import 'package:bolnotes/json_util.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('parses plain and fenced JSON', () {
    expect(parseModelJson('{"a":1}')!['a'], 1);
    expect(parseModelJson('```json\n{"a":2}\n```')!['a'], 2);
    expect(parseModelJson('Here you go: {"a":3} done')!['a'], 3);
  });

  test('repairs a reply cut off mid-segment', () {
    const cut = '{"segments":[{"speaker":"Speaker 1","start":"00:01","text":"नमस्कार"},'
        '{"speaker":"Speaker 2","start":"00:04","text":"हो, मी ठी';
    final j = parseModelJson(cut)!;
    final segs = j['segments'] as List;
    expect(segs.length, 1);
    expect(segs.first['text'], 'नमस्कार');
  });

  test('repairs a reply cut off after a key', () {
    const cut = '{"title":"Meeting","keyPoints":["one","two"],"summary":';
    final j = parseModelJson(cut)!;
    expect(j['title'], 'Meeting');
    expect((j['keyPoints'] as List).length, 2);
  });

  test('timestamps', () {
    expect(parseTimestamp('01:05'), 65);
    expect(parseTimestamp('1:01:05'), 3665);
    expect(parseTimestamp(12), 12);
    expect(parseTimestamp('2m 3s'), 123);
    expect(formatTime(65), '01:05');
    expect(formatTime(3665), '1:01:05');
    expect(formatDuration(3700), '1h 1m');
  });
}
