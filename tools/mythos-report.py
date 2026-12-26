#!/usr/bin/env python3
"""Resume /var/log/mythos-monitor/metrics-*.jsonl en reposo vs pico (02:50-03:50)."""
import collections
import glob
import json
import os
import sys
from datetime import datetime

LOG_DIR = os.environ.get("MYTHOS_MONITOR_DIR", "/var/log/mythos-monitor")


def load():
    rows = []
    for path in sorted(glob.glob(os.path.join(LOG_DIR, "metrics-*.jsonl"))):
        try:
            with open(path, "r", encoding="utf-8") as f:
                for line in f:
                    try:
                        rows.append(json.loads(line))
                    except Exception:
                        continue
        except OSError:
            continue
    return rows


def vals(rows, key):
    return [r[key] for r in rows if r.get(key) is not None]


def avg(xs):
    return sum(xs) / len(xs) if xs else None


def fmt(v, nd=2, suffix=""):
    return "n/a" if v is None else f"{v:.{nd}f}{suffix}"


def api_counts(rows):
    c = collections.Counter()
    for r in rows:
        a = r.get("api") or {}
        for k in ("total", "api_predict", "api_ok", "api_4xx", "api_5xx", "health", "docs", "scans"):
            c[k] += int(a.get(k) or 0)
    return c


def summary_line(label, rows):
    if not rows:
        return f"{label}: sin muestras"
    cpu = vals(rows, "cpu_pct")
    mem = vals(rows, "mem_used_mb")
    memp = vals(rows, "mem_used_pct")
    dsk_free = vals(rows, "disk_free_gb")
    dsk_pct = vals(rows, "disk_used_pct")
    rd = vals(rows, "disk_read_mbps")
    wr = vals(rows, "disk_write_mbps")
    util = vals(rows, "disk_util_pct")
    rapl = vals(rows, "rapl_w")
    api = api_counts(rows)
    dt_s = sum(r.get("dt") or 0 for r in rows)
    health_min = (api["health"] / (dt_s / 60.0)) if dt_s > 0 else 0
    lines = [
        f"{label}: {len(rows)} muestras ({rows[0]['ts']} -> {rows[-1]['ts']})",
        f"  CPU %        prom {fmt(avg(cpu))}  max {fmt(max(cpu) if cpu else None)}  | iowait prom {fmt(avg(vals(rows,'iowait_pct')))}",
        f"  RAM usada GB prom {fmt((avg(mem) or 0)/1024 if mem else None, 2)}  max {fmt(max(mem)/1024 if mem else None, 2)}"
        f"  ({fmt(avg(memp),1,'%')} prom, {fmt(max(memp) if memp else None,1,'%')} max)",
        f"  Disco /      libre prom {fmt(avg(dsk_free),2,' GB')}  min {fmt(min(dsk_free) if dsk_free else None,2,' GB')}"
        f"  uso {fmt(max(dsk_pct) if dsk_pct else None,1,'%')} max",
        f"  I/O disco    lectura prom {fmt(avg(rd),3)} / max {fmt(max(rd) if rd else None,3)} MB/s"
        f"  | escritura prom {fmt(avg(wr),3)} / max {fmt(max(wr) if wr else None,3)} MB/s"
        f"  | util prom {fmt(avg(util),2)} / max {fmt(max(util) if util else None,2)} %",
        f"  RAPL CPU     prom {fmt(avg(rapl),2)} W  max {fmt(max(rapl) if rapl else None,2)} W",
        f"  API Beto     predict {api['api_predict']} (ok {api['api_ok']}, 4xx {api['api_4xx']}, 5xx {api['api_5xx']})"
        f"  | health {api['health']} (~{health_min:.1f}/min)  | scans/otros {api['scans']}",
    ]
    return "\n".join(lines)


def peak_buckets(rows):
    by_day = collections.defaultdict(list)
    for r in rows:
        if r.get("mode") == "peak":
            by_day[r["ts"][:10]].append(r)
    if not by_day:
        print("\nPICO: aun no hay muestras en la ventana 02:50-03:50. El servicio las capturara automaticamente.")
        return
    for day in sorted(by_day):
        print(f"\nPICO {day} (ventana 02:50-03:50, buckets de 5 min):")
        buckets = collections.defaultdict(list)
        for r in by_day[day]:
            ts = r["ts"]
            minute = int(ts[11:13]) * 60 + int(ts[14:16])
            b = (minute // 5) * 5
            buckets[b].append(r)
        print("  hora    n   CPU% p/max    RAM GB avg  disco esc MB/s p/max  util% max  RAPL W p/max  API  scans")
        for b in sorted(buckets):
            rs = buckets[b]
            cpu = vals(rs, "cpu_pct")
            mem = vals(rs, "mem_used_mb")
            wr = vals(rs, "disk_write_mbps")
            util = vals(rs, "disk_util_pct")
            rapl = vals(rs, "rapl_w")
            api = api_counts(rs)
            print(f"  {b//60:02d}:{b%60:02d} {len(rs):3d}  {fmt(avg(cpu),1)}/{fmt(max(cpu) if cpu else None,1):5s}"
                  f"    {fmt((avg(mem) or 0)/1024 if mem else None,2):5s}"
                  f"       {fmt(avg(wr),2)}/{fmt(max(wr) if wr else None,2):6s}"
                  f"       {fmt(max(util) if util else None,1):4s}"
                  f"      {fmt(avg(rapl),2)}/{fmt(max(rapl) if rapl else None,2):5s}"
                  f"  {api['api_predict']:3d}  {api['scans']:4d}")


def top_samples(rows, key, title, n=5):
    rs = [r for r in rows if r.get(key) is not None]
    rs.sort(key=lambda r: -r[key])
    if not rs:
        return
    print(f"\n{title}:")
    for r in rs[:n]:
        tops = ", ".join(f"{p[1]}:{p[2]}%" for p in (r.get("top_cpu") or [])[:3])
        print(f"  {r['ts']} [{r.get('mode')}] {key}={r[key]} cpu={r.get('cpu_pct')}% "
              f"diskW={r.get('disk_write_mbps')}MB/s ram={r.get('mem_used_mb')}MB top=[{tops}]")


def main():
    rows = load()
    if not rows:
        print(f"No hay metricas en {LOG_DIR} todavia.")
        return 1
    rows.sort(key=lambda r: r.get("t", 0))
    idle = [r for r in rows if r.get("mode") != "peak"]
    peak = [r for r in rows if r.get("mode") == "peak"]
    print(f"Monitoreo MythosMaxims | {LOG_DIR}")
    print(f"Rango: {rows[0]['ts']} -> {rows[-1]['ts']} | {len(rows)} muestras ({len(idle)} reposo, {len(peak)} pico)")
    print("Ventana pico: 02:50-03:50 hora local (cron backup 03:00, staging 03:15, audit 03:30)\n")
    print(summary_line("REPOSO (resto del dia)", idle))
    print()
    print(summary_line("PICO (02:50-03:50)", peak))
    peak_buckets(rows)
    top_samples(rows, "cpu_pct", "Top 5 muestras por CPU%")
    top_samples(rows, "disk_write_mbps", "Top 5 muestras por escritura a disco")
    return 0


if __name__ == "__main__":
    sys.exit(main())
