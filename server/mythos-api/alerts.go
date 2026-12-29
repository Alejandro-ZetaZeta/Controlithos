package main

import (
	"bufio"
	"encoding/json"
	"fmt"
	"log"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strings"
	"sync"
	"time"
)

const alertLogKeep = 100

var alertLogMaxBytes int64 = 1 << 20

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
	Sustain         map[string]int          `json:"sustain"`
	BootID          string                  `json:"boot_id"`
}

type AlertEngine struct {
	cfg        Config
	push       *PushManager
	mu         sync.Mutex
	state      alertState
	events     []AlertEvent
	latest     map[string]any
	latestT    float64
	startedAt  time.Time
	nowFn      func() time.Time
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
		startedAt:  time.Now(),
		nowFn:      time.Now,
		eventsPath: filepath.Join(cfg.StateDir, "alerts.jsonl"),
		statePath:  filepath.Join(cfg.StateDir, "alerts_state.json"),
		subs:       map[chan AlertEvent]struct{}{},
	}
	e.state = alertState{Active: map[string]*activeAlert{}, LastNotified: map[string]float64{}, Sustain: map[string]int{}}
	if data, err := os.ReadFile(e.statePath); err == nil {
		var st alertState
		if json.Unmarshal(data, &st) == nil {
			if st.Active == nil {
				st.Active = map[string]*activeAlert{}
			}
			if st.LastNotified == nil {
				st.LastNotified = map[string]float64{}
			}
			if st.Sustain == nil {
				st.Sustain = map[string]int{}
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

func (e *AlertEngine) UpdateConfig(cfg Config) {
	e.mu.Lock()
	defer e.mu.Unlock()
	cfg.Listen = e.cfg.Listen
	cfg.LogDir = e.cfg.LogDir
	cfg.StateDir = e.cfg.StateDir
	e.cfg = cfg
}

func (e *AlertEngine) now() time.Time {
	if e.nowFn != nil {
		return e.nowFn()
	}
	return time.Now()
}

func stringListValue(raw any) []string {
	switch v := raw.(type) {
	case []string:
		return append([]string(nil), v...)
	case []any:
		out := make([]string, 0, len(v))
		for _, item := range v {
			if s, ok := item.(string); ok && strings.TrimSpace(s) != "" {
				out = append(out, s)
			}
		}
		return out
	}
	return nil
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
	line, _ := json.Marshal(ev)
	_, _ = f.Write(append(line, '\n'))
	_ = f.Close()
	if st, err := os.Stat(e.eventsPath); err == nil && st.Size() > alertLogMaxBytes {
		e.rotateEventsLocked()
	}
}

func (e *AlertEngine) rotateEventsLocked() {
	keep := e.events
	if len(keep) > alertLogKeep {
		keep = keep[len(keep)-alertLogKeep:]
	}
	tmp := e.eventsPath + ".tmp"
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_TRUNC|os.O_WRONLY, 0o600)
	if err != nil {
		return
	}
	w := bufio.NewWriter(f)
	for _, ev := range keep {
		line, _ := json.Marshal(ev)
		_, _ = w.Write(append(line, '\n'))
	}
	_ = w.Flush()
	_ = f.Close()
	if err := os.Rename(tmp, e.eventsPath); err == nil {
		e.events = append([]AlertEvent(nil), keep...)
	}
}

func subMap(m map[string]any, key string) map[string]any {
	raw, ok := m[key]
	if !ok || raw == nil {
		return nil
	}
	out, ok := raw.(map[string]any)
	if !ok {
		return nil
	}
	return out
}

func mountAlertKey(prefix, mount string) string {
	if mount == "/" || mount == "" {
		return prefix
	}
	return prefix + ":" + mount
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
	if v, ok := fnum(sample, "cpu_pct"); ok && ac.CPUHighPct > 0 && v >= ac.CPUHighPct {
		out["cpu"] = alertCondition{
			Key: "cpu", Severity: "critical", Title: "CPU al máximo",
			Message: fmt.Sprintf("CPU al %.1f%% (umbral %.0f%%)", v, ac.CPUHighPct),
			Value:   v, Threshold: ac.CPUHighPct,
		}
	}
	if v, ok := fnum(sample, "mem_used_pct"); ok && ac.MemHighPct > 0 && v >= ac.MemHighPct {
		out["memory"] = alertCondition{
			Key: "memory", Severity: "warning", Title: "Memoria alta",
			Message: fmt.Sprintf("RAM al %.1f%% (umbral %.0f%%)", v, ac.MemHighPct),
			Value:   v, Threshold: ac.MemHighPct,
		}
	}
	if v, ok := fnum(sample, "swap_pct"); ok && ac.SwapHighPct > 0 && v >= ac.SwapHighPct {
		out["swap"] = alertCondition{
			Key: "swap", Severity: "warning", Title: "Swap alta",
			Message: fmt.Sprintf("Swap al %.1f%% (umbral %.0f%%)", v, ac.SwapHighPct),
			Value:   v, Threshold: ac.SwapHighPct,
		}
	}
	if ac.IoWaitHighPct > 0 {
		if v, ok := fnum(sample, "iowait_pct"); ok && v >= ac.IoWaitHighPct {
			out["iowait"] = alertCondition{
				Key: "iowait", Severity: "warning", Title: "iowait alto",
				Message: fmt.Sprintf("iowait al %.1f%% (umbral %.0f%%)", v, ac.IoWaitHighPct),
				Value:   v, Threshold: ac.IoWaitHighPct,
			}
		}
	}
	if ac.LoadHighPerCPU > 0 {
		if v, ok := fnum(sample, "load1"); ok {
			limit := ac.LoadHighPerCPU * float64(max(runtime.NumCPU(), 1))
			if v >= limit {
				out["load"] = alertCondition{
					Key: "load", Severity: "warning", Title: "Carga alta",
					Message: fmt.Sprintf("Carga 1 min %.2f (umbral %.2f para %d CPU)", v, limit, max(runtime.NumCPU(), 1)),
					Value:   v, Threshold: limit,
				}
			}
		}
	}
	if ac.DiskUtilHighPct > 0 {
		if v, ok := fnum(sample, "disk_util_pct"); ok && v >= ac.DiskUtilHighPct {
			out["disk_util"] = alertCondition{
				Key: "disk_util", Severity: "warning", Title: "Disco saturado",
				Message: fmt.Sprintf("Utilización de disco %.1f%% (umbral %.0f%%)", v, ac.DiskUtilHighPct),
				Value:   v, Threshold: ac.DiskUtilHighPct,
			}
		}
	}
	disks := subMap(sample, "filesystems")
	if len(disks) == 0 {
		disks = map[string]any{"/": map[string]any{
			"used_pct": sample["disk_used_pct"], "free_gb": sample["disk_free_gb"],
		}}
	}
	for mp, raw := range disks {
		dm, ok := raw.(map[string]any)
		if !ok {
			continue
		}
		if v, ok := fnum(dm, "used_pct"); ok && ac.DiskUsedPct > 0 && v >= ac.DiskUsedPct {
			key := mountAlertKey("disk_used", mp)
			out[key] = alertCondition{
				Key: key, Severity: "warning", Title: "Disco casi lleno",
				Message: fmt.Sprintf("Disco %s al %.1f%% (umbral %.0f%%)", mp, v, ac.DiskUsedPct),
				Value:   v, Threshold: ac.DiskUsedPct,
			}
		}
		if v, ok := fnum(dm, "free_gb"); ok && ac.DiskFreeMinGB > 0 && v <= ac.DiskFreeMinGB {
			key := mountAlertKey("disk_free", mp)
			out[key] = alertCondition{
				Key: key, Severity: "critical", Title: "Poco espacio libre",
				Message: fmt.Sprintf("Quedan %.2f GB libres en %s (umbral <= %.1f GB)", v, mp, ac.DiskFreeMinGB),
				Value:   v, Threshold: ac.DiskFreeMinGB,
			}
		}
	}
	if ac.FanMinRPM > 0 {
		for sensor, v := range mapFloat(sample, "fans_rpm") {
			if v < ac.FanMinRPM {
				key := "fan:" + sensor
				out[key] = alertCondition{
					Key: key, Severity: "critical", Title: "Ventilador bajo o detenido",
					Message: fmt.Sprintf("%s a %.0f rpm (umbral %.0f rpm)", sensor, v, ac.FanMinRPM),
					Value:   v, Threshold: ac.FanMinRPM,
				}
			}
		}
	}
	if ac.BatteryLowPct > 0 {
		if v, ok := fnum(sample, "batt_capacity"); ok && v <= ac.BatteryLowPct {
			out["battery"] = alertCondition{
				Key: "battery", Severity: "warning", Title: "Batería baja",
				Message: fmt.Sprintf("Batería al %.0f%% (umbral %.0f%%)", v, ac.BatteryLowPct),
				Value:   v, Threshold: ac.BatteryLowPct,
			}
		}
	}
	if online, ok := sample["ac_online"].(bool); ok && !online {
		out["ac_lost"] = alertCondition{
			Key: "ac_lost", Severity: "warning", Title: "Sin corriente",
			Message: "El servidor está funcionando con batería (AC desconectado)",
		}
	}
	if svc := subMap(sample, "service"); svc != nil {
		if n := inum(svc, "oom_kills"); n > 0 {
			out["service_oom"] = alertCondition{
				Key: "service_oom", Severity: "critical", Title: "OOM en el contenedor",
				Message: fmt.Sprintf("%d proceso(s) terminados por falta de memoria en el último intervalo", n),
				Value:   float64(n), Threshold: 0,
			}
		}
	}
	if api := subMap(sample, "api"); api != nil {
		if n := inum(api, "api_5xx"); n > 0 {
			out["service_api_5xx"] = alertCondition{
				Key: "service_api_5xx", Severity: "warning", Title: "Errores 5xx en la API del servicio",
				Message: fmt.Sprintf("%d respuestas 5xx de la API en el último intervalo", n),
				Value:   float64(n), Threshold: 0,
			}
		}
		if ac.API4xxMax > 0 {
			if n := inum(api, "api_4xx"); n >= ac.API4xxMax {
				out["service_api_4xx"] = alertCondition{
					Key: "service_api_4xx", Severity: "warning", Title: "Errores 4xx en la API del servicio",
					Message: fmt.Sprintf("%d respuestas 4xx de la API en el último intervalo (umbral %d)", n, ac.API4xxMax),
					Value:   float64(n), Threshold: float64(ac.API4xxMax),
				}
			}
		}
	}
	if units := stringListValue(sample["systemd_failed_units"]); len(units) > 0 {
		shown := units
		if len(shown) > 5 {
			shown = shown[:5]
		}
		msg := fmt.Sprintf("%d unidad(es) systemd fallida(s): %s", len(units), strings.Join(shown, ", "))
		if len(units) > len(shown) {
			msg += "…"
		}
		hint := "systemctl --failed --no-pager"
		if len(shown) == 1 {
			hint = "systemctl status " + shown[0] + " --no-pager"
		}
		msg += " · Revisa: " + hint
		out["systemd_failed"] = alertCondition{
			Key: "systemd_failed", Severity: "warning", Title: "Servicios systemd fallidos",
			Message: msg, Value: float64(len(units)), Threshold: 0,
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
	if e.state.Sustain == nil {
		e.state.Sustain = map[string]int{}
	}
	now := e.now()
	alertsCfg := e.cfg.Alerts
	serverID, serverName := e.cfg.ServerID, e.cfg.ServerName
	ts, _ := sample["ts"].(string)
	if ts == "" {
		ts = now.Format(time.RFC3339)
	}
	var notify []AlertEvent
	if bootID, ok := sample["boot_id"].(string); ok && bootID != "" {
		if e.state.BootID != "" && e.state.BootID != bootID {
			msg := "El servidor se reinició"
			if up, ok := fnum(sample, "uptime_s"); ok {
				msg += fmt.Sprintf(" (uptime %.0f s)", up)
			}
			ev := AlertEvent{
				ID: makeEventID(), Ts: ts, Type: "reboot", Key: "reboot", Severity: "info",
				Title: "Servidor reiniciado", Message: msg,
			}
			e.appendEventLocked(ev)
			if !alertsCfg.shouldSilence(now, "info") {
				notify = append(notify, ev)
			}
		}
		e.state.BootID = bootID
	}
	conds := e.conditions(sample)
	cooldown := float64(alertsCfg.CooldownMinutes) * 60
	if cooldown <= 0 {
		cooldown = 1800
	}
	sustained := alertsCfg.SustainedSamples
	if sustained < 1 {
		sustained = 1
	}
	for _, key := range sortedConditionKeys(conds) {
		cond := conds[key]
		silent := alertsCfg.shouldSilence(now, cond.Severity)
		if cur, exists := e.state.Active[key]; exists {
			cur.Value = cond.Value
			cur.Message = cond.Message
			cur.Severity = cond.Severity
			delete(e.state.Sustain, key)
			if silent {
				continue
			}
			last := e.state.LastNotified[key]
			firstNotice := cur.LastNotifyT == 0
			if firstNotice || (last > 0 && now.Unix()-int64(last) >= int64(cooldown)) {
				e.state.LastNotified[key] = float64(now.Unix())
				cur.LastNotifyT = float64(now.Unix())
				title := cond.Title
				if !firstNotice {
					title = cond.Title + " (recordatorio)"
				}
				ev := AlertEvent{
					ID: makeEventID(), Ts: ts, Type: "alert", Key: key, Severity: cond.Severity,
					Title: title, Message: cond.Message,
					Value: cond.Value, Threshold: cond.Threshold,
				}
				e.appendEventLocked(ev)
				notify = append(notify, ev)
			}
			continue
		}
		e.state.Sustain[key]++
		if e.state.Sustain[key] < sustained {
			continue
		}
		delete(e.state.Sustain, key)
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
		if !silent {
			last := e.state.LastNotified[key]
			if now.Unix()-int64(last) >= int64(cooldown) || last == 0 {
				e.state.LastNotified[key] = float64(now.Unix())
				al.LastNotifyT = float64(now.Unix())
				notify = append(notify, ev)
			}
		}
	}
	for key := range e.state.Sustain {
		if _, still := conds[key]; !still {
			delete(e.state.Sustain, key)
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
		if alertsCfg.NotifyResolve {
			ev := AlertEvent{
				ID: makeEventID(), Ts: ts, Type: "resolved", Key: key, Severity: "info",
				Title: cur.Title + " (resuelta)", Message: "Condición normalizada: " + cur.Title,
			}
			e.appendEventLocked(ev)
			if cur.LastNotifyT > 0 && !alertsCfg.shouldSilence(now, "info") {
				notify = append(notify, ev)
			}
		}
	}
	e.saveStateLocked()
	e.mu.Unlock()
	for _, ev := range notify {
		e.push.Broadcast(serverID, serverName, ev)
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

// IngestSecurity registra un evento de seguridad externo (por ejemplo AIDE) y lo
// notifica por SSE y webhooks; no depende de umbrales ni de las horas de silencio.
func (e *AlertEngine) IngestSecurity(key, severity, title, message string) AlertEvent {
	ev := AlertEvent{
		ID: makeEventID(), Ts: e.now().Format(time.RFC3339), Type: "security",
		Key: key, Severity: severity, Title: title, Message: message,
	}
	e.mu.Lock()
	e.appendEventLocked(ev)
	cfg := e.cfg
	e.mu.Unlock()
	log.Printf("evento de seguridad %s: %s", key, title)
	e.push.Broadcast(cfg.ServerID, cfg.ServerName, ev)
	e.broadcastEvent(ev)
	return ev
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

func (e *AlertEngine) MonitorHealth(now time.Time) map[string]any {
	e.mu.Lock()
	defer e.mu.Unlock()
	last := e.latestT
	if last <= 0 {
		last = float64(e.startedAt.Unix())
	}
	age := now.Unix() - int64(last)
	if age < 0 {
		age = 0
	}
	staleMin := e.cfg.Alerts.StaleMinutes
	if staleMin <= 0 {
		staleMin = 5
	}
	out := map[string]any{
		"age_seconds":   age,
		"stale":         age >= int64(staleMin)*60,
		"stale_minutes": staleMin,
	}
	if e.latestT > 0 {
		out["last_ts"] = time.Unix(int64(e.latestT), 0).Format(time.RFC3339)
	}
	return out
}

func (e *AlertEngine) TickWatchdog(now time.Time) {
	e.mu.Lock()
	cfg := e.cfg
	if !cfg.Alerts.Enabled || cfg.Alerts.StaleMinutes <= 0 {
		e.mu.Unlock()
		return
	}
	threshold := int64(cfg.Alerts.StaleMinutes) * 60
	last := e.latestT
	if last <= 0 {
		last = float64(e.startedAt.Unix())
	}
	age := now.Unix() - int64(last)
	if age < threshold {
		e.mu.Unlock()
		return
	}
	msg := fmt.Sprintf("Sin muestras del colector desde hace %d min (umbral %d min)", age/60, cfg.Alerts.StaleMinutes)
	silent := cfg.Alerts.shouldSilence(now, "critical")
	serverID, serverName := cfg.ServerID, cfg.ServerName
	if cur, ok := e.state.Active["stale_data"]; ok {
		cur.Value = float64(age)
		cur.Message = msg
		var send *AlertEvent
		if !silent && cur.LastNotifyT == 0 {
			ev := AlertEvent{
				ID: makeEventID(), Ts: now.Format(time.RFC3339), Type: "alert", Key: "stale_data",
				Severity: "critical", Title: cur.Title, Message: msg,
				Value: float64(age), Threshold: float64(threshold),
			}
			e.appendEventLocked(ev)
			cur.LastNotifyT = float64(now.Unix())
			e.state.LastNotified["stale_data"] = float64(now.Unix())
			e.saveStateLocked()
			send = &ev
		}
		e.mu.Unlock()
		if send != nil {
			e.push.Broadcast(serverID, serverName, *send)
			e.broadcastEvent(*send)
		}
		return
	}
	ts := now.Format(time.RFC3339)
	al := &activeAlert{
		Key: "stale_data", Severity: "critical", Title: "Monitor sin datos", Message: msg,
		Value: float64(age), Threshold: float64(threshold),
		Since: ts, SinceT: float64(now.Unix()),
	}
	if !silent {
		al.LastNotifyT = float64(now.Unix())
	}
	e.state.Active["stale_data"] = al
	ev := AlertEvent{
		ID: makeEventID(), Ts: ts, Type: "alert", Key: "stale_data", Severity: "critical",
		Title: al.Title, Message: msg, Value: float64(age), Threshold: float64(threshold),
	}
	e.appendEventLocked(ev)
	if !silent {
		e.state.LastNotified["stale_data"] = float64(now.Unix())
	}
	e.saveStateLocked()
	e.mu.Unlock()
	if !silent {
		e.push.Broadcast(serverID, serverName, ev)
		e.broadcastEvent(ev)
	}
}

func (e *AlertEngine) maybePeakSummary(now time.Time) {
	e.mu.Lock()
	cfg := e.cfg
	last := e.state.LastSummaryDate
	e.mu.Unlock()
	if !cfg.Alerts.Enabled || !cfg.Alerts.PeakSummary || !cfg.PeakEnabled {
		return
	}
	loc := now.In(time.Local)
	if loc.Hour()*60+loc.Minute() < cfg.PeakEndMin() {
		return
	}
	day := loc.Format("2006-01-02")
	if last == day {
		return
	}
	peaks := buildPeaksWindow(cfg.LogDir, day, now, cfg.PeakStartMin(), cfg.PeakEndMin())
	samples := inum(peaks, "samples")
	if samples == 0 {
		return
	}
	tempPart := "temp n/d"
	if v, ok := fnum(peaks, "temp_max_c"); ok {
		tempPart = fmt.Sprintf("temp máx %.1f °C", v)
	}
	peakStart := cfg.PeakStart
	if peakStart == "" {
		peakStart = "02:50"
	}
	peakEnd := cfg.PeakEnd
	if peakEnd == "" {
		peakEnd = "03:50"
	}
	msg := fmt.Sprintf(
		"Pico %s-%s: CPU máx %.1f%% (prom %.2f%%), disco escritura máx %.2f MB/s (util %.1f%%), %s, RAM máx %.0f MB, red RX/TX máx %.2f/%.2f MB/s; API predict %d, 4xx %d, 5xx %d, health %d, scans %d",
		peakStart, peakEnd,
		fnumOr(peaks, "cpu_max_pct", 0), fnumOr(peaks, "cpu_avg_pct", 0),
		fnumOr(peaks, "disk_write_max_mbps", 0), fnumOr(peaks, "disk_util_max_pct", 0),
		tempPart, fnumOr(peaks, "mem_max_mb", 0),
		fnumOr(peaks, "net_rx_max_mbps", 0), fnumOr(peaks, "net_tx_max_mbps", 0),
		inum(peaks, "api_predict"), inum(peaks, "api_4xx"), inum(peaks, "api_5xx"),
		inum(peaks, "api_health"), inum(peaks, "api_scans"),
	)
	ev := AlertEvent{
		ID: makeEventID(), Ts: now.Format(time.RFC3339), Type: "peak_summary",
		Key: "peak:" + day, Severity: "info", Title: "Resumen del pico",
		Message: msg,
	}
	e.mu.Lock()
	if e.state.LastSummaryDate == day {
		e.mu.Unlock()
		return
	}
	e.state.LastSummaryDate = day
	e.appendEventLocked(ev)
	e.saveStateLocked()
	e.mu.Unlock()
	if cfg.Alerts.shouldSilence(now, "info") {
		log.Printf("resumen pico %s silenciado por horas de silencio (%d muestras)", day, samples)
		return
	}
	e.push.Broadcast(cfg.ServerID, cfg.ServerName, ev)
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
