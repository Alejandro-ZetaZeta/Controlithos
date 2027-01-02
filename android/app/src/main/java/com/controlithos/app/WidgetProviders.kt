package com.controlithos.app

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

abstract class ControlithosWidgetProvider : AppWidgetProvider() {
    protected abstract val kind: String

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            WidgetUpdater.ACTION_REFRESH -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val ids = if (id != AppWidgetManager.INVALID_APPWIDGET_ID) intArrayOf(id) else null
                WidgetUpdater.refreshAsync(
                    context = context,
                    kind = kind,
                    widgetIds = ids,
                    forceFull = false,
                    fetchNetwork = true,
                    pendingResult = goAsync(),
                )
            }
            WidgetUpdater.ACTION_REDRAW -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val ids = if (id != AppWidgetManager.INVALID_APPWIDGET_ID) intArrayOf(id) else null
                WidgetUpdater.refreshAsync(
                    context = context,
                    kind = kind,
                    widgetIds = ids,
                    forceFull = false,
                    fetchNetwork = false,
                    pendingResult = goAsync(),
                )
            }
            AppWidgetManager.ACTION_APPWIDGET_UPDATE,
            AppWidgetManager.ACTION_APPWIDGET_RESTORED -> {
                val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS) ?: IntArray(0)
                if (ids.isNotEmpty()) {
                    WidgetUpdater.refreshAsync(
                        context = context,
                        kind = kind,
                        widgetIds = ids,
                        forceFull = true,
                        fetchNetwork = true,
                        pendingResult = goAsync(),
                    )
                } else {
                    super.onReceive(context, intent)
                }
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        for (id in appWidgetIds) WidgetStore.unbind(context, id)
        super.onDeleted(context, appWidgetIds)
    }
}

class ServerWideWidgetProvider : ControlithosWidgetProvider() {
    override val kind: String = WidgetUpdater.KIND_WIDE
}

class ServerSquareWidgetProvider : ControlithosWidgetProvider() {
    override val kind: String = WidgetUpdater.KIND_SQUARE
}
