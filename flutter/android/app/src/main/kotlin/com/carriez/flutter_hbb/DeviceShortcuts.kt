package com.carriez.flutter_hbb

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import android.util.Log

object WidgetIntents {
    // Same deep link the app already handles; no password travels in it.
    fun connect(context: Context, id: String): Intent =
        Intent(Intent.ACTION_VIEW, Uri.parse("rustdesk://connection/new/" + Uri.encode(id)))
            .setClass(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun openSession(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
}

// Pinned launcher shortcuts, one per device. Needs API 26.
object DeviceShortcuts {
    private const val logTag = "DeviceShortcuts"
    private const val PREFIX = "peer_"

    private fun manager(context: Context): ShortcutManager? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.getSystemService(ShortcutManager::class.java)
        } else {
            null
        }

    private fun build(context: Context, sm: ShortcutManager, id: String, name: String): ShortcutInfo =
        ShortcutInfo.Builder(context, PREFIX + id)
            .setShortLabel(name)
            .setLongLabel(name)
            .setIcon(DeviceIcon.create(context, name, id, sm.iconMaxWidth))
            .setIntent(WidgetIntents.connect(context, id))
            .build()

    fun requestPin(context: Context, id: String, name: String): Boolean {
        val sm = manager(context) ?: return false
        return try {
            sm.isRequestPinShortcutSupported && sm.requestPinShortcut(build(context, sm, id, name), null)
        } catch (e: Exception) {
            Log.e(logTag, "requestPinShortcut failed: $e")
            false
        }
    }

    // Disables the pinned shortcuts of devices that left the address book (the
    // launcher shows the message when tapped), re-enables them if they return,
    // and follows alias changes.
    fun sync(context: Context, snapshot: WidgetSnapshot) {
        if (snapshot.ts == 0L) return
        val sm = manager(context) ?: return
        try {
            val byId = snapshot.peers.associateBy { it.id }
            val message = WidgetStore.label(context, "Removed from address book")
            for (info in sm.pinnedShortcuts) {
                if (!info.id.startsWith(PREFIX)) continue
                val peer = byId[info.id.removePrefix(PREFIX)]
                if (peer == null) {
                    if (info.isEnabled) sm.disableShortcuts(listOf(info.id), message)
                    continue
                }
                if (!info.isEnabled) sm.enableShortcuts(listOf(info.id))
                if (info.shortLabel?.toString() != peer.name) {
                    sm.updateShortcuts(listOf(build(context, sm, peer.id, peer.name)))
                }
            }
        } catch (e: Exception) {
            Log.e(logTag, "sync failed: $e")
        }
    }
}
