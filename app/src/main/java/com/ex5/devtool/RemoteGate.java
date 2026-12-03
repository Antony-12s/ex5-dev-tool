package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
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
    private final Supplier<RemoteFilter.Level> levels;
    private volatile Listener listener;
    private volatile RemoteFilter.Session filter;
    /** Forwards the filter's and the gate's events to whatever listener the car screen set. */
    private final Listener relayEvents = new Listener() {
        @Override public void request(String name, boolean allowed, String reason) {
            Listener l = listener;
            if (l != null) l.request(name, allowed, reason);
        }
        @Override public void sessionEnded(String oldName, String newName) {
            Listener l = listener;
            if (l != null) l.sessionEnded(oldName, newName);
        }
    };
    private final LongSupplier clock;
    private final Callable<Socket> adb;
    private int fails = 0;
    private volatile long lockedUntil = 0;
    private Socket curClient, curAdb;
    private long gen = 0;
    private volatile Session session;

    /** Who is connected right now, for the car screen. name is what the PC reported (display only), or null. */
    public static final class Session {
        public final String name;
        public final long sinceMs;
        Session(String name, long sinceMs) { this.name = name; this.sinceMs = sinceMs; }
    }

    /** Car-screen and log hooks. Called on the gate's threads, so the UI must post. */
    public interface Listener {
        /** A PC asked for something: allowed, or refused with a short reason (service kind only, never the command text). */
        void request(String name, boolean allowed, String reason);
        /** The PC session ended. newName is set when another PC took over; null when it left. */
        void sessionEnded(String oldName, String newName);
    }

    public void listen(Listener l) { listener = l; }

    /** The level the live session runs at, or null when no PC is connected. */
    public RemoteFilter.Level sessionLevel() {
        RemoteFilter.Session f = filter;
        return f == null ? null : f.level();
    }

    /** Lowers the live session at once. Raising is never done on a live session. */
    public void lowerTo(RemoteFilter.Level level) throws IOException {
        RemoteFilter.Session f = filter;
        if (f != null) f.lowerTo(level);
    }

    /** Bytes of the live session so far: {to the PC, to adbd}; zeros without a PC. */
    public long[] traffic() {
        RemoteFilter.Session f = filter;
        return f == null ? new long[] {0, 0} : f.traffic();
    }

    /** Milliseconds until a locked-out gate takes codes again, else 0. */
    public long lockedRemainingMs() { return Math.max(0, lockedUntil - clock.getAsLong()); }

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
                      Supplier<RemoteFilter.Level> levels) {
        this.code = code;
        this.levels = levels;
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

    /** A valid code takes over: a dead PC leaves no FIN, so the old session would hold the slot. */
    private synchronized long takeOver(Socket client, String newName) {
        if (session != null) relayEvents.sessionEnded(session.name, newName);
        close(curClient);
        close(curAdb);
        curClient = client;
        curAdb = null;
        session = null;
        filter = null;
        return ++gen;
    }

    private synchronized void setAdb(long mine, Socket a) {
        if (gen == mine) curAdb = a; else close(a);
    }

    private synchronized void release(long mine) {
        if (gen != mine) return;
        if (session != null) relayEvents.sessionEnded(session.name, null);
        curClient = null;
        curAdb = null;
        session = null;
        filter = null;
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
            mine = takeOver(client, namePart(line));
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
            reply(client, "OK");
            session = new Session(namePart(line), clock.getAsLong());
            final RemoteFilter.Session f = new RemoteFilter.Session(a.getOutputStream(), client.getOutputStream(),
                    levels.get(), relayEvents);
            filter = f;
            final Socket fa = a;
            Thread t = new Thread(() -> filtered(client, fa, f), "remote-gate-up");
            t.setDaemon(true);
            t.start();
            try {
                f.relay(fa.getInputStream());
            } finally {
                close(fa);
                close(client);
            }
        } catch (Exception ignored) {
        } finally {
            close(client);
            if (a != null) close(a);
            if (mine >= 0) release(mine);
        }
    }

    private void filtered(Socket from, Socket to, RemoteFilter.Session f) {
        try {
            String why = f.pump(from.getInputStream());
            if (why != null) relayEvents.request("protocol", false, why);   // a broken stream: the session is cut
        } catch (Exception ignored) {
        } finally {
            close(from);
            close(to);
        }
    }
}
