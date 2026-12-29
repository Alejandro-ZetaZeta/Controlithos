package main

import (
	"encoding/json"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"testing"
	"time"
)

func TestHistoryAndPeaks(t *testing.T) {
	dir := t.TempDir()
	now := time.Date(2026, 12, 25, 12, 0, 0, 0, time.Local)
	lines := []string{
		`{"ts":"2026-12-25T11:59:00-05:00","t":` + ftoa(now.Add(-time.Minute).Unix()) + `,"mode":"idle","cpu_pct":2.5,"mem_used_mb":980,"mem_used_pct":12.4,"disk_used_gb":8.6,"disk_free_gb":90.0,"disk_read_mbps":0,"disk_write_mbps":0.1,"disk_util_pct":0.2,"rapl_w":2.0,"temps_c":{"coretemp:Package id 0":50.0},"api":{"api_predict":1,"total":3,"scans":1,"api_ok":1,"api_5xx":0,"health":2}}`,
		`{"ts":"2026-12-25T03:10:00-05:00","t":` + ftoa(time.Date(2026, 12, 25, 3, 10, 0, 0, time.Local).Unix()) + `,"mode":"peak","cpu_pct":5.0,"mem_used_mb":990,"mem_used_pct":12.6,"disk_used_gb":8.7,"disk_free_gb":89.99,"disk_read_mbps":0,"disk_write_mbps":0.5,"disk_util_pct":2.0,"rapl_w":2.5,"temps_c":{"coretemp:Package id 0":55.0},"top_cpu":[[1,"dockerd",2.0,10.0]],"api":{"api_predict":0,"total":2,"scans":0,"api_ok":0,"api_5xx":0,"health":2}}`,
	}
	path := filepath.Join(dir, "metrics-2026-12-25.jsonl")
	if err := os.WriteFile(path, []byte(lines[0]+"\n"+lines[1]+"\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	hist, err := buildHistory(dir, "1h", now)
	if err != nil {
		t.Fatal(err)
	}
	pts, _ := hist["points"].([]map[string]any)
	if len(pts) < 2 {
		t.Fatalf("puntos=%d, quiero varios con huecos", len(pts))
	}
	var dataPt map[string]any
	gaps := 0
	for _, p := range pts {
		if n := inum(p, "n"); n > 0 {
			dataPt = p
		}
		if g, _ := p["gap"].(bool); g {
			gaps++
			if inum(p, "n") != 0 {
				t.Fatalf("punto gap con n>0: %+v", p)
			}
		}
	}
	if dataPt == nil || dataPt["cpu_pct"].(float64) != 2.5 {
		t.Fatalf("no se encontró el punto con datos: %+v", dataPt)
	}
	if gaps == 0 {
		t.Fatalf("se esperaban huecos en el rango de 1h")
	}
	peaks := buildPeaks(dir, "2026-12-25", now)
	if inum(peaks, "samples") != 1 {
		t.Fatalf("samples pico=%v", peaks["samples"])
	}
	if fnumOr(peaks, "cpu_max_pct", 0) != 5 {
		t.Fatalf("cpu max pico=%v", peaks["cpu_max_pct"])
	}
	if fnumOr(peaks, "temp_max_c", 0) != 55 {
		t.Fatalf("temp max pico=%v", peaks["temp_max_c"])
	}
	if inum(peaks, "api_health") != 2 {
		t.Fatalf("health pico=%v", peaks["api_health"])
	}
}

func TestAlertsOpenResolve(t *testing.T) {
	dir := t.TempDir()
	cfg := defaultConfig()
	cfg.StateDir = dir
	cfg.LogDir = dir
	cfg.Token = "x"
	push, err := NewPushManager(dir)
	if err != nil {
		t.Fatal(err)
	}
	e := NewAlertEngine(cfg, push)
	hot := map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(time.Now().Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "disk_used_pct": 10.0, "disk_free_gb": 90.0,
		"temps_c": map[string]any{"coretemp:Package id 0": 91.0},
	}
	e.ProcessSample(hot)
	if n := len(e.ActiveAlerts()); n != 1 {
		t.Fatalf("alertas activas=%d, quiero 1", n)
	}
	normal := map[string]any{
		"ts": "2026-12-25T12:01:00-05:00", "t": float64(time.Now().Unix() + 60),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "disk_used_pct": 10.0, "disk_free_gb": 90.0,
		"temps_c": map[string]any{"coretemp:Package id 0": 50.0},
	}
	e.ProcessSample(normal)
	if n := len(e.ActiveAlerts()); n != 0 {
		t.Fatalf("alertas activas tras resolver=%d", n)
	}
	events := e.RecentEvents(10)
	if len(events) < 2 || events[0].Type != "resolved" || events[0].Key != "temp:coretemp:Package id 0" {
		t.Fatalf("eventos inesperados: %+v", events)
	}
}

func TestAlertStreamNotifies(t *testing.T) {
	dir := t.TempDir()
	cfg := defaultConfig()
	cfg.StateDir = dir
	cfg.LogDir = dir
	cfg.Token = "x"
	push, _ := NewPushManager(dir)
	e := NewAlertEngine(cfg, push)
	ch, cancel := e.SubscribeEvents()
	defer cancel()
	e.ProcessSample(map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(time.Now().Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "disk_used_pct": 10.0, "disk_free_gb": 90.0,
		"temps_c": map[string]any{"coretemp:Package id 0": 91.0},
	})
	select {
	case ev := <-ch:
		if ev.Type != "alert" || ev.Key != "temp:coretemp:Package id 0" {
			t.Fatalf("evento inesperado: %+v", ev)
		}
	case <-time.After(time.Second):
		t.Fatal("no llegó evento al stream de alertas")
	}
}

func newTestEngine(t *testing.T) (*AlertEngine, Config) {
	t.Helper()
	dir := t.TempDir()
	cfg := defaultConfig()
	cfg.StateDir = dir
	cfg.LogDir = dir
	cfg.Token = "x"
	cfg.Alerts.QuietStart = ""
	cfg.Alerts.QuietEnd = ""
	push, err := NewPushManager(dir)
	if err != nil {
		t.Fatal(err)
	}
	return NewAlertEngine(cfg, push), cfg
}

func activeKeys(e *AlertEngine) map[string]bool {
	out := map[string]bool{}
	for _, a := range e.ActiveAlerts() {
		out[a.Key] = true
	}
	return out
}

func TestNewAlertConditionsAndMultifs(t *testing.T) {
	e, _ := newTestEngine(t)
	e.cfg.Alerts.FanMinRPM = 100
	e.cfg.Alerts.API4xxMax = 2
	sample := map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(time.Now().Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "swap_pct": 91.0, "iowait_pct": 40.0,
		"load1": 9999.0, "disk_util_pct": 99.0,
		"filesystems": map[string]any{
			"/":    map[string]any{"used_pct": 95.0, "free_gb": 50.0},
			"/var": map[string]any{"used_pct": 30.0, "free_gb": 2.0},
		},
		"fans_rpm": map[string]any{"hw:fan1": 50.0}, "batt_capacity": 10.0, "ac_online": false,
		"service":      map[string]any{"oom_kills": 2.0},
		"api":          map[string]any{"api_5xx": 0.0, "api_4xx": 5.0},
		"boot_id":      "boot-a",
		"disk_free_gb": 50.0, "disk_used_pct": 95.0,
	}
	e.ProcessSample(sample)
	keys := activeKeys(e)
	for _, want := range []string{
		"swap", "iowait", "load", "disk_util", "disk_used", "disk_free:/var",
		"fan:hw:fan1", "battery", "ac_lost", "service_oom", "service_api_4xx",
	} {
		if !keys[want] {
			t.Errorf("falta alerta activa %q (activas: %v)", want, keys)
		}
	}
	if keys["disk_free"] {
		t.Errorf("no debería haber alerta de libre en / (hay 50 GB)")
	}
	normal := map[string]any{
		"ts": "2026-12-25T12:01:00-05:00", "t": float64(time.Now().Unix() + 60),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "swap_pct": 0.0, "iowait_pct": 0.0,
		"load1": 0.1, "disk_util_pct": 1.0,
		"filesystems": map[string]any{
			"/":    map[string]any{"used_pct": 30.0, "free_gb": 50.0},
			"/var": map[string]any{"used_pct": 30.0, "free_gb": 20.0},
		},
		"fans_rpm": map[string]any{"hw:fan1": 1000.0}, "batt_capacity": 90.0, "ac_online": true,
		"service": map[string]any{"oom_kills": 0.0}, "api": map[string]any{"api_5xx": 0.0, "api_4xx": 0.0},
		"boot_id": "boot-a",
	}
	e.ProcessSample(normal)
	if n := len(e.ActiveAlerts()); n != 0 {
		t.Fatalf("quedaron %d alertas activas tras normalizar", n)
	}
}

func TestSustainAndReminder(t *testing.T) {
	e, cfg := newTestEngine(t)
	cfg.Alerts.SustainedSamples = 2
	e.cfg.Alerts.SustainedSamples = 2
	hot := map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(time.Now().Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
		"temps_c": map[string]any{"coretemp:Package id 0": 91.0},
	}
	e.ProcessSample(hot)
	if len(e.ActiveAlerts()) != 0 {
		t.Fatal("con sustained_samples=2 no debería activarse en la primera muestra")
	}
	e.ProcessSample(hot)
	if len(e.ActiveAlerts()) != 1 {
		t.Fatal("debería activarse en la segunda muestra")
	}
	e.mu.Lock()
	e.state.LastNotified["temp:coretemp:Package id 0"] = float64(time.Now().Unix() - 3600)
	e.mu.Unlock()
	e.ProcessSample(hot)
	events := e.RecentEvents(10)
	if len(events) < 2 || events[0].Type != "alert" || events[0].Key != "temp:coretemp:Package id 0" {
		t.Fatalf("no llegó recordatorio: %+v", events[:min(len(events), 2)])
	}
	if events[0].Title != "Temperatura alta (recordatorio)" {
		t.Fatalf("título recordatorio inesperado: %q", events[0].Title)
	}
}

func TestWatchdogStaleAndRecover(t *testing.T) {
	e, _ := newTestEngine(t)
	e.cfg.Alerts.StaleMinutes = 1
	now := time.Now().Add(2 * time.Minute)
	e.TickWatchdog(now)
	keys := activeKeys(e)
	if !keys["stale_data"] {
		t.Fatalf("falta alerta stale_data: %v", keys)
	}
	eventsAfterFirst := len(e.RecentEvents(100))
	e.TickWatchdog(now.Add(30 * time.Second))
	if len(e.RecentEvents(100)) != eventsAfterFirst {
		t.Fatal("el watchdog no debe duplicar eventos si sigue sin datos")
	}
	health := e.MonitorHealth(now)
	if stale, _ := health["stale"].(bool); !stale {
		t.Fatalf("MonitorHealth debería marcar stale: %+v", health)
	}
	e.ProcessSample(map[string]any{
		"ts": time.Now().Format(time.RFC3339), "t": float64(time.Now().Unix()),
		"cpu_pct": 5.0, "mem_used_pct": 10.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
	})
	if activeKeys(e)["stale_data"] {
		t.Fatal("stale_data debería resolverse al llegar una muestra")
	}
	foundResolved := false
	for _, ev := range e.RecentEvents(10) {
		if ev.Type == "resolved" && ev.Key == "stale_data" {
			foundResolved = true
		}
	}
	if !foundResolved {
		t.Fatal("falta evento resolved de stale_data")
	}
	h := e.MonitorHealth(time.Now())
	if stale, _ := h["stale"].(bool); stale {
		t.Fatal("MonitorHealth no debería estar stale tras muestra fresca")
	}
}

func TestRebootEvent(t *testing.T) {
	e, _ := newTestEngine(t)
	base := map[string]any{
		"ts": time.Now().Format(time.RFC3339), "t": float64(time.Now().Unix()),
		"cpu_pct": 5.0, "mem_used_pct": 10.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
		"boot_id": "boot-a",
	}
	e.ProcessSample(base)
	base["boot_id"] = "boot-b"
	base["uptime_s"] = 12.0
	e.ProcessSample(base)
	base["t"] = float64(time.Now().Unix() + 60)
	e.ProcessSample(base)
	reboots := 0
	for _, ev := range e.RecentEvents(20) {
		if ev.Type == "reboot" {
			reboots++
			if ev.Key != "reboot" || ev.Title != "Servidor reiniciado" {
				t.Fatalf("evento reboot inesperado: %+v", ev)
			}
		}
	}
	if reboots != 1 {
		t.Fatalf("reboots=%d, quiero 1", reboots)
	}
}

func TestEventLogRotation(t *testing.T) {
	old := alertLogMaxBytes
	alertLogMaxBytes = 400
	defer func() { alertLogMaxBytes = old }()
	e, _ := newTestEngine(t)
	e.mu.Lock()
	for i := 0; i < 300; i++ {
		e.appendEventLocked(AlertEvent{
			ID: "ev-" + strconv.Itoa(i), Ts: "2026-12-25T12:00:00-05:00", Type: "alert",
			Key: "k", Severity: "warning", Title: "t", Message: "mensaje de prueba",
		})
	}
	e.mu.Unlock()
	data, err := os.ReadFile(e.eventsPath)
	if err != nil {
		t.Fatal(err)
	}
	lines := 0
	for _, l := range strings.Split(strings.TrimSpace(string(data)), "\n") {
		if strings.TrimSpace(l) != "" {
			lines++
		}
	}
	if lines == 0 || lines > alertLogKeep+2 {
		t.Fatalf("líneas en alerts.jsonl=%d, esperado <= %d", lines, alertLogKeep+2)
	}
}

func TestCollectorHelpers(t *testing.T) {
	disk := `   8       0 sda 100 0 2000 50 300 0 6000 80 0 120 200
 259       0 nvme0n1 10 0 400 5 20 0 800 9 0 14 20
 259       1 nvme0n1p2 8 0 320 4 16 0 640 7 0 11 16
   7       0 loop0 0 0 0 0 0 0 0 0 0 0 0
`
	m := parseDiskstatsMap(disk)
	if m["nvme0n1"].sectorsRead != 400 || m["nvme0n1"].ioMS != 14 {
		t.Fatalf("diskstats parse: %+v", m["nvme0n1"])
	}
	if got := pickDiskDevice(diskstatNames(m), "", func(n string) bool { return n == "nvme0n1p2" }); got != "nvme0n1" {
		t.Fatalf("pickDiskDevice=%q", got)
	}
	mountinfo := "29 1 259:2 / / rw - ext4 /dev/nvme0n1p2 rw\n30 29 0:5 / /run rw - tmpfs tmpfs rw\n"
	if got := parseMountinfoRootMajorMinor(mountinfo, "/"); got != "259:2" {
		t.Fatalf("majmin=%q", got)
	}
	got := blockDeviceNameForMajorMinor("259:2", func(string) (string, error) {
		return "/sys/devices/pci/nvme0n1/nvme0n1p2", nil
	}, func(n string) bool { return n == "nvme0n1p2" })
	if got != "nvme0n1" {
		t.Fatalf("blockDeviceName=%q", got)
	}
	netdev := `Inter-| Receive | Transmit
 face |bytes packets errs drop fifo frame compressed multicast|bytes packets errs drop fifo colls carrier compressed
    lo: 1000 1 0 0 0 0 0 0 1000 1 0 0 0 0 0 0
  eth0: 1048576 10 2 1 0 0 0 0 2097152 20 3 4 0 0 0 0
 docker0: 999 1 0 0 0 0 0 0 999 1 0 0 0 0 0 0
tailscale0: 555 1 0 0 0 0 0 0 555 1 0 0 0 0 0 0
`
	tot := sumNetCounters(parseNetDev(netdev))
	if tot.rxBytes != 1048576 || tot.txBytes != 2097152 || tot.rxErrors != 2 || tot.txDrops != 4 {
		t.Fatalf("net totals=%+v", tot)
	}
	if modeFor(time.Date(2026, 1, 1, 4, 0, 0, 0, time.Local), true, 3*60, 5*60) != "peak" {
		t.Fatal("modeFor ventana configurable falló")
	}
	if modeFor(time.Date(2026, 1, 1, 4, 0, 0, 0, time.Local), false, 3*60, 5*60) != "idle" {
		t.Fatal("modeFor debió respetar peak_enabled=false")
	}
	if !inPeakWindow(23*60+30, 23*60, 60) || !inPeakWindow(30, 23*60, 60) || inPeakWindow(12*60, 23*60, 60) {
		t.Fatal("inPeakWindow con cruce de medianoche falló")
	}
}

func TestHistoryNewMetrics(t *testing.T) {
	dir := t.TempDir()
	now := time.Date(2026, 12, 25, 12, 0, 0, 0, time.Local)
	line := `{"ts":"2026-12-25T11:59:00-05:00","t":` + ftoa(now.Add(-time.Minute).Unix()) +
		`,"mode":"idle","cpu_pct":2.5,"mem_used_mb":980,"mem_used_pct":12.4,"swap_pct":35.0,"load1":1.5,"disk_used_gb":8.6,"disk_free_gb":90.0,"disk_read_mbps":0,"disk_write_mbps":0.1,"disk_util_pct":0.2,"rapl_w":2.0,"net_rx_mbps":1.25,"net_tx_mbps":0.5,"temps_c":{"coretemp:Package id 0":50.0},"api":{"api_predict":1,"total":3,"scans":1,"api_ok":1,"api_4xx":2,"api_5xx":0,"health":2}}`
	peakT := time.Date(2026, 12, 25, 3, 10, 0, 0, time.Local)
	peakLine := `{"ts":"2026-12-25T03:10:00-05:00","t":` + ftoa(peakT.Unix()) +
		`,"mode":"peak","cpu_pct":5.0,"mem_used_mb":990,"mem_used_pct":12.6,"swap_pct":40.0,"load1":1.7,"disk_used_gb":8.7,"disk_free_gb":89.99,"disk_read_mbps":0,"disk_write_mbps":0.5,"disk_util_pct":2.0,"rapl_w":2.5,"net_rx_mbps":2.0,"net_tx_mbps":0.8,"temps_c":{"coretemp:Package id 0":55.0},"api":{"api_predict":0,"total":2,"scans":0,"api_ok":0,"api_4xx":1,"api_5xx":0,"health":2}}`
	path := filepath.Join(dir, "metrics-2026-12-25.jsonl")
	if err := os.WriteFile(path, []byte(line+"\n"+peakLine+"\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	hist, err := buildHistory(dir, "1h", now)
	if err != nil {
		t.Fatal(err)
	}
	pts := hist["points"].([]map[string]any)
	var dataPt map[string]any
	for _, p := range pts {
		if inum(p, "n") > 0 {
			dataPt = p
			break
		}
	}
	if dataPt == nil {
		t.Fatalf("sin punto con datos en %d puntos", len(pts))
	}
	if fnumOr(dataPt, "swap_pct", 0) != 35 || fnumOr(dataPt, "load1", 0) != 1.5 {
		t.Fatalf("swap/load no agregados: %+v", dataPt)
	}
	if fnumOr(dataPt, "net_rx_max_mbps", 0) != 1.25 || fnumOr(dataPt, "net_tx_max_mbps", 0) != 0.5 {
		t.Fatalf("red no agregada: %+v", dataPt)
	}
	if inum(dataPt, "api_4xx") != 2 {
		t.Fatalf("api_4xx=%v", dataPt["api_4xx"])
	}
	peaks := buildPeaks(dir, "2026-12-25", now)
	if inum(peaks, "samples") != 1 || inum(peaks, "api_4xx") != 1 || fnumOr(peaks, "swap_pct_max", 0) != 40 {
		t.Fatalf("peaks no incluyen nuevas métricas: %+v", peaks)
	}
}

func TestConfigDefaultsForLegacyJSON(t *testing.T) {
	dir := t.TempDir()
	legacy := `{"token":"abc","log_dir":"/tmp/log","state_dir":"/tmp/state","alerts":{"enabled":true,"temp_high_c":80}}`
	path := filepath.Join(dir, "config.json")
	if err := os.WriteFile(path, []byte(legacy), 0o600); err != nil {
		t.Fatal(err)
	}
	cfg, err := loadConfig(path)
	if err != nil {
		t.Fatal(err)
	}
	if cfg.Alerts.TempHighC != 80 {
		t.Fatalf("temp_high_c=%v", cfg.Alerts.TempHighC)
	}
	if cfg.Alerts.SwapHighPct != 80 || cfg.Alerts.StaleMinutes != 5 || cfg.Alerts.SustainedSamples != 1 {
		t.Fatalf("defaults nuevos no aplicados: %+v", cfg.Alerts)
	}
	if len(cfg.DiskMounts) != 1 || cfg.DiskMounts[0] != "/" {
		t.Fatalf("disk_mounts default=%v", cfg.DiskMounts)
	}
	if cfg.Alerts.QuietStart != "23:00" || cfg.Alerts.QuietEnd != "08:00" || !cfg.Alerts.QuietAllowCritical {
		t.Fatalf("quiet defaults=%+v", cfg.Alerts)
	}
}

func TestPowerStateAutodetect(t *testing.T) {
	base := t.TempDir()
	mustWrite := func(rel, content string) {
		p := filepath.Join(base, rel)
		if err := os.MkdirAll(filepath.Dir(p), 0o700); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(p, []byte(content), 0o600); err != nil {
			t.Fatal(err)
		}
	}
	mustWrite("ACAD/type", "Mains\n")
	mustWrite("ACAD/online", "0\n")
	mustWrite("BAT1/type", "Battery\n")
	mustWrite("BAT1/capacity", "17\n")
	mustWrite("BAT1/status", "Discharging\n")
	ac, status, cap := readPowerStateAt(base)
	if ac == nil || *ac {
		t.Fatalf("AC online=%v, quiero false", ac)
	}
	if cap == nil || *cap != 17 || status != "Discharging" {
		t.Fatalf("batería status=%q capacity=%v", status, cap)
	}
}

func TestStatusHandlerIncludesMonitor(t *testing.T) {
	e, cfg := newTestEngine(t)
	e.SetLatest(map[string]any{
		"ts": time.Now().Format(time.RFC3339), "t": float64(time.Now().Unix()),
		"cpu_pct": 5.0,
	})
	api := NewAPIServer(cfg, e, e.push)
	req := httptest.NewRequest("GET", "/api/v1/status", nil)
	req.Header.Set("Authorization", "Bearer x")
	rr := httptest.NewRecorder()
	api.Handler().ServeHTTP(rr, req)
	if rr.Code != 200 {
		t.Fatalf("status=%d body=%s", rr.Code, rr.Body.String())
	}
	var body map[string]any
	if err := json.Unmarshal(rr.Body.Bytes(), &body); err != nil {
		t.Fatal(err)
	}
	mon, ok := body["monitor"].(map[string]any)
	if !ok {
		t.Fatalf("falta monitor en /status: %v", body)
	}
	if stale, _ := mon["stale"].(bool); stale {
		t.Fatalf("monitor no debería estar stale: %v", mon)
	}
	if _, ok := mon["age_seconds"]; !ok {
		t.Fatalf("falta age_seconds: %v", mon)
	}
}

func TestHistoryGapsContiguous(t *testing.T) {
	dir := t.TempDir()
	now := time.Date(2026, 12, 25, 12, 0, 30, 0, time.Local)
	var lines []string
	// 1h/60s = 60-61 buckets. Muestras en 2 buckets consecutivos y una separada.
	for _, offset := range []int{600, 540, 0} {
		ts := now.Add(-time.Duration(offset) * time.Second)
		lines = append(lines, `{"ts":"`+ts.Format(time.RFC3339)+`","t":`+strconv.FormatInt(ts.Unix(), 10)+
			`,"mode":"idle","cpu_pct":1.0,"mem_used_mb":100,"mem_used_pct":10,"disk_free_gb":50,"disk_used_pct":10}`)
	}
	path := filepath.Join(dir, "metrics-2026-12-25.jsonl")
	if err := os.WriteFile(path, []byte(strings.Join(lines, "\n")+"\n"), 0o600); err != nil {
		t.Fatal(err)
	}
	hist, err := buildHistory(dir, "1h", now)
	if err != nil {
		t.Fatal(err)
	}
	pts := hist["points"].([]map[string]any)
	if len(pts) != 60 && len(pts) != 61 {
		t.Fatalf("puntos=%d", len(pts))
	}
	gapSeen := false
	for i, p := range pts {
		if i > 0 {
			prev := pts[i-1]["t"].(float64)
			cur := p["t"].(float64)
			if cur-prev != 60 {
				t.Fatalf("hueco temporal entre %v y %v", prev, cur)
			}
		}
		if g, _ := p["gap"].(bool); g {
			gapSeen = true
			if _, hasCPU := p["cpu_pct"]; hasCPU {
				t.Fatalf("punto gap no debería traer métricas: %+v", p)
			}
		}
	}
	if !gapSeen {
		t.Fatal("debían aparecer puntos gap")
	}
}

func TestQuietHours(t *testing.T) {
	cfg := defaultConfig().Alerts
	tLate := time.Date(2026, 12, 25, 23, 30, 0, 0, time.Local)
	tMorning := time.Date(2026, 12, 26, 7, 30, 0, 0, time.Local)
	tEdge := time.Date(2026, 12, 26, 8, 0, 0, 0, time.Local)
	tNoon := time.Date(2026, 12, 26, 12, 0, 0, 0, time.Local)
	if !cfg.shouldSilence(tLate, "warning") || !cfg.shouldSilence(tLate, "info") ||
		!cfg.shouldSilence(tMorning, "warning") {
		t.Fatal("warning/info deberían silenciarse de noche")
	}
	if cfg.shouldSilence(tLate, "critical") {
		t.Fatal("critical debería permitirse por defecto")
	}
	if cfg.shouldSilence(tEdge, "warning") || cfg.shouldSilence(tNoon, "warning") {
		t.Fatal("fuera de la ventana no debe silenciar")
	}
	disabled := cfg
	disabled.QuietStart, disabled.QuietEnd = "", ""
	if disabled.shouldSilence(tLate, "warning") {
		t.Fatal("quiet hours vacías deben estar desactivadas")
	}
	strict := cfg
	strict.QuietAllowCritical = false
	if !strict.shouldSilence(tLate, "critical") {
		t.Fatal("quiet_allow_critical=false debe silenciar critical")
	}
	// Ventana que cruza medianoche por el otro lado (ej. 22:00-01:00)
	wrap := cfg
	wrap.QuietStart, wrap.QuietEnd = "22:00", "01:00"
	if !wrap.shouldSilence(time.Date(2026, 12, 26, 0, 30, 0, 0, time.Local), "warning") ||
		wrap.shouldSilence(time.Date(2026, 12, 26, 1, 0, 0, 0, time.Local), "warning") {
		t.Fatal("ventana nocturna con cruce de medianoche incorrecta")
	}
}

func TestQuietHoursSuppressAndDeferNotification(t *testing.T) {
	e, _ := newTestEngine(t)
	e.cfg.Alerts.QuietStart = "23:00"
	e.cfg.Alerts.QuietEnd = "07:00"
	late := time.Date(2026, 12, 25, 23, 30, 0, 0, time.Local)
	e.nowFn = func() time.Time { return late }
	ch, cancel := e.SubscribeEvents()
	defer cancel()
	warning := map[string]any{
		"ts": late.Format(time.RFC3339), "t": float64(late.Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 95.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
	}
	e.ProcessSample(warning)
	if !activeKeys(e)["memory"] {
		t.Fatal("la alerta warning debe quedar activa aunque se silencie la notificación")
	}
	if len(ch) != 0 {
		t.Fatal("no debería emitirse notificación SSE en horas de silencio")
	}
	// El evento queda registrado en el historial
	foundLogged := false
	for _, ev := range e.RecentEvents(10) {
		if ev.Key == "memory" && ev.Type == "alert" {
			foundLogged = true
		}
	}
	if !foundLogged {
		t.Fatal("el evento silenciado debe quedar en el historial")
	}
	// Crítico sí notifica de noche
	critical := map[string]any{
		"ts": late.Add(time.Minute).Format(time.RFC3339), "t": float64(late.Add(time.Minute).Unix()),
		"cpu_pct": 96.0, "mem_used_pct": 95.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
	}
	e.nowFn = func() time.Time { return late.Add(time.Minute) }
	e.ProcessSample(critical)
	if len(ch) == 0 {
		t.Fatal("una alerta crítica debe notificarse durante horas de silencio")
	}
	<-ch
	// Al terminar las horas de silencio, la alerta warning activa se notifica una vez
	morning := time.Date(2026, 12, 26, 7, 1, 0, 0, time.Local)
	e.nowFn = func() time.Time { return morning }
	e.ProcessSample(map[string]any{
		"ts": morning.Format(time.RFC3339), "t": float64(morning.Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 95.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
	})
	gotMemory := false
	for len(ch) > 0 {
		ev := <-ch
		if ev.Key == "memory" && ev.Title == "Memoria alta" {
			gotMemory = true
		}
	}
	if !gotMemory {
		t.Fatal("la alerta activa debe notificarse al salir de horas de silencio")
	}
}

func TestSystemdFailedAlert(t *testing.T) {
	e, _ := newTestEngine(t)
	sample := map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(time.Now().Unix()),
		"cpu_pct": 10.0, "mem_used_pct": 20.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
		"systemd_failed_units": []any{"foo.service", "bar.timer"},
	}
	e.ProcessSample(sample)
	keys := activeKeys(e)
	if !keys["systemd_failed"] {
		t.Fatalf("falta alerta systemd_failed: %v", keys)
	}
	foundHint := false
	for _, ev := range e.RecentEvents(10) {
		if ev.Key == "systemd_failed" && strings.Contains(ev.Message, "systemctl --failed --no-pager") {
			foundHint = true
		}
	}
	if !foundHint {
		t.Fatalf("la alerta systemd_failed debe indicar cómo revisar las unidades: %+v", e.RecentEvents(10))
	}
	sample["systemd_failed_units"] = []any{}
	sample["t"] = float64(time.Now().Unix() + 60)
	e.ProcessSample(sample)
	if activeKeys(e)["systemd_failed"] {
		t.Fatal("systemd_failed debe resolverse sin unidades fallidas")
	}
}

func TestUpdateConfigAndReloadEndpointAuth(t *testing.T) {
	e, cfg := newTestEngine(t)
	newCfg := cfg
	newCfg.Alerts.CPUHighPct = 50
	newCfg.Alerts.QuietStart = "22:00"
	newCfg.ServerName = "Nuevo"
	newCfg.Token = "new-token"
	newCfg.RetentionDays = 60
	newCfg.PeakStart = "03:00"
	newCfg.Listen = "0.0.0.0:9999"
	e.UpdateConfig(newCfg)
	if e.cfg.Alerts.CPUHighPct != 50 || e.cfg.Alerts.QuietStart != "22:00" {
		t.Fatalf("engine no recargó alertas: %+v", e.cfg.Alerts)
	}
	if e.cfg.Listen != cfg.Listen || e.cfg.LogDir != cfg.LogDir || e.cfg.StateDir != cfg.StateDir {
		t.Fatalf("engine no debe cambiar listen/log_dir/state_dir: %+v", e.cfg)
	}
	e.cfg.Alerts.QuietStart = ""
	e.cfg.Alerts.QuietEnd = ""
	e.nowFn = func() time.Time { return time.Date(2026, 12, 25, 12, 0, 0, 0, time.Local) }
	e.ProcessSample(map[string]any{
		"ts": "2026-12-25T12:00:00-05:00", "t": float64(e.nowFn().Unix()),
		"cpu_pct": 60.0, "mem_used_pct": 20.0, "disk_free_gb": 90.0, "disk_used_pct": 10.0,
	})
	if !activeKeys(e)["cpu"] {
		t.Fatal("el nuevo umbral cpu_high_pct=50 no se aplicó")
	}

	api := NewAPIServer(cfg, e, e.push)
	oldReq := httptest.NewRequest("GET", "/api/v1/info", nil)
	oldReq.Header.Set("Authorization", "Bearer x")
	oldRR := httptest.NewRecorder()
	api.Handler().ServeHTTP(oldRR, oldReq)
	if oldRR.Code != 200 {
		t.Fatalf("token viejo debería funcionar antes de recargar: %d", oldRR.Code)
	}
	api.UpdateConfig(newCfg)
	newReq := httptest.NewRequest("GET", "/api/v1/info", nil)
	newReq.Header.Set("Authorization", "Bearer new-token")
	newRR := httptest.NewRecorder()
	api.Handler().ServeHTTP(newRR, newReq)
	if newRR.Code != 200 {
		t.Fatalf("token nuevo debería funcionar tras recargar: %d body=%s", newRR.Code, newRR.Body.String())
	}
	var info map[string]any
	if err := json.Unmarshal(newRR.Body.Bytes(), &info); err != nil {
		t.Fatal(err)
	}
	if info["retention_days"].(float64) != 60 || info["peak_start"] != "03:00" || info["name"] != "Nuevo" {
		t.Fatalf("info no actualizada tras recarga: %+v", info)
	}
	if info["quiet_start"] != "22:00" {
		t.Fatalf("quiet_start no actualizado: %+v", info)
	}
	oldReq2 := httptest.NewRequest("GET", "/api/v1/info", nil)
	oldReq2.Header.Set("Authorization", "Bearer x")
	oldRR2 := httptest.NewRecorder()
	api.Handler().ServeHTTP(oldRR2, oldReq2)
	if oldRR2.Code != 401 {
		t.Fatalf("token viejo debería quedar rechazado: %d", oldRR2.Code)
	}
	if api.configSnapshot().Listen != cfg.Listen || api.configSnapshot().LogDir != cfg.LogDir {
		t.Fatalf("no debe cambiar listen/log_dir en recarga: %+v", api.configSnapshot())
	}
}

func TestSecurityAlertIngest(t *testing.T) {
	e, cfg := newTestEngine(t)
	e.cfg.Alerts.QuietStart, e.cfg.Alerts.QuietEnd = "23:00", "07:00"
	e.nowFn = func() time.Time { return time.Date(2026, 12, 28, 4, 30, 0, 0, time.Local) }
	api := NewAPIServer(cfg, e, e.push)
	ch, cancel := e.SubscribeEvents()
	defer cancel()

	body := `{"key":"aide","severity":"critical","title":"AIDE: cambios detectados","message":"2 archivos modificados"}`

	rr := httptest.NewRecorder()
	api.Handler().ServeHTTP(rr, httptest.NewRequest("POST", "/api/v1/alerts/security", strings.NewReader(body)))
	if rr.Code != 401 {
		t.Fatalf("sin token status=%d, quiero 401", rr.Code)
	}

	req := httptest.NewRequest("POST", "/api/v1/alerts/security", strings.NewReader(body))
	req.Header.Set("Authorization", "Bearer x")
	rr = httptest.NewRecorder()
	api.Handler().ServeHTTP(rr, req)
	if rr.Code != 201 {
		t.Fatalf("status=%d body=%s", rr.Code, rr.Body.String())
	}
	var ev AlertEvent
	if err := json.Unmarshal(rr.Body.Bytes(), &ev); err != nil {
		t.Fatal(err)
	}
	if ev.Type != "security" || ev.Key != "aide" || ev.Severity != "critical" || ev.ID == "" {
		t.Fatalf("evento inesperado: %+v", ev)
	}
	select {
	case got := <-ch:
		if got.ID != ev.ID || got.Type != "security" {
			t.Fatalf("evento SSE inesperado: %+v", got)
		}
	case <-time.After(time.Second):
		t.Fatal("el evento de seguridad debe notificarse por SSE aunque sea hora de silencio")
	}

	raw, err := os.ReadFile(filepath.Join(cfg.StateDir, "alerts.jsonl"))
	if err != nil || !strings.Contains(string(raw), `"type":"security"`) {
		t.Fatalf("evento no persistido en alerts.jsonl: %v", err)
	}
	alReq := httptest.NewRequest("GET", "/api/v1/alerts?limit=5", nil)
	alReq.Header.Set("Authorization", "Bearer x")
	alRR := httptest.NewRecorder()
	api.Handler().ServeHTTP(alRR, alReq)
	var alerts struct {
		Events []AlertEvent `json:"events"`
	}
	if err := json.Unmarshal(alRR.Body.Bytes(), &alerts); err != nil {
		t.Fatal(err)
	}
	if len(alerts.Events) == 0 || alerts.Events[0].ID != ev.ID || alerts.Events[0].Type != "security" {
		t.Fatalf("evento no visible en /api/v1/alerts: %+v", alerts.Events)
	}

	for _, bad := range []string{
		`{`,
		`{"key":"","severity":"critical","title":"t","message":"m"}`,
		`{"key":"aide","severity":"urgent","title":"t","message":"m"}`,
		`{"key":"aide","severity":"critical","title":"","message":"m"}`,
		`{"key":"aide","severity":"critical","title":"t","message":""}`,
	} {
		req := httptest.NewRequest("POST", "/api/v1/alerts/security", strings.NewReader(bad))
		req.Header.Set("Authorization", "Bearer x")
		rr := httptest.NewRecorder()
		api.Handler().ServeHTTP(rr, req)
		if rr.Code != 400 {
			t.Errorf("payload %s -> %d, quiero 400", bad, rr.Code)
		}
	}
	req = httptest.NewRequest("GET", "/api/v1/alerts/security", nil)
	req.Header.Set("Authorization", "Bearer x")
	rr = httptest.NewRecorder()
	api.Handler().ServeHTTP(rr, req)
	if rr.Code != 405 {
		t.Fatalf("GET -> %d, quiero 405", rr.Code)
	}
}

func ftoa(v int64) string {
	return strconv.FormatInt(v, 10)
}
