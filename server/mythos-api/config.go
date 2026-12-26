package main

import (
	"encoding/json"
	"errors"
	"os"
	"strconv"
	"strings"
)

type AlertsConfig struct {
	Enabled         bool    `json:"enabled"`
	TempHighC       float64 `json:"temp_high_c"`
	CPUHighPct      float64 `json:"cpu_high_pct"`
	MemHighPct      float64 `json:"mem_high_pct"`
	DiskUsedPct     float64 `json:"disk_used_pct"`
	DiskFreeMinGB   float64 `json:"disk_free_min_gb"`
	CooldownMinutes int     `json:"cooldown_minutes"`
	NotifyResolve   bool    `json:"notify_resolve"`
	PeakSummary     bool    `json:"peak_summary"`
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
		Alerts: AlertsConfig{
			Enabled:         true,
			TempHighC:       85,
			CPUHighPct:      90,
			MemHighPct:      88,
			DiskUsedPct:     90,
			DiskFreeMinGB:   5,
			CooldownMinutes: 30,
			NotifyResolve:   true,
			PeakSummary:     true,
		},
	}
}

func parseHM(s string, def int) int {
	parts := strings.Split(strings.TrimSpace(s), ":")
	if len(parts) != 2 {
		return def
	}
	h, err1 := strconv.Atoi(parts[0])
	m, err2 := strconv.Atoi(parts[1])
	if err1 != nil || err2 != nil || h < 0 || h > 23 || m < 0 || m > 59 {
		return def
	}
	return h*60 + m
}

func (c Config) PeakStartMin() int { return parseHM(c.PeakStart, 2*60+50) }
func (c Config) PeakEndMin() int   { return parseHM(c.PeakEnd, 3*60+50) }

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
	return cfg, nil
}
