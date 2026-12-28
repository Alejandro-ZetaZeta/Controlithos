package main

import (
	"context"
	"flag"
	"log"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"
)

func main() {
	configPath := flag.String("config", "/etc/mythos-api/config.json", "ruta de config.json")
	flag.Parse()
	log.SetFlags(log.LstdFlags | log.Lmsgprefix)
	log.SetPrefix("mythos-api: ")

	cfg, err := loadConfig(*configPath)
	if err != nil {
		log.Fatalf("config: %v", err)
	}
	if err := os.MkdirAll(cfg.StateDir, 0o750); err != nil {
		log.Fatalf("state_dir: %v", err)
	}
	push, err := NewPushManager(cfg.StateDir)
	if err != nil {
		log.Fatalf("push: %v", err)
	}
	engine := NewAlertEngine(cfg, push)
	if latest := latestRecord(cfg.LogDir); latest != nil {
		engine.SetLatest(latest)
	}

	ctx, cancel := context.WithCancel(context.Background())
	defer cancel()
	tailer := &Tailer{logDir: cfg.LogDir, onSample: engine.ProcessSample}
	go tailer.Run(ctx)

	go func() {
		engine.TickPeakSummary(time.Now())
		engine.TickWatchdog(time.Now())
		ticker := time.NewTicker(30 * time.Second)
		defer ticker.Stop()
		for {
			select {
			case <-ctx.Done():
				return
			case now := <-ticker.C:
				engine.TickPeakSummary(now)
				engine.TickWatchdog(now)
			}
		}
	}()

	api := NewAPIServer(cfg, engine, push)
	srv := &http.Server{
		Addr:              cfg.Listen,
		Handler:           api.Handler(),
		ReadHeaderTimeout: 5 * time.Second,
		IdleTimeout:       120 * time.Second,
	}
	errCh := make(chan error, 1)
	go func() {
		log.Printf("escuchando en http://%s (logs=%s state=%s)", cfg.Listen, cfg.LogDir, cfg.StateDir)
		if err := srv.ListenAndServe(); err != nil && err != http.ErrServerClosed {
			errCh <- err
		}
	}()

	sig := make(chan os.Signal, 1)
	signal.Notify(sig, syscall.SIGINT, syscall.SIGTERM, syscall.SIGHUP)
	running := true
	for running {
		select {
		case err := <-errCh:
			cancel()
			log.Fatalf("servidor: %v", err)
		case s := <-sig:
			if s == syscall.SIGHUP {
				newCfg, err := loadConfig(*configPath)
				if err != nil {
					log.Printf("recarga de configuración fallida: %v", err)
					continue
				}
				if newCfg.Listen != cfg.Listen || newCfg.LogDir != cfg.LogDir || newCfg.StateDir != cfg.StateDir {
					log.Printf("recarga: listen/log_dir/state_dir requieren reinicio; se conservan los actuales")
					newCfg.Listen, newCfg.LogDir, newCfg.StateDir = cfg.Listen, cfg.LogDir, cfg.StateDir
				}
				engine.UpdateConfig(newCfg)
				api.UpdateConfig(newCfg)
				cfg = newCfg
				log.Printf("configuración recargada desde %s", *configPath)
				continue
			}
			log.Printf("señal %s, cerrando", s)
			running = false
		}
	}
	cancel()
	shutdownCtx, shutdownCancel := context.WithTimeout(context.Background(), 5*time.Second)
	defer shutdownCancel()
	_ = srv.Shutdown(shutdownCtx)
}
