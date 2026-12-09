import 'dart:async';

import 'package:flutter/material.dart';

/// Sends [text] in one go: runs of text through [sendString], line breaks
/// through [sendEnter] (a real Enter key, not a `\n` character).
Future<void> sendComposerText(
  String text, {
  required Future<void> Function(String) sendString,
  required Future<void> Function() sendEnter,
}) async {
  final lines =
      text.replaceAll('\r\n', '\n').replaceAll('\r', '\n').split('\n');
  for (var i = 0; i < lines.length; i++) {
    if (i > 0) await sendEnter();
    if (lines[i].isNotEmpty) await sendString(lines[i]);
  }
}

/// Keeps [controller] in step with a stored draft: restored once, written
/// shortly after each change, and removed as soon as the field is empty.
class ComposerDraft {
  final TextEditingController controller;
  final Future<String?> Function() load;
  final Future<void> Function(String) save;
  Timer? _timer;
  bool _restored = false;

  ComposerDraft(this.controller, {required this.load, required this.save}) {
    controller.addListener(_onChanged);
  }

  Future<void> restore() async {
    String? stored;
    try {
      stored = await load();
    } catch (e) {
      debugPrint('composer draft load: ${e.runtimeType}');
    }
    if (controller.text.isEmpty && stored != null && stored.isNotEmpty) {
      controller.text = stored;
    }
    _restored = true;
  }

  void _onChanged() {
    if (!_restored) return;
    _timer?.cancel();
    if (controller.text.isEmpty) {
      _write();
    } else {
      _timer = Timer(const Duration(milliseconds: 300), _write);
    }
  }

  void flush() {
    if (_timer?.isActive ?? false) {
      _timer!.cancel();
      _write();
    }
  }

  void _write() {
    save(controller.text).catchError((Object e) {
      debugPrint('composer draft save: ${e.runtimeType}');
    });
  }

  void dispose() {
    flush();
    controller.removeListener(_onChanged);
  }
}

/// Bottom sheet with a multiline field. [send] returns true when the text was
/// delivered; only then the sheet closes and the field is cleared. [toolbar]
/// sits above the field.
Future<void> showTextComposer(
  BuildContext context, {
  required TextEditingController controller,
  required Future<bool> Function(String) send,
  Widget? toolbar,
}) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    builder: (ctx) => _TextComposerSheet(
        controller: controller, send: send, toolbar: toolbar),
  );
}

class _TextComposerSheet extends StatefulWidget {
  final TextEditingController controller;
  final Future<bool> Function(String) send;
  final Widget? toolbar;

  const _TextComposerSheet(
      {required this.controller, required this.send, this.toolbar});

  @override
  State<_TextComposerSheet> createState() => _TextComposerSheetState();
}

class _TextComposerSheetState extends State<_TextComposerSheet> {
  bool _sending = false;

  Future<void> _submit() async {
    final text = widget.controller.text;
    if (text.isEmpty || _sending) return;
    setState(() => _sending = true);
    var ok = false;
    try {
      ok = await widget.send(text);
    } catch (e) {
      debugPrint('composer send: ${e.runtimeType}');
    }
    if (!mounted) return;
    if (ok) {
      widget.controller.clear();
      Navigator.of(context).pop();
    } else {
      setState(() => _sending = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final field = Padding(
      padding: EdgeInsets.fromLTRB(
          16, 16, 16, 16 + MediaQuery.of(context).viewInsets.bottom),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Expanded(
            child: TextField(
              controller: widget.controller,
              autofocus: true,
              enabled: !_sending,
              minLines: 3,
              maxLines: 8,
              keyboardType: TextInputType.multiline,
              textInputAction: TextInputAction.newline,
              decoration: const InputDecoration(border: OutlineInputBorder()),
            ),
          ),
          IconButton(
            icon: const Icon(Icons.send),
            onPressed: _sending ? null : _submit,
          ),
        ],
      ),
    );
    final toolbar = widget.toolbar;
    if (toolbar == null) return field;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        ExcludeFocus(child: toolbar),
        Flexible(child: SingleChildScrollView(child: field)),
      ],
    );
  }
}
