package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Callable;
import java.util.function.LongSupplier;

/** Car-side gate: OTP line in, then raw proxy to adb. One connection = one attempt. */
public final class RemoteGate {
    static final int MAX_FAILS = 5;
    static final long LOCKOUT_MS = 10 * 60 * 1000L;

    private final byte[] key;
    private final LongSupplier clock;
    private final Callable<Socket> adb;
    private int fails = 0;
    private long lockedUntil = 0;
    private long lastStep = -1;
    private boolean active = false;

    public RemoteGate(byte[] key, LongSupplier clockMs, Callable<Socket> adbConnector) {
        this.key = key;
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
            while (b.size() < 16) {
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

    /** Result: "LOCKED", "NO", "BUSY" or "GO" (code ok, session slot taken). */
    private synchronized String check(String line) {
        long now = clock.getAsLong();
        if (now < lockedUntil) return "LOCKED";
        long step = line == null ? -1 : RemoteTotp.matchStep(key, line, now, lastStep);
        if (step < 0) {
            if (++fails >= MAX_FAILS) {
                lockedUntil = now + LOCKOUT_MS;
                fails = 0;
            }
            return "NO";
        }
        fails = 0;
        if (active) return "BUSY";
        lastStep = step;
        active = true;
        return "GO";
    }

    private synchronized void release() {
        active = false;
    }

    public void handle(Socket client) {
        boolean slot = false;
        Socket a = null;
        try {
            String line = readLine(client);
            String r = check(line);
            if (!r.equals("GO")) {
                reply(client, r);
                return;
            }
            slot = true;
            try {
                a = adb.call();
            } catch (Exception e) {
                a = null;
            }
            if (a == null) {
                reply(client, "OFF");
                return;
            }
            client.setSoTimeout(0);
            reply(client, "OK");
            final Socket fa = a;
            Thread t = new Thread(() -> pipe(client, fa), "remote-gate-up");
            t.setDaemon(true);
            t.start();
            pipe(fa, client);
        } catch (Exception ignored) {
        } finally {
            close(client);
            if (a != null) close(a);
            if (slot) release();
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
