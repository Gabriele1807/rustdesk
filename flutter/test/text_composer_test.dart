import 'package:flutter/material.dart';
import 'package:flutter_hbb/mobile/widgets/text_composer.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('line breaks become Enter key presses between text runs', () async {
    final log = <String>[];
    await sendComposerText(
      'àèéìòù 😀\r\nsecond\n\nend',
      sendString: (s) async => log.add('S:$s'),
      sendEnter: () => log.add('ENTER'),
    );
    expect(
        log, ['S:àèéìòù 😀', 'ENTER', 'S:second', 'ENTER', 'ENTER', 'S:end']);
  });

  test('2000 characters go out in a single string', () async {
    final sent = <String>[];
    await sendComposerText(
      'a' * 2000,
      sendString: (s) async => sent.add(s),
      sendEnter: () => fail('no Enter expected'),
    );
    expect(sent, ['a' * 2000]);
  });

  testWidgets('sheet closes and clears only when the send succeeds',
      (tester) async {
    final controller = TextEditingController();
    var ok = false;
    await tester.pumpWidget(MaterialApp(
      home: Builder(
        builder: (ctx) => TextButton(
          onPressed: () => showTextComposer(ctx,
              controller: controller, send: (_) async => ok),
          child: const Text('open'),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'ciao');
    await tester.tap(find.byIcon(Icons.send));
    await tester.pumpAndSettle();
    expect(find.byType(TextField), findsOneWidget);
    expect(controller.text, 'ciao');

    ok = true;
    await tester.tap(find.byIcon(Icons.send));
    await tester.pumpAndSettle();
    expect(find.byType(TextField), findsNothing);
    expect(controller.text, '');
  });
}
