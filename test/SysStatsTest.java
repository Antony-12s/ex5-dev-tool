package com.ex5.devtool;

import java.util.Map;

/** Plain-main tests for SysStats (real report formats from the EX5 head unit). */
public final class SysStatsTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static String report(long busy0, long idle0) {
        return "cpu  9000 100 3000 50000 500 0 100 0 0 0\n"
                + "cpu0 " + busy0 + " 0 0 " + idle0 + " 0 0 0 0 0 0\n"
                + "cpu1 1000 0 0 9000 0 0 0 0 0 0\n"
                + "cpu2 1000 0 0 9000 0 0 0 0 0 0\n"
                + "cpu3 1000 0 0 9000 0 0 0 0 0 0\n"
                + "cpu4 1000 0 0 9000 0 0 0 0 0 0\n"
                + "cpu5 1000 0 0 9000 0 0 0 0 0 0\n"
                + "F 0 2100000 2100000\nF 1 1800000 2100000\nF 2 2100000 2100000\nF 3 2100000 2100000\n"
                + "F 4 1600000 1600000\nF 5 1200000 1600000\n"
                + "gpu utilisation    : 65\ncompute utilisation: 8\ncurrent frequence  : 106250000\ncore mask : 0x670067\n"
                + "Mali-G76 10 cores r0p0 0x7211\n"
                + "GM 850000000\n"
                + "T thermal_gpu0 46000\nT thermal_top 48500\nT thermal_saf 44000\nT thermal_ap0 50000\n";
    }

    public static void main(String[] args) throws Exception {
        SysStats.Report a = SysStats.parse(report(1000, 9000));
        check("parses a report", a != null);
        check("six cores from /proc/stat", a.cores.size() == 6 && a.coreIds().length == 6);
        check("aggregate cpu line total and idle", a.cpuTotal[0] == 9000 + 100 + 3000 + 50000 + 500 + 100 && a.cpuTotal[1] == 50500);
        check("cur and max freq per core", a.freqKhz.get(1)[0] == 1800000 && a.freqKhz.get(5)[1] == 1600000);
        check("gpu utilisation lines", a.gpuUtil == 65 && a.gpuCompute == 8 && a.gpuFreqHz == 106250000L);
        check("gpuinfo name and shader cores", "Mali-G76".equals(a.gpuName) && a.gpuCores == 10);
        check("gpu max freq", a.gpuMaxHz == 850000000L && SysStats.mhz(a.gpuFreqHz).equals("106 MHz"));
        check("thermal zones in C", a.tempC("thermal_gpu0") == 46f && a.tempC("missing", "thermal_ap0") == 50f && a.tempC("nope") == null);
        check("caption from max freqs", SysStats.coreCaption(a).equals("Cores 0-3 up to 2.1 GHz · cores 4-5 up to 1.6 GHz"));

        SysStats.Report b = SysStats.parse(report(1500, 9500));
        Map<Integer, Float> pcts = SysStats.corePcts(a, b);
        check("core delta math: 500 busy of 1000", Math.abs(pcts.get(0) - 50f) < 0.01f);
        check("no tick delta gives NaN, not 0 %", Float.isNaN(pcts.get(1)));
        check("first sample has no percentage", Float.isNaN(SysStats.corePcts(null, a).get(0)));
        check("counter reset gives NaN", Float.isNaN(SysStats.busyPct(new long[] {100, 50}, new long[] {50, 10})));
        check("full busy", SysStats.busyPct(new long[] {0, 0}, new long[] {100, 0}) == 100f);

        SysStats.Report partial = SysStats.parse("cpu0 1 0 0 1 0 0 0 0 0 0\nF 0  \nF 1  1600000\n");
        check("unreadable freq stays 0, not invented", partial.freqKhz.get(0)[0] == 0 && partial.freqKhz.get(0)[1] == 0);
        check("max kept when cur is unreadable", partial.freqKhz.get(1)[0] == 0 && partial.freqKhz.get(1)[1] == 1600000);
        check("no gpu values when nodes are missing", partial.gpuUtil == null && partial.gpuName == null && partial.gpuCores == null);
        check("single-core caption", SysStats.coreCaption(partial).equals("Core 1 up to 1.6 GHz"));
        check("garbage is no report", SysStats.parse("hello\n") == null && SysStats.parse(null) == null);

        check("rate format", SysStats.rate(180 * 1024).equals("180 KB/s") && SysStats.rate(1.2 * 1024 * 1024).equals("1.2 MB/s") && SysStats.rate(12).equals("12 B/s"));
        check("rate scale steps", SysStats.rateScale(new float[] {3_000_000f}, null) == 4 * 1024 * 1024 && SysStats.rateScale(new float[] {Float.NaN}, null) == 64 * 1024);
        long gb = 1L << 30;
        check("low storage: 0.9 GB free", SysStats.lowStorage((long) (0.9 * gb), 17 * gb));
        check("low storage: 95 % used of a big disk", SysStats.lowStorage(5 * gb, 100 * gb));
        check("storage fine", !SysStats.lowStorage(8 * gb, 17 * gb) && !SysStats.lowStorage(0, 0));
        check("pct n/a for NaN", SysStats.pct(Float.NaN).equals("n/a") && SysStats.pct(93.4f).equals("93 %"));

        SysStats.Ring ring = new SysStats.Ring();
        check("ring starts empty (NaN)", Float.isNaN(ring.snapshot()[0]) && Float.isNaN(ring.last()));
        for (int i = 0; i < 65; i++) ring.add(i);
        float[] snap = ring.snapshot();
        check("ring keeps the last 60, oldest first", snap.length == 60 && snap[0] == 5f && snap[59] == 64f && ring.last() == 64f);

        String dir = "/data/media/11/Android/data/com.ex5.devtool/files";
        String cmd = SysStats.command(dir);
        check("command fits GMW limit", cmd != null && cmd.getBytes("UTF-8").length <= GmwClient.MAX_COMMAND_BYTES);
        check("command exits on a stale heartbeat", cmd.contains("-le 5") && cmd.contains(SysStats.HEARTBEAT));
        check("command writes tmp then mv", cmd.contains(".sys.tmp") && cmd.contains("mv $D/.sys.tmp $D/" + SysStats.REPORT));
        check("command runs in the background, 1 s cadence", cmd.endsWith("&") && cmd.contains("sleep 1"));
        check("command is read-only", !cmd.contains("setprop") && !cmd.contains("kill") && !cmd.contains("rm ") && !cmd.contains("echo 1 >"));
        check("unsafe dir refused", SysStats.command("/x; rm -rf /") == null && SysStats.command("rel/path") == null
                && SysStats.command("/a/../b") == null && SysStats.command(null) == null);
        String mock = new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get("tools/mock_gmw.py")), "UTF-8");
        check("mock_gmw.py carries the exact system script", mock.contains(SysStats.script("{D}")));

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("SysStatsTest OK");
    }
}
