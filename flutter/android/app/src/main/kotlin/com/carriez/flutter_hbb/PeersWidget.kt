package com.carriez.flutter_hbb

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.layout.height
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider

private data class RowModel(
    val id: String,
    val name: String,
    val platform: String,
    val state: DeviceState,
    val statusLabel: String,
    val dimmed: Boolean,
    val tapAction: Action?,
    val removeAction: Action?,
)

private data class WidgetModel(
    val rows: List<RowModel>,
    val chooseLabel: String,
    val chooseAction: Action,
    val connectLabel: String,
    val removeLabel: String,
)

private val fallbackColors = ColorProviders(
    light = lightColorScheme(primary = Color(0xFF1565C0)),
    dark = darkColorScheme(primary = Color(0xFF90CAF9)),
)

private val onlineColor = androidx.glance.color.ColorProvider(day = Color(0xFF2E7D32), night = Color(0xFF81C784))

private val nameStyleSize = 14.sp
private val statusStyleSize = 11.sp

class PeersWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 40.dp), DpSize(110.dp, 110.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
        provideContent {
            val revision by WidgetStore.revision.collectAsState()
            val model = remember(revision) { buildModel(context, appWidgetId) }
            Content(model)
        }
    }

    private fun buildModel(context: Context, appWidgetId: Int): WidgetModel {
        val snapshot = WidgetStore.snapshot(context)
        val active = WidgetStore.activePeerId
        val openSession = actionStartActivity(WidgetIntents.openSession(context))
        val rows = WidgetStore.selection(context, appWidgetId).map { sel ->
            val state = WidgetStore.stateOf(sel.id, snapshot)
            val dimmed = active != null && active != sel.id && state != DeviceState.Removed
            val label = when {
                dimmed -> "Session open"
                state == DeviceState.InSession -> "In session"
                state == DeviceState.Online -> "Online"
                state == DeviceState.Offline -> "Offline"
                state == DeviceState.Stale -> "Status not updated"
                else -> "Removed from address book"
            }
            RowModel(
                id = sel.id,
                name = sel.name,
                platform = sel.platform,
                state = state,
                statusLabel = WidgetStore.label(context, label),
                dimmed = dimmed,
                tapAction = when {
                    state == DeviceState.Removed -> null
                    active != null -> openSession
                    else -> actionStartActivity(WidgetIntents.connect(context, sel.id))
                },
                removeAction = if (state == DeviceState.Removed) {
                    actionRunCallback<RemoveDeviceAction>(actionParametersOf(RemoveDeviceAction.ID_KEY to sel.id))
                } else {
                    null
                },
            )
        }
        val configure = Intent(context, WidgetConfigActivity::class.java)
            .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
            .setData(Uri.parse("rustdesk-widget://configure/$appWidgetId"))
        return WidgetModel(
            rows = rows,
            chooseLabel = WidgetStore.label(context, "Choose devices"),
            chooseAction = actionStartActivity(configure),
            connectLabel = WidgetStore.label(context, "Connect"),
            removeLabel = WidgetStore.label(context, "Remove from widget"),
        )
    }
}

@androidx.compose.runtime.Composable
private fun Content(model: WidgetModel) {
    val colors = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) GlanceTheme.colors else fallbackColors
    GlanceTheme(colors = colors) {
        val regular = LocalSize.current.height >= 110.dp
        when {
            model.rows.isEmpty() -> Empty(model)
            regular -> Regular(model)
            else -> Compact(model, model.rows.first())
        }
    }
}

private class Palette(
    val background: ColorProvider,
    val name: ColorProvider,
    val sub: ColorProvider,
)

@androidx.compose.runtime.Composable
private fun palette(row: RowModel, onTile: Boolean): Palette {
    val c = GlanceTheme.colors
    return when {
        row.state == DeviceState.InSession && !row.dimmed ->
            Palette(c.primaryContainer, c.onPrimaryContainer, c.onPrimaryContainer)
        row.state == DeviceState.Removed ->
            Palette(if (onTile) c.secondaryContainer else c.widgetBackground, c.outline, c.error)
        onTile -> Palette(c.secondaryContainer, c.onSecondaryContainer, c.onSecondaryContainer)
        else -> Palette(c.widgetBackground, c.onSurface, c.onSurfaceVariant)
    }
}

@androidx.compose.runtime.Composable
private fun Empty(model: WidgetModel) {
    val c = GlanceTheme.colors
    Box(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground)
            .cornerRadius(R.dimen.widget_radius).padding(12.dp).clickable(model.chooseAction),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            model.chooseLabel,
            style = TextStyle(color = c.onSurface, fontSize = nameStyleSize, fontWeight = FontWeight.Medium),
            maxLines = 2,
        )
    }
}

@androidx.compose.runtime.Composable
private fun Compact(model: WidgetModel, row: RowModel) {
    val p = palette(row, onTile = false)
    var modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(p.background)
        .cornerRadius(R.dimen.widget_radius).padding(horizontal = 12.dp, vertical = 6.dp)
    row.tapAction?.let { modifier = modifier.clickable(it) }
    DeviceContent(model, row, p, modifier)
}

@androidx.compose.runtime.Composable
private fun Regular(model: WidgetModel) {
    val c = GlanceTheme.colors
    Column(
        modifier = GlanceModifier.fillMaxSize().appWidgetBackground().background(c.widgetBackground)
            .cornerRadius(R.dimen.widget_radius).padding(6.dp),
    ) {
        val shown = model.rows.take(WidgetStore.MAX_SELECTED)
        shown.forEachIndexed { index, row ->
            if (index > 0) Spacer(GlanceModifier.height(4.dp))
            val p = palette(row, onTile = true)
            var modifier = GlanceModifier.fillMaxWidth().defaultWeight().background(p.background)
                .cornerRadius(R.dimen.widget_inner_radius).padding(horizontal = 10.dp, vertical = 4.dp)
            row.tapAction?.let { modifier = modifier.clickable(it) }
            DeviceContent(model, row, p, modifier)
        }
        if (shown.size == 1) Spacer(GlanceModifier.defaultWeight())
    }
}

@androidx.compose.runtime.Composable
private fun DeviceContent(model: WidgetModel, row: RowModel, p: Palette, modifier: GlanceModifier) {
    val c = GlanceTheme.colors
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Column(modifier = GlanceModifier.defaultWeight()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    provider = ImageProvider(osIcon(row.platform)),
                    contentDescription = null,
                    modifier = GlanceModifier.size(16.dp),
                    colorFilter = ColorFilter.tint(p.sub),
                )
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    row.name,
                    style = TextStyle(color = p.name, fontSize = nameStyleSize, fontWeight = FontWeight.Medium),
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val ring = row.state == DeviceState.Stale
                Image(
                    provider = ImageProvider(if (ring) R.drawable.ic_widget_dot_ring else R.drawable.ic_widget_dot),
                    contentDescription = null,
                    modifier = GlanceModifier.size(8.dp),
                    colorFilter = ColorFilter.tint(dotColor(row)),
                )
                Spacer(GlanceModifier.width(4.dp))
                Text(
                    row.statusLabel,
                    style = TextStyle(color = p.sub, fontSize = statusStyleSize),
                    maxLines = 1,
                )
            }
        }
        Spacer(GlanceModifier.width(8.dp))
        if (row.state == DeviceState.Removed) {
            var remove = GlanceModifier.size(36.dp).background(c.surfaceVariant).cornerRadius(18.dp)
            row.removeAction?.let { remove = remove.clickable(it) }
            Box(modifier = remove, contentAlignment = Alignment.Center) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_close),
                    contentDescription = model.removeLabel,
                    modifier = GlanceModifier.size(20.dp),
                    colorFilter = ColorFilter.tint(c.onSurfaceVariant),
                )
            }
        } else {
            val bg = if (row.dimmed) c.surfaceVariant else c.primary
            val fg = if (row.dimmed) c.onSurfaceVariant else c.onPrimary
            Box(
                modifier = GlanceModifier.size(36.dp).background(bg).cornerRadius(18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_connect),
                    contentDescription = model.connectLabel,
                    modifier = GlanceModifier.size(20.dp),
                    colorFilter = ColorFilter.tint(fg),
                )
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun dotColor(row: RowModel): ColorProvider {
    val c = GlanceTheme.colors
    return when {
        row.dimmed -> c.outline
        row.state == DeviceState.InSession -> c.primary
        row.state == DeviceState.Online -> onlineColor
        row.state == DeviceState.Removed -> c.error
        else -> c.outline
    }
}

internal fun osIcon(platform: String): Int =
    if (platform.equals("Windows", ignoreCase = true)) R.drawable.ic_widget_os_windows else R.drawable.ic_widget_os_generic

class RemoveDeviceAction : ActionCallback {
    companion object {
        val ID_KEY = ActionParameters.Key<String>("device_id")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[ID_KEY] ?: return
        val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
        WidgetStore.removeFromSelection(context, appWidgetId, id)
        PeersWidget().update(context, glanceId)
    }
}
