import 'package:flutter/material.dart';
import 'package:flutter/services.dart';
import 'package:url_launcher/url_launcher.dart';
import 'package:webview_flutter/webview_flutter.dart';

import 'links.dart';

const red = Color(0xFFC81E32);

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setSystemUIOverlayStyle(const SystemUiOverlayStyle(
    statusBarColor: red,
    statusBarIconBrightness: Brightness.light,
  ));
  runApp(const BarberQueueApp());
}

class BarberQueueApp extends StatelessWidget {
  const BarberQueueApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Barber Queue',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(colorSchemeSeed: red, useMaterial3: true),
      home: const QueueScreen(),
    );
  }
}

class QueueScreen extends StatefulWidget {
  const QueueScreen({super.key});

  @override
  State<QueueScreen> createState() => _QueueScreenState();
}

class _QueueScreenState extends State<QueueScreen> {
  late final WebViewController _web;
  bool _loading = true;
  bool _offline = false;

  @override
  void initState() {
    super.initState();
    _web = WebViewController()
      ..setJavaScriptMode(JavaScriptMode.unrestricted)
      ..setBackgroundColor(Colors.white)
      ..setNavigationDelegate(NavigationDelegate(
        onNavigationRequest: (req) {
          final uri = Uri.tryParse(req.url);
          if (uri == null || staysInApp(uri)) return NavigationDecision.navigate;
          launchUrl(uri, mode: LaunchMode.externalApplication);
          return NavigationDecision.prevent;
        },
        onPageStarted: (_) => setState(() {
          _loading = true;
          _offline = false;
        }),
        onPageFinished: (_) => setState(() => _loading = false),
        onWebResourceError: (err) {
          if (err.isForMainFrame ?? true) setState(() => _offline = true);
        },
      ))
      ..loadRequest(Uri.parse(startUrl));
  }

  Future<void> _retry() async {
    setState(() => _offline = false);
    final cur = await _web.currentUrl();
    final u = (cur == null || cur.startsWith('about:') || cur.startsWith('data:')) ? startUrl : cur;
    await _web.loadRequest(Uri.parse(u));
  }

  @override
  Widget build(BuildContext context) {
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) async {
        if (didPop) return;
        if (await _web.canGoBack()) {
          await _web.goBack();
        } else {
          SystemNavigator.pop();
        }
      },
      child: Scaffold(
        backgroundColor: red,
        body: SafeArea(
          bottom: false,
          child: Stack(children: [
            Container(color: Colors.white, child: WebViewWidget(controller: _web)),
            if (_loading && !_offline) const LinearProgressIndicator(minHeight: 3, color: Colors.white, backgroundColor: red),
            if (_offline) _OfflineView(onRetry: _retry),
          ]),
        ),
      ),
    );
  }
}

class _OfflineView extends StatelessWidget {
  const _OfflineView({required this.onRetry});
  final VoidCallback onRetry;

  @override
  Widget build(BuildContext context) {
    return Container(
      color: red,
      padding: const EdgeInsets.all(28),
      alignment: Alignment.center,
      child: Column(mainAxisSize: MainAxisSize.min, children: [
        const Icon(Icons.wifi_off_rounded, color: Colors.white, size: 64),
        const SizedBox(height: 16),
        const Text('No internet connection',
            textAlign: TextAlign.center,
            style: TextStyle(color: Colors.white, fontSize: 24, fontWeight: FontWeight.w700)),
        const SizedBox(height: 8),
        const Text('Barber Queue needs the internet to keep your queue live for customers.',
            textAlign: TextAlign.center, style: TextStyle(color: Colors.white, fontSize: 16)),
        const SizedBox(height: 24),
        FilledButton(
          style: FilledButton.styleFrom(backgroundColor: Colors.white, foregroundColor: red, minimumSize: const Size(180, 52)),
          onPressed: onRetry,
          child: const Text('Try again', style: TextStyle(fontSize: 16, fontWeight: FontWeight.w700)),
        ),
      ]),
    );
  }
}
