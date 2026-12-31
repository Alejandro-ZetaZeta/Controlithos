package com.controlithos.app

import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun DashboardScreen(profile: ServerProfile, onBack: () -> Unit) {
    val client = remember(profile.baseUrl, profile.token) { ApiClient(profile.baseUrl, profile.token) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    var live by remember { mutableStateOf<LiveMetrics?>(null) }
    var connection by remember { mutableStateOf("Conectando…") }
    var connected by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<StatusData?>(null) }
    var peaks by remember { mutableStateOf<PeaksData?>(null) }
    var alerts by remember { mutableStateOf<AlertsData?>(null) }
    var appError by remember { mutableStateOf<String?>(null) }
    var historyRange by remember { mutableStateOf("24h") }
    var history by remember { mutableStateOf<HistoryData?>(null) }
    var historyError by remember { mutableStateOf<String?>(null) }
    var historyLoading by remember { mutableStateOf(false) }
    var historyReload by remember { mutableStateOf(0) }
    var expandedMetric by remember { mutableStateOf<String?>(null) }
    var showAlertsHistory by remember { mutableStateOf(false) }

    DisposableEffect(profile.id) {
        val active = AtomicBoolean(true)
        val thread = Thread {
            client.streamLive(
                isActive = { active.get() },
                onSample = { obj ->
                    val parsed = try {
                        parseLive(obj)
                    } catch (_: Exception) {
                        null
                    }
                    if (parsed != null) {
                        mainHandler.post {
                            live = parsed
                            connected = true
                            connection = "En vivo"
                            appError = null
                        }
                    }
                },
                onConnected = {
                    mainHandler.post {
                        connected = true
                        connection = "En vivo"
                    }
                },
                onError = { msg ->
                    mainHandler.post {
                        connected = false
                        connection = msg
                    }
                },
            )
        }.apply {
            isDaemon = true
            start()
        }
        onDispose {
            active.set(false)
            thread.interrupt()
        }
    }

    LaunchedEffect(profile.id) {
        while (isActive) {
            try {
                val st = withContext(Dispatchers.IO) { parseStatus(client.getObject("/api/v1/status")) }
                status = st
                if (live == null) {
                    st.latest?.let { live = it }
                    if (st.latest != null) {
                        connected = true
                        connection = "Última muestra"
                    }
                }
                appError = null
            } catch (e: Exception) {
                if (status == null && live == null) {
                    appError = e.message ?: "No se pudo consultar el servidor"
                }
            }
            try {
                peaks = withContext(Dispatchers.IO) { parsePeaks(client.getObject("/api/v1/peaks")) }
            } catch (_: Exception) {
            }
            try {
                alerts = withContext(Dispatchers.IO) { parseAlerts(client.getObject("/api/v1/alerts?limit=20")) }
            } catch (_: Exception) {
            }
            delay(30_000)
        }
    }

    LaunchedEffect(profile.id, historyRange, historyReload) {
        historyLoading = true
        historyError = null
        try {
            val h = withContext(Dispatchers.IO) {
                parseHistory(client.getObject("/api/v1/history?range=$historyRange", readTimeoutMs = 30000))
            }
            history = h
        } catch (e: Exception) {
            historyError = e.message ?: "no se pudo consultar el historial"
        } finally {
            historyLoading = false
        }
    }

    val monitor = status?.monitor
    Box(modifier = Modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = MythCyan)
                }
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier.padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .background(
                                if (connected) MythCyan else MythCoral,
                                RoundedCornerShape(5.dp),
                            ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (connected) "En vivo" else "Sin conexión",
                        style = MythSmall.copy(color = if (connected) MythCyan else MythCoral),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
            ) {
                GifAvatar(
                    path = profile.gifPath,
                    name = profile.name,
                    size = 112.dp,
                    ringColor = if (!connected) MythCoral else null,
                    ringWidth = 2.5.dp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                profile.name,
                style = MythTitle.copy(fontSize = 24.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(4.dp))
            val modelText = status?.info?.model?.takeIf { it.isNotBlank() }
            val osText = status?.info?.os?.takeIf { it.isNotBlank() }
            if (modelText != null) {
                Text(
                    modelText,
                    style = MythBody.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.Medium),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (osText != null) {
                Text(
                    osText,
                    style = MythSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (modelText == null && osText == null) {
                Text(
                    profile.baseUrl.removePrefix("https://"),
                    style = MythSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (live?.mode == "peak") {
                Spacer(Modifier.height(4.dp))
                Text(
                    "Ventana pico",
                    style = MythSmall.copy(color = MythAmber),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (appError != null) {
            item {
                MythPanel(modifier = Modifier.fillMaxWidth(), accent = MythCoral) {
                    Text("No se pudo consultar el servidor", style = MythBody.copy(color = MythCoral))
                    Spacer(Modifier.height(4.dp))
                    Text(appError ?: "", style = MythSmall)
                }
            }
        }
        if (monitor?.stale == true) {
            item {
                MythPanel(modifier = Modifier.fillMaxWidth(), accent = MythCoral) {
                    Text("Monitor sin datos", style = MythBody.copy(color = MythCoral))
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "El colector no envía muestras desde hace ${monitor.ageSeconds / 60} min " +
                            "(umbral ${monitor.staleMinutes} min). El servidor responde en vivo, pero el historial y las alertas no se actualizan.",
                        style = MythSmall,
                    )
                }
            }
        }

        item { LiveHero(live, connected, connection) }
        item { ResourceGrid(live, status) }
        if (!live?.tempsC.isNullOrEmpty() || !live?.fansRpm.isNullOrEmpty()) {
            item { SensorsPanel(live) }
        }
        item { TopProcessesPanel(status?.latest) }
        item { PeaksPanel(peaks, status?.info) }
        item { AlertsPanel(alerts, status, onShowHistory = { showAlertsHistory = true }) }
        item {
            HistoryPanel(
                range = historyRange,
                onRange = { r ->
                    if (r != historyRange) {
                        historyRange = r
                        history = null
                        historyError = null
                        historyLoading = true
                    }
                },
                history = history,
                loading = historyLoading,
                error = historyError,
                onRetry = { historyReload++ },
                onExpand = { expandedMetric = it },
            )
        }
        item {
            Text(
                "En vivo cada 2 s solo con la app abierta · historial ${status?.info?.retentionDays ?: 35} días · alertas evaluadas en el servidor",
                style = MythSmall.copy(fontSize = 11.sp),
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
            )
        }
    }
    expandedMetric?.let { metric ->
        ExpandedChartDialog(
            metric = metric,
            history = history,
            range = historyRange,
            onRange = { r ->
                if (r != historyRange) {
                    historyRange = r
                    history = null
                    historyError = null
                    historyLoading = true
                }
            },
            loading = historyLoading,
            error = historyError,
            onRetry = { historyReload++ },
            onDismiss = { expandedMetric = null },
        )
    }
    if (showAlertsHistory) {
        AlertsHistoryDialog(
            client = client,
            onDismiss = { showAlertsHistory = false },
        )
    }
    }
}

@Composable
private fun LiveHero(live: LiveMetrics?, connected: Boolean, connection: String) {
    val temp = live?.maxTempC
    val tempColor = when {
        temp == null -> MythMuted
        temp >= 85.0 -> MythCoral
        temp >= 75.0 -> MythAmber
        else -> MythSeafoam
    }
    MythPanel(
        modifier = Modifier.fillMaxWidth(),
        accent = if (live?.mode == "peak") MythAmber.copy(alpha = 0.7f) else MythLine,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RingGauge(
                progress = ((live?.cpuPct ?: 0.0) / 100.0).toFloat(),
                color = if (connected) MythCyan else MythMuted,
                size = 126.dp,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(fmt(live?.cpuPct), style = MythData.copy(fontSize = 27.sp))
                    Text("CPU", style = MythSmall)
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Temperatura máx.", style = MythSmall)
                Text(
                    temp?.let { fmt(it, 1, " °C") } ?: "n/d",
                    style = MythData.copy(fontSize = 30.sp, color = tempColor),
                )
                Spacer(Modifier.height(6.dp))
                Text("Ventilador ${fmt(live?.maxFanRpm, 0, " rpm")}", style = MythDataSmall)
                Spacer(Modifier.height(2.dp))
                Text(
                    "RAPL ${fmt(live?.raplW, 2, " W")} · iowait ${fmt(live?.iowaitPct, 2)}%",
                    style = MythDataSmall.copy(color = MythMuted, fontSize = 12.sp),
                )
                if (!connected) {
                    Spacer(Modifier.height(4.dp))
                    Text(connection, style = MythSmall.copy(color = MythCoral), maxLines = 2)
                }
            }
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    sub: String,
    modifier: Modifier = Modifier,
    accent: Color = MythLine,
) {
    MythPanel(modifier = modifier, accent = accent) {
        Text(title, style = MythSmall)
        Spacer(Modifier.height(5.dp))
        Text(value, style = MythData.copy(fontSize = 20.sp), maxLines = 1)
        Spacer(Modifier.height(3.dp))
        Text(sub, style = MythSmall.copy(fontSize = 11.sp), maxLines = 2)
    }
}

private fun formatUptime(seconds: Double?): String {
    val s = seconds?.toLong() ?: return "n/d"
    val d = s / 86400
    val h = (s % 86400) / 3600
    val m = (s % 3600) / 60
    return if (d > 0) "${d}d ${h}h ${m}m" else "${h}h ${m}m"
}

@Composable
private fun ResourceGrid(live: LiveMetrics?, status: StatusData?) {
    val latest = status?.latest
    val serviceMem = live?.serviceMemMb ?: latest?.serviceMemMb
    val serviceCpu = live?.serviceCpuPct ?: latest?.serviceCpuPct
    val oomKills = latest?.serviceOomKills ?: live?.serviceOomKills
    val predict = latest?.apiPredict ?: live?.apiPredict ?: 0
    val health = latest?.apiHealth ?: live?.apiHealth ?: 0
    val api4xx = latest?.api4xx ?: live?.api4xx ?: 0
    val api5xx = latest?.api5xx ?: live?.api5xx ?: 0
    val systemdFailed = latest?.systemdFailed ?: live?.systemdFailed
    val systemdValue = when {
        systemdFailed == null -> "n/d"
        systemdFailed.isEmpty() -> "OK"
        else -> "${systemdFailed.size} fallida(s)"
    }
    val systemdSub = when {
        systemdFailed == null -> "systemd --failed"
        systemdFailed.isEmpty() -> "sin unidades fallidas"
        else -> systemdFailed.take(2).joinToString(", ")
    }
    val powerText = when (live?.acOnline) {
        true -> "AC conectado"
        false -> "Con batería"
        null -> "Sin datos de AC"
    }
    val cells = listOf(
        Triple(
            "RAM",
            "${fmt(live?.memUsedMb?.div(1024), 2)} GB",
            "${fmt(live?.memUsedPct, 1, "%")} de ${fmt(live?.memTotalMb?.div(1024), 2)} GB · swap ${fmt(live?.swapPct, 0, "%")}",
        ),
        Triple(
            "Disco raíz",
            "${fmt(live?.diskFreeGb, 2)} GB libres",
            "${fmt(live?.diskUsedPct, 1, "%")} usado · ${fmt(live?.diskUsedGb, 2)} GB",
        ),
        Triple(
            "Escritura disco",
            "${fmt(live?.diskWriteMbps, 2)} MB/s",
            "utilización ${fmt(live?.diskUtilPct, 2, "%")}",
        ),
        Triple(
            "Lectura disco",
            "${fmt(live?.diskReadMbps, 2)} MB/s",
            "carga ${fmt(live?.load1, 2)}",
        ),
        Triple(
            "Red",
            "↓ ${fmt(live?.netRxMbps, 2)} · ↑ ${fmt(live?.netTxMbps, 2)} MB/s",
            "errores RX ${fmt(live?.netRxErrors, 0)} · TX ${fmt(live?.netTxErrors, 0)}",
        ),
        Triple(
            "Uptime",
            formatUptime(live?.uptimeS),
            "desde el último arranque",
        ),
        Triple(
            "Systemd",
            systemdValue,
            systemdSub,
        ),
        Triple(
            "Contenedor",
            serviceMem?.let { "${fmt(it / 1024.0, 2)} GB" } ?: "n/d",
            "cgroup · CPU ${fmt(serviceCpu, 1, "%")}" + if ((oomKills ?: 0) > 0) " · OOM $oomKills" else "",
        ),
        Triple(
            "API del servicio",
            "$predict predict",
            "4xx $api4xx · 5xx $api5xx · health $health",
        ),
        Triple(
            "Batería / AC",
            "${live?.battCapacity?.let { "$it%" } ?: "n/d"}",
            "$powerText · ${live?.battStatus ?: "n/d"}",
        ),
        Triple(
            "RAPL CPU",
            "${fmt(live?.raplW, 2)} W",
            "potencia del paquete en vivo",
        ),
    )
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (i in cells.indices step 2) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                MetricTile(cells[i].first, cells[i].second, cells[i].third, Modifier.weight(1f))
                if (i + 1 < cells.size) {
                    MetricTile(cells[i + 1].first, cells[i + 1].second, cells[i + 1].third, Modifier.weight(1f))
                } else {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun SensorsPanel(live: LiveMetrics?) {
    if (live == null) return
    val temps = live.tempsC.entries.sortedByDescending { it.value }
    MythPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Sensores", style = MythSection)
        Spacer(Modifier.height(8.dp))
        temps.forEach { (key, value) ->
            val chip = key.substringBefore(':')
            val label = key.substringAfter(':', key)
            val color = when {
                value >= 85.0 -> MythCoral
                value >= 75.0 -> MythAmber
                else -> MythCyan
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(label, style = MythBody)
                    Text(chip, style = MythSmall.copy(fontSize = 10.sp))
                }
                Text(fmt(value, 1, " °C"), style = MythDataSmall.copy(color = color))
            }
            Spacer(Modifier.height(4.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth((value / 100.0).toFloat().coerceIn(0.02f, 1f))
                    .height(3.dp)
                    .background(color.copy(alpha = 0.75f), RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.height(9.dp))
        }
        live.fansRpm.forEach { (key, value) ->
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(key.substringAfter(':', key), style = MythBody, modifier = Modifier.weight(1f))
                Text(fmt(value, 0, " rpm"), style = MythDataSmall.copy(color = MythMuted))
            }
        }
    }
}

@Composable
private fun TopProcessesPanel(latest: LiveMetrics?) {
    val cpu = latest?.topCpu.orEmpty()
    val mem = latest?.topMem.orEmpty()
    if (cpu.isEmpty() && mem.isEmpty()) return
    MythPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Procesos", style = MythSection)
        Spacer(Modifier.height(3.dp))
        Text("Top de la última muestra del colector", style = MythSmall)
        Spacer(Modifier.height(8.dp))
        if (cpu.isNotEmpty()) {
            Text("CPU", style = MythSmall)
            cpu.take(3).forEach { p ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.name} (${p.pid})", style = MythBody, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${fmt(p.cpuPct, 1, "%")} · ${fmt(p.memMb, 0, " MB")}", style = MythDataSmall.copy(color = MythCyan))
                }
            }
        }
        if (mem.isNotEmpty()) {
            if (cpu.isNotEmpty()) Spacer(Modifier.height(6.dp))
            Text("Memoria", style = MythSmall)
            mem.take(3).forEach { p ->
                Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${p.name} (${p.pid})", style = MythBody, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(fmt(p.memMb, 0, " MB"), style = MythDataSmall.copy(color = MythSeafoam))
                }
            }
        }
    }
}

@Composable
private fun PeaksPanel(peaks: PeaksData?, info: ServerInfo?) {
    val peakStart = info?.peakStart ?: "02:50"
    val peakEnd = info?.peakEnd ?: "03:50"
    val peakDisabled = info?.peakEnabled == false
    MythPanel(modifier = Modifier.fillMaxWidth(), accent = MythAmber.copy(alpha = 0.45f)) {
        Text(if (peakDisabled) "Ventana pico desactivada" else "Pico $peakStart–$peakEnd", style = MythSection)
        Spacer(Modifier.height(4.dp))
        if (peaks == null || peaks.samples == 0) {
            Text(
                if (peakDisabled) "La ventana pico está desactivada en el servidor."
                else "Sin muestras en la ventana $peakStart–$peakEnd.",
                style = MythSmall,
            )
            return@MythPanel
        }
        Text("${peaks.date} · ${peaks.samples} muestras", style = MythSmall)
        Spacer(Modifier.height(8.dp))
        KeyValueRow("CPU máximo", "${fmt(peaks.cpuMaxPct, 2, "%")}  (prom ${fmt(peaks.cpuAvgPct, 2, "%")})", MythCyan)
        KeyValueRow("Temperatura máx.", peaks.tempMaxC?.let { fmt(it, 1, " °C") } ?: "n/d", MythAmber)
        KeyValueRow("RAM máximo", "${fmt(peaks.memMaxMb / 1024.0, 2)} GB", MythSeafoam)
        KeyValueRow("Escritura máx.", "${fmt(peaks.diskWriteMaxMbps, 2)} MB/s", MythViolet)
        KeyValueRow("Uso de disco máx.", fmt(peaks.diskUtilMaxPct, 2, "%"), MythSeafoam)
        KeyValueRow("RAPL máximo", fmt(peaks.raplMaxW, 2, " W"), MythSeafoam)
        KeyValueRow("API del servicio", "predict ${peaks.apiPredict} · health ${peaks.apiHealth} · scans ${peaks.apiScans}", MythMuted)
    }
}

@Composable
private fun KeyValueRow(label: String, value: String, valueColor: Color = MythSeafoam) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(label, style = MythSmall, modifier = Modifier.weight(1f))
        Text(value, style = MythDataSmall.copy(color = valueColor), maxLines = 1)
    }
}

@Composable
private fun AlertsPanel(alerts: AlertsData?, status: StatusData?, onShowHistory: () -> Unit = {}) {
    val active = alerts?.active ?: status?.activeAlerts ?: emptyList()
    val events = alerts?.events ?: status?.events ?: emptyList()
    MythPanel(
        modifier = Modifier.fillMaxWidth(),
        accent = if (active.isNotEmpty()) MythCoral.copy(alpha = 0.7f) else MythLine,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Alertas", style = MythSection, modifier = Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clickable { onShowHistory() }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Historial", style = MythSmall.copy(color = MythCyan, fontSize = 11.sp))
                Spacer(Modifier.width(4.dp))
                Icon(
                    painter = painterResource(R.drawable.ic_expand),
                    contentDescription = "Ver historial de avisos",
                    tint = MythCyan,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            "Nativas en segundo plano · el servidor evalúa y envía los eventos",
            style = MythSmall,
        )
        Spacer(Modifier.height(8.dp))
        if (active.isEmpty()) {
            Text("Sin alertas activas.", style = MythSmall.copy(color = MythCyan))
        } else {
            active.forEach { a ->
                val col = if (a.severity == "critical") MythCoral else MythAmber
                AlertTextBlock(
                    title = "${a.title} · ${fmt(a.value, 1)}",
                    message = a.message,
                    titleStyle = MythBody.copy(color = col),
                    messageStyle = MythSmall,
                )
                Spacer(Modifier.height(6.dp))
            }
        }
        if (events.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("Últimos eventos", style = MythSmall)
            Spacer(Modifier.height(4.dp))
            events.take(2).forEach { ev ->
                val col = when (ev.severity) {
                    "critical" -> MythCoral
                    "warning" -> MythAmber
                    else -> MythMuted
                }
                AlertTextBlock(
                    title = ev.title,
                    message = ev.message,
                    titleStyle = MythDataSmall.copy(color = col),
                    messageStyle = MythSmall.copy(fontSize = 11.sp),
                    messageMaxLines = 2,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun RangeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MythCyan else MythPanelHi,
        modifier = Modifier.clickable { onClick() },
    ) {
        Text(
            label,
            style = MythDataSmall.copy(color = if (selected) MythOnAccent else MythMuted),
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun ChartRow(
    label: String,
    detail: String,
    values: List<Float?>,
    color: Color,
    onExpand: (() -> Unit)? = null,
    animationKey: Any? = null,
) {
    val reveal = remember(animationKey) { Animatable(0f) }
    LaunchedEffect(animationKey) {
        reveal.snapTo(0f)
        reveal.animateTo(1f, animationSpec = tween(durationMillis = 780, easing = FastOutSlowInEasing))
    }
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MythBody.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), modifier = Modifier.weight(1f))
            Text(detail, style = MythDataSmall.copy(color = color, fontSize = 11.sp))
            if (onExpand != null) {
                IconButton(onClick = onExpand, modifier = Modifier.size(32.dp)) {
                    Icon(
                        painter = painterResource(R.drawable.ic_expand),
                        contentDescription = "Ampliar gráfica de $label",
                        tint = MythMuted,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Sparkline(
            values = values,
            color = color,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            progress = reveal.value,
        )
    }
}

@Composable
private fun HistoryPanel(
    range: String,
    onRange: (String) -> Unit,
    history: HistoryData?,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onExpand: (String) -> Unit,
) {
    MythPanel(modifier = Modifier.fillMaxWidth()) {
        Text("Historial", style = MythSection)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("1h", "6h", "24h", "7d", "30d").forEach { r ->
                RangeChip(r, selected = r == range, onClick = { onRange(r) })
            }
        }
        Spacer(Modifier.height(12.dp))
        val pts = history?.points.orEmpty()
        val dataPts = pts.filter { !it.gap }
        if (error != null) {
            Text("No se pudo cargar el historial: $error", style = MythSmall.copy(color = MythCoral))
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onRetry,
                border = BorderStroke(1.dp, MythLine),
            ) { Text("Reintentar", style = MythSmall.copy(color = MythCyan)) }
            return@MythPanel
        }
        if (dataPts.size < 2) {
            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = MythCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Consultando historial…", style = MythSmall)
                }
            } else {
                Text("Sin datos suficientes para este rango.", style = MythSmall)
            }
            return@MythPanel
        }
        if (loading) {
            Text("Actualizando…", style = MythSmall.copy(color = MythMuted))
            Spacer(Modifier.height(6.dp))
        }
        val chartKey = "${history?.range}-${pts.size}-${pts.first().t}-${pts.last().t}"
        ChartRow(
            label = "CPU media",
            detail = "${fmt(dataPts.last().cpuPct, 1, "%")} ahora · máx ${fmt(dataPts.maxOf { it.cpuMaxPct }, 1, "%")}",
            values = pts.map { if (it.gap) null else it.cpuPct.toFloat() },
            color = MythCyan,
            onExpand = { onExpand("cpu") },
            animationKey = chartKey,
        )
        val tempValues = pts.map { if (it.gap) null else it.tempMaxC?.toFloat() }
        if (tempValues.count { it != null } >= 2) {
            ChartRow(
                label = "Temperatura máx.",
                detail = "máx ${fmt(dataPts.mapNotNull { it.tempMaxC }.maxOrNull(), 1, " °C")}",
                values = tempValues,
                color = MythAmber,
                onExpand = { onExpand("temp") },
                animationKey = chartKey,
            )
        }
        ChartRow(
            label = "RAM usada",
            detail = "${fmt(dataPts.last().memUsedPct, 1, "%")} ahora · máx ${fmt(dataPts.maxOf { it.memUsedPct }, 1, "%")}",
            values = pts.map { if (it.gap) null else it.memUsedPct.toFloat() },
            color = MythSeafoam,
            onExpand = { onExpand("mem") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Escritura de disco",
            detail = "máx ${fmt(dataPts.maxOf { it.diskWriteMaxMbps }, 2, " MB/s")}",
            values = pts.map { if (it.gap) null else it.diskWriteMbps.toFloat() },
            color = MythViolet,
            onExpand = { onExpand("write") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Lectura de disco",
            detail = "máx ${fmt(dataPts.maxOf { it.diskReadMbps }, 2, " MB/s")}",
            values = pts.map { if (it.gap) null else it.diskReadMbps.toFloat() },
            color = MythViolet,
            onExpand = { onExpand("read") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Utilización de disco",
            detail = "máx ${fmt(dataPts.maxOf { it.diskUtilMaxPct }, 1, "%")}",
            values = pts.map { if (it.gap) null else it.diskUtilPct.toFloat() },
            color = MythViolet,
            onExpand = { onExpand("disk_util") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Potencia RAPL",
            detail = "máx ${fmt(dataPts.maxOf { it.raplW }, 2, " W")}",
            values = pts.map { if (it.gap) null else it.raplW.toFloat() },
            color = MythAmber,
            onExpand = { onExpand("rapl") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Red recibida",
            detail = "máx ${fmt(dataPts.maxOf { it.netRxMbps }, 3, " MB/s")}",
            values = pts.map { if (it.gap) null else it.netRxMbps.toFloat() },
            color = MythCyan,
            onExpand = { onExpand("net_rx") },
            animationKey = chartKey,
        )
        ChartRow(
            label = "Red enviada",
            detail = "máx ${fmt(dataPts.maxOf { it.netTxMbps }, 3, " MB/s")}",
            values = pts.map { if (it.gap) null else it.netTxMbps.toFloat() },
            color = MythViolet,
            onExpand = { onExpand("net_tx") },
            animationKey = chartKey,
        )
        if (dataPts.any { it.swapPct > 0.0 }) {
            ChartRow(
                label = "Swap",
                detail = "máx ${fmt(dataPts.maxOf { it.swapPct }, 1, "%")}",
                values = pts.map { if (it.gap) null else it.swapPct.toFloat() },
                color = MythViolet,
                onExpand = { onExpand("swap") },
                animationKey = chartKey,
            )
        }
        if (dataPts.any { it.api4xx + it.api5xx > 0 }) {
            ChartRow(
                label = "Errores API servicio",
                detail = "4xx ${dataPts.sumOf { it.api4xx }} · 5xx ${dataPts.sumOf { it.api5xx }}",
                values = pts.map { if (it.gap) null else (it.api4xx + it.api5xx).toFloat() },
                color = MythCoral,
                onExpand = { onExpand("api_errors") },
                animationKey = chartKey,
            )
        }
        val gapCount = pts.count { it.gap }
        Text(
            "Bloques de ${history?.bucketSeconds ?: 60} s · ${dataPts.size} con datos" +
                (if (gapCount > 0) " · $gapCount sin datos" else "") +
                " · ventana ${history?.range ?: range}",
            style = MythSmall.copy(fontSize = 11.sp),
        )
    }
}
