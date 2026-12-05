package com.ex5.devtool;

/** The one root command that starts the Parking Comfort helper: exact text, and refusal of anything unsafe. */
public final class KeepAwakeCommandTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        String apk = "/data/app/~~AbC-12_x==/com.ex5.devtool-Zy9_8-Q==/base.apk";
        String dir = "/data/media/0/Android/data/com.ex5.devtool/files";
        String out = dir + "/pcm.txt";

        check("set args", "set 6 12 P".equals(KeepAwake.setArgs(6, 12, true)));
        check("set args, any value, no P", "set -1 12".equals(KeepAwake.setArgs(-1, 12, false)));
        check("set args refuse 17", KeepAwake.setArgs(-1, 17, true) == null);
        check("set args refuse 5", KeepAwake.setArgs(-1, 5, true) == null);
        check("restore args", "restore 12 6".equals(KeepAwake.restoreArgs(12, 6)));
        check("restore args may put back 17", "restore 10 17".equals(KeepAwake.restoreArgs(10, 17)));
        check("restore args refuse from 17", KeepAwake.restoreArgs(17, 6) == null);

        String cmd = KeepAwake.command(apk, dir, KeepAwake.setArgs(6, 12, true));
        check("set command text", ("CLASSPATH=" + apk + ":/system/framework/android.car.jar app_process /system/bin "
                + "com.ex5.devtool.PcmTool set 6 12 P > " + out + " 2>&1; chmod 666 " + out).equals(cmd));
        check("get command text", ("CLASSPATH=" + apk + ":/system/framework/android.car.jar app_process /system/bin "
                + "com.ex5.devtool.PcmTool get > " + out + " 2>&1; chmod 666 " + out).equals(KeepAwake.command(apk, dir, "get")));
        check("restore command text", KeepAwake.command(apk, dir, "restore 12 6").endsWith("PcmTool restore 12 6 > " + out + " 2>&1; chmod 666 " + out));
        check("command fits GMW", cmd.getBytes(java.nio.charset.StandardCharsets.UTF_8).length <= GmwClient.MAX_COMMAND_BYTES);

        check("refuse null args (17 refused upstream)", KeepAwake.command(apk, dir, null) == null);
        check("refuse free-form args", KeepAwake.command(apk, dir, "set 6 12; reboot") == null);
        check("refuse unknown verb", KeepAwake.command(apk, dir, "write 12") == null);
        check("refuse apk with space", KeepAwake.command("/data/app/x y/base.apk", dir, "get") == null);
        check("refuse apk with ;", KeepAwake.command("/data/app/x;rm/base.apk", dir, "get") == null);
        check("refuse non-apk path", KeepAwake.command("/data/app/x/base.jar", dir, "get") == null);
        check("refuse relative dir", KeepAwake.command(apk, "files", "get") == null);
        check("refuse dir with $", KeepAwake.command(apk, "/data/$(id)", "get") == null);
        check("refuse null apk/dir", KeepAwake.command(null, dir, "get") == null && KeepAwake.command(apk, null, "get") == null);

        if (failures > 0) { System.out.println(failures + " FAILED"); System.exit(1); }
        System.out.println("all passed");
    }
}
