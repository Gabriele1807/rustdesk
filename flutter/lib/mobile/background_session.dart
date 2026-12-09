import 'dart:async';
import 'dart:math';
import 'dart:typed_data';

import 'package:flutter/material.dart';
import 'package:get/get.dart';

import '../common.dart';
import '../consts.dart';
import '../models/platform_model.dart';
import 'pages/background_session_guide_page.dart';

const _kFirstRetryDelaySecs = 2;
const _kMaxRetryDelaySecs = 30;
const _kOptionInviteShown = 'background-session-invite-shown';

/// Keeps an outgoing session alive while the app is in the background, through
/// the Android SessionKeepAliveService, and reconnects it after a network
/// change. No-op on other platforms.
class BackgroundSession {
  static SessionID? _sessionId;
  static bool _linkDown = false;
  static bool _lastErrorAutoRetry = false;
  static bool _connected = false;
  static bool _videoPaused = false;
  static bool _networkUp = true;
  static Timer? _retryTimer;
  static int _retryDelaySecs = _kFirstRetryDelaySecs;

  static bool get hasOpenSession => _sessionId != null;

  static bool get isConnected => _connected && !_linkDown;

  static void onSessionStart(SessionID sessionId, String peerId) {
    if (!isAndroid) return;
    _sessionId = sessionId;
    _linkDown = false;
    _lastErrorAutoRetry = false;
    _connected = false;
    _videoPaused = false;
    _resetRetry();
    final alias = bind.mainGetPeerOptionSync(id: peerId, key: 'alias');
    final args = {
      'session_id': sessionId.toString(),
      'peer_id': peerId,
      'name': alias.isEmpty ? peerId : alias,
    };
    gFFI.invokeMethod('client_session_start', args);
    _requestNotificationPermission(args);
    gFFI.imageModel.addCallbackOnFirstImage((_) => _onFirstImage());
  }

  static void onSessionEnd(SessionID sessionId) {
    if (!isAndroid) return;
    if (_sessionId == sessionId) {
      _sessionId = null;
      _resetRetry();
    }
    gFFI.invokeMethod('client_session_stop', sessionId.toString());
  }

  /// Reconnects to the peer of a session whose UI Android destroyed while the
  /// process stayed alive. Called once when the Dart isolate starts.
  static Future<void> reopenOrphan() async {
    if (!isAndroid) return;
    final orphan =
        await gFFI.invokeMethodWithResult<Map>('client_session_take_orphan');
    final peerId = orphan?['peer_id'];
    if (peerId is! String) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final context = Get.context;
      if (context != null) connect(context, peerId);
    });
    WidgetsBinding.instance.ensureVisualUpdate();
  }

  /// The session was closed from the notification or by Android.
  static void onSessionClosedNatively() {
    _sessionId = null;
    _resetRetry();
    closeConnection();
  }

  /// The peer sent its displays: the connection is up.
  static void onConnected(SessionID sessionId) {
    if (!isAndroid || sessionId != _sessionId) return;
    _linkDown = false;
    _connected = true;
    _videoPaused = false;
    _resetRetry();
  }

  /// Stops the video while the app is not visible; the connection stays up.
  static void onLifecycleChanged(AppLifecycleState state) {
    if (!isAndroid || _sessionId == null) return;
    if (state == AppLifecycleState.paused) {
      // Before the first image, the "waiting for image" timer would answer the
      // missing image with a click on the remote screen.
      if (_connected && !gFFI.ffiModel.waitForFirstImage.value) _pauseVideo();
    } else if (state == AppLifecycleState.resumed && _videoPaused) {
      _resumeVideo();
    }
  }

  // Not at peer_info: the first image dismisses every dialog and, until it
  // arrives, a paused video would trigger the "waiting for image" click.
  static void _onFirstImage() {
    if (WidgetsBinding.instance.lifecycleState == AppLifecycleState.paused) {
      _pauseVideo();
    } else {
      _maybeShowInvite();
    }
  }

  static void _pauseVideo() {
    final sessionId = _sessionId;
    if (sessionId == null || _videoPaused) return;
    _videoPaused = true;
    // An empty `set` unsubscribes every display; the host keeps the displays
    // listed in `sub` and drops the others.
    bind.sessionSwitchDisplay(
        isDesktop: false, sessionId: sessionId, value: Int32List(0));
  }

  static void _resumeVideo() {
    final sessionId = _sessionId;
    _videoPaused = false;
    if (sessionId == null) return;
    final display = max(gFFI.ffiModel.pi.currentDisplay, 0);
    bind.sessionSwitchDisplay(
        isDesktop: false,
        sessionId: sessionId,
        value: Int32List.fromList([display]));
    bind.sessionRefresh(sessionId: sessionId, display: display);
  }

  /// The existing auto-retry only follows errors with `hasRetry`; this keeps
  /// retrying the network errors it gives up on ("Failed...", "resolve").
  static void onMsgBox(SessionID sessionId, Map<String, dynamic> evt) {
    if (!isAndroid || sessionId != _sessionId) return;
    final type = evt['type'];
    if (evt['title'] != 'Connection Error' ||
        !(type == 'error' || type == 'relay-hint' || type == 'relay-hint2')) {
      return;
    }
    _linkDown = true;
    _connected = false;
    _videoPaused = false;
    _lastErrorAutoRetry = type == 'error' && evt['hasRetry'] == 'true';
    _retryTimer?.cancel();
    if (_lastErrorAutoRetry ||
        !_networkUp ||
        isPermanentError(evt['text'] ?? '')) {
      return;
    }
    _retryTimer = Timer(Duration(seconds: _retryDelaySecs), _reconnect);
    _retryDelaySecs = nextRetryDelaySecs(_retryDelaySecs);
  }

  /// The default network became usable (validated) or was lost.
  static void onNetworkChanged(bool available) {
    _networkUp = available;
    if (!available) {
      _retryTimer?.cancel();
      return;
    }
    // A link that is still up is left alone: `sessionReconnect` on a live
    // first connection would start a second io_loop.
    if (_sessionId != null && _linkDown && !_lastErrorAutoRetry) {
      _resetRetry();
      _reconnect();
    }
  }

  @visibleForTesting
  static bool isPermanentError(String text) {
    final lower = text.toLowerCase();
    return const [
      'not allowed',
      'manually',
      'restricted',
      'mismatch',
      'incoming only',
      'not exist',
      'offline',
    ].any(lower.contains);
  }

  @visibleForTesting
  static int nextRetryDelaySecs(int secs) => min(secs * 2, _kMaxRetryDelaySecs);

  static void _reconnect() {
    final sessionId = _sessionId;
    if (sessionId == null) return;
    gFFI.ffiModel.reconnect(gFFI.dialogManager, sessionId, false);
  }

  static void _resetRetry() {
    _retryTimer?.cancel();
    _retryTimer = null;
    _retryDelaySecs = _kFirstRetryDelaySecs;
  }

  /// Points to the guide once, the first time a session connects without the
  /// battery exemption that background sessions need most.
  static Future<void> _maybeShowInvite() async {
    if (_sessionId == null ||
        bind.mainGetLocalOption(key: _kOptionInviteShown) == 'Y' ||
        await AndroidPermissionManager.check(
            kRequestIgnoreBatteryOptimizations)) {
      return;
    }
    await bind.mainSetLocalOption(key: _kOptionInviteShown, value: 'Y');
    final openGuide = await gFFI.dialogManager.show<bool>(
        (setState, close, context) => CustomAlertDialog(
              title: Text(translate('Background session')),
              content: Text(translate('background-session-invite-tip')),
              actions: [
                dialogButton('Later',
                    onPressed: () => close(false), isOutline: true),
                dialogButton('Open guide', onPressed: () => close(true)),
              ],
            ));
    final context = Get.context;
    if (openGuide == true && context != null) {
      Navigator.push(context,
          MaterialPageRoute(builder: (_) => const BackgroundSessionGuidePage()));
    }
  }

  // The service starts before the answer: its notification may stay hidden
  // after a grant, so it is posted again.
  static Future<void> _requestNotificationPermission(
      Map<String, String> args) async {
    if (androidVersion < 33) return;
    if (await AndroidPermissionManager.check(kAndroid13Notification)) return;
    if (await AndroidPermissionManager.request(kAndroid13Notification)) {
      gFFI.invokeMethod('client_session_start', args);
    }
  }
}
