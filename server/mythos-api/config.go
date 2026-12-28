package main

import (
	"encoding/json"
	"errors"
	"os"
	"strconv"
	"strings"
	"time"
)

type AlertsConfig struct {
	Enabled            bool    `json:"enabled"`
	TempHighC          float64 `json:"temp_high_c"`
	CPUHighPct         float64 `json:"cpu_high_pct"`
	MemHighPct         float64 `json:"mem_high_pct"`
	SwapHighPct        float64 `json:"swap_high_pct"`
	LoadHighPerCPU     float64 `json:"load_high_per_cpu"`
	IoWaitHighPct      float64 `json:"iowait_high_pct"`
	DiskUsedPct        float64 `json:"disk_used_pct"`
	DiskFreeMinGB      float64 `json:"disk_free_min_gb"`
	DiskUtilHighPct    float64 `json:"disk_util_high_pct"`
	FanMinRPM          float64 `json:"fan_min_rpm"`
	BatteryLowPct      float64 `json:"battery_low_pct"`
	API4xxMax          int     `json:"api_4xx_max"`
	CooldownMinutes    int     `json:"cooldown_minutes"`
	NotifyResolve      bool    `json:"notify_resolve"`
	PeakSummary        bool    `json:"peak_summary"`
	SustainedSamples   int     `json:"sustained_samples"`
	StaleMinutes       int     `json:"stale_minutes"`
	QuietStart         string  `json:"quiet_start"`
	QuietEnd           string  `json:"quiet_end"`
	QuietAllowCritical bool    `json:"quiet_allow_critical"`
}

type Config struct {
	Listen        string       `json:"listen"`
	Token         string       `json:"token"`
	LogDir        string       `json:"log_dir"`
	StateDir      string       `json:"state_dir"`
	ServerName    string       `json:"server_name"`
	ServerID      string       `json:"server_id"`
	RetentionDays int          `json:"retention_days"`
	PeakEnabled   bool         `json:"peak_enabled"`
	PeakStart     string       `json:"peak_start"`
	PeakEnd       string       `json:"peak_end"`
	DiskMounts    []string     `json:"disk_mounts"`
	Alerts        AlertsConfig `json:"alerts"`
}

func defaultConfig() Config {
	return Config{
		Listen:        "127.0.0.1:8787",
		LogDir:        "/var/log/mythos-monitor",
		StateDir:      "/var/lib/mythos-api",
		ServerName:    "Controlithos",
		RetentionDays: 35,
		PeakEnabled:   true,
		PeakStart:     "02:50",
		PeakEnd:       "03:50",
		DiskMounts:    []string{"/"},
		Alerts: AlertsConfig{
			Enabled:            true,
			TempHighC:          85,
			CPUHighPct:         90,
			MemHighPct:         88,
			SwapHighPct:        80,
			LoadHighPerCPU:     2.0,
			IoWaitHighPct:      25,
			DiskUsedPct:        90,
			DiskFreeMinGB:      5,
			DiskUtilHighPct:    95,
			FanMinRPM:          0,
			BatteryLowPct:      20,
			API4xxMax:          10,
			CooldownMinutes:    30,
			NotifyResolve:      true,
			PeakSummary:        true,
			SustainedSamples:   1,
			StaleMinutes:       5,
			QuietStart:         "23:00",
			QuietEnd:           "08:00",
			QuietAllowCritical: true,
		},
	}
}

func parseHMValid(s string) (int, bool) {
	parts := strings.Split(strings.TrimSpace(s), ":")
	if len(parts) != 2 {
		return 0, false
	}
	h, err1 := strconv.Atoi(parts[0])
	m, err2 := strconv.Atoi(parts[1])
	if err1 != nil || err2 != nil || h < 0 || h > 23 || m < 0 || m > 59 {
		return 0, false
	}
	return h*60 + m, true
}

func parseHM(s string, def int) int {
	if v, ok := parseHMValid(s); ok {
		return v
	}
	return def
}

func (c Config) PeakStartMin() int { return parseHM(c.PeakStart, 2*60+50) }
func (c Config) PeakEndMin() int   { return parseHM(c.PeakEnd, 3*60+50) }

func inClockWindow(hm, start, end int) bool {
	if start == end {
		return false
	}
	if start < end {
		return hm >= start && hm < end
	}
	return hm >= start || hm < end
}

func (a AlertsConfig) quietWindow() (int, int, bool) {
	if strings.TrimSpace(a.QuietStart) == "" || strings.TrimSpace(a.QuietEnd) == "" {
		return 0, 0, false
	}
	start, ok1 := parseHMValid(a.QuietStart)
	end, ok2 := parseHMValid(a.QuietEnd)
	if !ok1 || !ok2 || start == end {
		return 0, 0, false
	}
	return start, end, true
}

func (a AlertsConfig) shouldSilence(now time.Time, severity string) bool {
	start, end, ok := a.quietWindow()
	if !ok {
		return false
	}
	hm := now.Hour()*60 + now.Minute()
	if !inClockWindow(hm, start, end) {
		return false
	}
	return !(a.QuietAllowCritical && severity == "critical")
}

func loadConfig(path string) (Config, error) {
	cfg := defaultConfig()
	data, err := os.ReadFile(path)
	if err != nil {
		return cfg, err
	}
	if err := json.Unmarshal(data, &cfg); err != nil {
		return cfg, err
	}
	cfg.Token = strings.TrimSpace(cfg.Token)
	if cfg.Token == "" {
		return cfg, errors.New("token vacío en config")
	}
	if cfg.Listen == "" || cfg.LogDir == "" || cfg.StateDir == "" {
		return cfg, errors.New("listen/log_dir/state_dir son obligatorios")
	}
	if cfg.ServerID == "" {
		host, _ := os.Hostname()
		cfg.ServerID = strings.ToLower(host)
	}
	if cfg.ServerName == "" {
		cfg.ServerName = cfg.ServerID
	}
	if cfg.RetentionDays <= 0 {
		cfg.RetentionDays = 35
	}
	if len(cfg.DiskMounts) == 0 {
		cfg.DiskMounts = []string{"/"}
	}
	if cfg.Alerts.SustainedSamples < 1 {
		cfg.Alerts.SustainedSamples = 1
	}
	if cfg.Alerts.StaleMinutes < 0 {
		cfg.Alerts.StaleMinutes = 0
	}
	return cfg, nil
}
