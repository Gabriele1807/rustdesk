package com.carriez.flutter_hbb

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import ffi.FFI

data class ClientSessionEntry(
    val sessionId: String,
    val peerId: String,
    val displayName: String,
    val startedAt: Long,
)

// Outgoing sessions kept alive by SessionKeepAliveService. Main thread only.
// Not persisted: a session cannot outlive the process that holds its socket.
object ClientSessionRegistry {
    private val entries = LinkedHashMap<String, ClientSessionEntry>()

    // Called after every change; the devices widget follows the open session.
    var onChanged: (() -> Unit)? = null

    fun get(sessionId: String): ClientSessionEntry? = entries[sessionId]

    fun put(entry: ClientSessionEntry) {
        entries[entry.sessionId] = entry
        onChanged?.invoke()
    }

    fun remove(sessionId: String): ClientSessionEntry? =
        entries.remove(sessionId).also { onChanged?.invoke() }

    fun latest(): ClientSessionEntry? = entries.values.lastOrNull()

    fun clear() {
        entries.clear()
        onChanged?.invoke()
    }
}

// System pages the background-session guide links to.
object BackgroundSessionSettings {
    private val vendorAutostartComponents = listOf(
        ComponentName(
            "com.hihonor.systemmanager",
            "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
        ),
        ComponentName(
            "com.huawei.systemmanager",
            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
        ),
    )

    // `startAction` adds a `package:` URI, which this list page rejects.
    fun openBatteryOptimizationSettings(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return tryStart(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }

    // Returns what was opened, or "" if nothing could be.
    fun openVendorAutostartSettings(context: Context): String {
        for (component in vendorAutostartComponents) {
            if (tryStart(context, Intent().setComponent(component))) {
                return component.flattenToShortString()
            }
        }
        val details = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:" + context.packageName)
        )
        return if (tryStart(context, details)) Settings.ACTION_APPLICATION_DETAILS_SETTINGS else ""
    }

    private fun tryStart(context: Context, intent: Intent): Boolean {
        return try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            Log.w("SessionKeepAlive", "Not allowed to open ${intent.component}: $e")
            false
        }
    }
}

class SessionKeepAliveService : Service() {
    companion object {
        private const val logTag = "SessionKeepAlive"
        private const val CHANNEL_ID = "rustdesk_client_session"
        // MainService posts DEFAULT_NOTIFY_ID and NOTIFY_ID_OFFSET + connection id.
        private const val NOTIFY_ID = Int.MAX_VALUE
        private const val OPEN_REQUEST_CODE = 1
        private const val DISCONNECT_REQUEST_CODE = 2
        private const val ACTION_DISCONNECT = "disconnect_client_session"
        private const val REPOST_REQUEST_CODE = 3
        private const val ACTION_REPOST = "repost_client_session_notification"
        private var instance: SessionKeepAliveService? = null

        fun onSessionStart(context: Context, sessionId: String, peerId: String, displayName: String) {
            val startedAt = ClientSessionRegistry.get(sessionId)?.startedAt ?: System.currentTimeMillis()
            ClientSessionRegistry.put(ClientSessionEntry(sessionId, peerId, displayName, startedAt))
            try {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, SessionKeepAliveService::class.java)
                )
            } catch (e: Exception) {
                // e.g. ForegroundServiceStartNotAllowedException: the session
                // still runs, it just is not kept alive in the background.
                Log.e(logTag, "Failed to start: $e")
            }
        }

        fun onSessionStop(sessionId: String) {
            if (ClientSessionRegistry.remove(sessionId) == null) return
            instance?.stopIfIdle()
        }

        fun onAllSessionsClosed() {
            ClientSessionRegistry.clear()
            instance?.stopIfIdle()
        }

        // A new Flutter engine cannot attach to the Rust session the old one
        // left behind, so close it and hand the peer back for a new connection.
        fun takeOrphan(): Map<String, String>? {
            val entry = ClientSessionRegistry.latest() ?: return null
            Log.d(logTag, "Closing orphan session")
            FFI.closeAllSessions()
            onAllSessionsClosed()
            return mapOf("peer_id" to entry.peerId)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var validatedNetwork: Network? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        registerNetworkCallback()
    }

    override fun onDestroy() {
        networkCallback?.let {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
                .unregisterNetworkCallback(it)
        }
        networkCallback = null
        instance = null
        super.onDestroy()
    }

    // Tells Dart when a new default network is usable, so a dropped session
    // reconnects at once instead of waiting for its retry timer.
    private fun registerNetworkCallback() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) {
                    mainHandler.post { onValidatedNetwork(network) }
                }
            }

            override fun onLost(network: Network) {
                mainHandler.post {
                    if (network == validatedNetwork) onValidatedNetwork(null)
                }
            }
        }
        try {
            (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
                .registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (e: Exception) {
            Log.e(logTag, "Failed to register network callback: $e")
        }
    }

    private fun onValidatedNetwork(network: Network?) {
        if (network == validatedNetwork || instance != this) return
        validatedNetwork = network
        Log.d(logTag, "Default network ${if (network != null) "available" else "lost"}")
        MainActivity.flutterMethodChannel?.invokeMethod(
            "on_client_network_changed",
            mapOf("available" to (network != null))
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISCONNECT) {
            Log.d(logTag, "Disconnect from notification")
            closeAllSessions()
            MainActivity.flutterMethodChannel?.invokeMethod("on_client_session_closed", null)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_REPOST) {
            // Since Android 14 the user can dismiss even an ongoing foreground
            // service notification: show it again while a session is open.
            val entry = ClientSessionRegistry.latest()
            if (entry != null) {
                (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager)
                    .notify(NOTIFY_ID, buildNotification(entry))
            } else {
                stopIfIdle()
            }
            return START_NOT_STICKY
        }
        val entry = ClientSessionRegistry.latest()
        // A start from startForegroundService() must reach startForeground()
        // even if the session already ended, otherwise the system kills the app.
        startForegroundCompat(entry)
        if (entry == null) {
            stopIfIdle()
        }
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        Log.d(logTag, "onTaskRemoved, closing outgoing sessions")
        closeAllSessions()
        super.onTaskRemoved(rootIntent)
    }

    private fun closeAllSessions() {
        FFI.closeAllSessions()
        onAllSessionsClosed()
    }

    private fun stopIfIdle() {
        if (ClientSessionRegistry.latest() != null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun startForegroundCompat(entry: ClientSessionEntry?) {
        val notification = buildNotification(entry)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFY_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, notification)
        }
    }

    @SuppressLint("UnspecifiedImmutableFlag")
    private fun buildNotification(entry: ClientSessionEntry?): Notification {
        val sessionText = translate("Remote session")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, sessionText, NotificationManager.IMPORTANCE_LOW)
            )
        }
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
            action = Intent.ACTION_MAIN
            addCategory(Intent.CATEGORY_LAUNCHER)
        }
        val openIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.getActivity(
                this, OPEN_REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getActivity(this, OPEN_REQUEST_CODE, intent, PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val disconnectIntent = Intent(this, SessionKeepAliveService::class.java).apply {
            action = ACTION_DISCONNECT
        }
        val disconnectPendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.getService(
                this, DISCONNECT_REQUEST_CODE, disconnectIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(this, DISCONNECT_REQUEST_CODE, disconnectIntent, PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val repostIntent = Intent(this, SessionKeepAliveService::class.java).apply {
            action = ACTION_REPOST
        }
        val repostPendingIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.getService(
                this, REPOST_REQUEST_CODE, repostIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(this, REPOST_REQUEST_CODE, repostIntent, PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_stat_logo)
            .setColor(ContextCompat.getColor(this, R.color.primary))
            .setContentTitle(entry?.displayName ?: sessionText)
            .setContentText(sessionText)
            .setContentIntent(openIntent)
            .addAction(0, translate("Open session"), openIntent)
            .addAction(0, translate("Disconnect"), disconnectPendingIntent)
            .setDeleteIntent(repostPendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (entry != null) {
            builder.setWhen(entry.startedAt).setShowWhen(true).setUsesChronometer(true)
        }
        return builder.build()
    }
}
