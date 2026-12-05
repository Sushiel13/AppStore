import 'dart:async';
import 'dart:math';

import 'package:flutter/material.dart';
import 'package:intl/intl.dart';
import 'package:record/record.dart';

import '../json_util.dart';
import '../background.dart';
import '../models.dart';
import '../store.dart';

class RecordScreen extends StatefulWidget {
  const RecordScreen({super.key});
  @override
  State<RecordScreen> createState() => _RecordScreenState();
}

class _RecordScreenState extends State<RecordScreen> {
  final _rec = AudioRecorder();
  final _watch = Stopwatch();
  final _levels = List<double>.filled(48, 0, growable: true);
  Timer? _tick;
  StreamSubscription<Amplitude>? _ampSub;
  late final String _id = Store.newId();
  bool _started = false;
  bool _paused = false;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addPostFrameCallback((_) => _start());
  }

  @override
  void dispose() {
    _tick?.cancel();
    _ampSub?.cancel();
    _rec.dispose();
    if (_started) Background.recording(false);
    super.dispose();
  }

  Future<void> _start() async {
    if (!Settings.consentShown) {
      await showDialog(
        context: context,
        builder: (c) => AlertDialog(
          icon: const Icon(Icons.campaign_outlined),
          title: const Text('Tell people you\'re recording'),
          content: const Text(
            'Before you record, let everyone in the conversation know and get their OK. '
            'Recording people without their consent can be illegal and hurts trust.\n\n'
            'For phone calls: Android doesn\'t let apps record the call line. Put the call on speaker, '
            'or record with your phone\'s own call recorder and import the file here.',
          ),
          actions: [FilledButton(onPressed: () => Navigator.pop(c), child: const Text('Got it'))],
        ),
      );
      Settings.consentShown = true;
    }
    if (!await _rec.hasPermission()) {
      setState(() => _error = 'BolNotes needs microphone permission to record. Allow it in Android Settings → Apps → BolNotes → Permissions.');
      return;
    }
    await Background.askNotificationPermission();
    await Background.recording(true);
    try {
      await _rec.start(
        const RecordConfig(
          encoder: AudioEncoder.aacLc,
          sampleRate: 16000,
          numChannels: 1,
          bitRate: 48000,
          autoGain: true,
        ),
        path: '${Store.instance.dir.path}/$_id.m4a',
      );
    } catch (e) {
      await Background.recording(false);
      setState(() => _error = 'Could not start recording: $e');
      return;
    }
    _started = true;
    _watch.start();
    _tick = Timer.periodic(const Duration(milliseconds: 500), (_) {
      if (mounted) setState(() {});
    });
    _ampSub = _rec.onAmplitudeChanged(const Duration(milliseconds: 120)).listen((a) {
      // dBFS (-60..0) -> 0..1
      final v = ((a.current + 60) / 60).clamp(0.0, 1.0);
      _levels.removeAt(0);
      _levels.add(_paused ? 0 : v);
      if (mounted) setState(() {});
    });
    setState(() {});
  }

  Future<void> _togglePause() async {
    if (_paused) {
      await _rec.resume();
      _watch.start();
    } else {
      await _rec.pause();
      _watch.stop();
    }
    setState(() => _paused = !_paused);
  }

  Future<void> _stop() async {
    if (_saving) return;
    setState(() => _saving = true);
    _watch.stop();
    _tick?.cancel();
    await _ampSub?.cancel();
    final path = await _rec.stop();
    await Background.recording(false);
    _started = false;
    if (path == null) {
      if (mounted) Navigator.pop(context);
      return;
    }
    final now = DateTime.now();
    final r = Recording(
      id: _id,
      title: 'Conversation ${DateFormat('d MMM, h:mm a').format(now)}',
      createdAt: now,
      durationSec: _watch.elapsed.inSeconds,
      audioFile: '$_id.m4a',
      mime: 'audio/mp4',
    );
    await Store.instance.save(r);
    if (mounted) Navigator.pop(context, _id);
  }

  Future<void> _discard() async {
    _watch.stop();
    _tick?.cancel();
    await _ampSub?.cancel();
    await _rec.cancel();
    await Background.recording(false);
    _started = false;
    if (mounted) Navigator.pop(context);
  }

  Future<void> _onBack() async {
    if (!_started) {
      Navigator.pop(context);
      return;
    }
    final choice = await showDialog<String>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Stop recording?'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c, 'discard'), child: const Text('Discard')),
          TextButton(onPressed: () => Navigator.pop(c), child: const Text('Keep recording')),
          FilledButton(onPressed: () => Navigator.pop(c, 'save'), child: const Text('Save')),
        ],
      ),
    );
    if (choice == 'save') await _stop();
    if (choice == 'discard') await _discard();
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    final secs = _watch.elapsed.inSeconds;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) _onBack();
      },
      child: Scaffold(
        appBar: AppBar(title: const Text('Recording')),
        body: SafeArea(
          child: _error != null
              ? Padding(
                  padding: const EdgeInsets.all(24),
                  child: Center(child: Text(_error!, textAlign: TextAlign.center)),
                )
              : Column(children: [
                  const Spacer(),
                  Row(mainAxisAlignment: MainAxisAlignment.center, children: [
                    Container(
                      width: 12,
                      height: 12,
                      decoration: BoxDecoration(
                        shape: BoxShape.circle,
                        color: _paused || !_started ? cs.outline : (secs.isEven ? Colors.red : Colors.red.shade200),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Text(
                      !_started ? 'Starting…' : (_paused ? 'Paused' : 'Recording'),
                      style: TextStyle(color: cs.onSurfaceVariant, fontSize: 16),
                    ),
                  ]),
                  const SizedBox(height: 12),
                  Text(
                    formatTime(secs),
                    style: const TextStyle(fontSize: 64, fontWeight: FontWeight.w300, fontFeatures: [FontFeature.tabularFigures()]),
                  ),
                  const SizedBox(height: 32),
                  SizedBox(
                    height: 90,
                    child: Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 24),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.center,
                        children: [
                          for (final l in _levels)
                            Expanded(
                              child: Center(
                                child: AnimatedContainer(
                                  duration: const Duration(milliseconds: 110),
                                  width: 4,
                                  height: max(4, 86 * l),
                                  decoration: BoxDecoration(color: cs.primary, borderRadius: BorderRadius.circular(2)),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                  const SizedBox(height: 24),
                  Padding(
                    padding: const EdgeInsets.symmetric(horizontal: 32),
                    child: Text(
                      'Keep the phone between the speakers. You can lock the screen — recording continues.',
                      textAlign: TextAlign.center,
                      style: TextStyle(color: cs.onSurfaceVariant),
                    ),
                  ),
                  const Spacer(),
                  Row(mainAxisAlignment: MainAxisAlignment.spaceEvenly, children: [
                    _round(Icons.delete_outline, 'Discard', _started ? _confirmDiscard : null, cs.surfaceContainerHighest, cs.onSurface),
                    SizedBox(
                      width: 88,
                      height: 88,
                      child: FilledButton(
                        style: FilledButton.styleFrom(shape: const CircleBorder(), backgroundColor: Colors.red, padding: EdgeInsets.zero),
                        onPressed: _started && !_saving ? _stop : null,
                        child: _saving
                            ? const CircularProgressIndicator(color: Colors.white)
                            : const Icon(Icons.stop_rounded, size: 44, color: Colors.white),
                      ),
                    ),
                    _round(_paused ? Icons.mic : Icons.pause, _paused ? 'Resume' : 'Pause', _started ? _togglePause : null,
                        cs.surfaceContainerHighest, cs.onSurface),
                  ]),
                  const SizedBox(height: 8),
                  Text('Stop & save', style: TextStyle(color: cs.onSurfaceVariant)),
                  const SizedBox(height: 32),
                ]),
        ),
      ),
    );
  }

  Future<void> _confirmDiscard() async {
    final ok = await showDialog<bool>(
      context: context,
      builder: (c) => AlertDialog(
        title: const Text('Discard this recording?'),
        content: const Text('The audio will be deleted.'),
        actions: [
          TextButton(onPressed: () => Navigator.pop(c, false), child: const Text('Cancel')),
          FilledButton(onPressed: () => Navigator.pop(c, true), child: const Text('Discard')),
        ],
      ),
    );
    if (ok == true) await _discard();
  }

  Widget _round(IconData icon, String label, VoidCallback? onTap, Color bg, Color fg) => Column(children: [
        SizedBox(
          width: 60,
          height: 60,
          child: IconButton.filled(
            style: IconButton.styleFrom(backgroundColor: bg, foregroundColor: fg),
            onPressed: onTap,
            icon: Icon(icon),
          ),
        ),
        const SizedBox(height: 4),
        Text(label, style: const TextStyle(fontSize: 12)),
      ]);
}
