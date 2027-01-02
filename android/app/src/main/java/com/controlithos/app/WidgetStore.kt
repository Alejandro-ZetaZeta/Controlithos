package com.controlithos.app

import android.content.Context
import org.json.JSONObject

data class WidgetTheme(
    val key: String,
    val bgRes: Int,
    val tileRes: Int,
    val avatarBgRes: Int,
    val text: Int,
    val muted: Int,
    val accent: Int,
    val amber: Int,
    val coral: Int,
    val panel: Int,
) {
    companion object {
        private val ABYSS = WidgetTheme(
            key = AppTheme.ABYSS.key,
            bgRes = R.drawable.widget_bg_abyss,
            tileRes = R.drawable.widget_tile_abyss,
            avatarBgRes = R.drawable.widget_avatar_bg_abyss,
            text = 0xFFCFE9E2.toInt(),
            muted = 0xFF83A9A2.toInt(),
            accent = 0xFF58D6C9.toInt(),
            amber = 0xFFF4B860.toInt(),
            coral = 0xFFF27D72.toInt(),
            panel = 0xFF123A40.toInt(),
        )
        private val GLASS = WidgetTheme(
            key = AppTheme.GLASS.key,
            bgRes = R.drawable.widget_bg_glass,
            tileRes = R.drawable.widget_tile_glass,
            avatarBgRes = R.drawable.widget_avatar_bg_glass,
            text = 0xFFF5F8FF.toInt(),
            muted = 0xFFB9C8E8.toInt(),
            accent = 0xFF64D2FF.toInt(),
            amber = 0xFFFFD166.toInt(),
            coral = 0xFFFF6B7A.toInt(),
            panel = 0xFF1C2B57.toInt(),
        )
        private val AERO = WidgetTheme(
            key = AppTheme.AERO.key,
            bgRes = R.drawable.widget_bg_aero,
            tileRes = R.drawable.widget_tile_aero,
            avatarBgRes = R.drawable.widget_avatar_bg_aero,
            text = 0xFF052F4D.toInt(),
            muted = 0xFF1C5B79.toInt(),
            accent = 0xFF0077CC.toInt(),
            amber = 0xFFFF9900.toInt(),
            coral = 0xFFFF5A4F.toInt(),
            panel = 0xFFDDF5FF.toInt(),
        )

        fun fromKey(key: String): WidgetTheme = when (key) {
            AppTheme.GLASS.key -> GLASS
            AppTheme.AERO.key -> AERO
            else -> ABYSS
        }
    }
}

data class WidgetSnapshot(
    val status: StatusData?,
    val online: Boolean,
    val loading: Boolean,
    val error: String?,
    val updatedAt: Long,
)

object WidgetStore {
    private const val PREFS = "controlithos_widgets"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun bind(context: Context, widgetId: Int, profileId: String, kind: String) {
        prefs(context).edit()
            .putString("profile_$widgetId", profileId)
            .putString("kind_$widgetId", kind)
            .remove("marker_$widgetId")
            .apply()
    }

    fun unbind(context: Context, widgetId: Int) {
        prefs(context).edit()
            .remove("profile_$widgetId")
            .remove("kind_$widgetId")
            .remove("marker_$widgetId")
            .apply()
    }

    fun profileId(context: Context, widgetId: Int): String? =
        prefs(context).getString("profile_$widgetId", null)

    fun kind(context: Context, widgetId: Int): String? =
        prefs(context).getString("kind_$widgetId", null)

    fun marker(context: Context, widgetId: Int): String? =
        prefs(context).getString("marker_$widgetId", null)

    fun setMarker(context: Context, widgetId: Int, marker: String) {
        prefs(context).edit().putString("marker_$widgetId", marker).apply()
    }

    fun saveStatus(context: Context, profileId: String, raw: String) {
        val p = prefs(context)
        val editor = p.edit()
        if (p.getString("cache_$profileId", null) != raw) {
            editor.putString("cache_$profileId", raw)
        }
        editor.putLong("success_$profileId", System.currentTimeMillis())
        editor.remove("error_$profileId")
        editor.apply()
    }

    fun saveError(context: Context, profileId: String, message: String) {
        prefs(context).edit()
            .putString("error_$profileId", message.ifBlank { "sin conexión" })
            .apply()
    }

    fun snapshot(context: Context, profileId: String): WidgetSnapshot {
        val p = prefs(context)
        val raw = p.getString("cache_$profileId", null)
        val status = if (raw.isNullOrBlank()) {
            null
        } else {
            runCatching { parseStatus(JSONObject(raw)) }.getOrNull()
        }
        val error = p.getString("error_$profileId", null)
        val updatedAt = p.getLong("success_$profileId", 0L)
        val loading = error == null && status == null
        val online = error == null && status != null
        return WidgetSnapshot(
            status = status,
            online = online,
            loading = loading,
            error = error,
            updatedAt = updatedAt,
        )
    }
}
