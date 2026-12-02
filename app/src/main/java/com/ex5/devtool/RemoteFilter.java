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

    /** Null when the service is allowed, otherwise a short reason. */
    public static String check(String s, Permissions p) {
        if (s.startsWith("shell:") || s.startsWith("shell,")) {
            if (p.shell) return null;
            if (p.install && isPmInstall(s)) return null;
            return "shell denied";
        }
        if (s.startsWith("exec:") || s.startsWith("abb_exec:")) {
            // exec: (adb exec-out) runs a command as the shell user without a pty: the same power as shell,v2,raw:
            if (p.shell && s.startsWith("exec:")) return null;
            return p.install && isExecInstall(s) ? null : "exec denied";
        }
        if (s.startsWith("sync:")) return p.files || p.install ? null : "sync denied";
        if (s.startsWith("root:") || s.startsWith("unroot:")) return p.shell ? null : "root denied";
        if (s.startsWith("localabstract:")) {
            return p.shell && isScrcpySocket(s.substring("localabstract:".length())) ? null : "localabstract denied";
        }
        int c = s.indexOf(':');
        return "service denied: " + (c > 0 ? s.substring(0, c) : "?");
    }

    /**
     * scrcpy's own socket on the car: "scrcpy" (old versions) or "scrcpy_" + 8 lowercase hex digits (the session id).
     * Shell ON already lets the PC start the scrcpy server, so this adds only the stream it serves; no other socket.
     */
    static boolean isScrcpySocket(String name) {
        if (name.equals("scrcpy")) return true;
        if (name.length() != 15 || !name.startsWith("scrcpy_")) return false;
        for (int i = 7; i < 15; i++) {
            char ch = name.charAt(i);
            if (!(ch >= '0' && ch <= '9' || ch >= 'a' && ch <= 'f')) return false;
        }
        return true;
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

    /** Copies messages from in to out until EOF. Returns null on clean EOF, else the reason it was cut. */
    public static String pump(InputStream in, OutputStream out, Permissions p) throws IOException {
        DataInputStream d = new DataInputStream(in);
        byte[] h = new byte[24];
        byte[] buf = new byte[16384];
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
                if (why != null) return why;
                out.write(h);
                out.write(data);
                out.flush();
                continue;
            }
            out.write(h);
            long left = len;
            while (left > 0) {
                int r = d.read(buf, 0, (int) Math.min(buf.length, left));
                if (r < 0) throw new EOFException();
                out.write(buf, 0, r);
                left -= r;
            }
            out.flush();
        }
    }
}
