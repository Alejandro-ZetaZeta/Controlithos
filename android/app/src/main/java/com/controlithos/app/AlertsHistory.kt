package com.controlithos.app

import android.content.ClipData
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val eventTimeFormatter =
    DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm:ss", Locale.forLanguageTag("es-ES"))

private fun formatEventTime(ts: String): String = try {
    OffsetDateTime.parse(ts).atZoneSameInstant(ZoneId.systemDefault()).format(eventTimeFormatter)
} catch (_: Exception) {
    ts
}

private fun eventTypeLabel(type: String): String = when (type) {
    "security" -> "SEGURIDAD"
    "alert" -> "ALERTA"
    "resolved" -> "RESUELTA"
    "reboot" -> "REINICIO"
    "peak_summary" -> "PICO"
    else -> type.uppercase(Locale.forLanguageTag("es-ES")).ifBlank { "EVENTO" }
}

@Composable
private fun eventSeverityColor(severity: String): Color = when (severity) {
    "critical" -> MythCoral
    "warning" -> MythAmber
    "info" -> MythMuted
    else -> MythCyan
}

@Composable
internal fun CopyAlertChip(text: String, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1500)
            copied = false
        }
    }
    Text(
        if (copied) "Copiado" else "Copiar",
        style = MythSmall.copy(color = MythCyan, fontSize = 11.sp, fontWeight = FontWeight.Medium),
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable {
                scope.launch {
                    clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("aviso", text)))
                    copied = true
                }
            }
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
internal fun AlertTextBlock(
    title: String,
    message: String,
    titleStyle: TextStyle,
    messageStyle: TextStyle,
    modifier: Modifier = Modifier,
    messageMaxLines: Int = Int.MAX_VALUE,
) {
    Column(modifier = modifier) {
        SelectionContainer {
            Column {
                Text(title, style = titleStyle)
                if (message.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        message,
                        style = messageStyle,
                        maxLines = messageMaxLines,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            CopyAlertChip(listOf(title, message).filter { it.isNotBlank() }.joinToString("\n"))
        }
    }
}

@Composable
private fun HistoryFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MythCyan else MythPanelHi,
        modifier = Modifier.clickable { onClick() },
    ) {
        Text(
            label,
            style = MythDataSmall.copy(color = if (selected) MythOnAccent else MythMuted, fontSize = 11.sp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun AlertsHistoryDialog(
    client: ApiClient,
    onDismiss: () -> Unit,
) {
    var events by remember { mutableStateOf<List<AlertEvent>?>(null) }
    var activeCount by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }
    var filter by remember { mutableStateOf("all") }

    LaunchedEffect(reload) {
        loading = true
        error = null
        try {
            val data = withContext(Dispatchers.IO) {
                parseAlerts(client.getObject("/api/v1/alerts?limit=200"))
            }
            events = data.events
            activeCount = data.active.size
        } catch (e: Exception) {
            error = e.message ?: "no se pudo consultar el historial"
        } finally {
            loading = false
        }
    }

    val allEvents = events.orEmpty()
    val filtered = when (filter) {
        "security" -> allEvents.filter { it.type == "security" }
        "alerts" -> allEvents.filter { it.type == "alert" || it.type == "resolved" }
        else -> allEvents
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        MythBackdrop {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .padding(16.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Volver al servidor",
                            tint = MythCyan,
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Historial de avisos", style = MythTitle.copy(fontSize = 25.sp))
                        Text("Seguridad y alertas del servidor", style = MythSmall)
                    }
                    IconButton(onClick = { reload++ }) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Actualizar historial de avisos",
                            tint = MythCyan,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HistoryFilterChip("Todos", filter == "all") { filter = "all" }
                    HistoryFilterChip("Seguridad", filter == "security") { filter = "security" }
                    HistoryFilterChip("Alertas", filter == "alerts") { filter = "alerts" }
                }
                if (activeCount > 0) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "$activeCount alerta(s) activa(s) ahora mismo",
                        style = MythSmall.copy(color = MythCoral, fontSize = 11.sp),
                    )
                }
                Spacer(Modifier.height(10.dp))

                when {
                    error != null -> {
                        MythPanel(modifier = Modifier.fillMaxWidth(), accent = MythCoral) {
                            Text("No se pudo cargar el historial", style = MythBody.copy(color = MythCoral))
                            Spacer(Modifier.height(4.dp))
                            Text(error ?: "", style = MythSmall)
                            Spacer(Modifier.height(10.dp))
                            OutlinedButton(onClick = { reload++ }) {
                                Text("Reintentar", style = MythSmall.copy(color = MythCyan))
                            }
                        }
                    }
                    loading && events == null -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = MythCyan,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text("Consultando historial…", style = MythSmall)
                        }
                    }
                    filtered.isEmpty() -> {
                        MythPanel(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                if (allEvents.isEmpty()) "Aún no hay avisos registrados." else "No hay avisos para este filtro.",
                                style = MythSmall,
                            )
                        }
                    }
                    else -> {
                        LazyColumn(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentPadding = PaddingValues(bottom = 20.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            item {
                                Text(
                                    "${filtered.size} aviso(s) · más recientes primero" +
                                        (if (loading) " · actualizando…" else ""),
                                    style = MythSmall.copy(fontSize = 11.sp),
                                )
                            }
                            itemsIndexed(
                                items = filtered,
                                key = { index, ev -> "${ev.id}-$index" },
                            ) { _, ev ->
                                val col = eventSeverityColor(ev.severity)
                                MythPanel(
                                    modifier = Modifier.fillMaxWidth(),
                                    accent = col.copy(alpha = 0.55f),
                                    contentPadding = 14.dp,
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = col.copy(alpha = 0.16f),
                                        ) {
                                            Text(
                                                eventTypeLabel(ev.type),
                                                style = MythSmall.copy(
                                                    color = col,
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                ),
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        Text(
                                            formatEventTime(ev.ts),
                                            style = MythDataSmall.copy(color = MythMuted, fontSize = 10.sp),
                                        )
                                    }
                                    Spacer(Modifier.height(6.dp))
                                    AlertTextBlock(
                                        title = ev.title.ifBlank { eventTypeLabel(ev.type) },
                                        message = ev.message,
                                        titleStyle = MythBody.copy(color = col, fontWeight = FontWeight.SemiBold),
                                        messageStyle = MythSmall.copy(fontSize = 12.sp, color = MythSeafoam),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
