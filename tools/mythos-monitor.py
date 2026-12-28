#!/usr/bin/env python3
"""Muestreador ligero para Controlithos: CPU, RAM, disco, I/O, RAPL, batería, sensores y servicio opcional.

Escribe JSONL en /var/log/mythos-monitor/metrics-YYYY-MM-DD.jsonl (configurable con
CONTROLITHOS_LOG_DIR). Cada CONTROLITHOS_IDLE_INTERVAL segundos en reposo y cada
CONTROLITHOS_PEAK_INTERVAL segundos en la ventana pico (por defecto 02:50-03:50).
"""
import glob
import json
import math
import os
import re
import signal
import subprocess
import sys
import threading
import time
from datetime import datetime, timedelta

def _env_int(name, default, minimum=1):
    raw = os.environ.get(name, "").strip()
    if not raw:
        return default
    try:
        return max(minimum, int(raw))
    except ValueError:
        return default


def _env_hm(name, default):
    raw = os.environ.get(name, "").strip()
    if not raw:
        return default
    try:
        h, m = raw.split(":", 1)
        return (int(h) % 24, int(m) % 60)
    except Exception:
        return default


LOG_DIR = os.environ.get("CONTROLITHOS_LOG_DIR", "/var/log/mythos-monitor")
IDLE_INTERVAL = _env_int("CONTROLITHOS_IDLE_INTERVAL", 60, 5)
PEAK_INTERVAL = _env_int("CONTROLITHOS_PEAK_INTERVAL", 10, 2)
PEAK_START = _env_hm("CONTROLITHOS_PEAK_START", (2, 50))
PEAK_END = _env_hm("CONTROLITHOS_PEAK_END", (3, 50))
PEAK_ENABLED = PEAK_START != PEAK_END
RETAIN_DAYS = _env_int("CONTROLITHOS_RETENTION_DAYS", 35, 1)
DISK_DEVICE_ENV = os.environ.get("CONTROLITHOS_DISK_DEVICE", "").strip()
DISK_MOUNTS = [m.strip() for m in os.environ.get("CONTROLITHOS_DISK_MOUNTS", "/").split(",") if m.strip()] or ["/"]
NET_EXCLUDE_PREFIXES = ("docker", "veth", "br-", "virbr", "tailscale")
SERVICE_PROCESS_MATCH = os.environ.get("CONTROLITHOS_SERVICE_PROCESS", "backend.app.main:app").strip()
PAGE_SIZE = os.sysconf("SC_PAGE_SIZE") if hasattr(os, "sysconf") else 4096
CLK_TCK = os.sysconf("SC_CLK_TCK") if hasattr(os, "sysconf") else 100
REQ_RE = re.compile(r'"(GET|POST|PUT|PATCH|DELETE|HEAD|OPTIONS) (\S+) HTTP/[^"]+" (\d{3})')
_DEFAULT_ENDPOINTS = {
    "/api/predict",
    "/api/predict/batch",
    "/api/predict/benchmark",
    "/api/predict/benchmark/batch",
}
_env_endpoints = os.environ.get("CONTROLITHOS_SERVICE_ENDPOINTS", "").strip()
API_ENDPOINTS = (
    {p.strip() for p in _env_endpoints.split(",") if p.strip()}
    if _env_endpoints
    else _DEFAULT_ENDPOINTS
)


def read_text(path):
    with open(path, "r", encoding="utf-8", errors="replace") as f:
        return f.read()


def meminfo():
    out = {}
    for line in read_text("/proc/meminfo").splitlines():
        parts = line.split()
        if len(parts) >= 2:
            out[parts[0].rstrip(":")] = int(parts[1]) * 1024
    return out


def cpu_times():
    fields = read_text("/proc/stat").splitlines()[0].split()[1:]
    v = [int(x) for x in fields[:8]]  # user nice system idle iowait irq softirq steal
    return sum(v), v[3] + v[4], v[4]


def read_diskstats_map(text=None):
    raw = read_text("/proc/diskstats") if text is None else text
    out = {}
    for line in raw.splitlines():
        p = line.split()
        if len(p) >= 14:
            out[p[2]] = {
                "sectors_read": int(p[5]),
                "sectors_written": int(p[9]),
                "read_ios": int(p[3]),
                "write_ios": int(p[7]),
                "io_ms": int(p[12]),
            }
    return out


def parse_mountinfo_root(text, mount_point="/"):
    for line in text.splitlines():
        left = line.split(" - ", 1)[0]
        fields = left.split()
        if len(fields) < 3:
            continue
        if fields[4].replace("\\040", " ") == mount_point:
            return fields[2]
    return None


def resolve_device_name(majmin, sys_dev_block="/sys/dev/block", sys_class_block="/sys/class/block"):
    if not majmin:
        return None
    real = os.path.realpath(os.path.join(sys_dev_block, majmin))
    name = os.path.basename(real)
    if not name:
        return None
    if os.path.exists(os.path.join(sys_class_block, name, "partition")):
        name = os.path.basename(os.path.dirname(real))
    return name or None


def pick_disk_device(names, preferred="", is_partition=None):
    if is_partition is None:
        is_partition = lambda n: os.path.exists(f"/sys/class/block/{n}/partition")
    if preferred and preferred in names:
        return preferred
    skip = ("loop", "ram", "zram", "sr", "fd", "dm-", "md")
    usable = [n for n in sorted(names) if not n.startswith(skip) and not is_partition(n)]
    for prefix in ("nvme", "vd", "xvd", "sd", "mmcblk", "hd"):
        for n in usable:
            if n.startswith(prefix):
                return n
    return usable[0] if usable else None


def detect_root_disk_device():
    if DISK_DEVICE_ENV:
        return DISK_DEVICE_ENV
    try:
        majmin = parse_mountinfo_root(read_text("/proc/self/mountinfo"))
        if majmin:
            return resolve_device_name(majmin)
    except Exception:
        pass
    return None


def parse_netdev(text):
    stats = {}
    for line in text.splitlines()[1:]:
        if ":" not in line:
            continue
        iface, rest = line.split(":", 1)
        iface = iface.strip()
        nums = rest.split()
        if len(nums) < 16:
            continue
        try:
            stats[iface] = {
                "rx_bytes": int(nums[0]), "rx_errors": int(nums[2]), "rx_drops": int(nums[3]),
                "tx_bytes": int(nums[8]), "tx_errors": int(nums[10]), "tx_drops": int(nums[11]),
            }
        except ValueError:
            continue
    return stats


def net_totals(stats):
    out = {"rx_bytes": 0, "tx_bytes": 0, "rx_errors": 0, "tx_errors": 0, "rx_drops": 0, "tx_drops": 0}
    for iface, s in stats.items():
        if iface == "lo" or iface.startswith(NET_EXCLUDE_PREFIXES):
            continue
        for k in out:
            out[k] += s.get(k, 0)
    return out


def usage_dict(total, used, free):
    return {
        "total_gb": round(total / 1073741824, 2),
        "used_gb": round(used / 1073741824, 2),
        "free_gb": round(free / 1073741824, 2),
        "used_pct": round(100.0 * used / (used + free), 1) if (used + free) else None,
    }


def filesystems_stats(mounts):
    out = {}
    for mp in mounts:
        try:
            st = os.statvfs(mp)
            total = st.f_blocks * st.f_frsize
            used = (st.f_blocks - st.f_bfree) * st.f_frsize
            free = st.f_bavail * st.f_frsize
            out[mp] = usage_dict(total, used, free)
        except Exception:
            continue
    return out


def loadavg():
    return [float(x) for x in read_text("/proc/loadavg").split()[:3]]


def system_info():
    out = {}
    try:
        out["uptime_s"] = round(float(read_text("/proc/uptime").split()[0]), 1)
    except Exception:
        pass
    try:
        out["boot_id"] = read_text("/proc/sys/kernel/random/boot_id").strip()
    except Exception:
        pass
    return out


def parse_systemctl_failed(output):
    units = []
    for line in output.splitlines():
        parts = line.split()
        if parts:
            units.append(parts[0])
    return sorted(dict.fromkeys(units))


def systemd_failed_units():
    try:
        res = subprocess.run(
            ["systemctl", "--failed", "--no-legend", "--plain"],
            capture_output=True, text=True, timeout=3,
        )
    except Exception:
        return []
    if res.returncode != 0:
        return []
    return parse_systemctl_failed(res.stdout)


def rapl_energy():
    try:
        e = int(read_text("/sys/class/powercap/intel-rapl:0/energy_uj").strip())
        m = int(read_text("/sys/class/powercap/intel-rapl:0/max_energy_range_uj").strip())
        return e, m
    except Exception:
        return None


def hwmon_sensors():
    temps = {}
    fans = {}
    for hdir in sorted(glob.glob("/sys/class/hwmon/hwmon*")):
        try:
            chip = read_text(os.path.join(hdir, "name")).strip()
        except Exception:
            continue
        for path in sorted(glob.glob(os.path.join(hdir, "temp*_input"))):
            stem = os.path.basename(path)[:-len("_input")]
            try:
                value = round(int(read_text(path).strip()) / 1000.0, 1)
            except Exception:
                continue
            label = ""
            try:
                label = read_text(os.path.join(hdir, stem + "_label")).strip()
            except Exception:
                pass
            key = f"{chip}:{label or stem}"
            while key in temps:
                key += "+"
            temps[key] = value
        for path in sorted(glob.glob(os.path.join(hdir, "fan*_input"))):
            stem = os.path.basename(path)[:-len("_input")]
            try:
                rpm = int(read_text(path).strip())
            except Exception:
                continue
            label = ""
            try:
                label = read_text(os.path.join(hdir, stem + "_label")).strip()
            except Exception:
                pass
            key = f"{chip}:{label or stem}"
            while key in fans:
                key += "+"
            fans[key] = rpm
    return temps, fans


def power_state(base="/sys/class/power_supply"):
    out = {"ac_online": None, "batt_status": None, "batt_capacity": None}
    try:
        names = sorted(os.listdir(base))
    except Exception:
        names = []
    ac_names, bat_names = [], []
    for name in names:
        p = os.path.join(base, name)
        typ = ""
        try:
            typ = read_text(os.path.join(p, "type")).strip()
        except Exception:
            pass
        upper = name.upper()
        if (typ == "Mains" or upper in ("AC", "ACAD", "ADP1", "AC0", "AC1") or upper.startswith("AC")) \
                and os.path.exists(os.path.join(p, "online")):
            ac_names.append(name)
        if (typ == "Battery" or upper.startswith("BAT")) and os.path.exists(os.path.join(p, "capacity")):
            bat_names.append(name)
    for name in ac_names or ["AC"]:
        try:
            out["ac_online"] = read_text(os.path.join(base, name, "online")).strip() == "1"
            break
        except Exception:
            continue
    for name in bat_names or ["BAT0"]:
        found = False
        try:
            out["batt_status"] = read_text(os.path.join(base, name, "status")).strip()
            found = True
        except Exception:
            pass
        try:
            out["batt_capacity"] = int(read_text(os.path.join(base, name, "capacity")).strip())
            found = True
        except Exception:
            pass
        if found:
            break
    return out


def is_peak(dt):
    if not PEAK_ENABLED:
        return False
    start = PEAK_START[0] * 60 + PEAK_START[1]
    end = PEAK_END[0] * 60 + PEAK_END[1]
    cur = dt.hour * 60 + dt.minute
    if start <= end:
        return start <= cur < end
    return cur >= start or cur < end


def round_or_none(v, nd=3):
    return None if v is None else round(v, nd)


class ServiceWatcher:
    """Seguimiento opcional de un contenedor de servicio (cgroup y conteo de peticiones)."""

    def __init__(self):
        self.cid = None
        self.cg_path = None
        self.log_path = None
        self.last_discover = 0.0
        self.log_inode = None
        self.log_offset = 0
        self.prev_cg = None
        self.prev_oom_kill = None

    def discover(self, now):
        if self.cid and self.log_path and os.path.exists(self.log_path) and now - self.last_discover < 60:
            return
        self.last_discover = now
        found = None
        for cmd_path in glob.glob("/proc/[0-9]*/cmdline"):
            try:
                with open(cmd_path, "rb") as f:
                    cmd = f.read()
            except OSError:
                continue
            if not SERVICE_PROCESS_MATCH or SERVICE_PROCESS_MATCH.encode() not in cmd:
                continue
            pid = cmd_path.split("/")[2]
            try:
                cg = read_text(f"/proc/{pid}/cgroup").strip().splitlines()[-1]
            except OSError:
                continue
            m = re.search(r"(docker-[0-9a-f]{64}\.scope)", cg)
            if not m:
                continue
            cid = m.group(1)[len("docker-"):-len(".scope")]
            cg_path = f"/sys/fs/cgroup/system.slice/{m.group(1)}"
            log_path = f"/var/lib/docker/containers/{cid}/{cid}-json.log"
            if os.path.isdir(cg_path):
                found = (cid, cg_path, log_path if os.path.exists(log_path) else None)
                break
        if found:
            cid, cg_path, log_path = found
            if cid != self.cid:
                self.cid = cid
                self.cg_path = cg_path
                self.prev_cg = None
                self.prev_oom_kill = None
                self.log_path = log_path
                self.log_inode = None
                self.log_offset = 0
                if log_path:
                    try:
                        st = os.stat(log_path)
                        self.log_inode = st.st_ino
                        self.log_offset = st.st_size  # no contar historial
                    except OSError:
                        pass
            else:
                self.cg_path = cg_path
                if log_path and self.log_path is None:
                    self.log_path = log_path
                    try:
                        st = os.stat(log_path)
                        self.log_inode = st.st_ino
                        self.log_offset = st.st_size  # no contar historial
                    except OSError:
                        pass

    def read_cgroup(self, dt):
        out = {"cpu_pct": None, "mem_mb": None, "mem_peak_mb": None, "mem_limit_mb": None,
               "oom_kills": None, "read_mbps": None, "write_mbps": None,
               "read_iops": None, "write_iops": None}
        if not self.cg_path or not os.path.isdir(self.cg_path):
            return out
        try:
            out["mem_mb"] = round(int(read_text(self.cg_path + "/memory.current")) / 1048576, 1)
            out["mem_peak_mb"] = round(int(read_text(self.cg_path + "/memory.peak")) / 1048576, 1)
        except Exception:
            pass
        try:
            raw_max = read_text(self.cg_path + "/memory.max").strip()
            if raw_max != "max":
                out["mem_limit_mb"] = round(int(raw_max) / 1048576, 1)
        except Exception:
            pass
        try:
            oom = None
            for line in read_text(self.cg_path + "/memory.events").splitlines():
                parts = line.split()
                if len(parts) == 2 and parts[0] == "oom_kill":
                    oom = int(parts[1])
                    break
            if oom is not None:
                out["oom_kills"] = 0 if self.prev_oom_kill is None else max(0, oom - self.prev_oom_kill)
                self.prev_oom_kill = oom
        except Exception:
            pass
        cur = {}
        try:
            for line in read_text(self.cg_path + "/cpu.stat").splitlines():
                k, v = line.split()
                if k == "usage_usec":
                    cur["cpu_usec"] = int(v)
        except Exception:
            pass
        try:
            rb = wb = ri = wi = 0
            for line in read_text(self.cg_path + "/io.stat").splitlines():
                for tok in line.split()[1:]:
                    if "=" not in tok:
                        continue
                    k, v = tok.split("=", 1)
                    if k == "rbytes":
                        rb += int(v)
                    elif k == "wbytes":
                        wb += int(v)
                    elif k == "rios":
                        ri += int(v)
                    elif k == "wios":
                        wi += int(v)
            cur.update(rbytes=rb, wbytes=wb, rios=ri, wios=wi)
        except Exception:
            pass
        prev = self.prev_cg
        self.prev_cg = cur
        if prev and dt > 0 and "cpu_usec" in cur and "cpu_usec" in prev:
            out["cpu_pct"] = round(100.0 * (cur["cpu_usec"] - prev["cpu_usec"]) / 1e6 / dt, 2)
        if prev and dt > 0 and "rbytes" in cur and "rbytes" in prev:
            out["read_mbps"] = round((cur["rbytes"] - prev["rbytes"]) / 1048576 / dt, 3)
            out["write_mbps"] = round((cur["wbytes"] - prev["wbytes"]) / 1048576 / dt, 3)
            out["read_iops"] = round((cur["rios"] - prev["rios"]) / dt, 1)
            out["write_iops"] = round((cur["wios"] - prev["wios"]) / dt, 1)
        return out

    def poll_api(self):
        counts = {"total": 0, "api_predict": 0, "api_ok": 0, "api_4xx": 0,
                  "api_5xx": 0, "api_options": 0, "health": 0, "docs": 0, "scans": 0}
        if not self.log_path or not os.path.exists(self.log_path):
            return counts
        try:
            st = os.stat(self.log_path)
            if self.log_inode != st.st_ino:
                self.log_inode = st.st_ino
                self.log_offset = 0
            elif st.st_size < self.log_offset:
                self.log_offset = 0
            with open(self.log_path, "rb") as f:
                f.seek(self.log_offset)
                data = f.read()
            last_nl = data.rfind(b"\n")
            if last_nl < 0:
                return counts
            consumed = data[:last_nl + 1]
            self.log_offset += len(consumed)
            for raw in consumed.splitlines():
                try:
                    obj = json.loads(raw)
                except Exception:
                    continue
                log = obj.get("log", "")
                m = REQ_RE.search(log)
                if not m:
                    continue
                method, path, status = m.group(1), m.group(2).split("?", 1)[0], int(m.group(3))
                counts["total"] += 1
                if path == "/health":
                    counts["health"] += 1
                elif path in ("/openapi.json", "/docs", "/redoc"):
                    counts["docs"] += 1
                elif path in API_ENDPOINTS:
                    if method == "OPTIONS":
                        counts["api_options"] += 1
                    elif method == "POST":
                        counts["api_predict"] += 1
                        if 200 <= status < 300:
                            counts["api_ok"] += 1
                        elif 400 <= status < 500:
                            counts["api_4xx"] += 1
                        elif status >= 500:
                            counts["api_5xx"] += 1
                    else:
                        counts["scans"] += 1
                else:
                    counts["scans"] += 1
        except Exception as exc:
            print(f"mythos-monitor: error leyendo log API: {exc}", file=sys.stderr, flush=True)
        return counts


class Sampler:
    def __init__(self):
        self.prev_t = None
        self.prev_cpu = None
        self.prev_disk = None
        self.prev_disk_dev = None
        self.disk_device = None
        self.prev_net = None
        self.prev_rapl = None
        self.prev_procs = {}
        self.service = ServiceWatcher()
        self.last_prune = 0.0
        self._last_errors = {}

    def log_error(self, section, exc):
        msg = str(exc)
        if self._last_errors.get(section) != msg:
            self._last_errors[section] = msg
            print(f"mythos-monitor: error en {section}: {msg}", file=sys.stderr, flush=True)

    def net_metrics(self, dt):
        out = {"net_rx_mbps": None, "net_tx_mbps": None,
               "net_rx_errors": None, "net_tx_errors": None,
               "net_rx_drops": None, "net_tx_drops": None}
        try:
            cur = net_totals(parse_netdev(read_text("/proc/net/dev")))
        except Exception as exc:
            self.log_error("red", exc)
            return out
        prev = self.prev_net
        self.prev_net = cur
        if prev and dt > 0:
            out["net_rx_mbps"] = round(max(0, cur["rx_bytes"] - prev["rx_bytes"]) / 1048576 / dt, 3)
            out["net_tx_mbps"] = round(max(0, cur["tx_bytes"] - prev["tx_bytes"]) / 1048576 / dt, 3)
            out["net_rx_errors"] = max(0, cur["rx_errors"] - prev["rx_errors"])
            out["net_tx_errors"] = max(0, cur["tx_errors"] - prev["tx_errors"])
            out["net_rx_drops"] = max(0, cur["rx_drops"] - prev["rx_drops"])
            out["net_tx_drops"] = max(0, cur["tx_drops"] - prev["tx_drops"])
        return out

    def disk_io_metrics(self, dt):
        out = {"disk_read_mbps": None, "disk_write_mbps": None, "disk_read_iops": None,
               "disk_write_iops": None, "disk_util_pct": None, "disk_device": None}
        try:
            ds_map = read_diskstats_map()
            if self.disk_device is None:
                self.disk_device = detect_root_disk_device()
            dev = pick_disk_device(list(ds_map.keys()), self.disk_device or "")
            self.disk_device = dev
            out["disk_device"] = dev
            if not dev or dev not in ds_map:
                return out
            ds = ds_map[dev]
            if self.prev_disk and self.prev_disk_dev == dev and dt > 0:
                dr = ds["sectors_read"] - self.prev_disk["sectors_read"]
                dw = ds["sectors_written"] - self.prev_disk["sectors_written"]
                rio = ds["read_ios"] - self.prev_disk["read_ios"]
                wio = ds["write_ios"] - self.prev_disk["write_ios"]
                dio = ds["io_ms"] - self.prev_disk["io_ms"]
                out.update(disk_read_mbps=round(max(0, dr) * 512 / 1048576 / dt, 3),
                           disk_write_mbps=round(max(0, dw) * 512 / 1048576 / dt, 3),
                           disk_read_iops=round(max(0, rio) / dt, 1),
                           disk_write_iops=round(max(0, wio) / dt, 1),
                           disk_util_pct=round(min(100.0, 100.0 * max(0, dio) / (dt * 1000.0)), 1))
            self.prev_disk = ds
            self.prev_disk_dev = dev
        except Exception as exc:
            self.log_error("disco E/S", exc)
        return out

    def procs(self, dt):
        cur = {}
        rows = []
        for stat_path in glob.glob("/proc/[0-9]*/stat"):
            try:
                pid = int(stat_path.split("/")[2])
                data = read_text(stat_path)
                lpar = data.find("(")
                rpar = data.rfind(")")
                comm = data[lpar + 1:rpar]
                rest = data[rpar + 2:].split()
                jiffies = int(rest[11]) + int(rest[12])
                start = rest[19]
                rss_kb = 0
                try:
                    rss_kb = int(read_text(f"/proc/{pid}/statm").split()[1]) * PAGE_SIZE // 1024
                except Exception:
                    pass
                cur[pid] = (jiffies, start)
                rows.append((pid, comm, jiffies, start, rss_kb))
            except Exception:
                continue
        top_cpu = []
        if self.prev_procs and dt > 0:
            for pid, comm, jiffies, start, rss_kb in rows:
                prev = self.prev_procs.get(pid)
                if not prev or prev[1] != start:
                    continue
                pct = 100.0 * (jiffies - prev[0]) / CLK_TCK / dt
                if pct >= 0.5:
                    top_cpu.append([pid, comm[:20], round(pct, 1), round(rss_kb / 1024, 1)])
            top_cpu.sort(key=lambda x: -x[2])
        top_cpu = top_cpu[:4]
        top_mem = sorted(([pid, comm[:20], round(rss_kb / 1024, 1)]
                          for pid, comm, _, _, rss_kb in rows), key=lambda x: -x[2])[:4]
        self.prev_procs = cur
        return top_cpu, top_mem

    def sample(self, now):
        local = datetime.fromtimestamp(now).astimezone()
        iso = local.isoformat(timespec="seconds")
        dt = 0.0 if self.prev_t is None else max(0.0, now - self.prev_t)
        self.prev_t = now
        rec = {"ts": iso, "t": round(now, 3), "dt": round(dt, 2),
               "mode": "peak" if is_peak(local) else "idle"}

        try:
            total, idle, iowait = cpu_times()
            if self.prev_cpu and dt > 0:
                dtotal = total - self.prev_cpu[0]
                didle = idle - self.prev_cpu[1]
                diowait = iowait - self.prev_cpu[2]
                rec["cpu_pct"] = round_or_none(100.0 * (1.0 - didle / dtotal), 2) if dtotal else None
                rec["iowait_pct"] = round_or_none(100.0 * diowait / dtotal, 2) if dtotal else None
            else:
                rec["cpu_pct"] = None
                rec["iowait_pct"] = None
            self.prev_cpu = (total, idle, iowait)
        except Exception as exc:
            self.log_error("CPU", exc)
            rec["cpu_pct"] = None
            rec["iowait_pct"] = None

        try:
            rec["load1"], rec["load5"], rec["load15"] = loadavg()
        except Exception as exc:
            self.log_error("loadavg", exc)
            rec["load1"] = rec["load5"] = rec["load15"] = None

        try:
            mi = meminfo()
            mt = mi.get("MemTotal", 0)
            ma = mi.get("MemAvailable", 0)
            mu = max(0, mt - ma)
            st = mi.get("SwapTotal", 0)
            sf = mi.get("SwapFree", 0)
            su = max(0, st - sf)
            rec.update(mem_total_mb=round(mt / 1048576, 1), mem_used_mb=round(mu / 1048576, 1),
                       mem_avail_mb=round(ma / 1048576, 1),
                       mem_used_pct=round(100.0 * mu / mt, 1) if mt else None,
                       swap_used_mb=round(su / 1048576, 1),
                       swap_pct=round(100.0 * su / st, 1) if st else 0.0)
        except Exception as exc:
            self.log_error("memoria", exc)

        try:
            mounts = filesystems_stats(DISK_MOUNTS)
            rec["filesystems"] = mounts
            root = mounts.get("/") or filesystems_stats(["/"]).get("/")
            if root:
                rec.update(disk_total_gb=root["total_gb"], disk_used_gb=root["used_gb"],
                           disk_free_gb=root["free_gb"], disk_used_pct=root["used_pct"])
        except Exception as exc:
            self.log_error("disco espacio", exc)

        try:
            rec.update(self.disk_io_metrics(dt))
        except Exception as exc:
            self.log_error("disco E/S", exc)

        try:
            rec.update(self.net_metrics(dt))
        except Exception as exc:
            self.log_error("red", exc)

        try:
            rec.update(system_info())
        except Exception as exc:
            self.log_error("sistema", exc)

        try:
            rec["systemd_failed_units"] = systemd_failed_units()
        except Exception as exc:
            self.log_error("systemd", exc)
            rec["systemd_failed_units"] = []

        try:
            r = rapl_energy()
            if r and self.prev_rapl and dt > 0:
                prev_e, prev_m = self.prev_rapl
                e, m = r
                span = m if m else 262143328850
                d = (e - prev_e) % span
                rec["rapl_w"] = round(d / 1e6 / dt, 3)
            else:
                rec["rapl_w"] = None
            self.prev_rapl = r
        except Exception as exc:
            self.log_error("RAPL", exc)
            rec["rapl_w"] = None

        try:
            self.service.discover(now)
            rec["service"] = self.service.read_cgroup(dt)
            rec["api"] = self.service.poll_api()
        except Exception as exc:
            self.log_error("servicio", exc)
            rec["service"] = {}
            rec["api"] = {"total": 0, "api_predict": 0, "api_ok": 0, "api_4xx": 0,
                          "api_5xx": 0, "api_options": 0, "health": 0, "docs": 0, "scans": 0}

        try:
            rec.update(power_state())
        except Exception as exc:
            self.log_error("energía", exc)
            rec.update(ac_online=None, batt_status=None, batt_capacity=None)

        try:
            temps, fans = hwmon_sensors()
            rec["temps_c"] = temps
            rec["fans_rpm"] = fans
        except Exception as exc:
            self.log_error("sensores", exc)
            rec["temps_c"] = {}
            rec["fans_rpm"] = {}

        try:
            rec["top_cpu"], rec["top_mem"] = self.procs(dt)
        except Exception as exc:
            self.log_error("procesos", exc)
            rec["top_cpu"], rec["top_mem"] = [], []
        return rec

    def prune(self, now):
        if now - self.last_prune < 3600:
            return
        self.last_prune = now
        cutoff = datetime.now().astimezone().date() - timedelta(days=RETAIN_DAYS)
        for path in glob.glob(os.path.join(LOG_DIR, "metrics-*.jsonl")):
            name = os.path.basename(path)
            try:
                day = datetime.strptime(name[len("metrics-"):-len(".jsonl")], "%Y-%m-%d").date()
                if day < cutoff:
                    os.unlink(path)
            except Exception:
                continue


def next_wake(now, peak):
    step = PEAK_INTERVAL if peak else IDLE_INTERVAL
    next_t = (math.floor(now / step) + 1) * step
    if not peak and PEAK_ENABLED:
        local = datetime.fromtimestamp(now).astimezone()
        candidate = local.replace(hour=PEAK_START[0], minute=PEAK_START[1], second=0, microsecond=0)
        if candidate.timestamp() <= now:
            candidate = candidate + timedelta(days=1)
        if candidate.timestamp() < next_t:
            next_t = candidate.timestamp()
    return max(0.2, next_t - time.time())


def main():
    os.makedirs(LOG_DIR, exist_ok=True)
    try:
        os.chmod(LOG_DIR, 0o755)
    except OSError:
        pass
    stop = threading.Event()

    def _stop(signum, frame):
        stop.set()

    signal.signal(signal.SIGTERM, _stop)
    signal.signal(signal.SIGINT, _stop)
    signal.signal(signal.SIGHUP, _stop)

    sampler = Sampler()
    current_day = None
    out = None
    print("mythos-monitor iniciado", flush=True)
    while not stop.is_set():
        now = time.time()
        local = datetime.fromtimestamp(now).astimezone()
        try:
            rec = sampler.sample(now)
            day = local.strftime("%Y-%m-%d")
            if day != current_day or out is None:
                if out is not None:
                    out.close()
                path = os.path.join(LOG_DIR, f"metrics-{day}.jsonl")
                out = open(path, "a", encoding="utf-8", buffering=1)
                try:
                    os.chmod(path, 0o644)
                except OSError:
                    pass
                current_day = day
                sampler.prune(now)
            out.write(json.dumps(rec, ensure_ascii=False, separators=(",", ":")) + "\n")
        except Exception as exc:
            print(f"mythos-monitor: error en muestra: {exc}", file=sys.stderr, flush=True)
        stop.wait(next_wake(now, is_peak(local)))
    if out is not None:
        out.close()
    print("mythos-monitor detenido", flush=True)


if __name__ == "__main__":
    main()
