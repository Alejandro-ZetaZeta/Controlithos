package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"
)

type PushEndpoint struct {
	ID        string `json:"id"`
	Label     string `json:"label"`
	Endpoint  string `json:"endpoint"`
	CreatedAt string `json:"created_at"`
}

type PushManager struct {
	mu        sync.RWMutex
	path      string
	endpoints []PushEndpoint
	client    *http.Client
}

func NewPushManager(stateDir string) (*PushManager, error) {
	p := &PushManager{
		path:   filepath.Join(stateDir, "push.json"),
		client: &http.Client{Timeout: 8 * time.Second},
	}
	data, err := os.ReadFile(p.path)
	if err == nil {
		_ = json.Unmarshal(data, &p.endpoints)
	} else if !os.IsNotExist(err) {
		return nil, err
	}
	return p, nil
}

func validPushEndpoint(raw string) error {
	u, err := url.Parse(strings.TrimSpace(raw))
	if err != nil {
		return err
	}
	if u.Scheme != "https" {
		return errors.New("el endpoint debe ser https")
	}
	if u.Host == "" {
		return errors.New("endpoint sin host")
	}
	return nil
}

func (p *PushManager) saveLocked() error {
	if err := os.MkdirAll(filepath.Dir(p.path), 0o750); err != nil {
		return err
	}
	data, err := json.MarshalIndent(p.endpoints, "", "  ")
	if err != nil {
		return err
	}
	tmp := p.path + ".tmp"
	if err := os.WriteFile(tmp, data, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, p.path)
}

func (p *PushManager) Register(label, endpoint string) (PushEndpoint, error) {
	endpoint = strings.TrimSpace(endpoint)
	label = strings.TrimSpace(label)
	if err := validPushEndpoint(endpoint); err != nil {
		return PushEndpoint{}, err
	}
	if len(label) > 80 {
		label = label[:80]
	}
	sum := sha256.Sum256([]byte(endpoint))
	id := hex.EncodeToString(sum[:6])
	p.mu.Lock()
	defer p.mu.Unlock()
	for i := range p.endpoints {
		if p.endpoints[i].Endpoint == endpoint {
			if label != "" {
				p.endpoints[i].Label = label
			}
			return p.endpoints[i], p.saveLocked()
		}
	}
	ep := PushEndpoint{
		ID: id, Label: label, Endpoint: endpoint,
		CreatedAt: time.Now().Format(time.RFC3339),
	}
	p.endpoints = append(p.endpoints, ep)
	return ep, p.saveLocked()
}

func (p *PushManager) List() []PushEndpoint {
	p.mu.RLock()
	defer p.mu.RUnlock()
	out := make([]PushEndpoint, len(p.endpoints))
	copy(out, p.endpoints)
	return out
}

func (p *PushManager) Delete(id string) bool {
	p.mu.Lock()
	defer p.mu.Unlock()
	for i := range p.endpoints {
		if p.endpoints[i].ID == id {
			p.endpoints = append(p.endpoints[:i], p.endpoints[i+1:]...)
			_ = p.saveLocked()
			return true
		}
	}
	return false
}

func (p *PushManager) Broadcast(serverID, serverName string, ev AlertEvent) {
	eps := p.List()
	if len(eps) == 0 {
		return
	}
	payload := map[string]any{
		"id": ev.ID, "event": ev.Type, "key": ev.Key,
		"title": ev.Title, "message": ev.Message, "severity": ev.Severity,
		"value": ev.Value, "threshold": ev.Threshold, "ts": ev.Ts,
		"server_id": serverID, "server": serverName,
	}
	body, _ := json.Marshal(payload)
	for _, ep := range eps {
		go func(ep PushEndpoint) {
			req, err := http.NewRequest(http.MethodPost, ep.Endpoint, bytes.NewReader(body))
			if err != nil {
				log.Printf("push %s: %v", ep.ID, err)
				return
			}
			req.Header.Set("Content-Type", "application/json")
			req.Header.Set("X-Mythos-Event", ev.Type)
			resp, err := p.client.Do(req)
			if err != nil {
				log.Printf("push %s (%s): %v", ep.ID, ep.Label, err)
				return
			}
			_, _ = io.Copy(io.Discard, io.LimitReader(resp.Body, 2048))
			resp.Body.Close()
			if resp.StatusCode < 200 || resp.StatusCode >= 300 {
				log.Printf("push %s (%s): HTTP %d", ep.ID, ep.Label, resp.StatusCode)
				return
			}
			log.Printf("push %s (%s): %s %s", ep.ID, ep.Label, ev.Type, ev.Key)
		}(ep)
	}
}

func makeEventID() string {
	return fmt.Sprintf("%x", time.Now().UnixNano())
}
