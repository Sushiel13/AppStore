import 'links.dart';

class Item {
  final int id;
  String title;
  String? url;
  String note;
  Kind kind;
  Source source;
  String? thumb;
  String? channel; // YouTube channel / page author
  bool done;
  DateTime created;
  DateTime? doneAt;
  DateTime? remindAt;

  Item({
    required this.id,
    required this.title,
    this.url,
    this.note = '',
    required this.kind,
    required this.source,
    this.thumb,
    this.channel,
    this.done = false,
    required this.created,
    this.doneAt,
    this.remindAt,
  });

  /// Picture to show: the saved one, or YouTube's own thumbnail.
  String? get picture {
    if (thumb != null && thumb!.isNotEmpty) return thumb;
    final id = youtubeId(url);
    return id == null ? null : 'https://i.ytimg.com/vi/$id/hqdefault.jpg';
  }

  Map<String, dynamic> toJson() => {
        'id': id,
        'title': title,
        'url': url,
        'note': note,
        'kind': kind.name,
        'source': source.name,
        'thumb': thumb,
        'channel': channel,
        'done': done,
        'created': created.toIso8601String(),
        'doneAt': doneAt?.toIso8601String(),
        'remindAt': remindAt?.toIso8601String(),
      };

  static Item fromJson(Map<String, dynamic> j) {
    T pick<T extends Enum>(List<T> all, Object? name, T def) =>
        all.firstWhere((e) => e.name == name, orElse: () => def);
    DateTime? d(Object? s) => s is String ? DateTime.tryParse(s) : null;
    return Item(
      id: (j['id'] as num).toInt(),
      title: (j['title'] as String?) ?? '',
      url: j['url'] as String?,
      note: (j['note'] as String?) ?? '',
      kind: pick(Kind.values, j['kind'], Kind.task),
      source: pick(Source.values, j['source'], Source.none),
      thumb: j['thumb'] as String?,
      channel: j['channel'] as String?,
      done: j['done'] == true,
      created: d(j['created']) ?? DateTime.now(),
      doneAt: d(j['doneAt']),
      remindAt: d(j['remindAt']),
    );
  }
}
