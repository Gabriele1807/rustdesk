# Changes in this fork

This repository is a personal fork of [RustDesk](https://github.com/rustdesk/rustdesk),
based on the official tag `1.5.5` (commit `c8fcee54f`). It is distributed under the
same licence as upstream (AGPL-3.0, see `LICENCE`). This file lists the changes made
to the upstream code, as required by section 5(a) of the licence.

Author of the changes: Gabriele1807. Dates are 2026-12-09 unless noted.
No upstream line was removed except the few listed under "Existing lines changed".

Release tags of the fork: `v1.5.5-gabriele-N`.

## Background session (Android)

An outgoing remote session stays alive while the app is in the background.

- `flutter/android/.../SessionKeepAliveService.kt`: foreground service
  (`specialUse`) with a notification; closes the sessions on "Disconnect",
  on swipe from the recents and when the activity finishes.
- `flutter/lib/mobile/background_session.dart` and
  `pages/background_session_guide_page.dart`: session registry, reconnection
  after a network change, video paused while the app is not visible, one-time
  guide to the battery exemption.
- Hooks in `remote_page.dart`, `main.dart`, `common.dart`, `model.dart`,
  `server_page.dart`, `settings_page.dart`, `MainActivity.kt`, `MainApplication.kt`
  and `AndroidManifest.xml`.

## Home screen widget (Android)

A Jetpack Glance widget with up to two devices chosen by the user, their
online state, and pinnable launcher shortcuts that open a connection.

- `flutter/android/.../PeersWidget.kt`, `PeersWidgetReceiver.kt`,
  `WidgetConfigActivity.kt`, `WidgetStore.kt`, `WidgetChannel.kt`,
  `DeviceShortcuts.kt`, `DeviceIcon.kt`, drawables, `peers_widget_info.xml`.
- `flutter/lib/mobile/widget_sync.dart`: sends recent, favorite and address
  book devices and their online state to the widget.
- Gradle: Compose and Glance dependencies (`build.gradle`, `settings.gradle`).

## Text composer (Android)

A bottom sheet with a multiline field to send text to the remote machine in
one go; line breaks are sent as Enter key presses.

- `flutter/lib/mobile/widgets/text_composer.dart`, entry in the keyboard
  button of `remote_page.dart` (a menu with "Tastiera" and "Composer").
- The unsent text is kept as a draft per device in Android `SharedPreferences`
  (`ComposerDraftChannel.kt`) and removed after a successful send.
- The special keys bar (`KeyHelpTools`) is shown above the field; its keys go
  straight to the remote machine. Active modifiers are cleared before sending.

## Application identity

- `applicationId` is `com.wasef.rustdesk` and the app label is "RustDesk Gabriele",
  so that it installs next to the official app (`flutter/android/app/build.gradle`,
  `AndroidManifest.xml`).
- Release builds are signed with a private keystore, read from
  `flutter/android/key.properties`; `key.properties`, `*.jks` and `*.keystore`
  are ignored by git (`flutter/android/.gitignore`).

## Translations

New keys were appended to `src/lang/template.rs` and to every `src/lang/*.rs`
for the strings of the features above (`it.rs` has the Italian text).

## Existing lines changed

- `flutter/android/app/build.gradle`: `applicationId`.
- `flutter/android/app/src/main/AndroidManifest.xml`: application label.
- `flutter/lib/mobile/pages/remote_page.dart`: the keyboard `IconButton` of
  the bottom bar became `_keyboardButton()`.

## Tests

`flutter/test/background_session_test.dart`, `text_composer_test.dart` and
`widget_sync_test.dart`.
