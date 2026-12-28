import importlib.util
import os
import tempfile
import unittest
from unittest import mock


HERE = os.path.dirname(os.path.abspath(__file__))
spec = importlib.util.spec_from_file_location("mythos_monitor", os.path.join(HERE, "mythos-monitor.py"))
mm = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mm)


class DiskTests(unittest.TestCase):
    DISKSTATS = """
   8       0 sda 100 0 2000 50 300 0 6000 80 0 120 200
   8       1 sda1 50 0 1000 20 150 0 3000 40 0 60 100
 259       0 nvme0n1 10 0 400 5 20 0 800 9 0 14 20
 259       1 nvme0n1p2 8 0 320 4 16 0 640 7 0 11 16
 253       0 dm-0 5 0 160 2 8 0 320 3 0 5 8
   7       0 loop0 0 0 0 0 0 0 0 0 0 0 0
"""

    def test_parse_diskstats_map(self):
        m = mm.read_diskstats_map(self.DISKSTATS)
        self.assertEqual(m["nvme0n1"]["sectors_read"], 400)
        self.assertEqual(m["nvme0n1"]["sectors_written"], 800)
        self.assertEqual(m["dm-0"]["io_ms"], 5)

    def test_pick_disk_device_prefers_root_and_detects_nvme(self):
        names = list(mm.read_diskstats_map(self.DISKSTATS).keys())
        self.assertEqual(
            mm.pick_disk_device(names, "nvme0n1p2", is_partition=lambda n: n in ("sda1", "nvme0n1p2")),
            "nvme0n1p2",
        )
        self.assertEqual(
            mm.pick_disk_device(names, "", is_partition=lambda n: n in ("sda1", "nvme0n1p2")),
            "nvme0n1",
        )
        self.assertIsNone(mm.pick_disk_device(["loop0"], "", is_partition=lambda n: False))

    def test_root_mountinfo_and_device_name(self):
        mountinfo = (
            "29 1 259:2 / / rw,relatime shared:1 - ext4 /dev/nvme0n1p2 rw\n"
            "30 29 0:5 / /run rw - tmpfs tmpfs rw\n"
        )
        self.assertEqual(mm.parse_mountinfo_root(mountinfo), "259:2")
        with tempfile.TemporaryDirectory() as td:
            devdir = os.path.join(td, "dev")
            classdir = os.path.join(td, "class")
            blockdev = os.path.join(devdir, "nvme0n1")
            partdir = os.path.join(devdir, "nvme0n1", "nvme0n1p2")
            os.makedirs(partdir)
            os.makedirs(os.path.join(classdir, "nvme0n1p2"))
            os.makedirs(os.path.join(classdir, "nvme0n1"))
            open(os.path.join(classdir, "nvme0n1p2", "partition"), "w").close()
            # Simulate /sys/dev/block/259:2 pointing at the partition directory.
            with mock.patch.object(mm.os.path, "realpath", return_value=partdir):
                self.assertEqual(
                    mm.resolve_device_name("259:2", devdir, classdir),
                    "nvme0n1",
                )
        self.assertIsNone(mm.resolve_device_name("", "/nonexistent", "/nonexistent"))

    def test_usage_dict(self):
        u = mm.usage_dict(100 * 1024 ** 3, 40 * 1024 ** 3, 50 * 1024 ** 3)
        self.assertEqual(u["total_gb"], 100.0)
        self.assertEqual(u["used_pct"], 44.4)
        self.assertIsNone(mm.usage_dict(0, 0, 0)["used_pct"])


class NetworkTests(unittest.TestCase):
    NETDEV = """Inter-|   Receive                                                |  Transmit
 face |bytes    packets errs drop fifo frame compressed multicast|bytes    packets errs drop fifo colls carrier compressed
    lo: 1000 10 0 0 0 0 0 0 1000 10 0 0 0 0 0 0
  eth0: 1048576 100 2 1 0 0 0 0 2097152 200 3 4 0 0 0 0
 docker0: 999999 1 0 0 0 0 0 0 999999 1 0 0 0 0 0 0
tailscale0: 555555 1 0 0 0 0 0 0 555555 1 0 0 0 0 0 0
"""

    def test_parse_netdev_and_totals_exclude_virtual(self):
        parsed = mm.parse_netdev(self.NETDEV)
        self.assertIn("eth0", parsed)
        self.assertEqual(parsed["eth0"]["rx_errors"], 2)
        totals = mm.net_totals(parsed)
        self.assertEqual(totals["rx_bytes"], 1048576)
        self.assertEqual(totals["tx_bytes"], 2097152)
        self.assertEqual(totals["rx_errors"], 2)
        self.assertEqual(totals["tx_drops"], 4)

    def test_net_metrics_rates(self):
        s = mm.Sampler()
        first = dict(rx_bytes=0, tx_bytes=0, rx_errors=0, tx_errors=0, rx_drops=0, tx_drops=0)
        second = dict(rx_bytes=10 * 1024 * 1024, tx_bytes=5 * 1024 * 1024,
                      rx_errors=1, tx_errors=2, rx_drops=3, tx_drops=4)
        with mock.patch.object(mm, "read_text", return_value="h\n"), \
                mock.patch.object(mm, "parse_netdev", return_value={"eth0": second}), \
                mock.patch.object(mm, "net_totals", side_effect=[first, second]):
            s.net_metrics(10)
            out = s.net_metrics(10)
        self.assertEqual(out["net_rx_mbps"], 1.0)
        self.assertEqual(out["net_tx_mbps"], 0.5)
        self.assertEqual(out["net_rx_errors"], 1)
        self.assertEqual(out["net_tx_drops"], 4)


class PowerAndPeakTests(unittest.TestCase):
    def test_power_state_autodetects_acad_and_bat1(self):
        with tempfile.TemporaryDirectory() as td:
            os.makedirs(os.path.join(td, "ACAD"))
            os.makedirs(os.path.join(td, "BAT1"))
            with open(os.path.join(td, "ACAD", "type"), "w") as f:
                f.write("Mains\n")
            with open(os.path.join(td, "ACAD", "online"), "w") as f:
                f.write("0\n")
            with open(os.path.join(td, "BAT1", "type"), "w") as f:
                f.write("Battery\n")
            with open(os.path.join(td, "BAT1", "capacity"), "w") as f:
                f.write("17\n")
            with open(os.path.join(td, "BAT1", "status"), "w") as f:
                f.write("Discharging\n")
            out = mm.power_state(td)
        self.assertIs(out["ac_online"], False)
        self.assertEqual(out["batt_capacity"], 17)
        self.assertEqual(out["batt_status"], "Discharging")

    def test_systemctl_failed_parser(self):
        out = (
            "foo.service loaded failed failed Foo service\n"
            "bar.mount loaded failed failed Bar mount\n"
            "foo.service loaded failed failed Foo service\n"
        )
        self.assertEqual(mm.parse_systemctl_failed(out), ["bar.mount", "foo.service"])
        self.assertEqual(mm.parse_systemctl_failed(""), [])

    def test_peak_window_wrap_and_disabled(self):
        with mock.patch.object(mm, "PEAK_ENABLED", True), \
                mock.patch.object(mm, "PEAK_START", (23, 0)), \
                mock.patch.object(mm, "PEAK_END", (1, 0)):
            self.assertTrue(mm.is_peak(mm.datetime(2026, 1, 1, 23, 30)))
            self.assertTrue(mm.is_peak(mm.datetime(2026, 1, 1, 0, 30)))
            self.assertFalse(mm.is_peak(mm.datetime(2026, 1, 1, 12, 0)))
        with mock.patch.object(mm, "PEAK_ENABLED", False):
            self.assertFalse(mm.is_peak(mm.datetime(2026, 1, 1, 3, 0)))


class SampleIsolationTests(unittest.TestCase):
    def test_one_failing_metric_does_not_drop_sample(self):
        s = mm.Sampler()
        fake_service = mock.Mock()
        fake_service.read_cgroup.return_value = {}
        fake_service.poll_api.return_value = {}
        s.service = fake_service
        with mock.patch.object(mm, "cpu_times", return_value=(100, 80, 0)), \
                mock.patch.object(mm, "loadavg", return_value=[0.1, 0.2, 0.3]), \
                mock.patch.object(mm, "meminfo", side_effect=OSError("boom")), \
                mock.patch.object(mm, "filesystems_stats", return_value={"/": mm.usage_dict(10, 4, 6)}), \
                mock.patch.object(mm, "read_diskstats_map", return_value={"nvme0n1": {"sectors_read": 1, "sectors_written": 2, "read_ios": 1, "write_ios": 1, "io_ms": 1}}), \
                mock.patch.object(mm, "detect_root_disk_device", return_value="nvme0n1"), \
                mock.patch.object(mm, "read_text", return_value="h\n"), \
                mock.patch.object(mm, "rapl_energy", return_value=None), \
                mock.patch.object(mm, "power_state", return_value={"ac_online": True, "batt_status": None, "batt_capacity": None}), \
                mock.patch.object(mm, "hwmon_sensors", return_value=({"chip:t": 40.0}, {})), \
                mock.patch.object(mm, "system_info", return_value={"uptime_s": 10.0, "boot_id": "abc"}), \
                mock.patch.object(mm, "systemd_failed_units", return_value=["bad.service"]):
            rec = s.sample(1_700_000_000.0)
        self.assertIn("cpu_pct", rec)
        self.assertEqual(rec["disk_used_pct"], 40.0)
        self.assertEqual(rec["temps_c"], {"chip:t": 40.0})
        self.assertEqual(rec["systemd_failed_units"], ["bad.service"])
        self.assertEqual(rec["boot_id"], "abc")
        self.assertEqual(rec["disk_device"], "nvme0n1")
        self.assertNotIn("mem_total_mb", rec)

    def test_cgroup_reads_oom_kills_and_limit(self):
        sw = mm.ServiceWatcher()
        sw.cg_path = "/fake"
        sw.prev_cg = None
        files = {
            "/fake/memory.current": "1048576\n",
            "/fake/memory.peak": "2097152\n",
            "/fake/memory.max": "104857600\n",
            "/fake/memory.events": "low 0\nhigh 0\nmax 0\noom 0\noom_kill 3\n",
            "/fake/cpu.stat": "usage_usec 1000\n",
            "/fake/io.stat": "",
        }
        with mock.patch.object(mm.os.path, "isdir", return_value=True), \
                mock.patch.object(mm, "read_text", side_effect=lambda p: files[p]):
            out = sw.read_cgroup(10)
        self.assertEqual(out["mem_limit_mb"], 100.0)
        self.assertEqual(out["oom_kills"], 0)
        files["/fake/memory.events"] = "oom_kill 5\n"
        files["/fake/cpu.stat"] = "usage_usec 5001000\n"
        with mock.patch.object(mm.os.path, "isdir", return_value=True), \
                mock.patch.object(mm, "read_text", side_effect=lambda p: files[p]):
            out = sw.read_cgroup(10)
        self.assertEqual(out["oom_kills"], 2)
        self.assertEqual(out["cpu_pct"], 50.0)


if __name__ == "__main__":
    unittest.main()
