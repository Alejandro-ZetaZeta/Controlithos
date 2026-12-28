package main

import (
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

type netCounters struct {
	rxBytes, txBytes, rxErrors, txErrors, rxDrops, txDrops float64
}

type liveCollector struct {
	prevTime     time.Time
	prevCPU      cpuTimes
	hasCPU       bool
	prevDisk     diskCounters
	hasDisk      bool
	prevNet      netCounters
	hasNet       bool
	prevRAPL     raplReading
	hasRAPL      bool
	diskDevice   string
	peakEnabled  bool
	peakStartMin int
	peakEndMin   int
	mounts       []string
}

func inPeakWindow(hm, start, end int) bool {
	if start == end {
		return false
	}
	if start < end {
		return hm >= start && hm < end
	}
	return hm >= start || hm < end
}

func modeFor(t time.Time, enabled bool, startMin, endMin int) string {
	if !enabled {
		return "idle"
	}
	hm := t.Hour()*60 + t.Minute()
	if inPeakWindow(hm, startMin, endMin) {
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

func parseDiskstatsMap(data string) map[string]diskCounters {
	out := map[string]diskCounters{}
	for _, line := range strings.Split(data, "\n") {
		p := strings.Fields(line)
		if len(p) < 14 {
			continue
		}
		parse := func(i int) float64 {
			v, _ := strconv.ParseFloat(p[i], 64)
			return v
		}
		out[p[2]] = diskCounters{
			sectorsRead: parse(5), sectorsWritten: parse(9),
			readIOs: parse(3), writeIOs: parse(7), ioMS: parse(12),
		}
	}
	return out
}

func parseMountinfoRootMajorMinor(data, mountPoint string) string {
	for _, line := range strings.Split(data, "\n") {
		left := strings.SplitN(line, " - ", 2)[0]
		fields := strings.Fields(left)
		if len(fields) < 5 {
			continue
		}
		if strings.ReplaceAll(fields[4], `\040`, " ") == mountPoint {
			return fields[2]
		}
	}
	return ""
}

func blockDeviceNameForMajorMinor(majmin string, realpath func(string) (string, error), isPartition func(string) bool) string {
	if majmin == "" {
		return ""
	}
	real, err := realpath(filepath.Join("/sys/dev/block", majmin))
	if err != nil || real == "" {
		return ""
	}
	name := filepath.Base(real)
	if name == "" || name == "." || name == string(filepath.Separator) {
		return ""
	}
	if isPartition(name) {
		name = filepath.Base(filepath.Dir(real))
	}
	return name
}

func isPartitionBlock(name string) bool {
	_, err := os.Stat(filepath.Join("/sys/class/block", name, "partition"))
	return err == nil
}

func pickDiskDevice(names []string, preferred string, isPartition func(string) bool) string {
	for _, n := range names {
		if preferred != "" && n == preferred {
			return n
		}
	}
	usable := make([]string, 0, len(names))
	for _, n := range names {
		if strings.HasPrefix(n, "loop") || strings.HasPrefix(n, "ram") ||
			strings.HasPrefix(n, "zram") || strings.HasPrefix(n, "sr") ||
			strings.HasPrefix(n, "fd") || strings.HasPrefix(n, "dm-") ||
			strings.HasPrefix(n, "md") {
			continue
		}
		if isPartition(n) {
			continue
		}
		usable = append(usable, n)
	}
	sort.Strings(usable)
	for _, prefix := range []string{"nvme", "vd", "xvd", "sd", "mmcblk", "hd"} {
		for _, n := range usable {
			if strings.HasPrefix(n, prefix) {
				return n
			}
		}
	}
	if len(usable) > 0 {
		return usable[0]
	}
	return ""
}

func detectRootDiskDevice() string {
	if env := strings.TrimSpace(os.Getenv("CONTROLITHOS_DISK_DEVICE")); env != "" {
		return env
	}
	if data, err := readText("/proc/self/mountinfo"); err == nil {
		majmin := parseMountinfoRootMajorMinor(data, "/")
		if name := blockDeviceNameForMajorMinor(majmin, filepath.EvalSymlinks, isPartitionBlock); name != "" {
			return name
		}
	}
	return ""
}

func diskstatNames(m map[string]diskCounters) []string {
	names := make([]string, 0, len(m))
	for k := range m {
		names = append(names, k)
	}
	sort.Strings(names)
	return names
}

func parseNetDev(data string) map[string]netCounters {
	out := map[string]netCounters{}
	lines := strings.Split(data, "\n")
	for i, line := range lines {
		if i == 0 {
			continue
		}
		idx := strings.Index(line, ":")
		if idx < 0 {
			continue
		}
		iface := strings.TrimSpace(line[:idx])
		fields := strings.Fields(line[idx+1:])
		if len(fields) < 16 {
			continue
		}
		parse := func(i int) float64 {
			v, _ := strconv.ParseFloat(fields[i], 64)
			return v
		}
		out[iface] = netCounters{
			rxBytes: parse(0), rxErrors: parse(2), rxDrops: parse(3),
			txBytes: parse(8), txErrors: parse(10), txDrops: parse(11),
		}
	}
	return out
}

func sumNetCounters(stats map[string]netCounters) netCounters {
	var total netCounters
	for iface, s := range stats {
		if iface == "lo" || strings.HasPrefix(iface, "docker") ||
			strings.HasPrefix(iface, "veth") || strings.HasPrefix(iface, "br-") ||
			strings.HasPrefix(iface, "virbr") || strings.HasPrefix(iface, "tailscale") {
			continue
		}
		total.rxBytes += s.rxBytes
		total.txBytes += s.txBytes
		total.rxErrors += s.rxErrors
		total.txErrors += s.txErrors
		total.rxDrops += s.rxDrops
		total.txDrops += s.txDrops
	}
	return total
}

func readNetCounters() (netCounters, bool) {
	data, err := readText("/proc/net/dev")
	if err != nil {
		return netCounters{}, false
	}
	return sumNetCounters(parseNetDev(data)), true
}

func readUptimeSeconds() (float64, bool) {
	data, err := readText("/proc/uptime")
	if err != nil {
		return 0, false
	}
	fields := strings.Fields(data)
	if len(fields) == 0 {
		return 0, false
	}
	v, err := strconv.ParseFloat(fields[0], 64)
	return v, err == nil
}

func readBootID() string {
	data, err := readText("/proc/sys/kernel/random/boot_id")
	if err != nil {
		return ""
	}
	return strings.TrimSpace(data)
}

func readFileSystems(mounts []string) map[string]any {
	out := map[string]any{}
	for _, mp := range mounts {
		totalGB, usedGB, freeGB, usedPct := readStatfs(mp)
		if totalGB <= 0 {
			continue
		}
		out[mp] = map[string]any{
			"total_gb": totalGB, "used_gb": usedGB, "free_gb": freeGB, "used_pct": usedPct,
		}
	}
	return out
}

func readDiskCountersWithDevice(preferred string) (diskCounters, string, bool) {
	data, err := readText("/proc/diskstats")
	if err != nil {
		return diskCounters{}, "", false
	}
	all := parseDiskstatsMap(data)
	if len(all) == 0 {
		return diskCounters{}, "", false
	}
	dev := preferred
	if _, ok := all[dev]; !ok || dev == "" {
		dev = pickDiskDevice(diskstatNames(all), detectRootDiskDevice(), isPartitionBlock)
	}
	if dev == "" {
		return diskCounters{}, "", false
	}
	ds, ok := all[dev]
	return ds, dev, ok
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
	return readPowerStateAt("/sys/class/power_supply")
}

func readPowerStateAt(base string) (acOnline *bool, battStatus string, battCapacity *int) {
	entries, _ := os.ReadDir(base)
	var acNames, batNames []string
	for _, e := range entries {
		name := e.Name()
		upper := strings.ToUpper(name)
		typ := strings.TrimSpace(readTrim(filepath.Join(base, name, "type")))
		if _, err := os.Stat(filepath.Join(base, name, "online")); err == nil &&
			(typ == "Mains" || upper == "AC" || upper == "ACAD" || upper == "ADP1" || upper == "AC0" || upper == "AC1" || strings.HasPrefix(upper, "AC")) {
			acNames = append(acNames, name)
		}
		if _, err := os.Stat(filepath.Join(base, name, "capacity")); err == nil &&
			(typ == "Battery" || strings.HasPrefix(upper, "BAT")) {
			batNames = append(batNames, name)
		}
	}
	sort.Strings(acNames)
	sort.Strings(batNames)
	if len(acNames) == 0 {
		acNames = []string{"AC"}
	}
	if len(batNames) == 0 {
		batNames = []string{"BAT0"}
	}
	for _, name := range acNames {
		if raw, err := readText(filepath.Join(base, name, "online")); err == nil {
			v := strings.TrimSpace(raw) == "1"
			acOnline = &v
			break
		}
	}
	for _, name := range batNames {
		found := false
		if raw, err := readText(filepath.Join(base, name, "status")); err == nil {
			battStatus = strings.TrimSpace(raw)
			found = true
		}
		if raw, err := readText(filepath.Join(base, name, "capacity")); err == nil {
			if v, err := strconv.Atoi(strings.TrimSpace(raw)); err == nil {
				battCapacity = &v
				found = true
			}
		}
		if found {
			break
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
		"mode": modeFor(now, c.peakEnabled, c.peakStartMin, c.peakEndMin),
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

	mounts := c.mounts
	if len(mounts) == 0 {
		mounts = []string{"/"}
	}
	rec["filesystems"] = readFileSystems(mounts)
	totalGB, usedGB, freeGB, usedPct := readStatfs("/")
	rec["disk_total_gb"] = totalGB
	rec["disk_used_gb"] = usedGB
	rec["disk_free_gb"] = freeGB
	rec["disk_used_pct"] = usedPct

	if ds, dev, ok := readDiskCountersWithDevice(c.diskDevice); ok {
		c.diskDevice = dev
		rec["disk_device"] = dev
		if c.hasDisk && dt > 0 {
			dr := math.Max(0, ds.sectorsRead-c.prevDisk.sectorsRead)
			dw := math.Max(0, ds.sectorsWritten-c.prevDisk.sectorsWritten)
			rio := math.Max(0, ds.readIOs-c.prevDisk.readIOs)
			wio := math.Max(0, ds.writeIOs-c.prevDisk.writeIOs)
			dio := math.Max(0, ds.ioMS-c.prevDisk.ioMS)
			rec["disk_read_mbps"] = round(dr*512/1048576/dt, 3)
			rec["disk_write_mbps"] = round(dw*512/1048576/dt, 3)
			rec["disk_read_iops"] = round(rio/dt, 1)
			rec["disk_write_iops"] = round(wio/dt, 1)
			rec["disk_util_pct"] = round(math.Min(100, 100*dio/(dt*1000)), 1)
		}
		c.prevDisk = ds
		c.hasDisk = true
	}

	if nc, ok := readNetCounters(); ok {
		if c.hasNet && dt > 0 {
			rec["net_rx_mbps"] = round(math.Max(0, nc.rxBytes-c.prevNet.rxBytes)/1048576/dt, 3)
			rec["net_tx_mbps"] = round(math.Max(0, nc.txBytes-c.prevNet.txBytes)/1048576/dt, 3)
			rec["net_rx_errors"] = math.Max(0, nc.rxErrors-c.prevNet.rxErrors)
			rec["net_tx_errors"] = math.Max(0, nc.txErrors-c.prevNet.txErrors)
			rec["net_rx_drops"] = math.Max(0, nc.rxDrops-c.prevNet.rxDrops)
			rec["net_tx_drops"] = math.Max(0, nc.txDrops-c.prevNet.txDrops)
		}
		c.prevNet = nc
		c.hasNet = true
	}

	if uptime, ok := readUptimeSeconds(); ok {
		rec["uptime_s"] = round(uptime, 1)
	}
	if id := readBootID(); id != "" {
		rec["boot_id"] = id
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
