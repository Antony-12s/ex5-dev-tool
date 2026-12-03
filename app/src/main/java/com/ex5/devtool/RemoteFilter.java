package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Enforces the Remote permission level on the PC-to-adb stream. A refused request is answered to the PC and the
 * session stays up; only a broken adb stream cuts it. Levels: Test connection (link check only), Read only (reads,
 * no writes, no free shell), Allow all (everything, same as a shell on the car).
 */
public final class RemoteFilter {
    /** Remote permission levels, lowest first. */
    public enum Level {
        TEST("Test connection"), READ("Read only"), ALL("Allow all");

        public final String label;

        Level(String label) { this.label = label; }

        /** The level for a stored ordinal; anything unknown falls back to Test connection. */
        public static Level of(int ordinal) {
            return ordinal >= 0 && ordinal < values().length ? values()[ordinal] : TEST;
        }
    }

    static final long OPEN = 0x4E45504FL, OKAY = 0x59414B4FL, WRTE = 0x45545257L, CLSE = 0x45534C43L;
    static final long FAKE_BASE = 0x70000000L;   // local ids the car invents for its own answers; adbd never sees them
    static final int MAX_DATA = 1 << 20, MAX_OPEN = 4096, MAX_FAKE = 1000;
    static final String META = ";&|`$<>()\\";     // no chaining, no substitution
    static final Set<String> TEST_CMDS = set("echo ok", "getprop ro.product.model", "getprop ro.build.version.release");
    static final Set<String> READ_EXACT = set("echo ok", "uptime", "df", "ps", "screencap", "screencap -p");
    static final Set<String> READ_WORDS = set("getprop", "dumpsys", "ls", "cat");
    static final Set<String> LOGCAT_FLAGS = set("-d", "-b", "-v", "-t", "-T", "-s");
    static final Set<String> SYNC_READ = set("STAT", "STA2", "LIST", "LIS2", "LST2", "RECV", "QUIT");
    static final Set<String> SYNC_WITH_PATH = set("STAT", "STA2", "LIST", "LIS2", "LST2", "RECV");
    static final Set<String> SHELL_KINDS = set("shell", "shell,v2", "shell,raw", "shell,v2,raw");

    private RemoteFilter() {}

    private static Set<String> set(String... values) { return new HashSet<>(Arrays.asList(values)); }

    /** Null when the service may be opened at this level, otherwise a short reason (never the command text). */
    public static String check(String s, Level level) {
        if (level == Level.ALL) return null;
        int c = s.indexOf(':');
        String kind = c > 0 ? s.substring(0, c) : s;
        if (kind.equals("sync")) return level == Level.READ ? null : "service denied: sync";
        if (kind.equals("exec") || SHELL_KINDS.contains(kind)) {
            return allowed(c < 0 ? "" : s.substring(c + 1), level) ? null : "command not allowed at " + level.label;
        }
        return "service denied: " + (c > 0 ? kind : "?");
    }

    /** A command the level may run: no chaining or substitution, and from the level's list only. */
    static boolean allowed(String cmd, Level level) {
        for (int i = 0; i < cmd.length(); i++) {
            char ch = cmd.charAt(i);
            if (ch < 0x20 || META.indexOf(ch) >= 0) return false;
        }
        String t = cmd.trim();
        if (level == Level.TEST) return TEST_CMDS.contains(t);
        if (READ_EXACT.contains(t)) return true;
        String[] w = t.split(" ");
        if (READ_WORDS.contains(w[0])) return true;
        if (w[0].equals("logcat")) {
            for (int i = 1; i < w.length; i++) if (w[i].startsWith("-") && !LOGCAT_FLAGS.contains(w[i])) return false;
            return true;
        }
        return false;
    }

    /** What the activity log and the car screen call a request: the program name for shell and exec, else the service kind. */
    static String nameOf(String svc) {
        int c = svc.indexOf(':');
        String kind = c > 0 ? svc.substring(0, c) : svc;
        if (kind.equals("sync")) return "sync";
        if (!SHELL_KINDS.contains(kind) && !kind.equals("exec")) return kind;
        String fallback = kind.equals("exec") ? "exec" : "shell";
        if (c < 0) return fallback;
        String first = svc.substring(c + 1).trim().split(" ")[0];
        return first.matches("[A-Za-z0-9_.-]{1,24}") ? first : fallback;
    }

    static String refusalText(String why) {
        return "Permission denied: " + why + ". Raise the level in the car's Remote permissions.\n";
    }

    static byte[] failFrame(String text) {
        byte[] t = text.getBytes(StandardCharsets.UTF_8);
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(8 + t.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.put("FAIL".getBytes(StandardCharsets.US_ASCII)).putInt(t.length).put(t);
        return b.array();
    }

    static void putMsg(ByteArrayOutputStream b, long cmd, long arg0, long arg1, byte[] data) {
        java.nio.ByteBuffer h = java.nio.ByteBuffer.allocate(24).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        h.putInt((int) cmd).putInt((int) arg0).putInt((int) arg1).putInt(data.length).putInt(0).putInt((int) (cmd ^ 0xFFFFFFFFL));
        b.write(h.array(), 0, 24);
        b.write(data, 0, data.length);
    }

    /** What the PC's adb client sees for a refused OPEN: text where the service shows text, else adbd's own close. */
    static byte[] denyReply(String svc, String why, long clientId, long fakeId) {
        byte[] text = refusalText(why).getBytes(StandardCharsets.UTF_8);
        byte[] body;
        if (svc.startsWith("shell,v2")) {
            // shell protocol v2: packets of id (2 = stderr, 3 = exit code) + u32 length + data
            ByteArrayOutputStream v = new ByteArrayOutputStream();
            v.write(2);
            v.write(text.length & 0xFF); v.write(text.length >> 8 & 0xFF); v.write(0); v.write(0);
            v.write(text, 0, text.length);
            v.write(3); v.write(1); v.write(0); v.write(0); v.write(0); v.write(1);
            body = v.toByteArray();
        } else if (svc.startsWith("shell:") || svc.startsWith("exec:") || svc.startsWith("abb_exec:")) {
            body = text;
        } else if (svc.startsWith("sync:")) {
            body = failFrame(refusalText(why));
        } else {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            putMsg(b, CLSE, 0, clientId, new byte[0]);
            return b.toByteArray();
        }
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        putMsg(b, OKAY, fakeId, clientId, new byte[0]);
        putMsg(b, WRTE, fakeId, clientId, body);
        putMsg(b, CLSE, fakeId, clientId, new byte[0]);
        return b.toByteArray();
    }

    private static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    private static byte[] frame(byte[] h, byte[] data) {
        byte[] out = new byte[h.length + data.length];
        System.arraycopy(h, 0, out, 0, h.length);
        System.arraycopy(data, 0, out, h.length, data.length);
        return out;
    }

    /**
     * Checks each request frame of a sync: stream (adb push/pull). Frames are 4-byte id, u32 length, then the path
     * or data for the ids that carry one. Works across chunk boundaries. Only the read ids pass at Read only.
     */
    static final class SyncGuard {
        private final byte[] head = new byte[8];
        private int headLen;
        private long skip;
        String name;   // of the latest request frame: pull, list, stat, quit, or push for a refused write

        /** Null when every request in the chunk is a read, else the reason. */
        String feed(byte[] b) {
            int i = 0;
            while (i < b.length) {
                if (skip > 0) {
                    int n = (int) Math.min(skip, b.length - i);
                    i += n;
                    skip -= n;
                    continue;
                }
                int n = Math.min(8 - headLen, b.length - i);
                System.arraycopy(b, i, head, headLen, n);
                headLen += n;
                i += n;
                if (headLen < 8) return null;
                headLen = 0;
                String id = new String(head, 0, 4, StandardCharsets.US_ASCII);
                long length = u32(head, 4);
                if (!SYNC_READ.contains(id)) {
                    name = "push";
                    return "sync write not allowed";
                }
                name = syncName(id);
                skip = SYNC_WITH_PATH.contains(id) ? length : 0;
            }
            return null;
        }

        private static String syncName(String id) {
            if (id.startsWith("STA")) return "stat";
            if (id.startsWith("LI") || id.startsWith("LS")) return "list";
            return id.equals("RECV") ? "pull" : "quit";
        }
    }

    /** The PC's view of one connection: streams it opened, the level in force, and the car's own answers. */
    public static final class Session {
        private final OutputStream toAdb, toClient;
        private final RemoteGate.Listener events;
        private final Map<Long, Stream> streams = new HashMap<>();
        private final Set<Long> fake = new HashSet<>();
        private long nextFake = FAKE_BASE;
        private Level level;
        private long bytesToPc, bytesToAdb;

        /** One stream the PC opened. device is adbd's id for it once adbd answers (-1 until then). */
        private static final class Stream {
            final Level level;
            final SyncGuard sync;      // only for a sync stream at Read only: every write is checked
            final boolean isSync;
            long device = -1;
            boolean refused, reported;

            Stream(Level level, SyncGuard sync, boolean isSync) {
                this.level = level;
                this.sync = sync;
                this.isSync = isSync;
            }
        }

        public Session(OutputStream toAdb, OutputStream toClient, Level level, RemoteGate.Listener events) {
            this.toAdb = toAdb;
            this.toClient = toClient;
            this.level = level;
            this.events = events;
        }

        public synchronized Level level() { return level; }

        /** Lowers the level now. Streams opened above it are closed on both sides. Raising is not done here. */
        public synchronized void lowerTo(Level next) throws IOException {
            if (next.ordinal() >= level.ordinal()) return;
            level = next;
            for (Map.Entry<Long, Stream> e : new ArrayList<>(streams.entrySet())) {
                Stream st = e.getValue();
                if (!st.refused && st.level.ordinal() > next.ordinal()) {
                    refuse(e.getKey(), st.isSync ? refusalText("stream closed, level lowered") : null);
                }
            }
        }

        /** PC to adbd. Returns null on clean EOF, else the reason the session had to be cut. */
        public String pump(InputStream in) throws IOException {
            DataInputStream d = new DataInputStream(in);
            byte[] h = new byte[24];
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
                if (cmd == OPEN && len > MAX_OPEN) return "protocol error: open too long";
                byte[] data = new byte[(int) len];
                d.readFully(data);
                String cut;
                synchronized (this) {
                    cut = cmd == OPEN ? open(h, data) : fromPc(cmd, h, data);
                }
                if (cut != null) return cut;
            }
        }

        /** adbd to PC. Returns when adbd closes. */
        public void relay(InputStream in) throws IOException {
            DataInputStream d = new DataInputStream(in);
            byte[] h = new byte[24];
            while (true) {
                try {
                    d.readFully(h, 0, 1);
                } catch (EOFException e) {
                    return;
                }
                d.readFully(h, 1, 23);
                long len = u32(h, 12);
                if (len > MAX_DATA) throw new IOException("adb message too long");
                byte[] data = new byte[(int) len];
                d.readFully(data);
                synchronized (this) {
                    fromAdb(u32(h, 0), h, data);
                }
            }
        }

        private String open(byte[] h, byte[] data) throws IOException {
            long local = u32(h, 4);
            int n = data.length;
            if (n > 0 && data[n - 1] == 0) n--;
            String svc = new String(data, 0, n, StandardCharsets.UTF_8);
            String why = check(svc, level);
            if (why != null) {
                if (fake.size() >= MAX_FAKE) return "too many refused requests";
                long id = nextFake++;
                byte[] reply = denyReply(svc, why, local, id);
                if (reply.length > 24) fake.add(id);   // the PC's answers to our stream are swallowed
                writePc(reply);
                events.request(nameOf(svc), false, why);
                return null;
            }
            boolean sync = svc.startsWith("sync:");
            streams.put(local, new Stream(level, sync && level == Level.READ ? new SyncGuard() : null, sync));
            writeAdb(frame(h, data));
            if (!sync || level != Level.READ) events.request(nameOf(svc), true, null);
            return null;
        }

        private String fromPc(long cmd, byte[] h, byte[] data) throws IOException {
            long local = u32(h, 4), remote = u32(h, 8);
            if (fake.contains(remote)) return null;   // the PC answering a stream the car answered itself
            Stream st = streams.get(local);
            if (cmd == CLSE) streams.remove(local);
            if (st != null && st.refused) return null;
            if (cmd == WRTE && st != null && st.sync != null) {
                String why = st.sync.feed(data);
                if (why != null) {
                    events.request(st.sync.name, false, why);
                    refuse(local, refusalText(why));
                    return null;
                }
                if (!st.reported && st.sync.name != null) {
                    st.reported = true;
                    events.request(st.sync.name, true, null);
                }
            }
            writeAdb(frame(h, data));
            return null;
        }

        private void fromAdb(long cmd, byte[] h, byte[] data) throws IOException {
            long device = u32(h, 4), local = u32(h, 8);
            Stream st = streams.get(local);
            if (st != null) {
                if (cmd == OKAY) st.device = device;
                if (cmd == CLSE) streams.remove(local);
                if (st.refused) {
                    if (cmd == OKAY) closeAdb(local, device);   // adbd opened a stream we already closed
                    return;
                }
            }
            writePc(frame(h, data));
        }

        /** Closes a PC stream on both sides, with the car's answer to the PC (text first when given). */
        private void refuse(long local, String text) throws IOException {
            Stream st = streams.get(local);
            if (st == null || st.refused) return;
            st.refused = true;
            long id = nextFake++;
            fake.add(id);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            if (text != null) putMsg(b, WRTE, id, local, failFrame(text));
            putMsg(b, CLSE, st.device >= 0 ? st.device : id, local, new byte[0]);
            writePc(b.toByteArray());
            if (st.device >= 0) closeAdb(local, st.device);
        }

        private void closeAdb(long local, long device) throws IOException {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            putMsg(b, CLSE, local, device, new byte[0]);
            writeAdb(b.toByteArray());
        }

        /** Bytes so far: {to the PC, to adbd}. */
        public synchronized long[] traffic() { return new long[] {bytesToPc, bytesToAdb}; }

        private void writeAdb(byte[] bytes) throws IOException {
            toAdb.write(bytes);
            toAdb.flush();
            bytesToAdb += bytes.length;
        }

        private void writePc(byte[] bytes) throws IOException {
            toClient.write(bytes);
            toClient.flush();
            bytesToPc += bytes.length;
        }
    }
}
