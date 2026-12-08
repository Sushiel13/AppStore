import 'package:flutter/material.dart';

import 'reminders.dart';
import 'screens/home.dart';
import 'share_in.dart';

const brand = Color(0xFF0E7C66);

Future<void> main() async {
  WidgetsFlutterBinding.ensureInitialized();
  String? launchPayload;
  try {
    launchPayload = await Reminders.init();
  } catch (_) {}
  ShareIn.listen();
  runApp(LaterBoxApp(launchPayload: launchPayload));
}

class LaterBoxApp extends StatelessWidget {
  final String? launchPayload;
  const LaterBoxApp({super.key, this.launchPayload});

  ThemeData _theme(Brightness b) {
    final scheme = ColorScheme.fromSeed(seedColor: brand, brightness: b);
    return ThemeData(
      colorScheme: scheme,
      useMaterial3: true,
      inputDecorationTheme: InputDecorationTheme(
        filled: true,
        fillColor: scheme.surfaceContainerHighest.withValues(alpha: 0.5),
        border: OutlineInputBorder(borderRadius: BorderRadius.circular(12), borderSide: BorderSide.none),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'LaterBox',
      debugShowCheckedModeBanner: false,
      theme: _theme(Brightness.light),
      darkTheme: _theme(Brightness.dark),
      home: HomeScreen(launchPayload: launchPayload),
    );
  }
}
