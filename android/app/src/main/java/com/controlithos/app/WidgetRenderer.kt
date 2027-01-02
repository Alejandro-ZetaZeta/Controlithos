package com.controlithos.app

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.View
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object WidgetRenderer {
    private const val FRAME_PX_WIDE = 144
    private const val FRAME_PX_SQUARE = 104

    fun render(
        context: Context,
        profile: ServerProfile?,
        kind: String,
        theme: WidgetTheme,
        snapshot: WidgetSnapshot?,
        full: Boolean,
        widgetId: Int,
    ): RemoteViews {
        val wide = kind == WidgetUpdater.KIND_WIDE
        val layout = if (wide) R.layout.widget_wide else R.layout.widget_square
        val views = RemoteViews(context.packageName, layout)
        applyBase(views, kind, theme)
        if (wide) {
            views.setInt(R.id.widget_refresh, "setColorFilter", theme.accent)
        }
        if (profile == null) {
            renderMissing(context, views, kind, theme, widgetId, full)
        } else {
            renderProfile(
                context = context,
                views = views,
                profile = profile,
                kind = kind,
                theme = theme,
                snap = snapshot ?: WidgetSnapshot(null, false, true, null, 0L),
                full = full,
                widgetId = widgetId,
                wide = wide,
            )
        }
        return views
    }

    private fun applyBase(views: RemoteViews, kind: String, theme: WidgetTheme) {
        views.setInt(R.id.widget_root, "setBackgroundResource", theme.bgRes)
        views.setTextColor(R.id.widget_name, theme.text)
        views.setTextColor(R.id.widget_status, theme.muted)
        views.setTextColor(R.id.widget_cpu_label, theme.muted)
        views.setTextColor(R.id.widget_ram_label, theme.muted)
        views.setTextColor(R.id.widget_cpu_value, theme.text)
        views.setTextColor(R.id.widget_ram_value, theme.text)
        views.setInt(R.id.widget_cpu_tile, "setBackgroundResource", theme.tileRes)
        views.setInt(R.id.widget_ram_tile, "setBackgroundResource", theme.tileRes)
        if (kind == WidgetUpdater.KIND_WIDE) {
            views.setTextColor(R.id.widget_cpu_sub, theme.muted)
            views.setTextColor(R.id.widget_ram_sub, theme.muted)
            for (id in intArrayOf(
                R.id.widget_disk_label,
                R.id.widget_net_label,
                R.id.widget_temp_label,
                R.id.widget_load_label,
                R.id.widget_disk_sub,
                R.id.widget_net_sub,
                R.id.widget_temp_sub,
                R.id.widget_load_sub,
            )) {
                views.setTextColor(id, theme.muted)
            }
            for (id in intArrayOf(
                R.id.widget_disk_value,
                R.id.widget_net_value,
                R.id.widget_temp_value,
                R.id.widget_load_value,
            )) {
                views.setTextColor(id, theme.text)
            }
            for (id in intArrayOf(
                R.id.widget_disk_tile,
                R.id.widget_net_tile,
                R.id.widget_temp_tile,
                R.id.widget_load_tile,
            )) {
                views.setInt(id, "setBackgroundResource", theme.tileRes)
            }
        }
    }

    private fun renderProfile(
        context: Context,
        views: RemoteViews,
        profile: ServerProfile,
        kind: String,
        theme: WidgetTheme,
        snap: WidgetSnapshot,
        full: Boolean,
        widgetId: Int,
        wide: Boolean,
    ) {
        val latest = snap.status?.latest
        val online = snap.online
        val time = if (snap.updatedAt > 0) {
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(snap.updatedAt))
        } else {
            null
        }
        val statusText = when {
            online -> if (wide && time != null) "● En vivo · $time" else "● En vivo"
            snap.loading -> "● Cargando…"
            else -> if (wide && time != null) "● Sin conexión · $time" else "● Sin conexión"
        }
        val statusColor = when {
            online -> theme.accent
            snap.loading -> theme.muted
            else -> theme.coral
        }
        views.setTextViewText(R.id.widget_name, profile.name)
        views.setTextViewText(R.id.widget_status, statusText)
        views.setTextColor(R.id.widget_status, statusColor)

        val openIntent = Intent(context, MainActivity::class.java).apply {
            putExtra(MainActivity.EXTRA_PROFILE_ID, profile.id)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPi = PendingIntent.getActivity(
            context,
            widgetId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, openPi)

        if (wide) {
            val refreshIntent = Intent(context, ServerWideWidgetProvider::class.java).apply {
                action = WidgetUpdater.ACTION_REFRESH
                data = Uri.parse("controlithos://widget/$widgetId")
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                widgetId + 1,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            views.setOnClickPendingIntent(R.id.widget_refresh, refreshPi)
            views.setViewVisibility(R.id.widget_refresh, View.VISIBLE)
        }

        val valueColor = if (online) theme.text else theme.muted
        val accentColor = if (online) theme.accent else theme.muted

        views.setTextViewText(R.id.widget_cpu_value, fmt(latest?.cpuPct, 1, "%"))
        views.setTextColor(R.id.widget_cpu_value, accentColor)
        views.setTextViewText(R.id.widget_ram_value, fmt(latest?.memUsedPct, 1, "%"))
        views.setTextColor(R.id.widget_ram_value, valueColor)

        if (wide) {
            views.setTextViewText(R.id.widget_cpu_sub, "iowait ${fmt(latest?.iowaitPct, 2, "%")}")
            val ramSub = if (latest?.memUsedMb != null && latest.memTotalMb != null) {
                "${fmt(latest.memUsedMb / 1024.0, 1)}/${fmt(latest.memTotalMb / 1024.0, 1)} GB"
            } else {
                "n/d"
            }
            views.setTextViewText(R.id.widget_ram_sub, ramSub)

            views.setTextViewText(R.id.widget_disk_value, fmt(latest?.diskUsedPct, 1, "%"))
            views.setTextColor(R.id.widget_disk_value, valueColor)
            val diskSub = when {
                latest?.diskFreeGb != null -> "${fmt(latest.diskFreeGb, 1)} GB libres"
                latest?.diskUsedGb != null -> "${fmt(latest.diskUsedGb, 1)} GB usados"
                else -> "n/d"
            }
            views.setTextViewText(R.id.widget_disk_sub, diskSub)

            val rx = latest?.netRxMbps
            val tx = latest?.netTxMbps
            views.setTextViewText(R.id.widget_net_value, if (rx == null) "n/d" else "↓ ${fmt(rx, 2)}")
            views.setTextColor(R.id.widget_net_value, if (rx == null) theme.muted else accentColor)
            views.setTextViewText(R.id.widget_net_sub, if (tx == null) "sin datos" else "↑ ${fmt(tx, 2)} MB/s")

            val temp = latest?.maxTempC
            val tempColor = when {
                temp == null -> theme.muted
                !online -> theme.muted
                temp >= 85.0 -> theme.coral
                temp >= 75.0 -> theme.amber
                else -> theme.text
            }
            views.setTextViewText(R.id.widget_temp_value, temp?.let { fmt(it, 1, " °C") } ?: "n/d")
            views.setTextColor(R.id.widget_temp_value, tempColor)
            val fan = latest?.maxFanRpm
            views.setTextViewText(
                R.id.widget_temp_sub,
                if (fan != null) "vent. ${fmt(fan, 0, " rpm")}" else "máx. sensores",
            )

            views.setTextViewText(R.id.widget_load_value, fmt(latest?.load1, 2))
            views.setTextColor(R.id.widget_load_value, valueColor)
            views.setTextViewText(R.id.widget_load_sub, "swap ${fmt(latest?.swapPct, 0, "%")}")
        }

        if (full) {
            val sizePx = if (wide) FRAME_PX_WIDE else FRAME_PX_SQUARE
            val frameSet = WidgetFrames.frames(
                gifPath = profile.gifPath,
                name = profile.name,
                sizePx = sizePx,
                panelColor = theme.panel,
                accentColor = theme.accent,
            )
            views.setInt(R.id.widget_avatar, "setFlipInterval", frameSet.intervalMs)
            val ringRes = if (online) R.drawable.widget_ring_on else R.drawable.widget_ring_off
            for (bmp in frameSet.frames) {
                val frame = RemoteViews(context.packageName, R.layout.widget_avatar_frame)
                frame.setInt(R.id.widget_avatar_frame, "setBackgroundResource", ringRes)
                frame.setBoolean(R.id.widget_avatar_frame, "setClipToOutline", true)
                frame.setImageViewBitmap(R.id.widget_avatar_image, bmp)
                views.addView(R.id.widget_avatar, frame)
            }
        }
    }

    private fun renderMissing(
        context: Context,
        views: RemoteViews,
        kind: String,
        theme: WidgetTheme,
        widgetId: Int,
        full: Boolean,
    ) {
        val wide = kind == WidgetUpdater.KIND_WIDE
        views.setTextViewText(R.id.widget_name, "Configura el widget")
        views.setTextViewText(R.id.widget_status, "Toca para elegir un servidor")
        views.setTextColor(R.id.widget_status, theme.accent)
        views.setTextViewText(R.id.widget_cpu_value, "—")
        views.setTextColor(R.id.widget_cpu_value, theme.muted)
        views.setTextViewText(R.id.widget_ram_value, "—")
        views.setTextColor(R.id.widget_ram_value, theme.muted)
        if (wide) {
            views.setViewVisibility(R.id.widget_refresh, View.GONE)
            views.setTextViewText(R.id.widget_cpu_sub, "—")
            views.setTextViewText(R.id.widget_ram_sub, "—")
            views.setTextViewText(R.id.widget_disk_value, "—")
            views.setTextColor(R.id.widget_disk_value, theme.muted)
            views.setTextViewText(R.id.widget_disk_sub, "—")
            views.setTextViewText(R.id.widget_net_value, "—")
            views.setTextColor(R.id.widget_net_value, theme.muted)
            views.setTextViewText(R.id.widget_net_sub, "—")
            views.setTextViewText(R.id.widget_temp_value, "—")
            views.setTextColor(R.id.widget_temp_value, theme.muted)
            views.setTextViewText(R.id.widget_temp_sub, "—")
            views.setTextViewText(R.id.widget_load_value, "—")
            views.setTextColor(R.id.widget_load_value, theme.muted)
            views.setTextViewText(R.id.widget_load_sub, "—")
        }
        val configClass = if (wide) WideWidgetConfigActivity::class.java else SquareWidgetConfigActivity::class.java
        val configIntent = Intent(context, configClass).apply {
            putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val configPi = PendingIntent.getActivity(
            context,
            widgetId + 2,
            configIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        views.setOnClickPendingIntent(R.id.widget_root, configPi)
        if (full) {
            val sizePx = if (wide) FRAME_PX_WIDE else FRAME_PX_SQUARE
            val frameSet = WidgetFrames.frames(
                gifPath = null,
                name = "?",
                sizePx = sizePx,
                panelColor = theme.panel,
                accentColor = theme.accent,
            )
            views.setInt(R.id.widget_avatar, "setFlipInterval", frameSet.intervalMs)
            for (bmp in frameSet.frames) {
                val frame = RemoteViews(context.packageName, R.layout.widget_avatar_frame)
                frame.setInt(R.id.widget_avatar_frame, "setBackgroundResource", R.drawable.widget_ring_off)
                frame.setBoolean(R.id.widget_avatar_frame, "setClipToOutline", true)
                frame.setImageViewBitmap(R.id.widget_avatar_image, bmp)
                views.addView(R.id.widget_avatar, frame)
            }
        }
    }
}
