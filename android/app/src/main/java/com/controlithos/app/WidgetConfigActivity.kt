package com.controlithos.app

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

open class WidgetConfigActivity : ComponentActivity() {
    protected open val forcedKind: String? = null
    private var appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        appWidgetId = intent?.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val kind = forcedKind ?: WidgetUpdater.resolveKind(this, appWidgetId)

        setContent {
            val context = LocalContext.current.applicationContext
            val store = remember { ProfileStore(context) }
            val themeKey = remember { store.getSetting("theme", AppTheme.ABYSS.key) }
            val selectedId = remember { WidgetStore.profileId(context, appWidgetId) }
            var profiles by remember { mutableStateOf<List<ServerProfile>?>(null) }
            var busyId by remember { mutableStateOf<String?>(null) }
            var error by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(Unit) {
                profiles = withContext(Dispatchers.IO) {
                    runCatching { store.loadAll() }.getOrDefault(emptyList())
                }
            }

            MythosTheme(themeKey) {
                MythSystemBars()
                MythBackdrop {
                    WidgetConfigScreen(
                        profiles = profiles,
                        kind = kind,
                        selectedProfileId = selectedId,
                        busyProfileId = busyId,
                        error = error,
                        onPick = { profile ->
                            if (busyId == null) {
                                busyId = profile.id
                                error = null
                                lifecycleScope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        runCatching {
                                            WidgetStore.bind(context, appWidgetId, profile.id, kind)
                                            WidgetUpdater.renderInitialBlocking(context, appWidgetId, kind)
                                        }.isSuccess
                                    }
                                    if (ok) {
                                        WidgetUpdater.refreshAsync(
                                            context = context,
                                            kind = kind,
                                            widgetIds = intArrayOf(appWidgetId),
                                            forceFull = false,
                                            fetchNetwork = true,
                                            pendingResult = null,
                                        )
                                        setResult(
                                            Activity.RESULT_OK,
                                            Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                                        )
                                        finish()
                                    } else {
                                        busyId = null
                                        error = "No se pudo actualizar el widget. Inténtalo de nuevo."
                                    }
                                }
                            }
                        },
                        onOpenApp = {
                            startActivity(Intent(this@WidgetConfigActivity, MainActivity::class.java))
                            finish()
                        },
                        onCancel = { finish() },
                    )
                }
            }
        }
    }
}

class WideWidgetConfigActivity : WidgetConfigActivity() {
    override val forcedKind: String = WidgetUpdater.KIND_WIDE
}

class SquareWidgetConfigActivity : WidgetConfigActivity() {
    override val forcedKind: String = WidgetUpdater.KIND_SQUARE
}

@Composable
private fun WidgetConfigScreen(
    profiles: List<ServerProfile>?,
    kind: String,
    selectedProfileId: String?,
    busyProfileId: String?,
    error: String?,
    onPick: (ServerProfile) -> Unit,
    onOpenApp: () -> Unit,
    onCancel: () -> Unit,
) {
    val wide = kind == WidgetUpdater.KIND_WIDE
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onCancel) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Cancelar",
                        tint = MythCyan,
                    )
                }
                Spacer(Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(if (wide) "Widget ancho" else "Widget cuadrado", style = MythTitle)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (wide) {
                            "Ocupa todo el ancho: GIF, CPU, RAM, disco, red, temperatura y carga."
                        } else {
                            "GIF del servidor con CPU y RAM."
                        },
                        style = MythSmall,
                    )
                }
            }
        }
        if (error != null) {
            item {
                Text(error, style = MythSmall.copy(color = MythCoral))
            }
        }
        when {
            profiles == null -> {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            color = MythCyan,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("Cargando servidores…", style = MythSmall)
                    }
                }
            }
            profiles.isEmpty() -> {
                item {
                    MythPanel(modifier = Modifier.fillMaxWidth()) {
                        Text("Aún no hay servidores", style = MythSection)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Añade un servidor en Controlithos y vuelve a añadir el widget.",
                            style = MythSmall,
                        )
                        Spacer(Modifier.height(14.dp))
                        MythPrimaryButton(
                            onClick = onOpenApp,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                "Abrir Controlithos",
                                style = MythBody.copy(
                                    color = MythOnAccent,
                                    fontWeight = FontWeight.SemiBold,
                                ),
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = onCancel,
                            modifier = Modifier.fillMaxWidth(),
                            border = BorderStroke(1.dp, MythLine),
                        ) {
                            Text("Cancelar", style = MythSmall.copy(color = MythCyan))
                        }
                    }
                }
            }
            else -> {
                item {
                    Text(
                        "Elige el servidor que quieres ver en este widget. " +
                            "Cada widget muestra el GIF del servidor asignado.",
                        style = MythSmall,
                    )
                }
                items(profiles, key = { it.id }) { p ->
                    val selected = p.id == selectedProfileId
                    val busy = busyProfileId == p.id
                    MythPanel(
                        modifier = Modifier.fillMaxWidth(),
                        accent = if (selected) MythCyan.copy(alpha = 0.8f) else null,
                        contentPadding = 14.dp,
                        onClick = if (busyProfileId == null) ({ onPick(p) }) else null,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GifAvatar(
                                path = p.gifPath,
                                name = p.name,
                                size = 64.dp,
                                ringColor = if (selected) MythCyan else null,
                            )
                            Spacer(Modifier.width(14.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    p.name,
                                    style = MythSection,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    p.baseUrl.removePrefix("https://"),
                                    style = MythSmall.copy(fontSize = 11.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (selected) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        "Asignado a este widget",
                                        style = MythSmall.copy(color = MythCyan, fontSize = 11.sp),
                                    )
                                }
                            }
                            if (busy) {
                                CircularProgressIndicator(
                                    color = MythCyan,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
