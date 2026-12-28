package com.controlithos.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class ExpandedSeries(
    val title: String,
    val unit: String,
    val color: Color,
    val points: List<Pair<Long, Float?>>,
)

@Composable
private fun seriesFor(metric: String, history: HistoryData?): ExpandedSeries {
    val pts = history?.points.orEmpty()
    fun series(selector: (HistoryPoint) -> Float?): List<Pair<Long, Float?>> =
        pts.map { p -> p.t to (if (p.gap) null else selector(p)) }
    return when (metric) {
        "temp" -> ExpandedSeries(
            title = "Temperatura máxima",
            unit = "°C",
            color = MythAmber,
            points = series { it.tempMaxC?.toFloat() },
        )
        "mem" -> ExpandedSeries(
            title = "RAM usada",
            unit = "%",
            color = MythSeafoam,
            points = series { it.memUsedPct.toFloat() },
        )
        "swap" -> ExpandedSeries(
            title = "Swap",
            unit = "%",
            color = MythViolet,
            points = series { it.swapPct.toFloat() },
        )
        "read" -> ExpandedSeries(
            title = "Lectura de disco",
            unit = "MB/s",
            color = MythViolet,
            points = series { it.diskReadMbps.toFloat() },
        )
        "disk_util" -> ExpandedSeries(
            title = "Utilización de disco",
            unit = "%",
            color = MythViolet,
            points = series { it.diskUtilPct.toFloat() },
        )
        "rapl" -> ExpandedSeries(
            title = "Potencia RAPL",
            unit = "W",
            color = MythAmber,
            points = series { it.raplW.toFloat() },
        )
        "net_rx" -> ExpandedSeries(
            title = "Red recibida",
            unit = "MB/s",
            color = MythCyan,
            points = series { it.netRxMbps.toFloat() },
        )
        "net_tx" -> ExpandedSeries(
            title = "Red enviada",
            unit = "MB/s",
            color = MythViolet,
            points = series { it.netTxMbps.toFloat() },
        )
        "api_errors" -> ExpandedSeries(
            title = "Errores API servicio",
            unit = "req",
            color = MythCoral,
            points = series { (it.api4xx + it.api5xx).toFloat() },
        )
        "write" -> ExpandedSeries(
            title = "Escritura de disco",
            unit = "MB/s",
            color = MythViolet,
            points = series { it.diskWriteMbps.toFloat() },
        )
        else -> ExpandedSeries(
            title = "CPU media",
            unit = "%",
            color = MythCyan,
            points = series { it.cpuPct.toFloat() },
        )
    }
}

@Composable
fun ExpandedChartDialog(
    metric: String,
    history: HistoryData?,
    range: String,
    onRange: (String) -> Unit,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
) {
    val series = seriesFor(metric, history)
    val animKey = "${series.title}-${history?.range ?: range}-${series.points.size}-${series.points.lastOrNull()?.first ?: 0L}"
    val chartReveal = remember(animKey) { Animatable(0f) }
    LaunchedEffect(animKey) {
        chartReveal.snapTo(0f)
        chartReveal.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = 900,
                easing = CubicBezierEasing(0.2f, 0.85f, 0.25f, 1f),
            ),
        )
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
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Cerrar gráfica",
                            tint = MythCyan,
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(series.title, style = MythTitle.copy(fontSize = 25.sp))
                        Text("Gráfica expandida · ${series.unit}", style = MythSmall)
                    }
                }

                MythPanel(modifier = Modifier.fillMaxWidth()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("1h", "6h", "24h", "7d", "30d").forEach { r ->
                            ExpandedRangeChip(r, selected = r == range, onClick = { onRange(r) })
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    when {
                        error != null -> {
                            Text("No se pudo cargar el historial: $error", style = MythSmall.copy(color = MythCoral))
                            Spacer(Modifier.height(8.dp))
                            OutlinedButton(onClick = onRetry) {
                                Text("Reintentar", style = MythSmall.copy(color = MythCyan))
                            }
                        }
                        loading && series.points.isEmpty() -> {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(color = MythCyan, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(10.dp))
                                Text("Consultando historial…", style = MythSmall)
                            }
                        }
                        series.points.mapNotNull { it.second }.count { it.isFinite() } < 2 -> {
                            Text("Sin datos suficientes para este rango.", style = MythSmall)
                        }
                        else -> {
                            val values = series.points.mapNotNull { it.second }.filter { it.isFinite() }
                            val minV = values.minOrNull() ?: 0f
                            val maxV = values.maxOrNull() ?: 0f
                            val avgV = values.average().toFloat()
                            val lastV = values.lastOrNull() ?: 0f
                            val span = (maxV - minV).let { if (it < 0.0001f) 1f else it }
                            val pad = span * 0.12f
                            val low = minV - pad
                            val high = maxV + pad
                            val rangeSpan = (high - low).let { if (it < 0.0001f) 1f else it }
                            val gridBase = MythLine

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                ExpandedStat("Actual", "${fmt(lastV.toDouble(), 1)} ${series.unit}", series.color, Modifier.weight(1f))
                                ExpandedStat("Mínimo", "${fmt(minV.toDouble(), 1)} ${series.unit}", MythSeafoam, Modifier.weight(1f))
                                ExpandedStat("Máximo", "${fmt(maxV.toDouble(), 1)} ${series.unit}", MythSeafoam, Modifier.weight(1f))
                                ExpandedStat("Media", "${fmt(avgV.toDouble(), 1)} ${series.unit}", MythSeafoam, Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(18.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(300.dp),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .width(52.dp)
                                        .fillMaxHeight(),
                                    verticalArrangement = Arrangement.SpaceBetween,
                                    horizontalAlignment = Alignment.End,
                                ) {
                                    Text(fmt(high.toDouble(), 1), style = MythDataSmall.copy(color = MythMuted, fontSize = 10.sp))
                                    Text(fmt(((high + low) / 2f).toDouble(), 1), style = MythDataSmall.copy(color = MythMuted, fontSize = 10.sp))
                                    Text(fmt(low.toDouble(), 1), style = MythDataSmall.copy(color = MythMuted, fontSize = 10.sp))
                                }
                                Spacer(Modifier.width(8.dp))
                                Canvas(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                    val w = size.width
                                    val h = size.height
                                    val gridColor = gridBase.copy(alpha = 0.65f)
                                    for (i in 0..4) {
                                        val y = h * i / 4f
                                        drawLine(gridColor, Offset(0f, y), Offset(w, y), strokeWidth = 1.dp.toPx())
                                    }
                                    for (i in 0..6) {
                                        val x = w * i / 6f
                                        drawLine(gridColor.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, h), strokeWidth = 1.dp.toPx())
                                    }
                                    val pts = series.points
                                    fun xAt(idx: Int): Float = if (pts.size <= 1) 0f else w * idx / (pts.size - 1).toFloat()
                                    fun yAt(v: Float): Float = h - ((v - low) / rangeSpan).coerceIn(0f, 1f) * h
                                    val segments = mutableListOf<List<Pair<Int, Float>>>()
                                    var current = mutableListOf<Pair<Int, Float>>()
                                    pts.forEachIndexed { i, (_, v) ->
                                        if (v == null) {
                                            if (current.isNotEmpty()) {
                                                segments.add(current)
                                                current = mutableListOf()
                                            }
                                        } else {
                                            current.add(i to v)
                                        }
                                    }
                                    if (current.isNotEmpty()) segments.add(current)
                                    clipRect(
                                        left = 0f,
                                        top = 0f,
                                        right = w * chartReveal.value.coerceIn(0f, 1f),
                                        bottom = h,
                                    ) {
                                        segments.forEach { seg ->
                                            if (seg.size >= 2) {
                                                val line = Path()
                                                seg.forEachIndexed { idx, (i, v) ->
                                                    val x = xAt(i)
                                                    val y = yAt(v)
                                                    if (idx == 0) line.moveTo(x, y) else line.lineTo(x, y)
                                                }
                                                val fill = Path().apply {
                                                    addPath(line)
                                                    lineTo(xAt(seg.last().first), h)
                                                    lineTo(xAt(seg.first().first), h)
                                                    close()
                                                }
                                                drawPath(
                                                    fill,
                                                    Brush.verticalGradient(
                                                        listOf(series.color.copy(alpha = 0.34f), series.color.copy(alpha = 0.02f)),
                                                    ),
                                                )
                                                drawPath(
                                                    line,
                                                    series.color,
                                                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                                                )
                                            } else {
                                                val (i, v) = seg.first()
                                                drawCircle(series.color, radius = 2.6.dp.toPx(), center = Offset(xAt(i), yAt(v)))
                                            }
                                        }
                                        val lastIdx = pts.indexOfLast { it.second != null }
                                        if (lastIdx >= 0) {
                                            val lastV = pts[lastIdx].second ?: 0f
                                            val lastX = xAt(lastIdx)
                                            val lastY = yAt(lastV)
                                            drawCircle(series.color, radius = 4.dp.toPx(), center = Offset(lastX, lastY))
                                            drawCircle(Color.White.copy(alpha = 0.85f), radius = 1.8.dp.toPx(), center = Offset(lastX, lastY))
                                        }
                                    }
                                }
                            }
                            val sdf = remember(range) {
                                SimpleDateFormat(
                                    when (range) {
                                        "24h" -> "dd/MM HH:mm"
                                        "7d", "30d" -> "dd/MM"
                                        else -> "HH:mm"
                                    },
                                    Locale.getDefault(),
                                )
                            }
                            val startLabel = sdf.format(Date(series.points.first().first * 1000L))
                            val endLabel = sdf.format(Date(series.points.last().first * 1000L))
                            Spacer(Modifier.height(4.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(start = 60.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(startLabel, style = MythDataSmall.copy(color = MythMuted, fontSize = 9.sp))
                                Text(endLabel, style = MythDataSmall.copy(color = MythMuted, fontSize = 9.sp))
                            }
                            val dataCount = series.points.count { it.second != null }
                            val gapCount = series.points.count { it.second == null }
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "$dataCount con datos" +
                                    (if (gapCount > 0) " · $gapCount sin datos" else "") +
                                    " · bloques de ${history?.bucketSeconds ?: 0} s · ventana ${history?.range ?: range}" +
                                    if (loading) " · actualizando…" else "",
                                style = MythSmall.copy(fontSize = 11.sp),
                            )
                        }
                    }
                }

                MythPanel(modifier = Modifier.fillMaxWidth()) {
                    Text("Cómo leer esta gráfica", style = MythSection)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Cada punto resume el intervalo indicado. En rangos largos se promedian bloques; " +
                            "los picos máximos del intervalo se conservan en el historial del servidor. " +
                            "Los huecos sin muestras se dejan sin línea para no falsear la tendencia de ${series.title.lowercase()}.",
                        style = MythSmall,
                    )
                }
            }
        }
    }
}

@Composable
private fun ExpandedStat(label: String, value: String, valueColor: Color, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, style = MythSmall.copy(fontSize = 10.sp), textAlign = TextAlign.Center)
        Spacer(Modifier.height(2.dp))
        Text(value, style = MythDataSmall.copy(color = valueColor, fontWeight = FontWeight.SemiBold, fontSize = 12.sp), textAlign = TextAlign.Center)
    }
}

@Composable
private fun ExpandedRangeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MythCyan else MythPanelHi)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        Text(
            label,
            style = MythDataSmall.copy(color = if (selected) MythOnAccent else MythMuted),
        )
    }
}
