package main

import (
	"bufio"
	"encoding/json"
	"math"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"time"
)

type cpuTimes struct {
	total, idle, iowait float64
}

type diskCounters struct {
	sectorsRead, sectorsWritten float64
	readIOs, writeIOs           float64
	ioMS                        float64
}

type raplReading struct {
	energy float64
	max    float64
}

type liveCollector struct {
	prevTime time.Time
	prevCPU  cpuTimes
	hasCPU   bool
	prevDisk diskCounters
	hasDisk  bool
	prevRAPL raplReading
	hasRAPL  bool
}

func modeFor(t time.Time) string {
	hm := t.Hour()*60 + t.Minute()
	if hm >= 2*60+50 && hm < 3*60+50 {
		return "peak"
	}
	return "idle"
}

func readCPUTimes() (cpuTimes, error) {
	data, err := readText("/proc/stat")
	if err != nil {
		return cpuTimes{}, err
	}
	line := strings.SplitN(data, "\n", 2)[0]
	parts := strings.Fields(line)
	if len(parts) < 9 || parts[0] != "cpu" {
		return cpuTimes{}, os.ErrInvalid
	}
	var vals [8]float64
	for i := 0; i < 8; i++ {
		vals[i], _ = strconv.ParseFloat(parts[i+1], 64)
	}
	// user nice system idle iowait irq softirq steal; idleAll includes iowait
	total := vals[0] + vals[1] + vals[2] + vals[3] + vals[4] + vals[5] + vals[6] + vals[7]
	return cpuTimes{total: total, idle: vals[3] + vals[4], iowait: vals[4]}, nil
}

func readMeminfo() map[string]float64 {
	out := map[string]float64{}
	data, err := readText("/proc/meminfo")
	if err != nil {
		return out
	}
	for _, line := range strings.Split(data, "\n") {
		parts := strings.Fields(line)
		if len(parts) < 2 {
			continue
		}
		v, err := strconv.ParseFloat(parts[1], 64)
		if err != nil {
			continue
		}
		out[strings.TrimSuffix(parts[0], ":")] = v * 1024
	}
	return out
}

func readLoadavg() [3]float64 {
	var out [3]float64
	data, err := readText("/proc/loadavg")
	if err != nil {
		return out
	}
	parts := strings.Fields(data)
	for i := 0; i < 3 && i < len(parts); i++ {
		out[i], _ = strconv.ParseFloat(parts[i], 64)
	}
	return out
}

func readDiskstats() (diskCounters, error) {
	f, err := os.Open("/proc/diskstats")
	if err != nil {
		return diskCounters{}, err
	}
	defer f.Close()
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		p := strings.Fields(sc.Text())
		if len(p) < 14 || p[2] != "sda" {
			continue
		}
		parse := func(i int) float64 {
			v, _ := strconv.ParseFloat(p[i], 64)
			return v
		}
		return diskCounters{
			sectorsRead: parse(5), sectorsWritten: parse(9),
			readIOs: parse(3), writeIOs: parse(7), ioMS: parse(12),
		}, nil
	}
	return diskCounters{}, os.ErrNotExist
}

func readRAPL() (raplReading, bool) {
	e, err := readText("/sys/class/powercap/intel-rapl:0/energy_uj")
	if err != nil {
		return raplReading{}, false
	}
	ev, err := strconv.ParseFloat(strings.TrimSpace(e), 64)
	if err != nil {
		return raplReading{}, false
	}
	max := 262143328850.0
	if m, err := readText("/sys/class/powercap/intel-rapl:0/max_energy_range_uj"); err == nil {
		if mv, err := strconv.ParseFloat(strings.TrimSpace(m), 64); err == nil && mv > 0 {
			max = mv
		}
	}
	return raplReading{energy: ev, max: max}, true
}

func hwmonSensors() (map[string]float64, map[string]float64) {
	temps := map[string]float64{}
	fans := map[string]float64{}
	hdirs, _ := filepath.Glob("/sys/class/hwmon/hwmon*")
	sort.Strings(hdirs)
	for _, hdir := range hdirs {
		chip, err := readText(filepath.Join(hdir, "name"))
		if err != nil {
			continue
		}
		chip = strings.TrimSpace(chip)
		paths, _ := filepath.Glob(filepath.Join(hdir, "temp*_input"))
		sort.Strings(paths)
		for _, p := range paths {
			base := filepath.Base(p)
			stem := strings.TrimSuffix(base, "_input")
			raw, err := readText(p)
			if err != nil {
				continue
			}
			v, err := strconv.ParseFloat(strings.TrimSpace(raw), 64)
			if err != nil {
				continue
			}
			label := ""
			if l, err := readText(filepath.Join(hdir, stem+"_label")); err == nil {
				label = strings.TrimSpace(l)
			}
			if label == "" {
				label = stem
			}
			key := chip + ":" + label
			for {
				if _, exists := temps[key]; !exists {
					break
				}
				key += "+"
			}
			temps[key] = round(v/1000, 1)
		}
		fpaths, _ := filepath.Glob(filepath.Join(hdir, "fan*_input"))
		sort.Strings(fpaths)
		for _, p := range fpaths {
			base := filepath.Base(p)
			stem := strings.TrimSuffix(base, "_input")
			raw, err := readText(p)
			if err != nil {
				continue
			}
			v, err := strconv.ParseFloat(strings.TrimSpace(raw), 64)
			if err != nil {
				continue
			}
			label := ""
			if l, err := readText(filepath.Join(hdir, stem+"_label")); err == nil {
				label = strings.TrimSpace(l)
			}
			if label == "" {
				label = stem
			}
			key := chip + ":" + label
			for {
				if _, exists := fans[key]; !exists {
					break
				}
				key += "+"
			}
			fans[key] = v
		}
	}
	return temps, fans
}

func readPowerState() (acOnline *bool, battStatus string, battCapacity *int) {
	if raw, err := readText("/sys/class/power_supply/AC/online"); err == nil {
		v := strings.TrimSpace(raw) == "1"
		acOnline = &v
	}
	if raw, err := readText("/sys/class/power_supply/BAT0/status"); err == nil {
		battStatus = strings.TrimSpace(raw)
	}
	if raw, err := readText("/sys/class/power_supply/BAT0/capacity"); err == nil {
		if v, err := strconv.Atoi(strings.TrimSpace(raw)); err == nil {
			battCapacity = &v
		}
	}
	return
}

func (c *liveCollector) sample() map[string]any {
	now := time.Now()
	rec := map[string]any{
		"ts":   now.Format(time.RFC3339),
		"t":    float64(now.UnixNano()) / 1e9,
		"live": true,
		"mode": modeFor(now),
	}
	var dt float64
	if !c.prevTime.IsZero() {
		dt = now.Sub(c.prevTime).Seconds()
	}

	if ct, err := readCPUTimes(); err == nil {
		if c.hasCPU && dt > 0 {
			dtotal := ct.total - c.prevCPU.total
			didle := ct.idle - c.prevCPU.idle
			diowait := ct.iowait - c.prevCPU.iowait
			if dtotal > 0 {
				rec["cpu_pct"] = round(100*(1-didle/dtotal), 2)
				rec["iowait_pct"] = round(100*diowait/dtotal, 2)
			}
		}
		c.prevCPU = ct
		c.hasCPU = true
	}

	load := readLoadavg()
	rec["load1"], rec["load5"], rec["load15"] = round(load[0], 2), round(load[1], 2), round(load[2], 2)

	mi := readMeminfo()
	mt, ma := mi["MemTotal"], mi["MemAvailable"]
	mu := math.Max(0, mt-ma)
	st, sf := mi["SwapTotal"], mi["SwapFree"]
	su := math.Max(0, st-sf)
	var memPct, swapPct float64
	if mt > 0 {
		memPct = round(100*mu/mt, 1)
	}
	if st > 0 {
		swapPct = round(100*su/st, 1)
	}
	rec["mem_total_mb"] = round(mt/1048576, 1)
	rec["mem_used_mb"] = round(mu/1048576, 1)
	rec["mem_avail_mb"] = round(ma/1048576, 1)
	rec["mem_used_pct"] = memPct
	rec["swap_used_mb"] = round(su/1048576, 1)
	rec["swap_pct"] = swapPct

	totalGB, usedGB, freeGB, usedPct := readDiskSpace()
	rec["disk_total_gb"] = totalGB
	rec["disk_used_gb"] = usedGB
	rec["disk_free_gb"] = freeGB
	rec["disk_used_pct"] = usedPct

	if ds, err := readDiskstats(); err == nil {
		if c.hasDisk && dt > 0 {
			dr := ds.sectorsRead - c.prevDisk.sectorsRead
			dw := ds.sectorsWritten - c.prevDisk.sectorsWritten
			rio := ds.readIOs - c.prevDisk.readIOs
			wio := ds.writeIOs - c.prevDisk.writeIOs
			dio := ds.ioMS - c.prevDisk.ioMS
			rec["disk_read_mbps"] = round(dr*512/1048576/dt, 3)
			rec["disk_write_mbps"] = round(dw*512/1048576/dt, 3)
			rec["disk_read_iops"] = round(rio/dt, 1)
			rec["disk_write_iops"] = round(wio/dt, 1)
			rec["disk_util_pct"] = round(math.Min(100, 100*dio/(dt*1000)), 1)
		}
		c.prevDisk = ds
		c.hasDisk = true
	}

	if rr, ok := readRAPL(); ok {
		if c.hasRAPL && dt > 0 {
			span := rr.max
			if span <= 0 {
				span = 262143328850
			}
			d := math.Mod(rr.energy-c.prevRAPL.energy+span, span)
			rec["rapl_w"] = round(d/1e6/dt, 3)
		}
		c.prevRAPL = rr
		c.hasRAPL = true
	}

	temps, fans := hwmonSensors()
	rec["temps_c"] = temps
	rec["fans_rpm"] = fans
	ac, bs, bc := readPowerState()
	rec["ac_online"] = ac
	rec["batt_status"] = bs
	rec["batt_capacity"] = bc
	c.prevTime = now
	return rec
}

func mustJSON(v any) []byte {
	b, _ := json.Marshal(v)
	return b
}
