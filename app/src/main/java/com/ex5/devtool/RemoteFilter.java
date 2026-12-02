package com.ex5.devtool;

import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Parses the client-to-adb stream and drops sessions that open a service the owner did not allow. */
public final class RemoteFilter {
    /** Which kinds of ADB service a remote session may open. */
    public static final class Permissions {
        public final boolean shell, files, install;
        public Permissions(boolean shell, boolean files, boolean install) {
            this.shell = shell; this.files = files; this.install = install;
        }
    }

    static final int OPEN = 0x4E45504F;
    static final int MAX_DATA = 1 << 20;
    static final int MAX_OPEN = 4096;

    private RemoteFilter() {}

    /**
     * Null when the service is allowed, otherwise a short reason.
     * Shell ON allows every service: that session is already a shell on the car (uid 2000), which can read files, install
     * and reach the root bridge, so a per-service list would only break tools such as scrcpy and exec-out.
     * Shell OFF allows only the file and install services the owner switched on.
     */
    public static String check(String s, Permissions p) {
        if (p.shell) return null;
        if (s.startsWith("shell:") || s.startsWith("shell,")) return p.install && isPmInstall(s) ? null : "shell denied";
        if (s.startsWith("exec:") || s.startsWith("abb_exec:")) return p.install && isExecInstall(s) ? null : "exec denied";
        if (s.startsWith("sync:")) return p.files || p.install ? null : "sync denied";
        if (s.startsWith("root:") || s.startsWith("unroot:")) return "root denied";
        int c = s.indexOf(':');
        return "service denied: " + (c > 0 ? s.substring(0, c) : "?");
    }

    /** "shell:pm install ..." or "shell,v2,raw:pm install ...", with no shell chaining characters. */
    static boolean isPmInstall(String s) {
        int c = s.indexOf(':');
        String head = s.substring(0, c);
        String cmd = s.substring(c + 1);
        if (!head.equals("shell") && !head.startsWith("shell,")) return false;
        if (!cmd.startsWith("pm install")) return false;
        for (char ch : cmd.toCharArray()) {
            if (ch < 0x20 || ";&|`$<>()\n".indexOf(ch) >= 0) return false;
        }
        return true;
    }

    /** "exec:cmd package install ..." or "abb_exec:package\0install\0...", no control or chaining characters. */
    static boolean isExecInstall(String s) {
        boolean abb = s.startsWith("abb_exec:");
        String cmd = s.substring(s.indexOf(':') + 1);
        if (abb ? !cmd.startsWith("package\0install") : !cmd.startsWith("cmd package install")) return false;
        for (char ch : cmd.toCharArray()) {
            if (abb && ch == 0) continue;
            if (ch < 0x20 || ";&|`$<>()\n".indexOf(ch) >= 0) return false;
        }
        return true;
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    static final long CLSE = 0x45534C43L, OKAY = 0x59414B4FL, WRTE = 0x45545257L;
    private static final long FAKE_ID_BASE = 0x70000000L;
    private static final int MAX_DENIED = 1000;

    static void putMsg(java.io.ByteArrayOutputStream b, long cmd, long arg0, long arg1, byte[] data) {
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt((int) cmd).putInt((int) arg0).putInt((int) arg1).putInt(data.length).putInt(0).putInt((int) (cmd ^ 0xFFFFFFFFL));
        b.write(h.array(), 0, 24);
        b.write(data, 0, data.length);
    }

    /** What the PC's adb client sees for a refused OPEN: text on the stream where the service shows text, else a plain close. */
    static byte[] denyReply(String svc, String why, long clientId, long fakeId) {
        byte[] text = ("Permission denied: " + why + ". Switch it on in the car's Remote permissions.\n").getBytes(StandardCharsets.UTF_8);
        java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
        byte[] body;
        if (svc.startsWith("shell,v2")) {
            // shell protocol v2: packets of id (2 = stderr, 3 = exit code) + u32 length + data
            java.io.ByteArrayOutputStream v = new java.io.ByteArrayOutputStream();
            v.write(2);
            v.write(text.length & 0xFF); v.write(text.length >> 8 & 0xFF); v.write(0); v.write(0);
            v.write(text, 0, text.length);
            v.write(3); v.write(1); v.write(0); v.write(0); v.write(0); v.write(1);
            body = v.toByteArray();
        } else if (svc.startsWith("shell:") || svc.startsWith("exec:") || svc.startsWith("abb_exec:")) {
            body = text;
        } else {
            putMsg(b, CLSE, 0, clientId, new byte[0]);   // adbd's own way to refuse an OPEN
            return b.toByteArray();
        }
        putMsg(b, OKAY, fakeId, clientId, new byte[0]);
        putMsg(b, WRTE, fakeId, clientId, body);
        putMsg(b, CLSE, fakeId, clientId, new byte[0]);
        return b.toByteArray();
    }

    /**
     * Copies messages from the PC (in) to adbd (toAdb) until EOF. A refused OPEN is answered to the PC (toClient) with a
     * "permission denied" text and the session goes on; onDenied (may be null) gets the reason. Returns null on clean EOF,
     * else the reason the session had to be cut (a broken stream cannot be resynchronised).
     * toClient is written one whole message at a time under its own lock; {@link #relay} must use the same object.
     */
    public static String pump(InputStream in, OutputStream toAdb, OutputStream toClient, Permissions p,
                              java.util.function.Consumer<String> onDenied) throws IOException {
        DataInputStream d = new DataInputStream(in);
        byte[] h = new byte[24];
        byte[] buf = new byte[16384];
        java.util.Set<Long> fake = new java.util.HashSet<>();
        long nextFake = FAKE_ID_BASE;
        while (true) {
            try {
                d.readFully(h, 0, 1);
            } catch (EOFException e) {
                return null;
            }
            d.readFully(h, 1, 23);
            long cmd = u32(h, 0), len = u32(h, 12), magic = u32(h, 20);
            if ((cmd ^ 0xFFFFFFFFL) != magic) return "protocol error: bad magic";
            if (len > MAX_DATA) return "protocol error: data too long";
            if (cmd == (OPEN & 0xFFFFFFFFL)) {
                if (len > MAX_OPEN) return "protocol error: open too long";
                byte[] data = new byte[(int) len];
                d.readFully(data);
                int n = data.length;
                if (n > 0 && data[n - 1] == 0) n--;
                String svc = new String(data, 0, n, StandardCharsets.UTF_8);
                String why = check(svc, p);
                if (why != null) {
                    if (fake.size() >= MAX_DENIED) return "too many refused requests";
                    long id = nextFake++;
                    byte[] reply = denyReply(svc, why, u32(h, 4), id);
                    if (reply.length > 24) fake.add(id);
                    synchronized (toClient) { toClient.write(reply); toClient.flush(); }
                    if (onDenied != null) onDenied.accept(why);
                    continue;
                }
                toAdb.write(h);
                toAdb.write(data);
                toAdb.flush();
                continue;
            }
            // the PC's acks and close for a stream we answered ourselves never reach adbd
            boolean ours = fake.contains(u32(h, 8));
            if (!ours) toAdb.write(h);
            long left = len;
            while (left > 0) {
                int r = d.read(buf, 0, (int) Math.min(buf.length, left));
                if (r < 0) throw new EOFException();
                if (!ours) toAdb.write(buf, 0, r);
                left -= r;
            }
            if (!ours) toAdb.flush();
        }
    }

    /** Copies whole messages from adbd to the PC; each one is written under the toClient lock so a refusal reply cannot split it. */
    public static void relay(InputStream fromAdb, OutputStream toClient) throws IOException {
        DataInputStream d = new DataInputStream(fromAdb);
        byte[] h = new byte[24];
        byte[] buf = new byte[16384];
        while (true) {
            try {
                d.readFully(h, 0, 1);
            } catch (EOFException e) {
                return;
            }
            d.readFully(h, 1, 23);
            long left = u32(h, 12);
            synchronized (toClient) {
                toClient.write(h);
                while (left > 0) {
                    int r = d.read(buf, 0, (int) Math.min(buf.length, left));
                    if (r < 0) throw new EOFException();
                    toClient.write(buf, 0, r);
                    left -= r;
                }
                toClient.flush();
            }
        }
    }
}
