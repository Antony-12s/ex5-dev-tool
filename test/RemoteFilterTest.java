package com.ex5.devtool;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class RemoteFilterTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static final long OKAY = 0x59414B4FL, WRTE = 0x45545257L, CLSE = 0x45534C43L, OPEN = 0x4E45504FL;
    static final RemoteFilter.Level TEST = RemoteFilter.Level.TEST, READ = RemoteFilter.Level.READ, ALL = RemoteFilter.Level.ALL;

    static byte[] msg(long cmd, long arg0, long arg1, byte[] data) {
        ByteBuffer b = ByteBuffer.allocate(24 + data.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt((int) cmd).putInt((int) arg0).putInt((int) arg1).putInt(data.length).putInt(0).putInt((int) (cmd ^ 0xFFFFFFFFL));
        b.put(data);
        return b.array();
    }

    static byte[] open(long local, String svc) {
        return msg(OPEN, local, 0, (svc + "\0").getBytes(StandardCharsets.UTF_8));
    }

    /** One sync request frame: 4-byte id, u32 length, payload. */
    static byte[] syncFrame(String id, byte[] payload) {
        ByteBuffer b = ByteBuffer.allocate(8 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        b.put(id.getBytes(StandardCharsets.US_ASCII)).putInt(payload.length).put(payload);
        return b.array();
    }

    static byte[] cat(byte[]... parts) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        for (byte[] p : parts) b.write(p, 0, p.length);
        return b.toByteArray();
    }

    static long u32(byte[] b, int o) {
        return (b[o] & 0xFFL) | (b[o + 1] & 0xFFL) << 8 | (b[o + 2] & 0xFFL) << 16 | (b[o + 3] & 0xFFL) << 24;
    }

    static String text(byte[] b) { return new String(b, StandardCharsets.UTF_8); }

    /** What one PC connection sent to adbd, what the PC got back, the cut reason, and the request events. */
    static final class Run {
        final String cut;
        final byte[] toAdb, toClient;
        final List<String> events;

        Run(String cut, byte[] toAdb, byte[] toClient, List<String> events) {
            this.cut = cut; this.toAdb = toAdb; this.toClient = toClient; this.events = events;
        }
    }

    static RemoteGate.Listener collect(List<String> events) {
        return new RemoteGate.Listener() {
            @Override public void request(String name, boolean allowed, String reason) {
                events.add((allowed ? "allowed " : "refused ") + name + (reason == null ? "" : " " + reason));
            }
            @Override public void sessionEnded(String oldName, String newName) { }
        };
    }

    static Run run(byte[] pcBytes, RemoteFilter.Level level) throws Exception {
        ByteArrayOutputStream adb = new ByteArrayOutputStream(), pc = new ByteArrayOutputStream();
        List<String> events = new ArrayList<>();
        RemoteFilter.Session s = new RemoteFilter.Session(adb, pc, level, collect(events));
        String cut = s.pump(new ByteArrayInputStream(pcBytes));
        return new Run(cut, adb.toByteArray(), pc.toByteArray(), events);
    }

    static boolean serviceAllowed(String svc, RemoteFilter.Level level) {
        return RemoteFilter.check(svc, level) == null;
    }

    public static void main(String[] args) throws Exception {
        // --- which services each level may open ---
        check("Allow all opens everything", serviceAllowed("tcp:27183", ALL) && serviceAllowed("shell:rm -rf /x", ALL)
                && serviceAllowed("abb_exec:activity\u0000start", ALL) && serviceAllowed("reverse:forward:tcp:1;tcp:2", ALL));
        check("Test connection: echo ok", serviceAllowed("shell:echo ok", TEST));
        check("Test connection: shell,v2,raw echo ok", serviceAllowed("shell,v2,raw:echo ok", TEST));
        check("Test connection: model name", serviceAllowed("shell:getprop ro.product.model", TEST));
        check("Test connection: other shell denied", RemoteFilter.check("shell:ls", TEST).equals("command not allowed at Test connection"));
        check("Test connection: chained echo denied", !serviceAllowed("shell:echo ok && reboot", TEST));
        check("Test connection: sync denied", RemoteFilter.check("sync:", TEST).equals("service denied: sync"));
        check("Test connection: exec-out denied", !serviceAllowed("exec:screencap -p", TEST));
        check("Test connection: tcp denied", RemoteFilter.check("tcp:27183", TEST).equals("service denied: tcp"));
        check("Read only: ls, cat, getprop, dumpsys", serviceAllowed("shell:ls /sdcard", READ) && serviceAllowed("shell:cat /proc/version", READ)
                && serviceAllowed("shell:getprop", READ) && serviceAllowed("shell:dumpsys battery", READ));
        check("Read only: logcat dump with filters", serviceAllowed("shell:logcat -d -b main *:S", READ));
        check("Read only: screenshot to stdout", serviceAllowed("exec:screencap -p", READ) && serviceAllowed("shell,v2,raw:screencap -p", READ));
        check("Read only: df, ps, uptime", serviceAllowed("shell,v2,raw:df", READ) && serviceAllowed("shell:ps", READ) && serviceAllowed("shell:uptime", READ));
        check("Read only: sync allowed (checked frame by frame)", serviceAllowed("sync:", READ));
        check("Read only: logcat clear denied", !serviceAllowed("shell:logcat -c", READ));
        check("Read only: logcat to file denied", !serviceAllowed("shell:logcat -f /sdcard/x", READ));
        check("Read only: rm denied", RemoteFilter.check("shell:rm /x", READ).equals("command not allowed at Read only"));
        check("Read only: pm install denied", !serviceAllowed("shell:pm install a.apk", READ));
        check("Read only: setprop denied", !serviceAllowed("shell:setprop a b", READ));
        check("Read only: free shell denied", !serviceAllowed("shell:sh", READ));
        check("Read only: screencap to a file denied", !serviceAllowed("shell:screencap /sdcard/x.png", READ));
        check("Read only: exec install denied", !serviceAllowed("exec:cmd package install x", READ));
        check("Read only: abb_exec denied", RemoteFilter.check("abb_exec:package\u0000install", READ).equals("service denied: abb_exec"));
        check("Read only: chained command denied", !serviceAllowed("shell:ls; reboot", READ));
        check("Read only: substitution denied", !serviceAllowed("shell:cat $HOME", READ));
        check("Read only: redirect denied", !serviceAllowed("shell:echo ok > /sdcard/x", READ));
        check("Read only: root denied", RemoteFilter.check("root:", READ).equals("service denied: root"));
        check("Read only: tcpip denied", RemoteFilter.check("tcpip:5555", READ).equals("service denied: tcpip"));
        check("Read only: reverse denied", RemoteFilter.check("reverse:forward:tcp:1;tcp:2", READ).equals("service denied: reverse"));
        check("Read only: jdwp denied", RemoteFilter.check("jdwp:123", READ).equals("service denied: jdwp"));
        check("Level.of: unknown ordinal is Test connection", RemoteFilter.Level.of(9) == TEST && RemoteFilter.Level.of(2) == ALL);

        // --- names shown to the owner: program name only ---
        check("name: shell program", RemoteFilter.nameOf("shell:screencap -p").equals("screencap"));
        check("name: exec program", RemoteFilter.nameOf("exec:screencap -p").equals("screencap"));
        check("name: sync", RemoteFilter.nameOf("sync:").equals("sync"));
        check("name: service kind", RemoteFilter.nameOf("tcp:27183").equals("tcp"));
        check("name: path-like program falls back", RemoteFilter.nameOf("shell:/system/bin/sh").equals("shell"));

        // --- the stream: allowed, refused and cut ---
        Run ls = run(open(1, "shell:ls /sdcard"), READ);
        check("Read only shell ls is forwarded", ls.cut == null && Arrays.equals(ls.toAdb, open(1, "shell:ls /sdcard")));
        check("allowed request is reported by name", ls.events.equals(Arrays.asList("allowed ls")));

        Run rm = run(open(1, "shell:rm /x"), READ);
        check("refused shell command never reaches adbd", rm.cut == null && rm.toAdb.length == 0);
        check("refused shell command gets the permission text", text(rm.toClient).contains("Permission denied: command not allowed at Read only"));
        check("refusal text never contains the command", !text(rm.toClient).contains("/x"));
        check("refusal is reported by program name", rm.events.equals(Arrays.asList("refused rm command not allowed at Read only")));
        check("refused shell answer is OKAY, WRTE, CLSE", rm.toClient.length > 72 && u32(rm.toClient, 0) == OKAY
                && u32(rm.toClient, 24) == WRTE);

        Run v2 = run(open(1, "shell,v2,raw:rm /x"), READ);
        check("shell v2 refusal starts with a stderr packet", v2.toClient[48] == 2);
        int exitAt = v2.toClient.length - 24 - 6;
        check("shell v2 refusal ends with exit packet id 3 and code 1", v2.toClient[exitAt] == 3 && v2.toClient[exitAt + 5] == 1);

        Run tcp = run(open(1, "tcp:27183"), READ);
        check("other services get adbd's own close", tcp.toClient.length == 24 && u32(tcp.toClient, 0) == CLSE && u32(tcp.toClient, 8) == 1);

        Run exec = run(open(1, "exec:id"), TEST);
        check("exec refusal is plain text on the stream", text(exec.toClient).contains("Permission denied"));

        // --- sync: read frames pass, any write is refused, also when split across messages ---
        byte[] stat = syncFrame("STAT", "/sdcard".getBytes());
        byte[] recv = syncFrame("RECV", "/sdcard/a".getBytes());
        byte[] quit = syncFrame("QUIT", new byte[0]);
        Run pull = run(cat(open(1, "sync:"), msg(WRTE, 1, 3, stat), msg(WRTE, 1, 3, recv), msg(WRTE, 1, 3, quit)), READ);
        check("sync reads (STAT, RECV, QUIT) are forwarded", pull.cut == null && pull.toAdb.length == open(1, "sync:").length + 24 * 3 + stat.length + recv.length + quit.length);
        check("sync pull is reported once", pull.events.equals(Arrays.asList("allowed stat")));

        Run statPathLooksLikeSend = run(cat(open(1, "sync:"), msg(WRTE, 1, 3, syncFrame("STAT", "SEND".getBytes()))), READ);
        check("a path that spells SEND is not a write", statPathLooksLikeSend.cut == null && statPathLooksLikeSend.events.equals(Arrays.asList("allowed stat")));

        byte[] send = syncFrame("SEND", "/sdcard/x,0644".getBytes());
        Run push = run(cat(open(1, "sync:"), msg(WRTE, 1, 3, send), msg(WRTE, 1, 3, syncFrame("DATA", "abc".getBytes()))), READ);
        check("sync push is refused, adbd gets only the open", push.toAdb.length == open(1, "sync:").length);
        check("sync push gets a FAIL frame", text(push.toClient).contains("FAIL") && text(push.toClient).contains("Permission denied"));
        check("sync push is reported as push", push.events.contains("refused push sync write not allowed"));

        Run split = run(cat(open(1, "sync:"), msg(WRTE, 1, 3, Arrays.copyOf(send, 3)), msg(WRTE, 1, 3, Arrays.copyOfRange(send, 3, send.length))), READ);
        // the first 3 bytes of the header went through (the stream was still open); the completing bytes never did
        check("a SEND header split across messages is still refused", split.events.contains("refused push sync write not allowed")
                && !text(Arrays.copyOfRange(split.toAdb, open(1, "sync:").length, split.toAdb.length)).contains("SEND")
                && text(split.toClient).contains("Permission denied"));

        Run syncAll = run(cat(open(1, "sync:"), msg(WRTE, 1, 3, send)), ALL);
        check("Allow all: sync write is forwarded unchecked", syncAll.toAdb.length > open(1, "sync:").length);
        Run syncTest = run(open(1, "sync:"), TEST);
        check("Test connection: sync refused with a FAIL frame", syncTest.toAdb.length == 0 && text(syncTest.toClient).contains("FAIL"));

        // --- other stream rules ---
        byte[] cnxn = msg(0x4E584E43L, 0x01000001L, 4096, "host::\0".getBytes());
        Run cn = run(cnxn, TEST);
        check("CNXN forwarded unchanged at every level", cn.cut == null && Arrays.equals(cn.toAdb, cnxn));
        byte[] bad = msg(WRTE, 1, 2, new byte[0]);
        bad[20] ^= 1;   // wrong magic
        Run badMagic = run(bad, READ);
        check("bad magic cuts the session", badMagic.cut != null && badMagic.cut.startsWith("protocol error"));
        Run denyThenOk = run(cat(open(1, "tcp:1"), open(2, "shell:ls")), READ);
        check("a refused OPEN does not cut the session", denyThenOk.cut == null && Arrays.equals(denyThenOk.toAdb, open(2, "shell:ls")));
        byte[] fakeAck = msg(OKAY, 1, 0x70000000L, new byte[0]);
        Run ackFake = run(cat(open(1, "shell:rm /x"), fakeAck, msg(CLSE, 1, 0x70000000L, new byte[0])), READ);
        check("the PC's acks for a stream the car answered never reach adbd", ackFake.toAdb.length == 0);

        // --- lowering the level closes what was opened above it ---
        ByteArrayOutputStream adb = new ByteArrayOutputStream(), pc = new ByteArrayOutputStream();
        List<String> ev = new ArrayList<>();
        RemoteFilter.Session s = new RemoteFilter.Session(adb, pc, ALL, collect(ev));
        s.pump(new ByteArrayInputStream(open(1, "shell:ls /sdcard")));
        s.relay(new ByteArrayInputStream(msg(OKAY, 9, 1, new byte[0])));   // adbd opened it as device id 9
        int before = adb.size();
        s.lowerTo(READ);
        byte[] closeAdb = msg(CLSE, 1, 9, new byte[0]);
        check("lowering sends a close to adbd for an open shell", adb.size() == before + 24
                && Arrays.equals(Arrays.copyOfRange(adb.toByteArray(), before, before + 24), closeAdb));
        byte[] closePc = msg(CLSE, 9, 1, new byte[0]);
        check("lowering sends a close to the PC too", Arrays.equals(Arrays.copyOfRange(pc.toByteArray(), pc.size() - 24, pc.size()), closePc));
        int after = adb.size();
        s.pump(new ByteArrayInputStream(msg(WRTE, 1, 9, "ls\n".getBytes())));
        check("after lowering, the closed stream takes no more input", adb.size() == after);
        check("lowered level is kept", s.level() == READ);
        s.lowerTo(ALL);
        check("raising is not done on a live session", s.level() == READ);

        ByteArrayOutputStream adb2 = new ByteArrayOutputStream(), pc2 = new ByteArrayOutputStream();
        RemoteFilter.Session late = new RemoteFilter.Session(adb2, pc2, READ, collect(new ArrayList<>()));
        late.pump(new ByteArrayInputStream(open(1, "sync:")));
        late.lowerTo(TEST);
        int afterClose = adb2.size();
        late.relay(new ByteArrayInputStream(msg(OKAY, 9, 1, new byte[0])));   // adbd answers late
        check("a late device OKAY on a closed stream is closed again", adb2.size() == afterClose + 24);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteFilterTest OK");
    }
}
