package main

import (
	"os"
	"path/filepath"
	"strconv"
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
	if len(pts) != 1 {
		t.Fatalf("puntos=%d, quiero 1", len(pts))
	}
	if pts[0]["cpu_pct"].(float64) != 2.5 {
		t.Fatalf("cpu=%v", pts[0]["cpu_pct"])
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

func ftoa(v int64) string {
	return strconv.FormatInt(v, 10)
}
