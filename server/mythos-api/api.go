package main

import (
	"bufio"
	"context"
	"crypto/subtle"
	"encoding/json"
	"fmt"
	"io"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"runtime"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
)

const apiVersion = 1

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.Header().Set("Cache-Control", "no-store")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func readTrim(path string) string {
	if raw, err := readText(path); err == nil {
		return strings.TrimSpace(raw)
	}
	return ""
}

func serverInfo(cfg Config) map[string]any {
	hostname, _ := os.Hostname()
	osName := ""
	if data, err := readText("/etc/os-release"); err == nil {
		for _, line := range strings.Split(data, "\n") {
			if strings.HasPrefix(line, "PRETTY_NAME=") {
				osName = strings.Trim(strings.TrimPrefix(line, "PRETTY_NAME="), "\"")
				break
			}
		}
	}
	memTotal := 0.0
	if mi := readMeminfo(); mi["MemTotal"] > 0 {
		memTotal = round(mi["MemTotal"]/1048576, 0)
	}
	return map[string]any{
		"id": cfg.ServerID, "name": cfg.ServerName, "hostname": hostname,
		"model":  readTrim("/sys/class/dmi/id/product_name"),
		"vendor": readTrim("/sys/class/dmi/id/sys_vendor"),
		"os":     osName, "kernel": readTrim("/proc/sys/kernel/osrelease"),
		"arch": runtime.GOARCH, "cpus": runtime.NumCPU(), "mem_total_mb": memTotal,
		"api_version": apiVersion, "retention_days": cfg.RetentionDays,
		"peak_enabled": cfg.PeakEnabled, "peak_start": cfg.PeakStart, "peak_end": cfg.PeakEnd,
		"quiet_start": cfg.Alerts.QuietStart, "quiet_end": cfg.Alerts.QuietEnd,
		"quiet_allow_critical": cfg.Alerts.QuietAllowCritical,
		"timezone":             time.Now().Location().String(),
		"capabilities": map[string]bool{
			"live_sse": true, "history": true, "history_gaps": true, "peaks": true,
			"alerts": true, "push": true, "push_provider": true, "security_alerts": true,
			"temperature": true, "network": true, "watchdog": true,
			"multi_filesystem": true, "quiet_hours": true, "systemd": true,
			"reload": true, "ssh": false,
		},
	}
}

func latestRecord(logDir string) map[string]any {
	paths, _ := filepath.Glob(filepath.Join(logDir, "metrics-*.jsonl"))
	if len(paths) == 0 {
		return nil
	}
	sort.Strings(paths)
	var latest map[string]any
	for i := len(paths) - 1; i >= 0; i-- {
		f, err := os.Open(paths[i])
		if err != nil {
			continue
		}
		sc := bufio.NewScanner(f)
		sc.Buffer(make([]byte, 64*1024), 1024*1024)
		for sc.Scan() {
			line := strings.TrimSpace(sc.Text())
			if line == "" {
				continue
			}
			var rec map[string]any
			if json.Unmarshal([]byte(line), &rec) == nil {
				latest = rec
			}
		}
		f.Close()
		if latest != nil {
			break
		}
	}
	return latest
}

type Tailer struct {
	logDir      string
	onSample    func(map[string]any)
	curPath     string
	offset      int64
	partial     []byte
	initialized bool
}

func (t *Tailer) Run(ctx context.Context) {
	ticker := time.NewTicker(500 * time.Millisecond)
	defer ticker.Stop()
	for {
		t.poll()
		select {
		case <-ctx.Done():
			return
		case <-ticker.C:
		}
	}
}

func (t *Tailer) poll() {
	paths, _ := filepath.Glob(filepath.Join(t.logDir, "metrics-*.jsonl"))
	if len(paths) == 0 {
		return
	}
	sort.Strings(paths)
	path := paths[len(paths)-1]
	st, err := os.Stat(path)
	if err != nil {
		return
	}
	if !t.initialized {
		t.curPath = path
		t.offset = st.Size()
		t.initialized = true
		return
	}
	if path != t.curPath {
		t.curPath = path
		t.offset = 0
		t.partial = nil
	} else if st.Size() < t.offset {
		t.offset = 0
		t.partial = nil
	}
	if st.Size() == t.offset {
		return
	}
	f, err := os.Open(path)
	if err != nil {
		return
	}
	defer f.Close()
	if _, err := f.Seek(t.offset, io.SeekStart); err != nil {
		return
	}
	data, err := io.ReadAll(f)
	if err != nil || len(data) == 0 {
		return
	}
	t.offset += int64(len(data))
	t.partial = append(t.partial, data...)
	lastNL := -1
	for i := len(t.partial) - 1; i >= 0; i-- {
		if t.partial[i] == '\n' {
			lastNL = i
			break
		}
	}
	if lastNL < 0 {
		if len(t.partial) > 4*1024*1024 {
			t.partial = nil
		}
		return
	}
	chunk := t.partial[:lastNL+1]
	t.partial = append([]byte(nil), t.partial[lastNL+1:]...)
	for _, line := range strings.Split(string(chunk), "\n") {
		line = strings.TrimSpace(line)
		if line == "" {
			continue
		}
		var rec map[string]any
		if err := json.Unmarshal([]byte(line), &rec); err != nil {
			continue
		}
		t.onSample(rec)
	}
}

type LiveHub struct {
	mu      sync.Mutex
	subs    map[chan []byte]struct{}
	running bool
	stop    chan struct{}
	cfg     Config
}

func NewLiveHub(cfg Config) *LiveHub {
	return &LiveHub{subs: map[chan []byte]struct{}{}, cfg: cfg}
}

func (h *LiveHub) UpdateConfig(cfg Config) {
	h.mu.Lock()
	h.cfg = cfg
	h.mu.Unlock()
}

func (h *LiveHub) Subscribe() (<-chan []byte, func()) {
	ch := make(chan []byte, 4)
	h.mu.Lock()
	h.subs[ch] = struct{}{}
	if !h.running {
		h.running = true
		h.stop = make(chan struct{})
		go h.run(h.stop)
	}
	h.mu.Unlock()
	cancel := func() {
		h.mu.Lock()
		defer h.mu.Unlock()
		if _, ok := h.subs[ch]; ok {
			delete(h.subs, ch)
			close(ch)
		}
		if len(h.subs) == 0 && h.running {
			h.running = false
			close(h.stop)
		}
	}
	return ch, cancel
}

func (h *LiveHub) run(stop chan struct{}) {
	collector := &liveCollector{
		peakEnabled:  h.cfg.PeakEnabled,
		peakStartMin: h.cfg.PeakStartMin(),
		peakEndMin:   h.cfg.PeakEndMin(),
		mounts:       h.cfg.DiskMounts,
	}
	collector.sample() // línea base
	ticker := time.NewTicker(2 * time.Second)
	defer ticker.Stop()
	for {
		select {
		case <-stop:
			return
		case <-ticker.C:
			h.mu.Lock()
			collector.peakEnabled = h.cfg.PeakEnabled
			collector.peakStartMin = h.cfg.PeakStartMin()
			collector.peakEndMin = h.cfg.PeakEndMin()
			collector.mounts = h.cfg.DiskMounts
			h.mu.Unlock()
			data := mustJSON(collector.sample())
			h.mu.Lock()
			for ch := range h.subs {
				select {
				case ch <- data:
				default:
					select {
					case <-ch:
					default:
					}
					select {
					case ch <- data:
					default:
					}
				}
			}
			h.mu.Unlock()
		}
	}
}

type APIServer struct {
	mu      sync.RWMutex
	cfg     Config
	engine  *AlertEngine
	push    *PushManager
	hub     *LiveHub
	info    map[string]any
	started time.Time
}

func NewAPIServer(cfg Config, engine *AlertEngine, push *PushManager) *APIServer {
	return &APIServer{
		cfg: cfg, engine: engine, push: push, hub: NewLiveHub(cfg),
		info: serverInfo(cfg), started: time.Now(),
	}
}

func (s *APIServer) configSnapshot() Config {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return s.cfg
}

func (s *APIServer) infoSnapshot() map[string]any {
	s.mu.RLock()
	defer s.mu.RUnlock()
	return s.info
}

func (s *APIServer) UpdateConfig(cfg Config) {
	s.mu.Lock()
	cfg.Listen = s.cfg.Listen
	cfg.LogDir = s.cfg.LogDir
	cfg.StateDir = s.cfg.StateDir
	s.cfg = cfg
	s.info = serverInfo(cfg)
	hub := s.hub
	s.mu.Unlock()
	hub.UpdateConfig(cfg)
}

func (s *APIServer) auth(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		tok := ""
		if h := r.Header.Get("Authorization"); strings.HasPrefix(h, "Bearer ") {
			tok = strings.TrimSpace(strings.TrimPrefix(h, "Bearer "))
		}
		if tok == "" {
			tok = strings.TrimSpace(r.Header.Get("X-API-Token"))
		}
		if subtle.ConstantTimeCompare([]byte(tok), []byte(s.configSnapshot().Token)) != 1 {
			writeJSON(w, http.StatusUnauthorized, map[string]any{"error": "no autorizado"})
			return
		}
		next.ServeHTTP(w, r)
	})
}

func (s *APIServer) Handler() http.Handler {
	mux := http.NewServeMux()
	mux.HandleFunc("/api/v1/health", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, 200, map[string]any{"status": "ok", "api_version": apiVersion, "time": time.Now().Format(time.RFC3339)})
	})
	mux.Handle("/api/v1/info", s.auth(http.HandlerFunc(s.handleInfo)))
	mux.Handle("/api/v1/status", s.auth(http.HandlerFunc(s.handleStatus)))
	mux.Handle("/api/v1/live", s.auth(http.HandlerFunc(s.handleLive)))
	mux.Handle("/api/v1/history", s.auth(http.HandlerFunc(s.handleHistory)))
	mux.Handle("/api/v1/peaks", s.auth(http.HandlerFunc(s.handlePeaks)))
	mux.Handle("/api/v1/alerts", s.auth(http.HandlerFunc(s.handleAlerts)))
	mux.Handle("/api/v1/alerts/stream", s.auth(http.HandlerFunc(s.handleAlertsStream)))
	mux.Handle("/api/v1/alerts/security", s.auth(http.HandlerFunc(s.handleSecurityAlert)))
	mux.Handle("/api/v1/push/endpoint", s.auth(http.HandlerFunc(s.handlePushEndpoint)))
	return mux
}

func (s *APIServer) handleInfo(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	writeJSON(w, 200, s.infoSnapshot())
}

func (s *APIServer) handleStatus(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	now := time.Now()
	writeJSON(w, 200, map[string]any{
		"server":         s.infoSnapshot(),
		"latest":         s.engine.Latest(),
		"alerts":         s.engine.ActiveAlerts(),
		"events":         s.engine.RecentEvents(20),
		"monitor":        s.engine.MonitorHealth(now),
		"push_endpoints": len(s.push.List()),
		"now":            now.Format(time.RFC3339),
		"started":        s.started.Format(time.RFC3339),
	})
}

func (s *APIServer) handleHistory(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	rangeKey := r.URL.Query().Get("range")
	if _, ok := rangeSpecs[rangeKey]; !ok {
		rangeKey = "24h"
	}
	out, err := buildHistory(s.configSnapshot().LogDir, rangeKey, time.Now())
	if err != nil {
		writeJSON(w, 500, map[string]any{"error": err.Error()})
		return
	}
	writeJSON(w, 200, out)
}

func (s *APIServer) handlePeaks(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	cfg := s.configSnapshot()
	writeJSON(w, 200, buildPeaksWindow(cfg.LogDir, r.URL.Query().Get("date"), time.Now(), cfg.PeakStartMin(), cfg.PeakEndMin()))
}

func (s *APIServer) handleAlerts(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	limit := 50
	if raw := r.URL.Query().Get("limit"); raw != "" {
		if n, err := strconv.Atoi(raw); err == nil && n > 0 && n <= 200 {
			limit = n
		}
	}
	writeJSON(w, 200, map[string]any{
		"active":         s.engine.ActiveAlerts(),
		"events":         s.engine.RecentEvents(limit),
		"push_endpoints": len(s.push.List()),
		"thresholds":     s.configSnapshot().Alerts,
	})
}

func (s *APIServer) handleLive(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	flusher, ok := w.(http.Flusher)
	if !ok {
		writeJSON(w, 500, map[string]any{"error": "streaming no soportado"})
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Set("Connection", "keep-alive")
	w.Header().Set("X-Accel-Buffering", "no")
	w.WriteHeader(200)
	fmt.Fprint(w, "retry: 2000\n\n")
	flusher.Flush()
	ch, cancel := s.hub.Subscribe()
	defer cancel()
	heartbeat := time.NewTicker(15 * time.Second)
	defer heartbeat.Stop()
	for {
		select {
		case <-r.Context().Done():
			return
		case data, ok := <-ch:
			if !ok {
				return
			}
			fmt.Fprintf(w, "event: sample\ndata: %s\n\n", data)
			flusher.Flush()
		case <-heartbeat.C:
			fmt.Fprint(w, ": ping\n\n")
			flusher.Flush()
		}
	}
}

type pushRegisterRequest struct {
	Endpoint string `json:"endpoint"`
	Label    string `json:"label"`
}

func (s *APIServer) handleAlertsStream(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodGet {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	flusher, ok := w.(http.Flusher)
	if !ok {
		writeJSON(w, 500, map[string]any{"error": "streaming no soportado"})
		return
	}
	w.Header().Set("Content-Type", "text/event-stream")
	w.Header().Set("Cache-Control", "no-cache")
	w.Header().Set("Connection", "keep-alive")
	w.Header().Set("X-Accel-Buffering", "no")
	w.WriteHeader(200)
	fmt.Fprint(w, "retry: 3000\n\n")
	flusher.Flush()
	ch, cancel := s.engine.SubscribeEvents()
	defer cancel()
	heartbeat := time.NewTicker(15 * time.Second)
	defer heartbeat.Stop()
	for {
		select {
		case <-r.Context().Done():
			return
		case ev, ok := <-ch:
			if !ok {
				return
			}
			data, _ := json.Marshal(ev)
			fmt.Fprintf(w, "event: alert\ndata: %s\n\n", data)
			flusher.Flush()
		case <-heartbeat.C:
			fmt.Fprint(w, ": ping\n\n")
			flusher.Flush()
		}
	}
}

type securityAlertRequest struct {
	Key      string `json:"key"`
	Severity string `json:"severity"`
	Title    string `json:"title"`
	Message  string `json:"message"`
}

func (s *APIServer) handleSecurityAlert(w http.ResponseWriter, r *http.Request) {
	if r.Method != http.MethodPost {
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
		return
	}
	r.Body = http.MaxBytesReader(w, r.Body, 8*1024)
	var req securityAlertRequest
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "json inválido"})
		return
	}
	req.Key = strings.TrimSpace(req.Key)
	req.Severity = strings.ToLower(strings.TrimSpace(req.Severity))
	req.Title = strings.TrimSpace(req.Title)
	req.Message = strings.TrimSpace(req.Message)
	if req.Severity == "" {
		req.Severity = "warning"
	}
	if req.Key == "" || len(req.Key) > 64 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "key obligatoria (máx. 64 bytes)"})
		return
	}
	switch req.Severity {
	case "info", "warning", "critical":
	default:
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "severity debe ser info, warning o critical"})
		return
	}
	if req.Title == "" || len(req.Title) > 160 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "title obligatorio (máx. 160 bytes)"})
		return
	}
	if req.Message == "" || len(req.Message) > 4000 {
		writeJSON(w, http.StatusBadRequest, map[string]any{"error": "message obligatorio (máx. 4000 bytes)"})
		return
	}
	ev := s.engine.IngestSecurity(req.Key, req.Severity, req.Title, req.Message)
	writeJSON(w, http.StatusCreated, ev)
}

func (s *APIServer) handlePushEndpoint(w http.ResponseWriter, r *http.Request) {
	switch r.Method {
	case http.MethodGet:
		eps := s.push.List()
		out := make([]map[string]any, 0, len(eps))
		for _, ep := range eps {
			out = append(out, map[string]any{
				"id": ep.ID, "label": ep.Label, "endpoint": ep.Endpoint, "created_at": ep.CreatedAt,
			})
		}
		writeJSON(w, 200, map[string]any{"endpoints": out})
	case http.MethodPost:
		r.Body = http.MaxBytesReader(w, r.Body, 16*1024)
		var req pushRegisterRequest
		if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
			writeJSON(w, 400, map[string]any{"error": "json inválido"})
			return
		}
		ep, err := s.push.Register(req.Label, req.Endpoint)
		if err != nil {
			writeJSON(w, 400, map[string]any{"error": err.Error()})
			return
		}
		log.Printf("push endpoint registrado: %s (%s)", ep.ID, ep.Label)
		writeJSON(w, 201, map[string]any{
			"id": ep.ID, "label": ep.Label, "created_at": ep.CreatedAt,
		})
	case http.MethodDelete:
		id := r.URL.Query().Get("id")
		if id == "" || !s.push.Delete(id) {
			writeJSON(w, 404, map[string]any{"error": "endpoint no encontrado"})
			return
		}
		writeJSON(w, 200, map[string]any{"deleted": id})
	default:
		writeJSON(w, http.StatusMethodNotAllowed, map[string]any{"error": "método no permitido"})
	}
}
