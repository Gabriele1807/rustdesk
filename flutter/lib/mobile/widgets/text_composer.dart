import 'package:flutter/material.dart';

/// Sends [text] in one go: runs of text through [sendString], line breaks
/// through [sendEnter] (a real Enter key, not a `\n` character).
Future<void> sendComposerText(
  String text, {
  required Future<void> Function(String) sendString,
  required void Function() sendEnter,
}) async {
  final lines =
      text.replaceAll('\r\n', '\n').replaceAll('\r', '\n').split('\n');
  for (var i = 0; i < lines.length; i++) {
    if (i > 0) sendEnter();
    if (lines[i].isNotEmpty) await sendString(lines[i]);
  }
}

/// Bottom sheet with a multiline field. [send] returns true when the text was
/// delivered; only then the sheet closes and the field is cleared.
Future<void> showTextComposer(
  BuildContext context, {
  required TextEditingController controller,
  required Future<bool> Function(String) send,
}) {
  return showModalBottomSheet<void>(
    context: context,
    isScrollControlled: true,
    builder: (ctx) => _TextComposerSheet(controller: controller, send: send),
  );
}

class _TextComposerSheet extends StatefulWidget {
  final TextEditingController controller;
  final Future<bool> Function(String) send;

  const _TextComposerSheet({required this.controller, required this.send});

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
    } catch (_) {}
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
    return Padding(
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
  }
}
