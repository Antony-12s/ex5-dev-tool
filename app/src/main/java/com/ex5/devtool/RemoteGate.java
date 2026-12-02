package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/** Car-side gate: code line in, then raw proxy to adb. One connection = one attempt. */
public final class RemoteGate {
    static final int MAX_FAILS = 5;
    static final long LOCKOUT_MS = 10 * 60 * 1000L;

    private final RemoteCode code;
    private final Supplier<RemoteFilter.Permissions> perms;
    private volatile String lastDenied;
    private volatile java.util.function.Consumer<String> deniedListener;
    private final LongSupplier clock;
    private final Callable<Socket> adb;
    private int fails = 0;
    private long lockedUntil = 0;
    private Socket curClient, curAdb;
    private long gen = 0;
    private volatile Session session;

    /** Who is connected right now, for the car screen. name is what the PC reported (display only), or null. */
    public static final class Session {
        public final String name;
        public final long sinceMs;
        Session(String name, long sinceMs) { this.name = name; this.sinceMs = sinceMs; }
    }

    /** The live session, or null when no PC is connected. */
    public Session session() { return session; }

    /** The first line is {@code 123456} or {@code 123456 PC-NAME} (older PC tools send only the code). */
    static String codePart(String line) {
        if (line == null) return null;
        int sp = line.indexOf(' ');
        return sp < 0 ? line : line.substring(0, sp);
    }

    /** PC name from the first line: letters, digits, space . _ - only, at most 20 characters, else null. Untrusted. */
    static String namePart(String line) {
        if (line == null) return null;
        int sp = line.indexOf(' ');
        if (sp < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (char ch : line.substring(sp + 1).toCharArray()) {
            if (sb.length() >= 20) break;
            if (Character.isLetterOrDigit(ch) && ch < 128 || ch == ' ' || ch == '.' || ch == '_' || ch == '-') sb.append(ch);
        }
        String n = sb.toString().trim();
        return n.isEmpty() ? null : n;
    }

    public RemoteGate(RemoteCode code, LongSupplier clockMs, Callable<Socket> adbConnector,
                      Supplier<RemoteFilter.Permissions> permissions) {
        this.code = code;
        this.perms = permissions;
        this.clock = clockMs;
        this.adb = adbConnector;
    }

    public void serve(ServerSocket server) {
        while (!server.isClosed()) {
            try {
                Socket c = server.accept();
                Thread t = new Thread(() -> handle(c), "remote-gate");
                t.setDaemon(true);
                t.start();
            } catch (Exception e) {
                if (server.isClosed()) return;
            }
        }
    }

    private static String readLine(Socket c) {
        try {
            c.setSoTimeout(10_000);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            while (b.size() < 48) {
                int x = in.read();
                if (x < 0) return null;
                if (x == '\n') return new String(b.toByteArray(), StandardCharsets.US_ASCII).trim();
                b.write(x);
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void reply(Socket c, String s) {
        try {
            c.getOutputStream().write((s + "\n").getBytes(StandardCharsets.US_ASCII));
            c.getOutputStream().flush();
        } catch (Exception ignored) {
        }
    }

    private static void close(Socket s) {
        try {
            s.close();
        } catch (Exception ignored) {
        }
    }

    /** Result: "LOCKED", "NO" or "GO" (code ok; a new session replaces the old one). */
    private synchronized String check(String line) {
        long now = clock.getAsLong();
        if (now < lockedUntil) return "LOCKED";
        boolean ok = code.consume(line, now);
        if (!ok) {
            if (++fails >= MAX_FAILS) {
                lockedUntil = now + LOCKOUT_MS;
                fails = 0;
            }
            return "NO";
        }
        fails = 0;
        return "GO";
    }

    /** Reason the last session was cut by the filter (never contains secrets), or null. */
    public String lastDenied() { return lastDenied; }

    /** Called on the filter thread with the reason each time the filter cuts a session (service kind only). */
    public void onDenied(java.util.function.Consumer<String> listener) { deniedListener = listener; }

    /** A valid code takes over: a dead PC leaves no FIN, so the old session would hold the slot. */
    private synchronized long takeOver(Socket client) {
        close(curClient);
        close(curAdb);
        curClient = client;
        curAdb = null;
        session = null;
        return ++gen;
    }

    private synchronized void setAdb(long mine, Socket a) {
        if (gen == mine) curAdb = a; else close(a);
    }

    private synchronized void release(long mine) {
        if (gen == mine) { curClient = null; curAdb = null; session = null; }
    }

    public void handle(Socket client) {
        long mine = -1;
        Socket a = null;
        try {
            String line = readLine(client);
            String r = check(codePart(line));
            if (!r.equals("GO")) {
                reply(client, r);
                return;
            }
            mine = takeOver(client);
            try {
                a = adb.call();
            } catch (Exception e) {
                a = null;
            }
            if (a != null) setAdb(mine, a);
            if (a == null) {
                reply(client, "OFF");
                return;
            }
            client.setSoTimeout(0);
            final RemoteFilter.Permissions p = perms.get();
            reply(client, "OK");
            session = new Session(namePart(line), clock.getAsLong());
            final Socket fa = a;
            Thread t = new Thread(() -> filtered(client, fa, p), "remote-gate-up");
            t.setDaemon(true);
            t.start();
            pipe(fa, client);
        } catch (Exception ignored) {
        } finally {
            close(client);
            if (a != null) close(a);
            if (mine >= 0) release(mine);
        }
    }

    private void filtered(Socket from, Socket to, RemoteFilter.Permissions p) {
        try {
            String why = RemoteFilter.pump(from.getInputStream(), to.getOutputStream(), p);
            if (why != null) {
                lastDenied = why;
                java.util.function.Consumer<String> l = deniedListener;
                if (l != null) l.accept(why);
            }
        } catch (Exception ignored) {
        } finally {
            close(from);
            close(to);
        }
    }

    private static void pipe(Socket from, Socket to) {
        try {
            InputStream in = from.getInputStream();
            OutputStream out = to.getOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (Exception ignored) {
        } finally {
            close(from);
            close(to);
        }
    }
}
