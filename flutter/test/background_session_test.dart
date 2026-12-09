import 'package:flutter_hbb/mobile/background_session.dart';
import 'package:flutter_test/flutter_test.dart';

void main() {
  test('network errors are retried, refusals by the peer are not', () {
    for (final text in [
      'Failed to connect to rendezvous server',
      'Failed to resolve rendezvous server address',
      'Connection reset by peer (os error 104)',
    ]) {
      expect(BackgroundSession.isPermanentError(text), isFalse, reason: text);
    }
    for (final text in [
      'Remote desktop is offline',
      'ID does not exist',
      'Closed manually by the peer',
      'Incoming only mode',
    ]) {
      expect(BackgroundSession.isPermanentError(text), isTrue, reason: text);
    }
  });

  test('retry delay doubles up to 30 seconds', () {
    var delay = 2;
    final delays = <int>[];
    for (var i = 0; i < 6; i++) {
      delays.add(delay);
      delay = BackgroundSession.nextRetryDelaySecs(delay);
    }
    expect(delays, [2, 4, 8, 16, 30, 30]);
  });
}
