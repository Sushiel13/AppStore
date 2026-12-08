import 'package:flutter/services.dart';
import 'package:flutter_local_notifications/flutter_local_notifications.dart';
import 'package:timezone/data/latest.dart' as tzdata;
import 'package:timezone/timezone.dart' as tz;

import 'models.dart';

/// Phone notifications at the time you pick. Tapping one opens the link.
class Reminders {
  static final _n = FlutterLocalNotificationsPlugin();
  static void Function(String payload)? onTap;

  static Future<String?> init() async {
    tzdata.initializeTimeZones();
    await _n.initialize(
      const InitializationSettings(android: AndroidInitializationSettings('@mipmap/ic_launcher')),
      onDidReceiveNotificationResponse: (r) {
        final p = r.payload;
        if (p != null && p.isNotEmpty) onTap?.call(p);
      },
    );
    final launch = await _n.getNotificationAppLaunchDetails();
    if (launch?.didNotificationLaunchApp == true) return launch!.notificationResponse?.payload;
    return null;
  }

  static Future<void> askPermission() async {
    final a = _n.resolvePlatformSpecificImplementation<AndroidFlutterLocalNotificationsPlugin>();
    await a?.requestNotificationsPermission();
  }

  static const _details = NotificationDetails(
    android: AndroidNotificationDetails(
      'reminders',
      'Reminders',
      channelDescription: 'Reminders for videos, links and tasks you saved',
      importance: Importance.max,
      priority: Priority.high,
    ),
  );

  static Future<void> schedule(Item item) async {
    await cancel(item.id);
    final at = item.remindAt;
    if (at == null || item.done || at.isBefore(DateTime.now())) return;
    final when = tz.TZDateTime.from(at, tz.UTC);
    final head = switch (item.kind.name) { 'watch' => 'Time to watch', 'read' => 'Time to read', _ => 'Reminder' };
    final body = item.title.isEmpty ? (item.url ?? '') : item.title;
    final payload = '${item.id}';
    try {
      await _n.zonedSchedule(item.id, head, body, when, _details,
          payload: payload,
          androidScheduleMode: AndroidScheduleMode.exactAllowWhileIdle,
          uiLocalNotificationDateInterpretation: UILocalNotificationDateInterpretation.absoluteTime);
    } on PlatformException {
      // Exact alarms not allowed on this phone: a few minutes' leeway is fine.
      await _n.zonedSchedule(item.id, head, body, when, _details,
          payload: payload,
          androidScheduleMode: AndroidScheduleMode.inexactAllowWhileIdle,
          uiLocalNotificationDateInterpretation: UILocalNotificationDateInterpretation.absoluteTime);
    }
  }

  static Future<void> cancel(int id) => _n.cancel(id);
}
