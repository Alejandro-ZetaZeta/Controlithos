package com.controlithos.app

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

object WidgetUpdater {
    private const val TAG = "ControlithosWidgets"
    const val ACTION_REFRESH = "com.controlithos.app.action.WIDGET_REFRESH"
    const val ACTION_REDRAW = "com.controlithos.app.action.WIDGET_REDRAW"
    const val KIND_WIDE = "wide"
    const val KIND_SQUARE = "square"

    private const val CONNECT_TIMEOUT_MS = 3500
    private const val READ_TIMEOUT_MS = 3500
    private const val FETCH_WAIT_MS = 6500L
    private const val RENDER_VERSION = 2

    fun providerClass(kind: String): Class<*> =
        if (kind == KIND_SQUARE) ServerSquareWidgetProvider::class.java else ServerWideWidgetProvider::class.java

    fun requestRefresh(context: Context) {
        sendToProviders(context, ACTION_REFRESH)
    }

    fun requestRedraw(context: Context) {
        sendToProviders(context, ACTION_REDRAW)
    }

    private fun sendToProviders(context: Context, action: String) {
        val app = context.applicationContext
        for (cls in listOf(ServerWideWidgetProvider::class.java, ServerSquareWidgetProvider::class.java)) {
            try {
                app.sendBroadcast(Intent(app, cls).setAction(action))
            } catch (e: Exception) {
                Log.w(TAG, "No se pudo enviar $action: ${e.message}")
            }
        }
    }

    fun refreshAsync(
        context: Context,
        kind: String,
        widgetIds: IntArray?,
        forceFull: Boolean,
        fetchNetwork: Boolean,
        pendingResult: BroadcastReceiver.PendingResult?,
    ) {
        val app = context.applicationContext
        Thread {
            try {
                refreshBlocking(app, listOf(kind to widgetIds), forceFull = forceFull, fetchNetwork = fetchNetwork)
            } catch (t: Throwable) {
                Log.w(TAG, "Error actualizando widgets: ${t.message}")
            } finally {
                try {
                    pendingResult?.finish()
                } catch (_: Exception) {
                }
            }
        }.apply {
            isDaemon = true
            name = "controlithos-widget-update"
            start()
        }
    }

    fun refreshAllBlocking(context: Context, forceFull: Boolean = false) {
        refreshBlocking(context.applicationContext, null, forceFull = forceFull, fetchNetwork = true)
    }

    private data class WidgetRef(val id: Int, val kind: String)

    private data class FetchOutcome(val raw: String?, val error: String?)

    private data class Binding(val id: Int, val kind: String, val profileId: String?)

    private fun refreshBlocking(
        context: Context,
        requests: List<Pair<String, IntArray?>>?,
        forceFull: Boolean,
        fetchNetwork: Boolean,
    ) {
        val manager = AppWidgetManager.getInstance(context)
        val refs = mutableListOf<WidgetRef>()
        if (requests == null) {
            manager.getAppWidgetIds(ComponentName(context, ServerWideWidgetProvider::class.java))
                .forEach { refs += WidgetRef(it, KIND_WIDE) }
            manager.getAppWidgetIds(ComponentName(context, ServerSquareWidgetProvider::class.java))
                .forEach { refs += WidgetRef(it, KIND_SQUARE) }
        } else {
            for ((kind, ids) in requests) {
                val actual = ids ?: manager.getAppWidgetIds(ComponentName(context, providerClass(kind)))
                actual.forEach { refs += WidgetRef(it, kind) }
            }
        }
        if (refs.isEmpty()) return

        val bindings = refs.map { ref ->
            Binding(ref.id, ref.kind, WidgetStore.profileId(context, ref.id))
        }
        val store = ProfileStore(context)
        val profiles = runCatching { store.loadAll() }.getOrDefault(emptyList())
        val byId = profiles.associateBy { it.id }
        val themeKey = runCatching { store.getSetting("theme", AppTheme.ABYSS.key) }
            .getOrDefault(AppTheme.ABYSS.key)
        val theme = WidgetTheme.fromKey(themeKey)

        if (fetchNetwork) {
            val toFetch = bindings
                .mapNotNull { it.profileId }
                .distinct()
                .mapNotNull { byId[it] }
                .filter { it.baseUrl.isNotBlank() && it.token.isNotBlank() }
            if (toFetch.isNotEmpty()) {
                val outcomes = fetchStatuses(toFetch)
                for (p in toFetch) {
                    val outcome = outcomes[p.id]
                    when {
                        outcome == null -> WidgetStore.saveError(context, p.id, "Tiempo de espera agotado")
                        outcome.error == null && outcome.raw != null -> WidgetStore.saveStatus(context, p.id, outcome.raw)
                        else -> WidgetStore.saveError(context, p.id, outcome.error ?: "sin conexión")
                    }
                }
            }
        }

        for (b in bindings) {
            try {
                updateOne(context, manager, b, byId[b.profileId], theme, forceFull)
            } catch (t: Throwable) {
                Log.w(TAG, "No se pudo actualizar widget ${b.id}: ${t.message}")
            }
        }
    }

    private fun updateOne(
        context: Context,
        manager: AppWidgetManager,
        binding: Binding,
        profile: ServerProfile?,
        theme: WidgetTheme,
        forceFull: Boolean,
    ) {
        if (profile == null) {
            val marker = "v$RENDER_VERSION|missing|${binding.kind}|${theme.key}"
            val full = forceFull || WidgetStore.marker(context, binding.id) != marker
            val views = WidgetRenderer.render(context, null, binding.kind, theme, null, full, binding.id)
            if (full) {
                manager.updateAppWidget(binding.id, views)
                WidgetStore.setMarker(context, binding.id, marker)
            } else {
                manager.partiallyUpdateAppWidget(binding.id, views)
            }
            return
        }
        val snap = WidgetStore.snapshot(context, profile.id)
        val marker = renderMarker(profile, binding.kind, theme, snap)
        val full = forceFull || WidgetStore.marker(context, binding.id) != marker
        val views = WidgetRenderer.render(context, profile, binding.kind, theme, snap, full, binding.id)
        if (full) {
            manager.updateAppWidget(binding.id, views)
            WidgetStore.setMarker(context, binding.id, marker)
        } else {
            manager.partiallyUpdateAppWidget(binding.id, views)
        }
    }

    private fun renderMarker(
        profile: ServerProfile,
        kind: String,
        theme: WidgetTheme,
        snap: WidgetSnapshot,
    ): String = buildString {
        append('v').append(RENDER_VERSION).append('|')
        append(profile.id).append('|')
        append(kind).append('|')
        append(theme.key).append('|')
        append(profile.gifPath.orEmpty()).append('|')
        append(profile.name).append('|')
        append(snap.online).append('|')
        append(snap.status != null)
    }

    private fun fetchStatuses(profiles: List<ServerProfile>): Map<String, FetchOutcome> {
        val results = ConcurrentHashMap<String, FetchOutcome>()
        val latch = CountDownLatch(profiles.size)
        for (p in profiles) {
            Thread {
                val outcome = try {
                    val raw = ApiClient(p.baseUrl, p.token).getObject(
                        "/api/v1/status",
                        readTimeoutMs = READ_TIMEOUT_MS,
                        connectTimeoutMs = CONNECT_TIMEOUT_MS,
                    )
                    // Se valida que la respuesta se pueda interpretar antes de cachearla.
                    parseStatus(raw)
                    FetchOutcome(raw.toString(), null)
                } catch (e: Exception) {
                    FetchOutcome(null, e.message ?: "sin conexión")
                }
                results[p.id] = outcome
                latch.countDown()
            }.apply {
                isDaemon = true
                name = "controlithos-widget-fetch"
                start()
            }
        }
        try {
            latch.await(FETCH_WAIT_MS, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
        }
        return results
    }

    fun renderInitialBlocking(context: Context, widgetId: Int, kind: String) {
        val app = context.applicationContext
        val profileId = WidgetStore.profileId(app, widgetId) ?: return
        val store = ProfileStore(app)
        val profile = store.loadAll().firstOrNull { it.id == profileId } ?: return
        val themeKey = store.getSetting("theme", AppTheme.ABYSS.key)
        val theme = WidgetTheme.fromKey(themeKey)
        val snap = WidgetStore.snapshot(app, profile.id)
        val views = WidgetRenderer.render(app, profile, kind, theme, snap, full = true, widgetId = widgetId)
        AppWidgetManager.getInstance(app).updateAppWidget(widgetId, views)
        WidgetStore.setMarker(app, widgetId, renderMarker(profile, kind, theme, snap))
    }

    fun resolveKind(context: Context, widgetId: Int): String {
        val stored = WidgetStore.kind(context, widgetId)
        if (stored == KIND_WIDE || stored == KIND_SQUARE) return stored
        val className = runCatching {
            AppWidgetManager.getInstance(context).getAppWidgetInfo(widgetId)?.provider?.className
        }.getOrNull().orEmpty()
        return if (className.endsWith("ServerSquareWidgetProvider")) KIND_SQUARE else KIND_WIDE
    }
}
