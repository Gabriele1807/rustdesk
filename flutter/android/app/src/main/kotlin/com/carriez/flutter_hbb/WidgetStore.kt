package com.carriez.flutter_hbb

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class WidgetPeer(
    val id: String,
    val name: String,
    val platform: String,
    val online: Boolean,
    val onlineTs: Long,
)

data class WidgetSelection(val id: String, val name: String, val platform: String)

// `ts` is 0 until Flutter has written a first snapshot.
class WidgetSnapshot(val ts: Long, val peers: List<WidgetPeer>)

enum class DeviceState { InSession, Online, Offline, Stale, Removed }

// State of the devices widget: the candidate devices and their status come from
// Flutter, the choice of devices per widget instance comes from the config activity.
object WidgetStore {
    const val STALE_MS = 10 * 60 * 1000L
    const val MAX_SELECTED = 2

    private const val FILE = "rustdesk_widget"
    private const val KEY_SNAPSHOT = "snapshot"
    private const val KEY_LABELS = "labels"
    private const val KEY_SELECTION_PREFIX = "sel_"

    // Peer of the open session; not persisted, a session cannot outlive the process.
    @Volatile
    var activePeerId: String? = null
        private set

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun attach(context: Context) {
        val app = context.applicationContext
        ClientSessionRegistry.onChanged = {
            activePeerId = ClientSessionRegistry.latest()?.peerId
            requestUpdate(app)
        }
    }

    // Read inside the composition: `updateAll` only reruns `provideGlance` when
    // no session of the widget is alive, a live one keeps its first content.
    val revision = MutableStateFlow(0L)

    fun requestUpdate(context: Context) {
        revision.value++
        val app = context.applicationContext
        CoroutineScope(Dispatchers.Default).launch {
            runCatching { PeersWidget().updateAll(app) }
        }
    }

    // Also asks the receiver, for a widget Glance has not rendered yet.
    fun requestUpdate(context: Context, appWidgetId: Int) {
        requestUpdate(context)
        val app = context.applicationContext
        app.sendBroadcast(
            Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .setComponent(ComponentName(app, PeersWidgetReceiver::class.java))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(appWidgetId))
        )
    }

    fun snapshot(context: Context): WidgetSnapshot {
        val raw = prefs(context).getString(KEY_SNAPSHOT, null) ?: return WidgetSnapshot(0, emptyList())
        return runCatching { parseSnapshot(JSONObject(raw)) }.getOrDefault(WidgetSnapshot(0, emptyList()))
    }

    private fun parseSnapshot(json: JSONObject): WidgetSnapshot {
        val arr = json.optJSONArray("peers") ?: JSONArray()
        val peers = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            if (id.isEmpty()) return@mapNotNull null
            WidgetPeer(
                id = id,
                name = o.optString("name").ifEmpty { id },
                platform = o.optString("platform"),
                online = o.optBoolean("online"),
                onlineTs = o.optLong("onlineTs"),
            )
        }
        return WidgetSnapshot(json.optLong("ts"), peers)
    }

    // `json` is {ts, peers:[...], labels:{...}}. Returns the parsed snapshot.
    fun saveSnapshot(context: Context, json: String): WidgetSnapshot? {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val snapshot = parseSnapshot(root)
        val edit = prefs(context).edit()
            .putString(KEY_SNAPSHOT, JSONObject().put("ts", root.optLong("ts")).put("peers", root.optJSONArray("peers") ?: JSONArray()).toString())
        root.optJSONObject("labels")?.let { edit.putString(KEY_LABELS, it.toString()) }
        edit.apply()
        refreshSelectionNames(context, snapshot)
        return snapshot
    }

    // `json` is {id: {online, ts}}.
    fun saveStatus(context: Context, json: String) {
        val updates = runCatching { JSONObject(json) }.getOrNull() ?: return
        val current = snapshot(context)
        if (current.ts == 0L) return
        val peers = JSONArray()
        for (p in current.peers) {
            val u = updates.optJSONObject(p.id)
            peers.put(
                JSONObject()
                    .put("id", p.id).put("name", p.name).put("platform", p.platform)
                    .put("online", u?.optBoolean("online") ?: p.online)
                    .put("onlineTs", u?.optLong("ts") ?: p.onlineTs)
            )
        }
        prefs(context).edit()
            .putString(KEY_SNAPSHOT, JSONObject().put("ts", current.ts).put("peers", peers).toString())
            .apply()
    }

    // The English key is the fallback, as everywhere in the app.
    fun label(context: Context, key: String): String {
        val raw = prefs(context).getString(KEY_LABELS, null) ?: return key
        return runCatching { JSONObject(raw).optString(key) }.getOrNull()?.ifEmpty { null } ?: key
    }

    private fun selectionKey(appWidgetId: Int) = KEY_SELECTION_PREFIX + appWidgetId

    fun selection(context: Context, appWidgetId: Int): List<WidgetSelection> {
        val raw = prefs(context).getString(selectionKey(appWidgetId), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id")
                if (id.isEmpty()) null else WidgetSelection(id, o.optString("name").ifEmpty { id }, o.optString("platform"))
            }
        }.getOrDefault(emptyList())
    }

    fun saveSelection(context: Context, appWidgetId: Int, list: List<WidgetSelection>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("platform", it.platform)) }
        prefs(context).edit().putString(selectionKey(appWidgetId), arr.toString()).apply()
    }

    fun removeFromSelection(context: Context, appWidgetId: Int, id: String) {
        saveSelection(context, appWidgetId, selection(context, appWidgetId).filter { it.id != id })
    }

    fun clearSelection(context: Context, appWidgetId: Int) {
        prefs(context).edit().remove(selectionKey(appWidgetId)).apply()
    }

    private fun widgetIds(context: Context): IntArray {
        val app = context.applicationContext
        return AppWidgetManager.getInstance(app)
            .getAppWidgetIds(ComponentName(app, PeersWidgetReceiver::class.java))
    }

    fun selectedIds(context: Context): Set<String> =
        widgetIds(context).flatMap { id -> selection(context, id).map { it.id } }.toSet()

    // Keeps the copied name and platform of a chosen device in step with the address book.
    private fun refreshSelectionNames(context: Context, snapshot: WidgetSnapshot) {
        if (snapshot.ts == 0L) return
        val byId = snapshot.peers.associateBy { it.id }
        for (appWidgetId in widgetIds(context)) {
            val old = selection(context, appWidgetId)
            val fresh = old.map { s -> byId[s.id]?.let { WidgetSelection(it.id, it.name, it.platform) } ?: s }
            if (fresh != old) saveSelection(context, appWidgetId, fresh)
        }
    }

    fun stateOf(id: String, snapshot: WidgetSnapshot, now: Long = System.currentTimeMillis()): DeviceState {
        if (activePeerId == id) return DeviceState.InSession
        if (snapshot.ts == 0L) return DeviceState.Stale
        val peer = snapshot.peers.firstOrNull { it.id == id } ?: return DeviceState.Removed
        if (peer.onlineTs == 0L || now - peer.onlineTs > STALE_MS) return DeviceState.Stale
        return if (peer.online) DeviceState.Online else DeviceState.Offline
    }
}
