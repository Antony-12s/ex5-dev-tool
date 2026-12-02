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

    /** Returns {cut reason or null, bytes forwarded to adbd, bytes answered to the PC, list of refusal reasons}. */
    static Object[] run(byte[] in, RemoteFilter.Permissions p) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        java.io.ByteArrayOutputStream reply = new java.io.ByteArrayOutputStream();
        java.util.List<String> refused = new java.util.ArrayList<>();
        String why = RemoteFilter.pump(new java.io.ByteArrayInputStream(in), out, reply, p, refused::add);
        return new Object[] {why, out.toByteArray(), reply.toByteArray(), refused};
    }

    static byte[] cat(byte[]... parts) {
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        for (byte[] x : parts) b.write(x, 0, x.length);
        return b.toByteArray();
    }

    static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    /** OPEN from client stream id 7. */
    static byte[] openFrom7(String svc) {
        byte[] s = svc.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        return msg(0x4E45504FL, 7, 0, java.util.Arrays.copyOf(s, s.length + 1), 0x4E45504FL ^ 0xFFFFFFFFL);
    }

    static boolean allowed(String svc, boolean shell, boolean files, boolean install) throws Exception {
        byte[] m = open(svc);
        Object[] r = run(m, new RemoteFilter.Permissions(shell, files, install));
        return r[0] == null && java.util.Arrays.equals(m, (byte[]) r[1]);
    }

    /** Refused: nothing reaches adbd, the PC gets an answer, the session is not cut, the reason is reported. */
    static boolean denied(String svc, boolean shell, boolean files, boolean install) throws Exception {
        Object[] r = run(open(svc), new RemoteFilter.Permissions(shell, files, install));
        return r[0] == null && ((byte[]) r[1]).length == 0 && ((byte[]) r[2]).length >= 24 && !((java.util.List<?>) r[3]).isEmpty();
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
        check("sync: denied with Shell OFF, Files OFF and Install OFF", denied("sync:", false, false, false));
        check("root: allowed with Shell ON", allowed("root:", true, false, false));
        check("root: denied with Shell OFF", denied("root:", false, true, true));
        check("unroot: denied with Shell OFF", denied("unroot:", false, true, true));
        check("tcpip:5555 denied with Shell OFF", denied("tcpip:5555", false, true, true));
        check("reverse: denied with Shell OFF", denied("reverse:forward:tcp:1;tcp:2", false, true, true));
        check("host: denied with Shell OFF", denied("host:version", false, true, true));
        check("jdwp: denied with Shell OFF", denied("jdwp:123", false, true, true));
        // Shell ON is a full shell on the car, so every service passes; Shell OFF keeps the narrow list
        for (String svc : new String[] {"localabstract:scrcpy_431e4236", "localabstract:jdwp-control", "exec:screencap -p",
                "abb_exec:activity\u0000start", "tcp:27183", "reverse:forward:tcp:1;tcp:2", "tcpip:5555", "jdwp:123",
                "localreserved:x", "localfilesystem:/dev/socket/x", "sync:", "shell,v2,raw:ls", "root:", "unroot:"}) {
            check("Shell ON allows " + svc.split(":")[0], allowed(svc, true, false, false));
        }
        for (String svc : new String[] {"localabstract:scrcpy_431e4236", "exec:screencap -p", "tcp:27183", "reverse:forward:tcp:1;tcp:2",
                "tcpip:5555", "jdwp:123", "localreserved:x", "abb_exec:activity\u0000start"}) {
            check("Shell OFF denies " + svc.split(":")[0], denied(svc, false, true, true));
        }
        check("deny reason names the service kind", "service denied: tcp".equals(RemoteFilter.check("tcp:27183", new RemoteFilter.Permissions(false, true, true))));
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
        r = run(cat(open("tcpip:1"), open("sync:")), new RemoteFilter.Permissions(false, true, true));
        check("allowed OPEN after a refused one is forwarded", r[0] == null && java.util.Arrays.equals(open("sync:"), (byte[]) r[1]));
        check("refusal reason has no payload secrets", !String.valueOf(((java.util.List<?>) r[3]).get(0)).contains("5555"));

        // what the PC's adb client receives
        RemoteFilter.Permissions off = new RemoteFilter.Permissions(false, false, false);
        byte[] reply = (byte[]) run(openFrom7("shell:secretcmd"), off)[2];
        check("shell refusal: OKAY, WRTE, CLSE addressed to the client stream",
                reply.length > 72 && u32(reply, 0) == 0x59414B4FL && u32(reply, 8) == 7
                && u32(reply, 24) == 0x45545257L && u32(reply, 32) == 7
                && u32(reply, 24 + 24 + (int) u32(reply, 36)) == 0x45534C43L);
        String text = new String(reply, 48, (int) u32(reply, 36), java.nio.charset.StandardCharsets.UTF_8);
        check("shell refusal says permission denied and names the switch", text.startsWith("Permission denied: shell denied") && text.contains("Remote permissions"));
        check("refusal text never contains the command", !text.contains("secretcmd"));
        byte[] v2 = (byte[]) run(openFrom7("shell,v2,raw:secretcmd"), off)[2];
        int bodyLen = (int) u32(v2, 36);
        int errLen = (v2[49] & 0xFF) | (v2[50] & 0xFF) << 8;
        int exitAt = 48 + 5 + errLen;
        check("shell v2 refusal: first packet is stderr (id 2) with the text", v2[48] == 2 && bodyLen == 5 + errLen + 6
                && new String(v2, 53, errLen, java.nio.charset.StandardCharsets.UTF_8).startsWith("Permission denied: shell denied"));
        check("shell v2 refusal: then an exit packet (id 3, length 1, code 1)", v2[exitAt] == 3 && v2[exitAt + 1] == 1 && v2[exitAt + 5] == 1);
        byte[] closeOnly = (byte[]) run(openFrom7("tcp:27183"), off)[2];
        check("other services get a plain CLSE with local id 0", closeOnly.length == 24 && u32(closeOnly, 0) == 0x45534C43L && u32(closeOnly, 4) == 0 && u32(closeOnly, 8) == 7);
        byte[] execReply = (byte[]) run(openFrom7("exec:id"), off)[2];
        check("exec refusal is raw text on the stream", u32(execReply, 0) == 0x59414B4FL && new String(execReply, 48, (int) u32(execReply, 36)).startsWith("Permission denied"));

        // the PC's ack and close for a stream the car answered itself never reach adbd
        byte[] ackToFake = msg(0x59414B4FL, 7, 0x70000000L, new byte[0], 0x59414B4FL ^ 0xFFFFFFFFL);
        byte[] closeToFake = msg(0x45534C43L, 7, 0x70000000L, new byte[0], 0x45534C43L ^ 0xFFFFFFFFL);
        byte[] realWrte = msg(0x45545257L, 1, 2, "x".getBytes(), 0x45545257L ^ 0xFFFFFFFFL);
        r = run(cat(openFrom7("shell:ls"), ackToFake, closeToFake, realWrte), off);
        check("acks to a car-answered stream are swallowed, real traffic still forwarded", r[0] == null && java.util.Arrays.equals(realWrte, (byte[]) r[1]));
        check("many refusals in a row do not cut the session", run(cat(open("tcp:1"), open("tcp:2"), open("tcp:3")), off)[0] == null);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteFilterTest OK");
    }
}
