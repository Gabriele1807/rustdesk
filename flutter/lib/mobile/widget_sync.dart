import 'dart:async';
import 'dart:convert';

import 'package:flutter/widgets.dart';

import '../common.dart';
import '../models/peer_model.dart';
import '../models/platform_model.dart';

const _kHandlerName = 'widget_sync';
const _kLabelKeys = [
  'Online',
  'Offline',
  'In session',
  'Removed from address book',
  'Choose devices',
  'Open RustDesk first',
  'Add shortcut',
  'Remove from widget',
  'Status not updated',
  'Up to 2 devices per widget',
  'Session open',
  'Connect',
  'Cancel',
  'Done',
];

/// Snapshot of the known devices (recent, favorite and address book) for the
/// Android home screen widget. `online` maps a peer id to the time of its last known state.
Map<String, dynamic> buildWidgetSnapshot({
  required List<Peer> recent,
  required List<Peer> fav,
  List<Peer> addressBook = const [],
  required Map<String, bool> online,
  required Map<String, int> onlineTs,
  required int now,
  String Function(String)? translateLabel,
}) {
  final seen = <String>{};
  final peers = <Map<String, dynamic>>[];
  for (final peer in [...recent, ...fav, ...addressBook]) {
    if (peer.id.isEmpty || !seen.add(peer.id)) continue;
    peers.add({
      'id': peer.id,
      'name': peer.alias.isNotEmpty ? peer.alias : peer.id,
      'platform': peer.platform,
      'online': online[peer.id] ?? false,
      'onlineTs': onlineTs[peer.id] ?? 0,
    });
  }
  final tr = translateLabel ?? translate;
  return {
    'ts': now,
    'peers': peers,
    'labels': {for (final k in _kLabelKeys) k: tr(k)},
  };
}

/// Keeps the Android home screen widget in step with the address book and the
/// online state of the devices chosen in it. No-op on other platforms.
class WidgetSync with WidgetsBindingObserver {
  static final WidgetSync _instance = WidgetSync._();
  WidgetSync._();

  List<Peer>? _recent;
  List<Peer>? _fav;
  final Map<String, bool> _online = {};
  final Map<String, int> _onlineTs = {};
  Timer? _timer;
  bool _started = false;

  static void start() {
    if (!isAndroid) return;
    _instance._start();
  }

  void _start() {
    if (_started) return;
    _started = true;
    platformFFI.registerEventHandler('load_recent_peers', _kHandlerName, (evt) async {
      _recent = _decodePeers(evt['peers']);
      await _push();
    });
    platformFFI.registerEventHandler('load_fav_peers', _kHandlerName, (evt) async {
      _fav = _decodePeers(evt['peers']);
      await _push();
    });
    platformFFI.registerEventHandler('callback_query_onlines', _kHandlerName, _onOnlines);
    WidgetsBinding.instance.addObserver(this);
    _reload();
    _startTimer();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) {
      _reload();
      _startTimer();
    } else if (state == AppLifecycleState.paused ||
        state == AppLifecycleState.hidden) {
      _timer?.cancel();
      _timer = null;
    }
  }

  void _startTimer() {
    _timer?.cancel();
    _timer = Timer.periodic(const Duration(seconds: 60), (_) => _queryOnlines());
  }

  void _reload() {
    bind.mainLoadRecentPeers();
    bind.mainLoadFavPeers();
  }

  List<Peer> _decodePeers(dynamic raw) {
    if (raw is! String || raw.isEmpty) return [];
    try {
      return (json.decode(raw) as List)
          .map((p) => Peer.fromJson(p as Map<String, dynamic>))
          .toList();
    } catch (e) {
      debugPrint('widget_sync peers: ${e.runtimeType}');
      return [];
    }
  }

  // A device missing from the address book is reported as removed, so the
  // snapshot is only sent once both lists have been received.
  Future<void> _push() async {
    final recent = _recent;
    final fav = _fav;
    if (recent == null || fav == null) return;
    final snapshot = buildWidgetSnapshot(
      recent: recent,
      fav: fav,
      addressBook: gFFI.abModel.allPeers(),
      online: _online,
      onlineTs: _onlineTs,
      now: DateTime.now().millisecondsSinceEpoch,
    );
    await gFFI.invokeMethod('widget_sync_peers', json.encode(snapshot));
    await _queryOnlines();
  }

  Future<void> _queryOnlines() async {
    final ids = await gFFI.invokeMethodWithResult<List>('widget_get_selected_ids');
    if (ids != null && ids.isNotEmpty) {
      bind.queryOnlines(ids: ids.map((e) => e.toString()).toList());
    }
  }

  Future<void> _onOnlines(Map<String, dynamic> evt) async {
    final now = DateTime.now().millisecondsSinceEpoch;
    final update = <String, dynamic>{};
    void apply(dynamic list, bool isOnline) {
      if (list is! String) return;
      for (final id in list.split(',')) {
        if (id.isEmpty) continue;
        _online[id] = isOnline;
        _onlineTs[id] = now;
        update[id] = {'online': isOnline, 'ts': now};
      }
    }

    apply(evt['onlines'], true);
    apply(evt['offlines'], false);
    if (update.isNotEmpty) {
      await gFFI.invokeMethod('widget_sync_status', json.encode(update));
    }
  }
}
