import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:url_launcher/url_launcher.dart';

import 'links.dart';

Color sourceColor(Source s) => switch (s) {
      Source.youtube => const Color(0xFFE53935),
      Source.instagram => const Color(0xFFD62976),
      Source.facebook => const Color(0xFF1877F2),
      Source.x => const Color(0xFF37474F),
      Source.web => const Color(0xFF0E7C66),
      Source.none => const Color(0xFF7E57C2),
    };

IconData sourceIcon(Source s) => switch (s) {
      Source.youtube => Icons.smart_display_rounded,
      Source.instagram => Icons.camera_alt_rounded,
      Source.facebook => Icons.groups_rounded,
      Source.x => Icons.tag_rounded,
      Source.web => Icons.public_rounded,
      Source.none => Icons.task_alt_rounded,
    };

IconData kindIcon(Kind k) => switch (k) {
      Kind.watch => Icons.play_circle_outline_rounded,
      Kind.read => Icons.menu_book_rounded,
      Kind.task => Icons.checklist_rounded,
    };

String ago(DateTime t) {
  final d = DateTime.now().difference(t);
  if (d.inMinutes < 1) return 'just now';
  if (d.inMinutes < 60) return '${d.inMinutes}m ago';
  if (d.inHours < 24) return '${d.inHours}h ago';
  if (d.inDays < 7) return '${d.inDays}d ago';
  return DateFormat('d MMM').format(t);
}

String whenText(DateTime t) {
  final now = DateTime.now();
  final today = DateTime(now.year, now.month, now.day);
  final day = DateTime(t.year, t.month, t.day);
  final time = DateFormat('h:mm a').format(t);
  final diff = day.difference(today).inDays;
  if (diff == 0) return 'Today $time';
  if (diff == 1) return 'Tomorrow $time';
  if (diff == -1) return 'Yesterday $time';
  if (diff > 1 && diff < 7) return '${DateFormat('EEE').format(t)} $time';
  return DateFormat('d MMM, h:mm a').format(t);
}

/// Opens a link in its own app (YouTube, Instagram, Facebook) or the browser.
Future<bool> openLink(String url) async {
  final uri = Uri.tryParse(url);
  if (uri == null) return false;
  try {
    if (await launchUrl(uri, mode: LaunchMode.externalApplication)) return true;
  } catch (_) {}
  try {
    return await launchUrl(uri);
  } catch (_) {
    return false;
  }
}

class SourceBadge extends StatelessWidget {
  final Source source;
  final double size;
  const SourceBadge(this.source, {super.key, this.size = 44});

  @override
  Widget build(BuildContext context) {
    final c = sourceColor(source);
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(color: c.withValues(alpha: 0.14), borderRadius: BorderRadius.circular(size * 0.28)),
      child: Icon(sourceIcon(source), color: c, size: size * 0.55),
    );
  }
}

/// Thumbnail, or the source badge when there is no picture (or it fails to load).
class ThumbBox extends StatelessWidget {
  final String? url;
  final Source source;
  final double width;
  final double height;
  const ThumbBox({super.key, this.url, required this.source, this.width = 112, this.height = 63});

  @override
  Widget build(BuildContext context) {
    final fallback = Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        color: sourceColor(source).withValues(alpha: 0.12),
        borderRadius: BorderRadius.circular(12),
      ),
      child: Icon(sourceIcon(source), color: sourceColor(source), size: height * 0.5),
    );
    if (url == null) return fallback;
    return ClipRRect(
      borderRadius: BorderRadius.circular(12),
      child: Image.network(
        url!,
        width: width,
        height: height,
        fit: BoxFit.cover,
        errorBuilder: (_, __, ___) => fallback,
        loadingBuilder: (c, child, p) => p == null ? child : fallback,
      ),
    );
  }
}
