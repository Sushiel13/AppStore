import 'package:flutter/material.dart';
import 'package:url_launcher/url_launcher.dart';

import '../gemini.dart';
import '../store.dart';

class SettingsScreen extends StatefulWidget {
  const SettingsScreen({super.key});
  @override
  State<SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<SettingsScreen> {
  late final _key = TextEditingController(text: Settings.apiKey);
  late final _vocab = TextEditingController(text: Settings.vocabulary);
  bool _show = false;
  bool _testing = false;
  String? _testResult;
  bool _testOk = false;

  @override
  void dispose() {
    Settings.apiKey = _key.text;
    Settings.vocabulary = _vocab.text;
    _key.dispose();
    _vocab.dispose();
    super.dispose();
  }

  Future<void> _test() async {
    Settings.apiKey = _key.text;
    if (Settings.key.isEmpty) {
      setState(() {
        _testOk = false;
        _testResult = 'Paste your key first.';
      });
      return;
    }
    setState(() {
      _testing = true;
      _testResult = null;
    });
    final err = await Gemini(Settings.key).test();
    if (!mounted) return;
    setState(() {
      _testing = false;
      _testOk = err == null;
      _testResult = err ?? 'Key works. You\'re all set.';
    });
  }

  Future<void> _pickModel() async {
    Settings.apiKey = _key.text;
    if (Settings.key.isEmpty) return;
    List<String> models;
    try {
      models = await Gemini(Settings.key).listModels();
    } catch (e) {
      if (mounted) ScaffoldMessenger.of(context).showSnackBar(SnackBar(content: Text(friendly(e))));
      return;
    }
    if (!mounted) return;
    final pick = await showDialog<String>(
      context: context,
      builder: (c) => SimpleDialog(
        title: const Text('AI model'),
        children: [
          SimpleDialogOption(onPressed: () => Navigator.pop(c, ''), child: const Text('Automatic (recommended)')),
          for (final m in models) SimpleDialogOption(onPressed: () => Navigator.pop(c, m), child: Text(m)),
        ],
      ),
    );
    if (pick != null) setState(() => Settings.model = pick);
  }

  @override
  Widget build(BuildContext context) {
    final cs = Theme.of(context).colorScheme;
    return Scaffold(
      appBar: AppBar(title: const Text('Settings')),
      body: ListView(padding: const EdgeInsets.fromLTRB(16, 8, 16, 40), children: [
        if (Settings.builtInKey.isNotEmpty) ...[
          _head('AI', cs),
          Container(
            padding: const EdgeInsets.all(14),
            decoration: BoxDecoration(color: cs.primaryContainer, borderRadius: BorderRadius.circular(14)),
            child: Row(children: [
              Icon(Icons.check_circle, color: cs.onPrimaryContainer),
              const SizedBox(width: 12),
              Expanded(
                child: Text('Transcripts and notes work out of the box. Nothing to set up.',
                    style: TextStyle(color: cs.onPrimaryContainer)),
              ),
            ]),
          ),
          Theme(
            data: Theme.of(context).copyWith(dividerColor: Colors.transparent),
            child: ExpansionTile(
              tilePadding: EdgeInsets.zero,
              childrenPadding: EdgeInsets.zero,
              expandedCrossAxisAlignment: CrossAxisAlignment.stretch,
              title: const Text('Use your own Gemini key (optional)'),
              subtitle: Text(Settings.apiKey.isEmpty ? 'Using the built-in key' : 'Using your key',
                  style: TextStyle(color: cs.onSurfaceVariant, fontSize: 12.5)),
              children: _keyFields(cs),
            ),
          ),
        ] else ...[
          _head('Gemini API key', cs),
          ..._keyFields(cs),
        ],
        ListTile(
          contentPadding: EdgeInsets.zero,
          title: const Text('AI model'),
          subtitle: Text(Settings.model.isEmpty ? 'Automatic (recommended)' : Settings.model),
          trailing: const Icon(Icons.chevron_right),
          onTap: _pickModel,
        ),
        _head('Transcript', cs),
        RadioListTile<String>(
          contentPadding: EdgeInsets.zero,
          value: 'original',
          groupValue: Settings.script,
          onChanged: (v) => setState(() => Settings.script = v!),
          title: const Text('Original script'),
          subtitle: const Text('हिंदी / मराठी in Devanagari, English in English'),
        ),
        RadioListTile<String>(
          contentPadding: EdgeInsets.zero,
          value: 'roman',
          groupValue: Settings.script,
          onChanged: (v) => setState(() => Settings.script = v!),
          title: const Text('Roman letters'),
          subtitle: const Text('Like WhatsApp typing: “kal meeting aahe”'),
        ),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          value: Settings.translate,
          onChanged: (v) => setState(() => Settings.translate = v),
          title: const Text('Add English translation'),
          subtitle: const Text('Switch between Original and English in the transcript'),
        ),
        const SizedBox(height: 8),
        TextField(
          controller: _vocab,
          maxLines: 2,
          decoration: const InputDecoration(
            labelText: 'Names and words to spell correctly (optional)',
            hintText: 'e.g. Magarpatta, Bajaj Life, Sushil, EKS',
            border: OutlineInputBorder(),
          ),
          onChanged: (v) => Settings.vocabulary = v,
        ),
        _head('Notes', cs),
        Text('Write notes in', style: TextStyle(color: cs.onSurfaceVariant)),
        const SizedBox(height: 6),
        SegmentedButton<String>(
          showSelectedIcon: false,
          segments: const [
            ButtonSegment(value: 'en', label: Text('English')),
            ButtonSegment(value: 'hi', label: Text('हिंदी')),
            ButtonSegment(value: 'mr', label: Text('मराठी')),
          ],
          selected: {Settings.notesLang},
          onSelectionChanged: (v) => setState(() => Settings.notesLang = v.first),
        ),
        SwitchListTile(
          contentPadding: EdgeInsets.zero,
          value: Settings.autoProcess,
          onChanged: (v) => setState(() => Settings.autoProcess = v),
          title: const Text('Transcribe automatically'),
          subtitle: const Text('Start the transcript as soon as you stop recording'),
        ),
        _head('Privacy', cs),
        Text(
          'Recordings, transcripts and notes are saved only on this phone. No account, no ads, no tracking.\n\n'
          'To make a transcript, the audio is sent straight to Google\'s Gemini API and deleted from there when it\'s done. '
          'On Google\'s free tier, Google may use what you send to improve its products.\n\n'
          'Always tell people before you record them.',
          style: TextStyle(color: cs.onSurfaceVariant, height: 1.4),
        ),
      ]),
    );
  }

  List<Widget> _keyFields(ColorScheme cs) => [
        Text(
          'BolNotes uses Google\'s Gemini AI to understand English, Hindi and Marathi. '
          'Get a free key in 1 minute: open the link, sign in with Google, tap “Create API key”, copy it and paste it here.',
          style: TextStyle(color: cs.onSurfaceVariant),
        ),
        const SizedBox(height: 10),
        OutlinedButton.icon(
          icon: const Icon(Icons.open_in_new, size: 18),
          label: const Text('Get a free key (aistudio.google.com)'),
          onPressed: () => launchUrl(Uri.parse('https://aistudio.google.com/apikey'), mode: LaunchMode.externalApplication),
        ),
        const SizedBox(height: 12),
        TextField(
          controller: _key,
          obscureText: !_show,
          autocorrect: false,
          enableSuggestions: false,
          decoration: InputDecoration(
            labelText: 'API key',
            hintText: 'AIza…',
            border: const OutlineInputBorder(),
            suffixIcon: IconButton(icon: Icon(_show ? Icons.visibility_off : Icons.visibility), onPressed: () => setState(() => _show = !_show)),
          ),
          onChanged: (v) => Settings.apiKey = v,
        ),
        const SizedBox(height: 8),
        Row(children: [
          FilledButton.tonal(
            onPressed: _testing ? null : _test,
            child: _testing ? const SizedBox(width: 16, height: 16, child: CircularProgressIndicator(strokeWidth: 2)) : const Text('Test key'),
          ),
          const SizedBox(width: 12),
          if (_testResult != null)
            Expanded(
              child: Text(_testResult!, style: TextStyle(color: _testOk ? Colors.green.shade700 : cs.error)),
            ),
        ]),
      ];

  Widget _head(String t, ColorScheme cs) => Padding(
        padding: const EdgeInsets.only(top: 24, bottom: 8),
        child: Text(t, style: TextStyle(fontWeight: FontWeight.w700, color: cs.primary, fontSize: 15)),
      );
}
