import 'package:flutter_hbb/mobile/widget_sync.dart';
import 'package:flutter_hbb/models/peer_model.dart';
import 'package:flutter_test/flutter_test.dart';

Peer _peer(String id, {String alias = '', String platform = 'Windows'}) =>
    Peer.fromJson({'id': id, 'alias': alias, 'platform': platform});

void main() {
  test('snapshot merges recent and favorites without duplicates', () {
    final snapshot = buildWidgetSnapshot(
      recent: [_peer('111', alias: 'Casa'), _peer('222')],
      fav: [_peer('222'), _peer('333', platform: 'Linux')],
      online: {},
      onlineTs: {},
      now: 5,
      translateLabel: (k) => k,
    );
    final peers = snapshot['peers'] as List;
    expect(peers.map((p) => p['id']), ['111', '222', '333']);
    expect(peers.first['name'], 'Casa');
    expect(peers[1]['name'], '222');
    expect(snapshot['ts'], 5);
  });

  test('online state is kept with its time, unknown devices have none', () {
    final snapshot = buildWidgetSnapshot(
      recent: [_peer('111'), _peer('222')],
      fav: [],
      online: {'111': true},
      onlineTs: {'111': 42},
      now: 5,
      translateLabel: (k) => k,
    );
    final peers = snapshot['peers'] as List;
    expect(peers[0]['online'], true);
    expect(peers[0]['onlineTs'], 42);
    expect(peers[1]['online'], false);
    expect(peers[1]['onlineTs'], 0);
  });

  test('address book devices are part of the snapshot', () {
    final snapshot = buildWidgetSnapshot(
      recent: [_peer('111')],
      fav: [],
      addressBook: [_peer('111'), _peer('444', alias: 'Ufficio')],
      online: {},
      onlineTs: {},
      now: 5,
      translateLabel: (k) => k,
    );
    final peers = snapshot['peers'] as List;
    expect(peers.map((p) => p['id']), ['111', '444']);
    expect(peers[1]['name'], 'Ufficio');
  });
}
