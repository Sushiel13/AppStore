import 'json_util.dart';

enum Status { recorded, uploading, transcribing, writingNotes, done, failed }

Status statusFrom(String? s) =>
    Status.values.firstWhere((e) => e.name == s, orElse: () => Status.recorded);

class Segment {
  String speaker;
  int start; // seconds from the start of the audio
  String lang; // en, hi, mr, mixed
  String text;
  String english;

  Segment({required this.speaker, required this.start, this.lang = '', required this.text, this.english = ''});

  factory Segment.fromJson(Map<String, dynamic> j) => Segment(
        speaker: (j['speaker'] ?? 'Speaker 1').toString().trim(),
        start: parseTimestamp(j['start']),
        lang: (j['lang'] ?? '').toString(),
        text: (j['text'] ?? '').toString().trim(),
        english: (j['english'] ?? '').toString().trim(),
      );

  Map<String, dynamic> toJson() =>
      {'speaker': speaker, 'start': start, 'lang': lang, 'text': text, 'english': english};
}

class ActionItem {
  String task;
  String owner;
  String due;
  bool done;
  ActionItem({required this.task, this.owner = '', this.due = '', this.done = false});

  factory ActionItem.fromJson(Object? v) {
    if (v is Map) {
      return ActionItem(
        task: (v['task'] ?? '').toString(),
        owner: (v['owner'] ?? '').toString(),
        due: (v['due'] ?? '').toString(),
        done: v['done'] == true,
      );
    }
    return ActionItem(task: v.toString());
  }

  Map<String, dynamic> toJson() => {'task': task, 'owner': owner, 'due': due, 'done': done};
}

List<String> _strings(Object? v) =>
    v is List ? v.map((e) => e.toString().trim()).where((e) => e.isNotEmpty).toList() : <String>[];

class Notes {
  String title;
  String summary;
  List<String> keyPoints;
  List<String> decisions;
  List<ActionItem> actionItems;
  List<String> importantInfo;
  List<String> followUps;

  Notes({
    this.title = '',
    this.summary = '',
    List<String>? keyPoints,
    List<String>? decisions,
    List<ActionItem>? actionItems,
    List<String>? importantInfo,
    List<String>? followUps,
  })  : keyPoints = keyPoints ?? [],
        decisions = decisions ?? [],
        actionItems = actionItems ?? [],
        importantInfo = importantInfo ?? [],
        followUps = followUps ?? [];

  factory Notes.fromJson(Map<String, dynamic> j) => Notes(
        title: (j['title'] ?? '').toString().trim(),
        summary: (j['summary'] ?? '').toString().trim(),
        keyPoints: _strings(j['keyPoints']),
        decisions: _strings(j['decisions']),
        actionItems: j['actionItems'] is List
            ? (j['actionItems'] as List).map(ActionItem.fromJson).where((a) => a.task.trim().isNotEmpty).toList()
            : [],
        importantInfo: _strings(j['importantInfo']),
        followUps: _strings(j['followUps']),
      );

  Map<String, dynamic> toJson() => {
        'title': title,
        'summary': summary,
        'keyPoints': keyPoints,
        'decisions': decisions,
        'actionItems': actionItems.map((a) => a.toJson()).toList(),
        'importantInfo': importantInfo,
        'followUps': followUps,
      };
}

class Recording {
  final String id;
  String title;
  bool titleFromUser;
  final DateTime createdAt;
  int durationSec;
  String audioFile; // file name inside the recordings folder
  String mime;
  String source; // recorded | imported
  Status status;
  String error;
  String progress; // human text while processing
  List<String> languages;
  Map<String, String> speakerNames; // "Speaker 1" -> "Ravi"
  List<Segment> segments;
  Notes? notes;
  String fileUri; // Gemini Files API uri, valid ~48 h
  String fileName; // files/abc
  DateTime? fileUploadedAt;
  int transcribedUntil; // seconds covered so far, for long recordings

  Recording({
    required this.id,
    required this.title,
    this.titleFromUser = false,
    required this.createdAt,
    this.durationSec = 0,
    required this.audioFile,
    this.mime = 'audio/aac',
    this.source = 'recorded',
    this.status = Status.recorded,
    this.error = '',
    this.progress = '',
    List<String>? languages,
    Map<String, String>? speakerNames,
    List<Segment>? segments,
    this.notes,
    this.fileUri = '',
    this.fileName = '',
    this.fileUploadedAt,
    this.transcribedUntil = 0,
  })  : languages = languages ?? [],
        speakerNames = speakerNames ?? {},
        segments = segments ?? [];

  bool get busy => status == Status.uploading || status == Status.transcribing || status == Status.writingNotes;

  String nameOf(String speaker) {
    final n = speakerNames[speaker];
    return (n == null || n.trim().isEmpty) ? speaker : n;
  }

  List<String> get speakers {
    final seen = <String>[];
    for (final s in segments) {
      if (!seen.contains(s.speaker)) seen.add(s.speaker);
    }
    return seen;
  }

  factory Recording.fromJson(Map<String, dynamic> j) => Recording(
        id: j['id'],
        title: j['title'] ?? '',
        titleFromUser: j['titleFromUser'] == true,
        createdAt: DateTime.tryParse(j['createdAt'] ?? '') ?? DateTime.now(),
        durationSec: (j['durationSec'] ?? 0) as int,
        audioFile: j['audioFile'] ?? '',
        mime: j['mime'] ?? 'audio/aac',
        source: j['source'] ?? 'recorded',
        status: statusFrom(j['status']),
        error: j['error'] ?? '',
        languages: _strings(j['languages']),
        speakerNames: (j['speakerNames'] as Map?)?.map((k, v) => MapEntry(k.toString(), v.toString())) ?? {},
        segments: (j['segments'] as List?)?.map((e) => Segment.fromJson(Map<String, dynamic>.from(e))).toList() ?? [],
        notes: j['notes'] is Map ? Notes.fromJson(Map<String, dynamic>.from(j['notes'])) : null,
        fileUri: j['fileUri'] ?? '',
        fileName: j['fileName'] ?? '',
        fileUploadedAt: DateTime.tryParse(j['fileUploadedAt'] ?? ''),
        transcribedUntil: (j['transcribedUntil'] ?? 0) as int,
      );

  Map<String, dynamic> toJson() => {
        'id': id,
        'title': title,
        'titleFromUser': titleFromUser,
        'createdAt': createdAt.toIso8601String(),
        'durationSec': durationSec,
        'audioFile': audioFile,
        'mime': mime,
        'source': source,
        // A recording that was mid-way when the app closed shows as failed so it can be retried.
        'status': busy ? Status.failed.name : status.name,
        'error': busy ? 'Stopped before it finished. Tap Retry.' : error,
        'languages': languages,
        'speakerNames': speakerNames,
        'segments': segments.map((s) => s.toJson()).toList(),
        'notes': notes?.toJson(),
        'fileUri': fileUri,
        'fileName': fileName,
        'fileUploadedAt': fileUploadedAt?.toIso8601String(),
        'transcribedUntil': transcribedUntil,
      };

  String transcriptText({bool english = false, bool withTimes = true}) {
    final b = StringBuffer();
    for (final s in segments) {
      final t = english && s.english.isNotEmpty ? s.english : s.text;
      b.writeln('${withTimes ? '[${formatTime(s.start)}] ' : ''}${nameOf(s.speaker)}: $t');
    }
    return b.toString();
  }

  String notesText() {
    final n = notes;
    if (n == null) return '';
    final b = StringBuffer();
    b.writeln(n.title.isNotEmpty ? n.title : title);
    b.writeln();
    if (n.summary.isNotEmpty) {
      b.writeln('Summary');
      b.writeln(n.summary);
      b.writeln();
    }
    void list(String head, List<String> items) {
      if (items.isEmpty) return;
      b.writeln(head);
      for (final i in items) {
        b.writeln('• $i');
      }
      b.writeln();
    }

    list('Key points', n.keyPoints);
    list('Decisions', n.decisions);
    if (n.actionItems.isNotEmpty) {
      b.writeln('Action items');
      for (final a in n.actionItems) {
        final extra = [if (a.owner.isNotEmpty) a.owner, if (a.due.isNotEmpty) a.due].join(', ');
        b.writeln('${a.done ? '☑' : '☐'} ${a.task}${extra.isEmpty ? '' : ' ($extra)'}');
      }
      b.writeln();
    }
    list('Important details', n.importantInfo);
    list('Follow-ups', n.followUps);
    return b.toString().trimRight();
  }
}
