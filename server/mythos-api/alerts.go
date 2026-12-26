package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"log"
	"os"
	"path/filepath"
	"sort"
	"sync"
	"time"
)

type AlertEvent struct {
	ID        string  `json:"id"`
	Ts        string  `json:"ts"`
	Type      string  `json:"type"` // alert | resolved | peak_summary
	Key       string  `json:"key"`
	Severity  string  `json:"severity"`
	Title     string  `json:"title"`
	Message   string  `json:"message"`
	Value     float64 `json:"value,omitempty"`
	Threshold float64 `json:"threshold,omitempty"`
}

type activeAlert struct {
	Key         string  `json:"key"`
	Severity    string  `json:"severity"`
	Title       string  `json:"title"`
	Message     string  `json:"message"`
	Value       float64 `json:"value"`
	Threshold   float64 `json:"threshold"`
	Since       string  `json:"since"`
	SinceT      float64 `json:"since_t"`
	LastNotifyT float64 `json:"last_notified_t"`
}

type alertState struct {
	Active          map[string]*activeAlert `json:"active"`
	LastNotified    map[string]float64      `json:"last_notified"`
	LastSummaryDate string                  `json:"last_summary_date"`
}

type AlertEngine struct {
	cfg        Config
	push       *PushManager
	mu         sync.Mutex
	state      alertState
	events     []AlertEvent
	latest     map[string]any
	latestT    float64
	eventsPath string
	statePath  string
	subs       map[chan AlertEvent]struct{}
}

type alertCondition struct {
	Key       string
	Severity  string
	Title     string
	Message   string
	Value     float64
	Threshold float64
}

func NewAlertEngine(cfg Config, push *PushManager) *AlertEngine {
	e := &AlertEngine{
		cfg:        cfg,
		push:       push,
		eventsPath: filepath.Join(cfg.StateDir, "alerts.jsonl"),
		statePath:  filepath.Join(cfg.StateDir, "alerts_state.json"),
		subs:       map[chan AlertEvent]struct{}{},
	}
	e.state = alertState{Active: map[string]*activeAlert{}, LastNotified: map[string]float64{}}
	if data, err := os.ReadFile(e.statePath); err == nil {
		var st alertState
		if json.Unmarshal(data, &st) == nil {
			if st.Active == nil {
				st.Active = map[string]*activeAlert{}
			}
			if st.LastNotified == nil {
				st.LastNotified = map[string]float64{}
			}
			e.state = st
		}
	}
	if f, err := os.Open(e.eventsPath); err == nil {
		sc := bufio.NewScanner(f)
		sc.Buffer(make([]byte, 64*1024), 256*1024)
		for sc.Scan() {
			var ev AlertEvent
			if json.Unmarshal(sc.Bytes(), &ev) == nil {
				e.events = append(e.events, ev)
			}
		}
		f.Close()
		if len(e.events) > 200 {
			e.events = e.events[len(e.events)-200:]
		}
	}
	return e
}

func (e *AlertEngine) saveStateLocked() {
	if err := os.MkdirAll(e.cfg.StateDir, 0o750); err != nil {
		return
	}
	data, err := json.MarshalIndent(e.state, "", "  ")
	if err != nil {
		return
	}
	tmp := e.statePath + ".tmp"
	if os.WriteFile(tmp, data, 0o600) == nil {
		_ = os.Rename(tmp, e.statePath)
	}
}

func (e *AlertEngine) appendEventLocked(ev AlertEvent) {
	e.events = append(e.events, ev)
	if len(e.events) > 200 {
		e.events = e.events[len(e.events)-200:]
	}
	if err := os.MkdirAll(e.cfg.StateDir, 0o750); err != nil {
		return
	}
	f, err := os.OpenFile(e.eventsPath, os.O_CREATE|os.O_APPEND|os.O_WRONLY, 0o600)
	if err != nil {
		return
	}
	defer f.Close()
	line, _ := json.Marshal(ev)
	_, _ = f.Write(append(line, '\n'))
}

func (e *AlertEngine) conditions(sample map[string]any) map[string]alertCondition {
	out := map[string]alertCondition{}
	ac := e.cfg.Alerts
	if !ac.Enabled {
		return out
	}
	for sensor, v := range mapFloat(sample, "temps_c") {
		if v >= ac.TempHighC {
			sev := "warning"
			if v >= ac.TempHighC+5 {
				sev = "critical"
			}
			out["temp:"+sensor] = alertCondition{
				Key: "temp:" + sensor, Severity: sev, Title: "Temperatura alta",
				Message: fmt.Sprintf("%s a %.1f °C (umbral %.0f °C)", sensor, v, ac.TempHighC),
				Value:   v, Threshold: ac.TempHighC,
			}
		}
	}
	if v, ok := fnum(sample, "cpu_pct"); ok && v >= ac.CPUHighPct {
		out["cpu"] = alertCondition{
			Key: "cpu", Severity: "critical", Title: "CPU al máximo",
			Message: fmt.Sprintf("CPU al %.1f%% (umbral %.0f%%)", v, ac.CPUHighPct),
			Value:   v, Threshold: ac.CPUHighPct,
		}
	}
	if v, ok := fnum(sample, "mem_used_pct"); ok && v >= ac.MemHighPct {
		out["memory"] = alertCondition{
			Key: "memory", Severity: "warning", Title: "Memoria alta",
			Message: fmt.Sprintf("RAM al %.1f%% (umbral %.0f%%)", v, ac.MemHighPct),
			Value:   v, Threshold: ac.MemHighPct,
		}
	}
	if v, ok := fnum(sample, "disk_used_pct"); ok && v >= ac.DiskUsedPct {
		out["disk_used"] = alertCondition{
			Key: "disk_used", Severity: "warning", Title: "Disco casi lleno",
			Message: fmt.Sprintf("Disco / al %.1f%% (umbral %.0f%%)", v, ac.DiskUsedPct),
			Value:   v, Threshold: ac.DiskUsedPct,
		}
	}
	if v, ok := fnum(sample, "disk_free_gb"); ok && v <= ac.DiskFreeMinGB {
		out["disk_free"] = alertCondition{
			Key: "disk_free", Severity: "critical", Title: "Poco espacio libre",
			Message: fmt.Sprintf("Quedan %.2f GB libres (umbral <= %.1f GB)", v, ac.DiskFreeMinGB),
			Value:   v, Threshold: ac.DiskFreeMinGB,
		}
	}
	if api, ok := sample["api"].(map[string]any); ok {
		if n := inum(api, "api_5xx"); n > 0 {
			out["service_api_5xx"] = alertCondition{
				Key: "service_api_5xx", Severity: "warning", Title: "Errores 5xx en la API del servicio",
				Message: fmt.Sprintf("%d respuestas 5xx de la API en el último intervalo", n),
				Value:   float64(n), Threshold: 0,
			}
		}
	}
	return out
}

func (e *AlertEngine) ProcessSample(sample map[string]any) {
	e.mu.Lock()
	t, _ := recordTime(sample)
	if t > 0 {
		e.latestT = t
	}
	e.latest = sample
	if !e.cfg.Alerts.Enabled {
		e.mu.Unlock()
		return
	}
	now := time.Now()
	conds := e.conditions(sample)
	ts, _ := sample["ts"].(string)
	if ts == "" {
		ts = now.Format(time.RFC3339)
	}
	cooldown := float64(e.cfg.Alerts.CooldownMinutes) * 60
	if cooldown <= 0 {
		cooldown = 1800
	}
	var notify []AlertEvent
	for _, key := range sortedConditionKeys(conds) {
		cond := conds[key]
		if cur, exists := e.state.Active[key]; exists {
			cur.Value = cond.Value
			cur.Message = cond.Message
			cur.Severity = cond.Severity
			continue
		}
		al := &activeAlert{
			Key: cond.Key, Severity: cond.Severity, Title: cond.Title, Message: cond.Message,
			Value: cond.Value, Threshold: cond.Threshold, Since: ts, SinceT: float64(now.Unix()),
		}
		e.state.Active[key] = al
		ev := AlertEvent{
			ID: makeEventID(), Ts: ts, Type: "alert", Key: key, Severity: cond.Severity,
			Title: cond.Title, Message: cond.Message, Value: cond.Value, Threshold: cond.Threshold,
		}
		e.appendEventLocked(ev)
		last := e.state.LastNotified[key]
		if now.Unix()-int64(last) >= int64(cooldown) || last == 0 {
			e.state.LastNotified[key] = float64(now.Unix())
			al.LastNotifyT = float64(now.Unix())
			notify = append(notify, ev)
		}
	}
	activeKeys := make([]string, 0, len(e.state.Active))
	for k := range e.state.Active {
		activeKeys = append(activeKeys, k)
	}
	sort.Strings(activeKeys)
	for _, key := range activeKeys {
		if _, still := conds[key]; still {
			continue
		}
		cur := e.state.Active[key]
		delete(e.state.Active, key)
		if e.cfg.Alerts.NotifyResolve {
			ev := AlertEvent{
				ID: makeEventID(), Ts: ts, Type: "resolved", Key: key, Severity: "info",
				Title: cur.Title + " (resuelta)", Message: "Condición normalizada: " + cur.Title,
			}
			e.appendEventLocked(ev)
			notify = append(notify, ev)
		}
	}
	e.saveStateLocked()
	e.mu.Unlock()
	for _, ev := range notify {
		e.push.Broadcast(e.cfg.ServerID, e.cfg.ServerName, ev)
		e.broadcastEvent(ev)
	}
}

func (e *AlertEngine) broadcastEvent(ev AlertEvent) {
	e.mu.Lock()
	defer e.mu.Unlock()
	for ch := range e.subs {
		select {
		case ch <- ev:
		default:
		}
	}
}

func (e *AlertEngine) SubscribeEvents() (<-chan AlertEvent, func()) {
	ch := make(chan AlertEvent, 8)
	e.mu.Lock()
	e.subs[ch] = struct{}{}
	e.mu.Unlock()
	cancel := func() {
		e.mu.Lock()
		defer e.mu.Unlock()
		if _, ok := e.subs[ch]; ok {
			delete(e.subs, ch)
			close(ch)
		}
	}
	return ch, cancel
}

func sortedConditionKeys(m map[string]alertCondition) []string {
	keys := make([]string, 0, len(m))
	for k := range m {
		keys = append(keys, k)
	}
	sort.Strings(keys)
	return keys
}

func (e *AlertEngine) ActiveAlerts() []activeAlert {
	e.mu.Lock()
	defer e.mu.Unlock()
	out := make([]activeAlert, 0, len(e.state.Active))
	for _, a := range e.state.Active {
		out = append(out, *a)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].SinceT < out[j].SinceT })
	return out
}

func (e *AlertEngine) RecentEvents(limit int) []AlertEvent {
	e.mu.Lock()
	defer e.mu.Unlock()
	if limit <= 0 || limit > len(e.events) {
		limit = len(e.events)
	}
	out := make([]AlertEvent, 0, limit)
	for i := len(e.events) - 1; i >= 0 && len(out) < limit; i-- {
		out = append(out, e.events[i])
	}
	return out
}

func (e *AlertEngine) Latest() map[string]any {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.latest
}

func (e *AlertEngine) SetLatest(sample map[string]any) {
	e.mu.Lock()
	defer e.mu.Unlock()
	e.latest = sample
	if t, ok := recordTime(sample); ok {
		e.latestT = t
	}
}

func (e *AlertEngine) maybePeakSummary(now time.Time) {
	if !e.cfg.Alerts.Enabled || !e.cfg.Alerts.PeakSummary || !e.cfg.PeakEnabled {
		return
	}
	loc := now.In(time.Local)
	if loc.Hour()*60+loc.Minute() < e.cfg.PeakEndMin() {
		return
	}
	day := loc.Format("2006-01-02")
	e.mu.Lock()
	last := e.state.LastSummaryDate
	e.mu.Unlock()
	if last == day {
		return
	}
	peaks := buildPeaksWindow(e.cfg.LogDir, day, now, e.cfg.PeakStartMin(), e.cfg.PeakEndMin())
	samples := inum(peaks, "samples")
	if samples == 0 {
		return
	}
	tempPart := "temp n/d"
	if v, ok := fnum(peaks, "temp_max_c"); ok {
		tempPart = fmt.Sprintf("temp máx %.1f °C", v)
	}
	msg := fmt.Sprintf(
		"Pico 02:50-03:50: CPU máx %.1f%% (prom %.2f%%), disco escritura máx %.2f MB/s (util %.1f%%), %s, RAM máx %.0f MB; API predict %d, health %d, scans %d",
		fnumOr(peaks, "cpu_max_pct", 0), fnumOr(peaks, "cpu_avg_pct", 0),
		fnumOr(peaks, "disk_write_max_mbps", 0), fnumOr(peaks, "disk_util_max_pct", 0),
		tempPart, fnumOr(peaks, "mem_max_mb", 0),
		inum(peaks, "api_predict"), inum(peaks, "api_health"), inum(peaks, "api_scans"),
	)
	ev := AlertEvent{
		ID: makeEventID(), Ts: now.Format(time.RFC3339), Type: "peak_summary",
		Key: "peak:" + day, Severity: "info", Title: "Resumen del pico 03:00",
		Message: msg,
	}
	e.mu.Lock()
	e.state.LastSummaryDate = day
	e.appendEventLocked(ev)
	e.saveStateLocked()
	e.mu.Unlock()
	e.push.Broadcast(e.cfg.ServerID, e.cfg.ServerName, ev)
	e.broadcastEvent(ev)
	log.Printf("resumen pico %s enviado (%d muestras)", day, samples)
}

func fnumOr(m map[string]any, key string, def float64) float64 {
	if v, ok := fnum(m, key); ok {
		return v
	}
	return def
}

func (e *AlertEngine) TickPeakSummary(now time.Time) {
	e.maybePeakSummary(now)
}
