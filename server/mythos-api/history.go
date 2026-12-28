package main

import (
	"bufio"
	"bytes"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

type rangeSpec struct {
	dur    time.Duration
	bucket int64
}

var rangeSpecs = map[string]rangeSpec{
	"1h":  {dur: time.Hour, bucket: 60},
	"6h":  {dur: 6 * time.Hour, bucket: 60},
	"24h": {dur: 24 * time.Hour, bucket: 240},
	"7d":  {dur: 7 * 24 * time.Hour, bucket: 1800},
	"30d": {dur: 30 * 24 * time.Hour, bucket: 7200},
}

type histAPIRecord struct {
	Predict int `json:"api_predict"`
	Total   int `json:"total"`
	Scans   int `json:"scans"`
	OK      int `json:"api_ok"`
	FourXX  int `json:"api_4xx"`
	FiveXX  int `json:"api_5xx"`
	Health  int `json:"health"`
}

type histRecord struct {
	T, IoWaitPct, MemUsedMb, MemUsedPct, DiskUsedGb, DiskFreeGb float64
	DiskReadMbps, DiskWriteMbps, DiskUtilPct, RaplW, TempMax    float64
	SwapPct, Load1, NetRxMbps, NetTxMbps                        float64
	Mode                                                        string
	CpuPct                                                      float64
	HasTemp, HasSwap, HasLoad, HasNet                           bool
	APIPredict, APITotal, APIScans, APIOK, API4xx, API5xx       int
	APIHealth                                                   int
}

type histRawRecord struct {
	T             float64            `json:"t"`
	Ts            string             `json:"ts"`
	Mode          string             `json:"mode"`
	CpuPct        *float64           `json:"cpu_pct"`
	IoWaitPct     *float64           `json:"iowait_pct"`
	MemUsedMb     *float64           `json:"mem_used_mb"`
	MemUsedPct    *float64           `json:"mem_used_pct"`
	SwapPct       *float64           `json:"swap_pct"`
	Load1         *float64           `json:"load1"`
	DiskUsedGb    *float64           `json:"disk_used_gb"`
	DiskFreeGb    *float64           `json:"disk_free_gb"`
	DiskReadMbps  *float64           `json:"disk_read_mbps"`
	DiskWriteMbps *float64           `json:"disk_write_mbps"`
	DiskUtilPct   *float64           `json:"disk_util_pct"`
	RaplW         *float64           `json:"rapl_w"`
	NetRxMbps     *float64           `json:"net_rx_mbps"`
	NetTxMbps     *float64           `json:"net_tx_mbps"`
	TempsC        map[string]float64 `json:"temps_c"`
	API           histAPIRecord      `json:"api"`
}

type histCacheEntry struct {
	offset  int64
	records []histRecord
}

var histCacheMu sync.Mutex
var histCache = map[string]*histCacheEntry{}

func parseHistLine(line []byte) (histRecord, bool) {
	var raw histRawRecord
	if err := json.Unmarshal(line, &raw); err != nil {
		return histRecord{}, false
	}
	if raw.T <= 0 {
		if parsed, err := time.Parse(time.RFC3339, raw.Ts); err == nil {
			raw.T = float64(parsed.Unix())
		}
	}
	if raw.T <= 0 {
		return histRecord{}, false
	}
	val := func(p *float64) float64 {
		if p == nil {
			return 0
		}
		return *p
	}
	hr := histRecord{
		T: raw.T, Mode: raw.Mode, CpuPct: val(raw.CpuPct),
		IoWaitPct: val(raw.IoWaitPct), MemUsedMb: val(raw.MemUsedMb),
		MemUsedPct: val(raw.MemUsedPct), DiskUsedGb: val(raw.DiskUsedGb),
		DiskFreeGb: val(raw.DiskFreeGb), DiskReadMbps: val(raw.DiskReadMbps),
		DiskWriteMbps: val(raw.DiskWriteMbps), DiskUtilPct: val(raw.DiskUtilPct),
		RaplW: val(raw.RaplW), SwapPct: val(raw.SwapPct), Load1: val(raw.Load1),
		NetRxMbps: val(raw.NetRxMbps), NetTxMbps: val(raw.NetTxMbps),
		HasSwap: raw.SwapPct != nil, HasLoad: raw.Load1 != nil,
		HasNet:     raw.NetRxMbps != nil || raw.NetTxMbps != nil,
		APIPredict: raw.API.Predict, APITotal: raw.API.Total,
		APIScans: raw.API.Scans, APIOK: raw.API.OK, API4xx: raw.API.FourXX,
		API5xx: raw.API.FiveXX, APIHealth: raw.API.Health,
	}
	for _, v := range raw.TempsC {
		if !hr.HasTemp || v > hr.TempMax {
			hr.TempMax = v
			hr.HasTemp = true
		}
	}
	return hr, true
}

// loadHistRecords parsea cada archivo una vez y luego sólo lee lo añadido al final.
func loadHistRecords(path string) []histRecord {
	st, err := os.Stat(path)
	if err != nil {
		return nil
	}
	histCacheMu.Lock()
	defer histCacheMu.Unlock()
	entry := histCache[path]
	if entry == nil {
		entry = &histCacheEntry{}
		histCache[path] = entry
	}
	if st.Size() < entry.offset {
		entry.offset = 0
		entry.records = nil
	}
	if st.Size() > entry.offset {
		if f, err := os.Open(path); err == nil {
			if _, err := f.Seek(entry.offset, io.SeekStart); err == nil {
				if data, err := io.ReadAll(f); err == nil {
					if nl := bytes.LastIndexByte(data, '\n'); nl >= 0 {
						chunk := data[:nl+1]
						entry.offset += int64(len(chunk))
						for _, line := range bytes.Split(chunk, []byte{'\n'}) {
							line = bytes.TrimSpace(line)
							if len(line) == 0 {
								continue
							}
							if rec, ok := parseHistLine(line); ok {
								entry.records = append(entry.records, rec)
							}
						}
					}
				}
			}
			f.Close()
		}
	}
	out := make([]histRecord, len(entry.records))
	copy(out, entry.records)
	return out
}

func recordTime(rec map[string]any) (float64, bool) {
	if t, ok := fnum(rec, "t"); ok && t > 0 {
		return t, true
	}
	if ts, ok := rec["ts"].(string); ok {
		if parsed, err := time.Parse(time.RFC3339, ts); err == nil {
			return float64(parsed.Unix()), true
		}
	}
	return 0, false
}

func metricFiles(logDir string, from, to float64) []string {
	paths, _ := filepath.Glob(filepath.Join(logDir, "metrics-*.jsonl"))
	sort.Strings(paths)
	out := make([]string, 0, len(paths))
	fromDay := time.Unix(int64(from), 0).In(time.Local).AddDate(0, 0, -1).Format("2006-01-02")
	toDay := time.Unix(int64(to), 0).In(time.Local).AddDate(0, 0, 1).Format("2006-01-02")
	for _, p := range paths {
		base := filepath.Base(p)
		day := strings.TrimSuffix(strings.TrimPrefix(base, "metrics-"), ".jsonl")
		if len(day) == 10 && (day < fromDay || day > toDay) {
			continue
		}
		out = append(out, p)
	}
	return out
}

func readRecords(path string, fn func(map[string]any)) error {
	f, err := os.Open(path)
	if err != nil {
		return err
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	sc.Buffer(make([]byte, 64*1024), 1024*1024)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" {
			continue
		}
		var rec map[string]any
		if err := json.Unmarshal([]byte(line), &rec); err != nil {
			continue
		}
		fn(rec)
	}
	return sc.Err()
}

type bucketAgg struct {
	start                                 float64
	n                                     int
	cpuSum, cpuMax, ioSum                 float64
	cpuN, ioN                             int
	memSum, memPctSum, memMax             float64
	memN                                  int
	swapSum, swapMax                      float64
	swapN                                 int
	loadSum, loadMax                      float64
	loadN                                 int
	netRxSum, netRxMax                    float64
	netTxSum, netTxMax                    float64
	netN                                  int
	diskUsedSum, diskFreeMin              float64
	diskN                                 int
	rdSum, rdMax, wrSum, wrMax            float64
	rdN, wrN                              int
	utilSum, utilMax                      float64
	utilN                                 int
	raplSum, raplMax                      float64
	raplN                                 int
	tempMax                               float64
	hasTemp                               bool
	tempsMax                              map[string]float64
	fansSum                               map[string]float64
	fansN                                 map[string]int
	apiPredict, apiTotal, apiScans, apiOK int
	api4xx, api5xx, apiHealth             int
	peakCount                             int
}

func newBucket(start float64) *bucketAgg {
	return &bucketAgg{
		start: start, diskFreeMin: math.Inf(1),
		tempsMax: map[string]float64{}, fansSum: map[string]float64{}, fansN: map[string]int{},
	}
}

func (b *bucketAgg) addHist(r histRecord) {
	b.n++
	b.cpuSum += r.CpuPct
	b.cpuN++
	if r.CpuPct > b.cpuMax {
		b.cpuMax = r.CpuPct
	}
	b.ioSum += r.IoWaitPct
	b.ioN++
	b.memSum += r.MemUsedMb
	b.memPctSum += r.MemUsedPct
	b.memN++
	if r.MemUsedMb > b.memMax {
		b.memMax = r.MemUsedMb
	}
	if r.HasSwap {
		b.swapSum += r.SwapPct
		b.swapN++
		if r.SwapPct > b.swapMax {
			b.swapMax = r.SwapPct
		}
	}
	if r.HasLoad {
		b.loadSum += r.Load1
		b.loadN++
		if r.Load1 > b.loadMax {
			b.loadMax = r.Load1
		}
	}
	if r.HasNet {
		b.netRxSum += r.NetRxMbps
		b.netTxSum += r.NetTxMbps
		b.netN++
		if r.NetRxMbps > b.netRxMax {
			b.netRxMax = r.NetRxMbps
		}
		if r.NetTxMbps > b.netTxMax {
			b.netTxMax = r.NetTxMbps
		}
	}
	b.diskUsedSum += r.DiskUsedGb
	b.diskN++
	if r.DiskFreeGb > 0 && r.DiskFreeGb < b.diskFreeMin {
		b.diskFreeMin = r.DiskFreeGb
	}
	b.rdSum += r.DiskReadMbps
	b.rdN++
	if r.DiskReadMbps > b.rdMax {
		b.rdMax = r.DiskReadMbps
	}
	b.wrSum += r.DiskWriteMbps
	b.wrN++
	if r.DiskWriteMbps > b.wrMax {
		b.wrMax = r.DiskWriteMbps
	}
	b.utilSum += r.DiskUtilPct
	b.utilN++
	if r.DiskUtilPct > b.utilMax {
		b.utilMax = r.DiskUtilPct
	}
	b.raplSum += r.RaplW
	b.raplN++
	if r.RaplW > b.raplMax {
		b.raplMax = r.RaplW
	}
	if r.HasTemp {
		if !b.hasTemp || r.TempMax > b.tempMax {
			b.tempMax = r.TempMax
			b.hasTemp = true
		}
	}
	b.apiPredict += r.APIPredict
	b.apiTotal += r.APITotal
	b.apiScans += r.APIScans
	b.apiOK += r.APIOK
	b.api4xx += r.API4xx
	b.api5xx += r.API5xx
	b.apiHealth += r.APIHealth
	if r.Mode == "peak" {
		b.peakCount++
	}
}

func (b *bucketAgg) add(rec map[string]any) {
	b.n++
	if v, ok := fnum(rec, "cpu_pct"); ok {
		b.cpuSum += v
		b.cpuN++
		if v > b.cpuMax {
			b.cpuMax = v
		}
	}
	if v, ok := fnum(rec, "iowait_pct"); ok {
		b.ioSum += v
		b.ioN++
	}
	if v, ok := fnum(rec, "mem_used_mb"); ok {
		b.memSum += v
		b.memN++
		if v > b.memMax {
			b.memMax = v
		}
	}
	if v, ok := fnum(rec, "mem_used_pct"); ok {
		b.memPctSum += v
	}
	if v, ok := fnum(rec, "swap_pct"); ok {
		b.swapSum += v
		b.swapN++
		if v > b.swapMax {
			b.swapMax = v
		}
	}
	if v, ok := fnum(rec, "load1"); ok {
		b.loadSum += v
		b.loadN++
		if v > b.loadMax {
			b.loadMax = v
		}
	}
	rx, rxOK := fnum(rec, "net_rx_mbps")
	tx, txOK := fnum(rec, "net_tx_mbps")
	if rxOK || txOK {
		b.netRxSum += rx
		b.netTxSum += tx
		b.netN++
		if rx > b.netRxMax {
			b.netRxMax = rx
		}
		if tx > b.netTxMax {
			b.netTxMax = tx
		}
	}
	if v, ok := fnum(rec, "disk_used_gb"); ok {
		b.diskUsedSum += v
		b.diskN++
	}
	if v, ok := fnum(rec, "disk_free_gb"); ok {
		if v < b.diskFreeMin {
			b.diskFreeMin = v
		}
	}
	if v, ok := fnum(rec, "disk_read_mbps"); ok {
		b.rdSum += v
		b.rdN++
		if v > b.rdMax {
			b.rdMax = v
		}
	}
	if v, ok := fnum(rec, "disk_write_mbps"); ok {
		b.wrSum += v
		b.wrN++
		if v > b.wrMax {
			b.wrMax = v
		}
	}
	if v, ok := fnum(rec, "disk_util_pct"); ok {
		b.utilSum += v
		b.utilN++
		if v > b.utilMax {
			b.utilMax = v
		}
	}
	if v, ok := fnum(rec, "rapl_w"); ok {
		b.raplSum += v
		b.raplN++
		if v > b.raplMax {
			b.raplMax = v
		}
	}
	for k, v := range mapFloat(rec, "temps_c") {
		if v > b.tempsMax[k] {
			b.tempsMax[k] = v
		}
		if !b.hasTemp || v > b.tempMax {
			b.tempMax = v
			b.hasTemp = true
		}
	}
	for k, v := range mapFloat(rec, "fans_rpm") {
		b.fansSum[k] += v
		b.fansN[k]++
	}
	if api, ok := rec["api"].(map[string]any); ok {
		b.apiPredict += inum(api, "api_predict")
		b.apiTotal += inum(api, "total")
		b.apiScans += inum(api, "scans")
		b.apiOK += inum(api, "api_ok")
		b.api4xx += inum(api, "api_4xx")
		b.api5xx += inum(api, "api_5xx")
		b.apiHealth += inum(api, "health")
	}
	if rec["mode"] == "peak" {
		b.peakCount++
	}
}

func (b *bucketAgg) output() map[string]any {
	// Los buckets con datos llevan gap=false implícito; los huecos se emiten en buildHistory con gap=true.
	div := func(sum float64, n int) float64 {
		if n == 0 {
			return 0
		}
		return round(sum/float64(n), 3)
	}
	fansAvg := map[string]float64{}
	for k, n := range b.fansN {
		if n > 0 {
			fansAvg[k] = round(b.fansSum[k]/float64(n), 1)
		}
	}
	mode := "idle"
	if b.peakCount > 0 {
		mode = "peak"
	}
	var freeMin any
	if !math.IsInf(b.diskFreeMin, 1) {
		freeMin = round(b.diskFreeMin, 2)
	}
	pt := map[string]any{
		"t": b.start, "n": b.n, "mode": mode,
		"cpu_pct": round(div(b.cpuSum, b.cpuN), 2), "cpu_max_pct": round(b.cpuMax, 2),
		"iowait_pct":  round(div(b.ioSum, b.ioN), 2),
		"mem_used_mb": round(div(b.memSum, b.memN), 1), "mem_used_max_mb": round(b.memMax, 1),
		"mem_used_pct":     round(div(b.memPctSum, b.n), 1),
		"swap_pct":         round(div(b.swapSum, b.swapN), 1),
		"swap_pct_max":     round(b.swapMax, 1),
		"load1":            round(div(b.loadSum, b.loadN), 2),
		"load1_max":        round(b.loadMax, 2),
		"net_rx_mbps":      round(div(b.netRxSum, b.netN), 3),
		"net_rx_max_mbps":  round(b.netRxMax, 3),
		"net_tx_mbps":      round(div(b.netTxSum, b.netN), 3),
		"net_tx_max_mbps":  round(b.netTxMax, 3),
		"disk_used_gb":     round(div(b.diskUsedSum, b.diskN), 2),
		"disk_free_gb_min": freeMin,
		"disk_read_mbps":   round(div(b.rdSum, b.rdN), 3), "disk_read_max_mbps": round(b.rdMax, 3),
		"disk_write_mbps": round(div(b.wrSum, b.wrN), 3), "disk_write_max_mbps": round(b.wrMax, 3),
		"disk_util_pct": round(div(b.utilSum, b.utilN), 2), "disk_util_max_pct": round(b.utilMax, 2),
		"rapl_w": round(div(b.raplSum, b.raplN), 2), "rapl_max_w": round(b.raplMax, 2),
		"temps_c_max": b.tempsMax, "fans_rpm_avg": fansAvg,
		"api_predict": b.apiPredict, "api_total": b.apiTotal,
		"api_scans": b.apiScans, "api_ok": b.apiOK, "api_4xx": b.api4xx,
		"api_5xx": b.api5xx, "api_health": b.apiHealth,
	}
	if b.hasTemp {
		pt["temp_max_c"] = round(b.tempMax, 1)
	} else {
		pt["temp_max_c"] = nil
	}
	return pt
}

func buildHistory(logDir, rangeKey string, now time.Time) (map[string]any, error) {
	spec, ok := rangeSpecs[rangeKey]
	if !ok {
		rangeKey = "24h"
		spec = rangeSpecs[rangeKey]
	}
	to := float64(now.UnixNano()) / 1e9
	from := to - spec.dur.Seconds()
	buckets := map[int64]*bucketAgg{}
	for _, path := range metricFiles(logDir, from, to) {
		for _, hr := range loadHistRecords(path) {
			if hr.T < from || hr.T > to {
				continue
			}
			bs := int64(math.Floor(hr.T/float64(spec.bucket))) * spec.bucket
			b, exists := buckets[bs]
			if !exists {
				b = newBucket(float64(bs))
				buckets[bs] = b
			}
			b.addHist(hr)
		}
	}
	bucketDur := float64(spec.bucket)
	first := int64(math.Floor(from/bucketDur)) * spec.bucket
	last := int64(math.Floor(to/bucketDur)) * spec.bucket
	points := make([]map[string]any, 0, int((last-first)/spec.bucket)+1)
	for bs := first; bs <= last; bs += spec.bucket {
		if b, ok := buckets[bs]; ok {
			points = append(points, b.output())
		} else {
			points = append(points, map[string]any{"t": float64(bs), "n": 0, "gap": true})
		}
	}
	return map[string]any{
		"range": rangeKey, "from": from, "to": to,
		"bucket_seconds": spec.bucket, "points": points,
	}, nil
}

func maxTempOf(rec map[string]any) (float64, bool) {
	best, found := 0.0, false
	for _, v := range mapFloat(rec, "temps_c") {
		if !found || v > best {
			best, found = v, true
		}
	}
	return best, found
}

type peakCacheEntry struct {
	data   map[string]any
	frozen bool
	at     time.Time
}

var peakCacheMu sync.Mutex
var peakCache = map[string]peakCacheEntry{}

func computePeaks(logDir, day string, now time.Time, startMin, endMin int) map[string]any {
	out := map[string]any{"date": day, "samples": 0}
	startDay, err := time.ParseInLocation("2006-01-02", day, time.Local)
	if err != nil {
		return out
	}
	if endMin <= startMin {
		endMin = startMin + 60
	}
	from := startDay.Add(time.Duration(startMin) * time.Minute)
	to := startDay.Add(time.Duration(endMin) * time.Minute)
	out["from"] = from.Format(time.RFC3339)
	out["to"] = to.Format(time.RFC3339)
	type samplePeak struct {
		ts, mode                     string
		cpu, write, util, rapl, temp float64
		hasTemp                      bool
		topCPU                       any
	}
	var ag bucketAgg
	ag = *newBucket(0)
	var cpuTop []samplePeak
	path := filepath.Join(logDir, "metrics-"+day+".jsonl")
	err = readRecords(path, func(rec map[string]any) {
		t, ok := recordTime(rec)
		if !ok || t < float64(from.Unix()) || t >= float64(to.Unix()) {
			return
		}
		ag.add(rec)
		temp, has := maxTempOf(rec)
		cpu, _ := fnum(rec, "cpu_pct")
		wr, _ := fnum(rec, "disk_write_mbps")
		util, _ := fnum(rec, "disk_util_pct")
		rapl, _ := fnum(rec, "rapl_w")
		ts, _ := rec["ts"].(string)
		mode, _ := rec["mode"].(string)
		cpuTop = append(cpuTop, samplePeak{
			ts: ts, cpu: cpu, write: wr, util: util, rapl: rapl,
			temp: temp, hasTemp: has, topCPU: rec["top_cpu"], mode: mode,
		})
	})
	if err != nil && !os.IsNotExist(err) {
		out["error"] = err.Error()
	}
	out["samples"] = ag.n
	if ag.n == 0 {
		return out
	}
	out["cpu_avg_pct"] = round(ag.cpuSum/float64(max(ag.cpuN, 1)), 2)
	out["cpu_max_pct"] = round(ag.cpuMax, 2)
	out["mem_max_mb"] = round(ag.memMax, 1)
	out["mem_max_pct"] = round(ag.memPctSum/float64(ag.n), 1)
	out["disk_write_max_mbps"] = round(ag.wrMax, 3)
	out["disk_read_max_mbps"] = round(ag.rdMax, 3)
	out["disk_util_max_pct"] = round(ag.utilMax, 2)
	out["rapl_avg_w"] = round(ag.raplSum/float64(max(ag.raplN, 1)), 2)
	out["rapl_max_w"] = round(ag.raplMax, 2)
	if ag.hasTemp {
		out["temp_max_c"] = round(ag.tempMax, 1)
	}
	out["temps_c_max"] = ag.tempsMax
	fansAvg := map[string]float64{}
	for k, n := range ag.fansN {
		if n > 0 {
			fansAvg[k] = round(ag.fansSum[k]/float64(n), 1)
		}
	}
	out["fans_rpm_avg"] = fansAvg
	out["swap_pct_max"] = round(ag.swapMax, 1)
	out["load1_max"] = round(ag.loadMax, 2)
	out["net_rx_max_mbps"] = round(ag.netRxMax, 3)
	out["net_tx_max_mbps"] = round(ag.netTxMax, 3)
	out["api_predict"] = ag.apiPredict
	out["api_total"] = ag.apiTotal
	out["api_ok"] = ag.apiOK
	out["api_4xx"] = ag.api4xx
	out["api_5xx"] = ag.api5xx
	out["api_health"] = ag.apiHealth
	out["api_scans"] = ag.apiScans
	sort.Slice(cpuTop, func(i, j int) bool { return cpuTop[i].cpu > cpuTop[j].cpu })
	top := make([]map[string]any, 0, 3)
	for i := 0; i < len(cpuTop) && i < 3; i++ {
		s := cpuTop[i]
		item := map[string]any{
			"ts": s.ts, "cpu_pct": round(s.cpu, 2), "disk_write_mbps": round(s.write, 3),
			"disk_util_pct": round(s.util, 2), "rapl_w": round(s.rapl, 2), "top_cpu": s.topCPU,
		}
		if s.hasTemp {
			item["temp_max_c"] = round(s.temp, 1)
		}
		top = append(top, item)
	}
	out["top_cpu"] = top
	return out
}

func buildPeaks(logDir, day string, now time.Time) map[string]any {
	return buildPeaksWindow(logDir, day, now, 2*60+50, 3*60+50)
}

func buildPeaksWindow(logDir, day string, now time.Time, startMin, endMin int) map[string]any {
	if day == "" {
		loc := now.In(time.Local)
		if endMin <= startMin {
			endMin = startMin + 60
		}
		if loc.Hour()*60+loc.Minute() < endMin {
			loc = loc.AddDate(0, 0, -1)
		}
		day = loc.Format("2006-01-02")
	}
	loc := now.In(time.Local)
	today := loc.Format("2006-01-02")
	hm := loc.Hour()*60 + loc.Minute()
	frozen := day < today || (day == today && hm >= endMin)
	key := fmt.Sprintf("%s|%s|%d|%d", logDir, day, startMin, endMin)
	peakCacheMu.Lock()
	if e, ok := peakCache[key]; ok {
		if (frozen && e.frozen) || (!frozen && now.Sub(e.at) < 15*time.Second) {
			peakCacheMu.Unlock()
			return e.data
		}
	}
	peakCacheMu.Unlock()
	data := computePeaks(logDir, day, now, startMin, endMin)
	peakCacheMu.Lock()
	peakCache[key] = peakCacheEntry{data: data, frozen: frozen, at: now}
	peakCacheMu.Unlock()
	return data
}
