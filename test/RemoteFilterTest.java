package com.ex5.devtool;

public final class RemoteFilterTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static byte[] msg(long cmd, long a0, long a1, byte[] data, long magic) {
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(24 + data.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt((int) cmd).putInt((int) a0).putInt((int) a1).putInt(data.length).putInt(0).putInt((int) magic);
        b.put(data);
        return b.array();
    }

    static byte[] msg(long cmd, byte[] data) { return msg(cmd, 1, 0, data, cmd ^ 0xFFFFFFFFL); }

    static byte[] open(String svc) {
        byte[] s = svc.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] d = java.util.Arrays.copyOf(s, s.length + 1);
        return msg(0x4E45504FL, d);
    }

    /** Returns {reason or null, forwarded bytes}. */
    static Object[] run(byte[] in, RemoteFilter.Permissions p) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        String why = RemoteFilter.pump(new java.io.ByteArrayInputStream(in), out, p);
        return new Object[] {why, out.toByteArray()};
    }

    static boolean allowed(String svc, boolean shell, boolean files, boolean install) throws Exception {
        byte[] m = open(svc);
        Object[] r = run(m, new RemoteFilter.Permissions(shell, files, install));
        return r[0] == null && java.util.Arrays.equals(m, (byte[]) r[1]);
    }

    static boolean denied(String svc, boolean shell, boolean files, boolean install) throws Exception {
        Object[] r = run(open(svc), new RemoteFilter.Permissions(shell, files, install));
        return r[0] != null && ((byte[]) r[1]).length == 0;
    }

    public static void main(String[] args) throws Exception {
        check("shell: allowed with Shell ON", allowed("shell:ls", true, false, false));
        check("shell: denied with Shell OFF", denied("shell:ls", false, false, false));
        check("shell,v2 denied with Shell OFF", denied("shell,v2,raw:ls", false, true, false));
        check("shell,v2 pm install allowed Shell OFF Install ON", allowed("shell,v2,raw:pm install -r /data/local/tmp/a.apk", false, false, true));
        check("shell: pm install allowed Shell OFF Install ON", allowed("shell:pm install -r /data/local/tmp/a.apk", false, false, true));
        check("pm install denied with Install OFF", denied("shell,v2,raw:pm install a.apk", false, true, false));
        check("exec cmd package install allowed Install ON", allowed("exec:cmd package install -S 100", false, false, true));
        check("abb_exec package install allowed Install ON", allowed("abb_exec:package\u0000install\u0000-S\u0000100", false, false, true));
        check("exec install denied Shell OFF Install OFF", denied("exec:cmd package install -S 100", false, true, false));
        check("exec other cmd denied with Shell OFF", denied("exec:cmd package uninstall x", false, true, true));
        check("exec chained denied", denied("exec:cmd package install a; reboot", false, false, true));
        check("abb_exec other denied", denied("abb_exec:activity\u0000start", false, false, true));
        check("pm install chained command denied", denied("shell:pm install a.apk; reboot", false, false, true));
        check("other shell command denied with Install ON", denied("shell:ls", false, false, true));
        check("sync: allowed with Files ON", allowed("sync:", false, true, false));
        check("sync: allowed with Install ON", allowed("sync:", false, false, true));
        check("sync: denied with Files OFF and Install OFF", denied("sync:", true, false, false));
        check("root: allowed with Shell ON", allowed("root:", true, false, false));
        check("root: denied with Shell OFF", denied("root:", false, true, true));
        check("unroot: denied with Shell OFF", denied("unroot:", false, true, true));
        check("tcpip:5555 denied (all ON)", denied("tcpip:5555", true, true, true));
        check("reverse: denied", denied("reverse:forward:tcp:1;tcp:2", true, true, true));
        check("host: denied", denied("host:version", true, true, true));
        check("jdwp: denied", denied("jdwp:123", true, true, true));
        // scrcpy over the tunnel: its own abstract socket only, and only with Shell ON
        check("scrcpy socket allowed with Shell ON", allowed("localabstract:scrcpy_431e4236", true, false, false));
        check("old scrcpy socket name allowed with Shell ON", allowed("localabstract:scrcpy", true, false, false));
        check("scrcpy socket denied with Shell OFF", denied("localabstract:scrcpy_431e4236", false, true, true));
        check("other abstract socket denied (all ON)", denied("localabstract:jdwp-control", true, true, true));
        check("scrcpy look-alike: upper-case id denied", denied("localabstract:scrcpy_431E4236", true, true, true));
        check("scrcpy look-alike: short id denied", denied("localabstract:scrcpy_1234", true, true, true));
        check("scrcpy look-alike: suffix denied", denied("localabstract:scrcpy_431e4236x", true, true, true));
        check("scrcpy look-alike: prefix denied", denied("localabstract:xscrcpy_431e4236", true, true, true));
        check("localreserved denied (all ON)", denied("localreserved:scrcpy_431e4236", true, true, true));
        check("localfilesystem denied (all ON)", denied("localfilesystem:/dev/socket/scrcpy", true, true, true));
        check("tcp: denied (all ON)", denied("tcp:27183", true, true, true));
        check("exec-out allowed with Shell ON", allowed("exec:screencap -p", true, false, false));
        check("exec-out denied with Shell OFF", denied("exec:screencap -p", false, true, true));
        check("abb_exec non-install still denied with Shell ON", denied("abb_exec:activity\u0000start", true, true, false));
        check("deny reason names the service kind", "localabstract denied".equals(RemoteFilter.check("localabstract:jdwp-control", new RemoteFilter.Permissions(true, true, true))));
        byte[] cnxn = msg(0x4E584E43L, 0x01000001L, 4096, "host::\0".getBytes(), 0x4E584E43L ^ 0xFFFFFFFFL);
        Object[] r = run(cnxn, new RemoteFilter.Permissions(false, false, false));
        check("CNXN forwarded unchanged", r[0] == null && java.util.Arrays.equals(cnxn, (byte[]) r[1]));
        byte[] wrte = msg(0x45545257L, "payload".getBytes());
        byte[] both = new byte[cnxn.length + wrte.length];
        System.arraycopy(cnxn, 0, both, 0, cnxn.length);
        System.arraycopy(wrte, 0, both, cnxn.length, wrte.length);
        r = run(both, new RemoteFilter.Permissions(false, false, false));
        check("WRTE after CNXN forwarded unchanged", r[0] == null && java.util.Arrays.equals(both, (byte[]) r[1]));
        byte[] bad = msg(0x4E584E43L, 1, 0, new byte[0], 0x12345678L);
        r = run(bad, new RemoteFilter.Permissions(true, true, true));
        check("wrong magic is a protocol error", r[0] != null && ((byte[]) r[1]).length == 0);
        byte[] ok = open("shell:ls");
        byte[] denyThenOk = new byte[open("tcpip:1").length + ok.length];
        System.arraycopy(open("tcpip:1"), 0, denyThenOk, 0, open("tcpip:1").length);
        System.arraycopy(ok, 0, denyThenOk, open("tcpip:1").length, ok.length);
        r = run(denyThenOk, new RemoteFilter.Permissions(true, true, true));
        check("denied OPEN stops the session", r[0] != null && ((byte[]) r[1]).length == 0);
        check("deny reason has no payload secrets", !String.valueOf(r[0]).contains("5555"));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteFilterTest OK");
    }
}
