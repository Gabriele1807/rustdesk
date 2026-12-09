package com.carriez.flutter_hbb

import android.content.Context
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import org.json.JSONObject

// `widget_*` methods of the main method channel.
object WidgetChannel {
    fun handle(context: Context, call: MethodCall, result: MethodChannel.Result): Boolean {
        when (call.method) {
            "widget_sync_peers" -> {
                val snapshot = (call.arguments as? String)?.let { WidgetStore.saveSnapshot(context, it) }
                if (snapshot != null) {
                    DeviceShortcuts.sync(context, snapshot)
                    WidgetStore.requestUpdate(context)
                }
                result.success(snapshot != null)
            }
            "widget_sync_status" -> {
                (call.arguments as? String)?.let {
                    WidgetStore.saveStatus(context, it)
                    WidgetStore.requestUpdate(context)
                }
                result.success(true)
            }
            "widget_get_selected_ids" -> {
                result.success(WidgetStore.selectedIds(context).toList())
            }
            "widget_request_pin_shortcut" -> {
                val args = (call.arguments as? String)?.let { runCatching { JSONObject(it) }.getOrNull() }
                val id = args?.optString("id").orEmpty()
                result.success(
                    id.isNotEmpty() &&
                        DeviceShortcuts.requestPin(context, id, args?.optString("name").orEmpty().ifEmpty { id })
                )
            }
            else -> return false
        }
        return true
    }
}
