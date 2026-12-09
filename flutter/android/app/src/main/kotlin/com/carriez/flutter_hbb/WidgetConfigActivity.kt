package com.carriez.flutter_hbb

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

private data class Candidate(val id: String, val name: String, val platform: String, val removed: Boolean)

class WidgetConfigActivity : ComponentActivity() {
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val snapshot = WidgetStore.snapshot(this)
        val chosen = WidgetStore.selection(this, appWidgetId)
        val known = snapshot.peers.map { Candidate(it.id, it.name, it.platform, false) }
        val gone = chosen.filter { s -> known.none { it.id == s.id } }
            .map { Candidate(it.id, it.name, it.platform, true) }
        val candidates = known + gone
        setContent {
            ConfigTheme {
                ConfigScreen(snapshot.ts == 0L, candidates, chosen.map { it.id })
            }
        }
    }

    private fun label(key: String) = WidgetStore.label(this, key)

    private fun finishWith(candidates: List<Candidate>, selectedIds: List<String>) {
        val list = selectedIds.mapNotNull { id ->
            candidates.firstOrNull { it.id == id }?.let { WidgetSelection(it.id, it.name, it.platform) }
        }
        WidgetStore.saveSelection(this, appWidgetId, list)
        WidgetStore.requestUpdate(this, appWidgetId)
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
        finish()
    }

    @Composable
    private fun ConfigScreen(noSnapshot: Boolean, candidates: List<Candidate>, initial: List<String>) {
        val selected = remember { mutableStateListOf<String>().also { it.addAll(initial) } }
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(16.dp)) {
            Text(label("Choose devices"), style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.size(4.dp))
            Text(
                if (noSnapshot) label("Open RustDesk first") else label("Up to 2 devices per widget"),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(8.dp))
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(candidates, key = { it.id }) { c ->
                    val checked = c.id in selected
                    val canCheck = checked || selected.size < WidgetStore.MAX_SELECTED
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = checked,
                            enabled = canCheck,
                            onCheckedChange = { on -> if (on) selected.add(c.id) else selected.remove(c.id) },
                        )
                        Image(
                            painter = painterResource(osIcon(c.platform)),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant),
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                            if (c.removed || c.name != c.id) {
                                Text(
                                    if (c.removed) label("Removed from address book") else c.id,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (c.removed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (!c.removed) {
                            TextButton(onClick = { DeviceShortcuts.requestPin(this@WidgetConfigActivity, c.id, c.name) }) {
                                Text(label("Add shortcut"))
                            }
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                OutlinedButton(onClick = { finish() }) { Text(label("Cancel")) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { finishWith(candidates, selected.toList()) }) { Text(label("Done")) }
            }
        }
    }
}

@Composable
private fun ConfigTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val scheme: ColorScheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background, content = content)
    }
}
