import 'package:flutter/material.dart';
import 'package:flutter_hbb/mobile/widgets/text_composer.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('line breaks become Enter key presses between text runs', () async {
    final log = <String>[];
    await sendComposerText(
      'àèéìòù 😀\r\nsecond\n\nend',
      sendString: (s) async => log.add('S:$s'),
      sendEnter: () async => log.add('ENTER'),
    );
    expect(
        log, ['S:àèéìòù 😀', 'ENTER', 'S:second', 'ENTER', 'ENTER', 'S:end']);
  });

  test('Enter is awaited before the next text run', () async {
    final log = <String>[];
    await sendComposerText(
      'a\nb',
      sendString: (s) async => log.add('S:$s'),
      sendEnter: () async {
        await Future<void>.delayed(const Duration(milliseconds: 20));
        log.add('ENTER');
      },
    );
    expect(log, ['S:a', 'ENTER', 'S:b']);
  });

  test('2000 characters go out in a single string', () async {
    final sent = <String>[];
    await sendComposerText(
      'a' * 2000,
      sendString: (s) async => sent.add(s),
      sendEnter: () async => fail('no Enter expected'),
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

  testWidgets('toolbar is shown above the field and keeps the text',
      (tester) async {
    final controller = TextEditingController();
    var taps = 0;
    await tester.pumpWidget(MaterialApp(
      home: Builder(
        builder: (ctx) => TextButton(
          onPressed: () => showTextComposer(ctx,
              controller: controller,
              send: (_) async => true,
              toolbar: TextButton(
                  onPressed: () => taps++, child: const Text('Esc'))),
          child: const Text('open'),
        ),
      ),
    ));
    await tester.tap(find.text('open'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'ciao');
    await tester.tap(find.text('Esc'));
    await tester.pumpAndSettle();
    expect(taps, 1);
    expect(controller.text, 'ciao');
    expect(find.byType(TextField), findsOneWidget);
  });

  group('ComposerDraft', () {
    test('restores the stored draft and saves changes', () async {
      final saved = <String>[];
      final controller = TextEditingController();
      final draft = ComposerDraft(controller,
          load: () async => 'bozza', save: (t) async => saved.add(t));
      await draft.restore();
      expect(controller.text, 'bozza');
      controller.text = 'bozza 2';
      draft.flush();
      expect(saved, ['bozza 2']);
      draft.dispose();
    });

    test('an empty field is written at once, a failed send keeps the text',
        () async {
      final saved = <String>[];
      final controller = TextEditingController();
      final draft = ComposerDraft(controller,
          load: () async => null, save: (t) async => saved.add(t));
      await draft.restore();
      controller.text = 'ciao';
      draft.flush();
      expect(saved, ['ciao']);
      controller.clear();
      expect(saved, ['ciao', '']);
      draft.dispose();
    });

    test('a failing store does not throw', () async {
      final controller = TextEditingController();
      final draft = ComposerDraft(controller,
          load: () async => throw Exception('x'),
          save: (t) async => throw Exception('y'));
      await draft.restore();
      controller.text = 'a';
      draft.flush();
      await Future<void>.delayed(Duration.zero);
      draft.dispose();
    });
  });
}
