import 'package:flutter/services.dart';

class Incoming {
  final String? text;
  final String? subject;
  const Incoming(this.text, this.subject);
}

/// Receives text and links that other apps send with Share → LaterBox.
class ShareIn {
  static const _ch = MethodChannel('laterbox/share');
  static void Function(Incoming)? onShare;

  static void listen() {
    _ch.setMethodCallHandler((call) async {
      if (call.method == 'shared') {
        final m = Map<String, dynamic>.from(call.arguments as Map);
        onShare?.call(Incoming(m['text'] as String?, m['subject'] as String?));
      }
      return null;
    });
  }

  /// What the app was opened with, if it was opened from Share.
  static Future<Incoming?> initial() async {
    try {
      final m = await _ch.invokeMethod<Map>('initial');
      if (m == null) return null;
      return Incoming(m['text'] as String?, m['subject'] as String?);
    } catch (_) {
      return null;
    }
  }

  /// Closes this screen and goes back to the app you shared from.
  static Future<void> backToSender() async {
    try {
      await _ch.invokeMethod('close');
    } catch (_) {
      await SystemNavigator.pop();
    }
  }
}
