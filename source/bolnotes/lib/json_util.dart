import 'dart:convert';

/// Pulls a JSON object out of a model reply. Handles ```json fences, text
/// around the object, and replies that were cut off part-way (the model hit
/// its output limit), by closing the open strings, arrays and objects.
Map<String, dynamic>? parseModelJson(String raw) {
  var s = raw.trim();
  final fence = RegExp(r'```(?:json)?\s*([\s\S]*?)(```|$)');
  final m = fence.firstMatch(s);
  if (m != null && s.startsWith('```')) s = m.group(1)!.trim();
  final start = s.indexOf('{');
  if (start < 0) return null;
  s = s.substring(start);
  try {
    final v = jsonDecode(s);
    if (v is Map<String, dynamic>) return v;
  } catch (_) {}
  // Trim trailing text after the last closing brace and retry.
  final end = s.lastIndexOf('}');
  if (end > 0) {
    try {
      final v = jsonDecode(s.substring(0, end + 1));
      if (v is Map<String, dynamic>) return v;
    } catch (_) {}
  }
  final repaired = repairTruncatedJson(s);
  if (repaired == null) return null;
  try {
    final v = jsonDecode(repaired);
    if (v is Map<String, dynamic>) return v;
  } catch (_) {}
  return null;
}

/// Closes a JSON text that stops in the middle. Drops the last incomplete
/// item so the result is valid. Returns null when nothing can be saved.
String? repairTruncatedJson(String s) {
  // Walk the text and remember, for every position where an array or object
  // item finished, the stack of open brackets at that point.
  final stack = <String>[];
  var inStr = false;
  var esc = false;
  int lastSafe = -1;
  List<String> safeStack = [];
  for (var i = 0; i < s.length; i++) {
    final c = s[i];
    if (inStr) {
      if (esc) {
        esc = false;
      } else if (c == '\\') {
        esc = true;
      } else if (c == '"') {
        inStr = false;
      }
      continue;
    }
    if (c == '"') {
      inStr = true;
    } else if (c == '{' || c == '[') {
      stack.add(c);
    } else if (c == '}' || c == ']') {
      if (stack.isEmpty) break;
      stack.removeLast();
      lastSafe = i;
      safeStack = List.of(stack);
      if (stack.isEmpty) break;
    } else if (c == ',' && (stack.length == 1 || (stack.isNotEmpty && stack.last == '['))) {
      // A comma in a list (or between top-level keys) means the item before
      // it is complete. Commas inside a nested object are not safe points:
      // cutting there would keep a half-filled item.
      lastSafe = i - 1;
      safeStack = List.of(stack);
    }
  }
  if (lastSafe < 0) return null;
  var out = s.substring(0, lastSafe + 1).trimRight();
  while (out.endsWith(',')) {
    out = out.substring(0, out.length - 1).trimRight();
  }
  // A dangling `"key":` with no value would be invalid; drop it.
  final dangling = RegExp(r',?\s*"[^"]*"\s*:\s*$');
  out = out.replaceFirst(dangling, '');
  for (final open in safeStack.reversed) {
    out += open == '{' ? '}' : ']';
  }
  return out;
}

/// "01:02:03", "02:03", "123", "1m 5s" -> seconds.
int parseTimestamp(Object? v) {
  if (v == null) return 0;
  if (v is num) return v.round();
  final s = v.toString().trim();
  if (s.isEmpty) return 0;
  final parts = s.split(':');
  if (parts.length > 1) {
    var total = 0.0;
    for (final p in parts) {
      total = total * 60 + (double.tryParse(p.trim()) ?? 0);
    }
    return total.round();
  }
  final ms = RegExp(r'(?:(\d+)\s*h)?\s*(?:(\d+)\s*m)?\s*(?:(\d+)\s*s)?').firstMatch(s);
  if (ms != null && (ms.group(1) != null || ms.group(2) != null || ms.group(3) != null)) {
    return int.parse(ms.group(1) ?? '0') * 3600 + int.parse(ms.group(2) ?? '0') * 60 + int.parse(ms.group(3) ?? '0');
  }
  return double.tryParse(s)?.round() ?? 0;
}

String formatTime(int seconds) {
  final h = seconds ~/ 3600;
  final m = (seconds % 3600) ~/ 60;
  final sec = seconds % 60;
  String two(int n) => n.toString().padLeft(2, '0');
  return h > 0 ? '$h:${two(m)}:${two(sec)}' : '${two(m)}:${two(sec)}';
}

String formatDuration(int seconds) {
  if (seconds < 60) return '${seconds}s';
  final h = seconds ~/ 3600;
  final m = (seconds % 3600) ~/ 60;
  if (h > 0) return '${h}h ${m}m';
  final s = seconds % 60;
  return s == 0 ? '${m}m' : '${m}m ${s}s';
}
