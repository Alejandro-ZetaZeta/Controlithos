package com.controlithos.app

import org.json.JSONArray
import org.json.JSONObject

data class ServerProfile(
    val id: String,
    val name: String,
    val baseUrl: String,
    val token: String,
    val gifPath: String? = null,
)

data class ServerInfo(
    val id: String,
    val name: String,
    val hostname: String,
    val model: String,
    val os: String,
    val kernel: String,
    val arch: String,
    val cpus: Int,
    val memTotalMb: Double,
    val retentionDays: Int,
    val peakEnabled: Boolean = true,
    val peakStart: String = "02:50",
    val peakEnd: String = "03:50",
)

data class TopProc(
    val pid: Int,
    val name: String,
    val cpuPct: Double,
    val memMb: Double,
)

data class TopMemProc(
    val pid: Int,
    val name: String,
    val memMb: Double,
)

data class MonitorHealth(
    val lastTs: String?,
    val ageSeconds: Long,
    val stale: Boolean,
    val staleMinutes: Int,
)

data class LiveMetrics(
    val ts: String,
    val cpuPct: Double?,
    val iowaitPct: Double?,
    val load1: Double?,
    val memUsedMb: Double?,
    val memTotalMb: Double?,
    val memUsedPct: Double?,
    val swapUsedMb: Double?,
    val swapPct: Double? = null,
    val diskUsedGb: Double?,
    val diskFreeGb: Double?,
    val diskUsedPct: Double?,
    val diskReadMbps: Double?,
    val diskWriteMbps: Double?,
    val diskUtilPct: Double?,
    val raplW: Double?,
    val tempsC: Map<String, Double>,
    val fansRpm: Map<String, Double>,
    val acOnline: Boolean?,
    val battStatus: String?,
    val battCapacity: Int?,
    val mode: String,
    val serviceMemMb: Double? = null,
    val serviceCpuPct: Double? = null,
    val serviceOomKills: Int? = null,
    val apiPredict: Int = 0,
    val apiTotal: Int = 0,
    val apiHealth: Int = 0,
    val apiScans: Int = 0,
    val api4xx: Int = 0,
    val api5xx: Int = 0,
    val netRxMbps: Double? = null,
    val netTxMbps: Double? = null,
    val netRxErrors: Double? = null,
    val netTxErrors: Double? = null,
    val uptimeS: Double? = null,
    val bootId: String? = null,
    val systemdFailed: List<String>? = null,
    val topCpu: List<TopProc> = emptyList(),
    val topMem: List<TopMemProc> = emptyList(),
    val isLive: Boolean = true,
) {
    val maxTempC: Double?
        get() = tempsC.values.maxOrNull()
    val maxFanRpm: Double?
        get() = fansRpm.values.maxOrNull()
}

data class HistoryPoint(
    val t: Long,
    val cpuPct: Double,
    val cpuMaxPct: Double,
    val memUsedMb: Double,
    val memUsedPct: Double,
    val swapPct: Double,
    val load1: Double,
    val diskFreeGb: Double?,
    val diskReadMbps: Double,
    val diskWriteMbps: Double,
    val diskWriteMaxMbps: Double,
    val diskUtilPct: Double,
    val diskUtilMaxPct: Double,
    val raplW: Double,
    val netRxMbps: Double,
    val netTxMbps: Double,
    val tempMaxC: Double?,
    val apiPredict: Int,
    val api4xx: Int,
    val api5xx: Int,
    val gap: Boolean = false,
)

data class HistoryData(
    val range: String,
    val bucketSeconds: Long,
    val points: List<HistoryPoint>,
)

data class PeaksData(
    val date: String,
    val samples: Int,
    val cpuAvgPct: Double,
    val cpuMaxPct: Double,
    val memMaxMb: Double,
    val diskWriteMaxMbps: Double,
    val diskUtilMaxPct: Double,
    val raplMaxW: Double,
    val tempMaxC: Double?,
    val apiPredict: Int,
    val apiHealth: Int,
    val apiScans: Int,
)

data class ActiveAlert(
    val key: String,
    val severity: String,
    val title: String,
    val message: String,
    val value: Double,
    val threshold: Double,
    val since: String,
)

data class AlertEvent(
    val id: String,
    val ts: String,
    val type: String,
    val key: String,
    val severity: String,
    val title: String,
    val message: String,
)

data class AlertsData(
    val active: List<ActiveAlert>,
    val events: List<AlertEvent>,
    val pushEndpoints: Int,
)

data class StatusData(
    val info: ServerInfo?,
    val latest: LiveMetrics?,
    val activeAlerts: List<ActiveAlert>,
    val events: List<AlertEvent>,
    val pushEndpoints: Int,
    val monitor: MonitorHealth? = null,
)

private fun JSONObject.dNum(key: String): Double? =
    if (!has(key) || isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

private fun JSONObject.dInt(key: String): Int? =
    if (!has(key) || isNull(key)) null else optInt(key)

private fun JSONObject.dBool(key: String): Boolean? =
    if (!has(key) || isNull(key)) null else optBoolean(key)

private fun JSONObject.str(key: String, default: String = ""): String =
    if (!has(key) || isNull(key)) default else optString(key, default)

private fun JSONObject.numMap(key: String): Map<String, Double> {
    val o = optJSONObject(key) ?: return emptyMap()
    val out = linkedMapOf<String, Double>()
    val it = o.keys()
    while (it.hasNext()) {
        val k = it.next()
        val v = o.optDouble(k)
        if (!v.isNaN()) out[k] = v
    }
    return out
}

private fun parseStringList(o: JSONObject, key: String): List<String>? {
    if (!o.has(key) || o.isNull(key)) return null
    val arr = o.optJSONArray(key) ?: return null
    val out = mutableListOf<String>()
    for (i in 0 until arr.length()) {
        val s = arr.optString(i, "")
        if (s.isNotBlank()) out += s
    }
    return out
}

private fun parseTopCpu(o: JSONObject): List<TopProc> {
    val arr = o.optJSONArray("top_cpu") ?: return emptyList()
    val out = mutableListOf<TopProc>()
    for (i in 0 until arr.length()) {
        val row = arr.optJSONArray(i) ?: continue
        try {
            out += TopProc(
                pid = row.optInt(0),
                name = row.optString(1, "?"),
                cpuPct = row.optDouble(2, 0.0),
                memMb = row.optDouble(3, 0.0),
            )
        } catch (_: Exception) {
        }
    }
    return out
}

private fun parseTopMem(o: JSONObject): List<TopMemProc> {
    val arr = o.optJSONArray("top_mem") ?: return emptyList()
    val out = mutableListOf<TopMemProc>()
    for (i in 0 until arr.length()) {
        val row = arr.optJSONArray(i) ?: continue
        try {
            out += TopMemProc(
                pid = row.optInt(0),
                name = row.optString(1, "?"),
                memMb = row.optDouble(2, 0.0),
            )
        } catch (_: Exception) {
        }
    }
    return out
}

fun parseLive(o: JSONObject, fromMonitor: Boolean = false): LiveMetrics {
    val service = o.optJSONObject("service") ?: o.optJSONObject("beto")
    val api = o.optJSONObject("api")
    return LiveMetrics(
        ts = o.str("ts"),
        cpuPct = o.dNum("cpu_pct"),
        iowaitPct = o.dNum("iowait_pct"),
        load1 = o.dNum("load1"),
        memUsedMb = o.dNum("mem_used_mb"),
        memTotalMb = o.dNum("mem_total_mb"),
        memUsedPct = o.dNum("mem_used_pct"),
        swapUsedMb = o.dNum("swap_used_mb"),
        swapPct = o.dNum("swap_pct"),
        diskUsedGb = o.dNum("disk_used_gb"),
        diskFreeGb = o.dNum("disk_free_gb"),
        diskUsedPct = o.dNum("disk_used_pct"),
        diskReadMbps = o.dNum("disk_read_mbps"),
        diskWriteMbps = o.dNum("disk_write_mbps"),
        diskUtilPct = o.dNum("disk_util_pct"),
        raplW = o.dNum("rapl_w"),
        tempsC = o.numMap("temps_c"),
        fansRpm = o.numMap("fans_rpm"),
        acOnline = o.dBool("ac_online"),
        battStatus = if (!o.has("batt_status") || o.isNull("batt_status")) null else o.optString("batt_status"),
        battCapacity = o.dInt("batt_capacity"),
        mode = o.str("mode", "idle"),
        serviceMemMb = service?.dNum("mem_mb"),
        serviceCpuPct = service?.dNum("cpu_pct"),
        serviceOomKills = service?.dInt("oom_kills"),
        apiPredict = api?.dInt("api_predict") ?: 0,
        apiTotal = api?.dInt("total") ?: 0,
        apiHealth = api?.dInt("health") ?: 0,
        apiScans = api?.dInt("scans") ?: 0,
        api4xx = api?.dInt("api_4xx") ?: 0,
        api5xx = api?.dInt("api_5xx") ?: 0,
        netRxMbps = o.dNum("net_rx_mbps"),
        netTxMbps = o.dNum("net_tx_mbps"),
        netRxErrors = o.dNum("net_rx_errors"),
        netTxErrors = o.dNum("net_tx_errors"),
        uptimeS = o.dNum("uptime_s"),
        bootId = o.str("boot_id").takeIf { it.isNotBlank() },
        systemdFailed = parseStringList(o, "systemd_failed_units"),
        topCpu = parseTopCpu(o),
        topMem = parseTopMem(o),
        isLive = !fromMonitor,
    )
}

fun parseInfo(o: JSONObject): ServerInfo = ServerInfo(
    id = o.str("id"),
    name = o.str("name"),
    hostname = o.str("hostname"),
    model = o.str("model"),
    os = o.str("os"),
    kernel = o.str("kernel"),
    arch = o.str("arch"),
    cpus = o.optInt("cpus", 0),
    memTotalMb = o.dNum("mem_total_mb") ?: 0.0,
    retentionDays = o.optInt("retention_days", 35),
    peakEnabled = o.optBoolean("peak_enabled", true),
    peakStart = o.str("peak_start", "02:50"),
    peakEnd = o.str("peak_end", "03:50"),
)

fun parseActiveAlerts(arr: JSONArray?): List<ActiveAlert> {
    if (arr == null) return emptyList()
    val out = mutableListOf<ActiveAlert>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        out += ActiveAlert(
            key = o.str("key"),
            severity = o.str("severity", "warning"),
            title = o.str("title"),
            message = o.str("message"),
            value = o.dNum("value") ?: 0.0,
            threshold = o.dNum("threshold") ?: 0.0,
            since = o.str("since"),
        )
    }
    return out
}

fun parseEvents(arr: JSONArray?): List<AlertEvent> {
    if (arr == null) return emptyList()
    val out = mutableListOf<AlertEvent>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        out += AlertEvent(
            id = o.str("id"),
            ts = o.str("ts"),
            type = o.str("type"),
            key = o.str("key"),
            severity = o.str("severity", "info"),
            title = o.str("title"),
            message = o.str("message"),
        )
    }
    return out
}

fun parseMonitor(o: JSONObject?): MonitorHealth? {
    if (o == null) return null
    return MonitorHealth(
        lastTs = if (o.has("last_ts") && !o.isNull("last_ts")) o.optString("last_ts") else null,
        ageSeconds = o.optLong("age_seconds", 0),
        stale = o.optBoolean("stale", false),
        staleMinutes = o.optInt("stale_minutes", 5),
    )
}

fun parseStatus(o: JSONObject): StatusData = StatusData(
    info = o.optJSONObject("server")?.let { parseInfo(it) },
    latest = o.optJSONObject("latest")?.let { parseLive(it, fromMonitor = true) },
    activeAlerts = parseActiveAlerts(o.optJSONArray("alerts")),
    events = parseEvents(o.optJSONArray("events")),
    pushEndpoints = o.optInt("push_endpoints", 0),
    monitor = parseMonitor(o.optJSONObject("monitor")),
)

fun parseHistory(o: JSONObject): HistoryData {
    val pts = mutableListOf<HistoryPoint>()
    val arr = o.optJSONArray("points") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val p = arr.optJSONObject(i) ?: continue
        pts += HistoryPoint(
            t = (p.dNum("t") ?: 0.0).toLong(),
            cpuPct = p.dNum("cpu_pct") ?: 0.0,
            cpuMaxPct = p.dNum("cpu_max_pct") ?: 0.0,
            memUsedMb = p.dNum("mem_used_mb") ?: 0.0,
            memUsedPct = p.dNum("mem_used_pct") ?: 0.0,
            swapPct = p.dNum("swap_pct") ?: 0.0,
            load1 = p.dNum("load1") ?: 0.0,
            diskFreeGb = p.dNum("disk_free_gb_min"),
            diskReadMbps = p.dNum("disk_read_mbps") ?: 0.0,
            diskWriteMbps = p.dNum("disk_write_mbps") ?: 0.0,
            diskWriteMaxMbps = p.dNum("disk_write_max_mbps") ?: 0.0,
            diskUtilPct = p.dNum("disk_util_pct") ?: 0.0,
            diskUtilMaxPct = p.dNum("disk_util_max_pct") ?: 0.0,
            raplW = p.dNum("rapl_w") ?: 0.0,
            netRxMbps = p.dNum("net_rx_mbps") ?: 0.0,
            netTxMbps = p.dNum("net_tx_mbps") ?: 0.0,
            tempMaxC = p.dNum("temp_max_c"),
            apiPredict = p.dInt("api_predict") ?: 0,
            api4xx = p.dInt("api_4xx") ?: 0,
            api5xx = p.dInt("api_5xx") ?: 0,
            gap = p.optBoolean("gap", false),
        )
    }
    return HistoryData(
        range = o.str("range", "24h"),
        bucketSeconds = (o.dNum("bucket_seconds") ?: 60.0).toLong(),
        points = pts,
    )
}

fun parsePeaks(o: JSONObject): PeaksData = PeaksData(
    date = o.str("date"),
    samples = o.optInt("samples", 0),
    cpuAvgPct = o.dNum("cpu_avg_pct") ?: 0.0,
    cpuMaxPct = o.dNum("cpu_max_pct") ?: 0.0,
    memMaxMb = o.dNum("mem_max_mb") ?: 0.0,
    diskWriteMaxMbps = o.dNum("disk_write_max_mbps") ?: 0.0,
    diskUtilMaxPct = o.dNum("disk_util_max_pct") ?: 0.0,
    raplMaxW = o.dNum("rapl_max_w") ?: 0.0,
    tempMaxC = o.dNum("temp_max_c"),
    apiPredict = o.optInt("api_predict", 0),
    apiHealth = o.optInt("api_health", 0),
    apiScans = o.optInt("api_scans", 0),
)

fun parseAlerts(o: JSONObject): AlertsData = AlertsData(
    active = parseActiveAlerts(o.optJSONArray("active")),
    events = parseEvents(o.optJSONArray("events")),
    pushEndpoints = o.optInt("push_endpoints", 0),
)
