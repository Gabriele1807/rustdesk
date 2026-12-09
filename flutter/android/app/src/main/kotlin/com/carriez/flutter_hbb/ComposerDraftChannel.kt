package com.carriez.flutter_hbb

import android.content.Context
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel

// `composer_draft_*` methods of the main method channel: the unsent text of the
// text composer, one entry per peer id.
object ComposerDraftChannel {
    private const val FILE = "rustdesk_composer_drafts"

    fun handle(context: Context, call: MethodCall, result: MethodChannel.Result): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        when (call.method) {
            "composer_draft_get" -> result.success(prefs.getString(call.arguments as? String ?: "", null))
            "composer_draft_set" -> {
                val args = call.arguments as? Map<*, *>
                val id = args?.get("id") as? String
                val text = args?.get("text") as? String
                if (id.isNullOrEmpty() || text == null) {
                    result.success(false)
                } else {
                    val edit = prefs.edit()
                    if (text.isEmpty()) edit.remove(id) else edit.putString(id, text)
                    edit.apply()
                    result.success(true)
                }
            }
            else -> return false
        }
        return true
    }
}
