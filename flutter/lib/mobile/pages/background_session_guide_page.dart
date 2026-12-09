import 'package:flutter/material.dart';

import '../../common.dart';
import '../../consts.dart';

/// Settings that keep an outgoing session alive while RustDesk is in the
/// background (Android).
class BackgroundSessionGuidePage extends StatefulWidget {
  const BackgroundSessionGuidePage({Key? key}) : super(key: key);

  @override
  State<BackgroundSessionGuidePage> createState() =>
      _BackgroundSessionGuidePageState();
}

class _BackgroundSessionGuidePageState extends State<BackgroundSessionGuidePage>
    with WidgetsBindingObserver {
  bool _notificationsAllowed = true;
  bool _batteryExempt = true;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _refresh();
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed) _refresh();
  }

  Future<void> _refresh() async {
    final notificationsAllowed = androidVersion < 33 ||
        await AndroidPermissionManager.check(kAndroid13Notification);
    final batteryExempt = await AndroidPermissionManager.check(
        kRequestIgnoreBatteryOptimizations);
    if (!mounted) return;
    setState(() {
      _notificationsAllowed = notificationsAllowed;
      _batteryExempt = batteryExempt;
    });
  }

  Future<void> _openAppLaunchSettings() async {
    final opened = await gFFI
        .invokeMethodWithResult<String>('open_vendor_autostart_settings');
    debugPrint('background session guide opened: $opened');
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      appBar: AppBar(title: Text(translate('Background session'))),
      body: ListView(
        padding: const EdgeInsets.symmetric(vertical: 8),
        children: [
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
            child: Text(translate('background-session-guide-tip')),
          ),
          _item(
            title: 'Notifications',
            tip: 'background-session-notifications-tip',
            done: _notificationsAllowed,
            actions: [
              if (!_notificationsAllowed)
                _button('Enable', () async {
                  await AndroidPermissionManager.request(
                      kAndroid13Notification);
                  _refresh();
                }),
            ],
          ),
          _item(
            title: 'Ignore Battery Optimizations',
            tip: 'background-session-battery-tip',
            done: _batteryExempt,
            actions: [
              if (!_batteryExempt)
                _button('Enable', () async {
                  await AndroidPermissionManager.request(
                      kRequestIgnoreBatteryOptimizations);
                  _refresh();
                }),
              _button('Open System Setting',
                  () => gFFI.invokeMethod('open_battery_optimization_settings'),
                  outlined: true),
            ],
          ),
          _item(
            title: 'App launch',
            tip: 'background-session-app-launch-tip',
            actions: [
              _button('Open System Setting', _openAppLaunchSettings,
                  outlined: true),
            ],
          ),
          _item(
            title: 'Lock RustDesk in recent apps',
            tip: 'background-session-recents-tip',
          ),
        ],
      ),
    );
  }

  Widget _item({
    required String title,
    required String tip,
    bool? done,
    List<Widget> actions = const [],
  }) {
    return Card(
      margin: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
      child: Padding(
        padding: const EdgeInsets.all(16),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(children: [
              Expanded(
                child: Text(translate(title),
                    style: Theme.of(context).textTheme.titleMedium),
              ),
              if (done != null)
                Icon(done ? Icons.check_circle : Icons.warning_amber_rounded,
                    color: done ? Colors.green : Colors.orange),
            ]),
            const SizedBox(height: 8),
            Text(translate(tip)),
            if (actions.isNotEmpty) ...[
              const SizedBox(height: 8),
              Wrap(spacing: 8, runSpacing: 8, children: actions),
            ],
          ],
        ),
      ),
    );
  }

  Widget _button(String label, VoidCallback onPressed, {bool outlined = false}) {
    return outlined
        ? OutlinedButton(onPressed: onPressed, child: Text(translate(label)))
        : ElevatedButton(onPressed: onPressed, child: Text(translate(label)));
  }
}
