import 'package:flutter/foundation.dart';
import 'package:flutter_foreground_task/flutter_foreground_task.dart';

/// Keeps the app running with the screen off: a foreground service with a
/// notification while recording (microphone) or while a transcript is being
/// made (data sync). Android stops background apps otherwise.
class Background {
  static bool _recording = false;
  static int _processing = 0;
  static String _current = ''; // '', 'mic', 'sync'

  static void init() {
    FlutterForegroundTask.init(
      androidNotificationOptions: AndroidNotificationOptions(
        channelId: 'bolnotes_work',
        channelName: 'Recording and transcripts',
        channelDescription: 'Shown while BolNotes is recording or making a transcript',
        onlyAlertOnce: true,
      ),
      iosNotificationOptions: const IOSNotificationOptions(),
      foregroundTaskOptions: ForegroundTaskOptions(
        eventAction: ForegroundTaskEventAction.nothing(),
        allowWakeLock: true,
        allowWifiLock: true,
        autoRunOnBoot: false,
        allowAutoRestart: false,
      ),
    );
  }

  static Future<void> askNotificationPermission() async {
    try {
      final p = await FlutterForegroundTask.checkNotificationPermission();
      if (p != NotificationPermission.granted) {
        await FlutterForegroundTask.requestNotificationPermission();
      }
    } catch (e) {
      debugPrint('notification permission: $e');
    }
  }

  static Future<void> recording(bool on) async {
    _recording = on;
    await _apply();
  }

  static Future<void> processing(bool on) async {
    _processing = (_processing + (on ? 1 : -1)).clamp(0, 99);
    await _apply();
  }

  static Future<void> updateText(String text) async {
    if (_current.isEmpty) return;
    try {
      await FlutterForegroundTask.updateService(notificationText: text);
    } catch (_) {}
  }

  static Future<void> _apply() async {
    final want = _recording ? 'mic' : (_processing > 0 ? 'sync' : '');
    if (want == _current) return;
    try {
      if (await FlutterForegroundTask.isRunningService) {
        await FlutterForegroundTask.stopService();
      }
      _current = '';
      if (want == 'mic') {
        await FlutterForegroundTask.startService(
          serviceId: 701,
          serviceTypes: [ForegroundServiceTypes.microphone],
          notificationTitle: 'BolNotes is recording',
          notificationText: 'Tap to open. Recording continues with the screen off.',
        );
      } else if (want == 'sync') {
        await FlutterForegroundTask.startService(
          serviceId: 702,
          serviceTypes: [ForegroundServiceTypes.dataSync],
          notificationTitle: 'BolNotes is writing your transcript',
          notificationText: 'Uploading…',
        );
      }
      _current = want;
    } catch (e) {
      debugPrint('Background: $e');
    }
  }
}
