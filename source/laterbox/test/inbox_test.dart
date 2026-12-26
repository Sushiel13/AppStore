import 'package:flutter_test/flutter_test.dart';
import 'package:laterbox/links.dart';
import 'package:laterbox/models.dart';
import 'package:laterbox/share_in.dart';

void main() {
  final at = DateTime(2026, 12, 27, 3);

  test('reads what ShareActivity stored', () {
    final l = parseInbox('[{"text":"https://youtu.be/abcDEF12345","subject":"","at":1000}]');
    expect(l.single.text, 'https://youtu.be/abcDEF12345');
    expect(l.single.at.millisecondsSinceEpoch, 1000);
    expect(parseInbox('[]'), isEmpty);
  });

  test('adds links and tasks with different ids', () {
    final items = <Item>[];
    final ids = mergeInbox(items, [
      Incoming('https://youtu.be/abcDEF12345', '', at),
      Incoming('https://www.instagram.com/reel/C1abcXYZ/', '', at),
      Incoming('Install find-skills', '', at),
      Incoming('  ', '', at),
    ]);
    expect(items.map((e) => e.kind), [Kind.watch, Kind.watch, Kind.task]);
    expect(ids.length, 3);
  });

  test('same link is kept once and comes back if done', () {
    final items = <Item>[];
    final inc = Incoming('https://youtu.be/abcDEF12345', '', at);
    mergeInbox(items, [inc, inc]);
    expect(items.length, 1);
    items.single
      ..done = true
      ..note = 'my note';
    mergeInbox(items, [inc]);
    expect(items.single.done, false);
    expect(items.single.note, 'my note');
  });
}
