package com.ex5.devtool;

import java.net.ServerSocket;
import java.net.Socket;

public final class RemoteGateTest {
    private static int failures = 0;
    private static int passes = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++; else passes++;
    }

    static byte[] cnxn(String payload) {
        byte[] d = payload.getBytes();
        java.nio.ByteBuffer b = java.nio.ByteBuffer.allocate(24 + d.length).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x4E584E43).putInt(1).putInt(0).putInt(d.length).putInt(0).putInt(0x4E584E43 ^ 0xFFFFFFFF).put(d);
        return b.array();
    }

    static String line(Socket s) throws Exception {
        java.io.InputStream in = s.getInputStream();
        StringBuilder sb = new StringBuilder();
        int x;
        while ((x = in.read()) >= 0 && x != '\n') sb.append((char) x);
        return x < 0 && sb.length() == 0 ? "EOF" : sb.toString();
    }

    static Socket open(int port) throws Exception {
        Socket s = new Socket("127.0.0.1", port);
        s.setSoTimeout(5000);
        return s;
    }

    static String attempt(int port, String code) throws Exception {
        try (Socket s = open(port)) {
            s.getOutputStream().write((code + "\n").getBytes());
            return line(s);
        }
    }

    public static void main(String[] args) throws Exception {
        ServerSocket fake = new ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
        Thread ft = new Thread(() -> {
            while (true) {
                try {
                    Socket c = fake.accept();
                    new Thread(() -> {
                        try {
                            java.io.InputStream in = c.getInputStream();
                            byte[] b = new byte[1024];
                            int n;
                            while ((n = in.read(b)) >= 0) { c.getOutputStream().write(b, 0, n); c.getOutputStream().flush(); }
                        } catch (Exception e) {
                        } finally { try { c.close(); } catch (Exception e) { } }
                    }).start();
                } catch (Exception e) { return; }
            }
        });
        ft.setDaemon(true);
        ft.start();

        java.util.concurrent.atomic.AtomicLong clock = new java.util.concurrent.atomic.AtomicLong(1_000_000_000_000L);
        java.util.concurrent.atomic.AtomicBoolean adbDown = new java.util.concurrent.atomic.AtomicBoolean(false);
        RemoteCode rc = new RemoteCode();
        RemoteGate gate = new RemoteGate(rc, clock::get, () -> {
            if (adbDown.get()) throw new java.io.IOException("down");
            return new Socket("127.0.0.1", fake.getLocalPort());
        }, () -> new RemoteFilter.Permissions(true, false, false));
        ServerSocket srv = new ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
        Thread st = new Thread(() -> gate.serve(srv));
        st.setDaemon(true);
        st.start();
        int port = srv.getLocalPort();
        java.util.function.Supplier<String> code = () -> rc.current(clock.get());

        // wrong code
        String cur = code.get();
        check("wrong code -> NO", attempt(port, cur.equals("000000") ? "111111" : "000000").equals("NO"));
        // correct code + echo of an ADB message
        Socket a = open(port);
        String used = code.get();
        a.getOutputStream().write((used + "\n").getBytes());
        check("correct code -> OK", line(a).equals("OK"));
        byte[] m = cnxn("host::");
        a.getOutputStream().write(m);
        byte[] back = new byte[m.length];
        new java.io.DataInputStream(a.getInputStream()).readFully(back);
        check("echo through proxy", java.util.Arrays.equals(m, back));
        // concurrent session
        Socket b2 = open(port);
        b2.getOutputStream().write((code.get() + "\n").getBytes());
        check("new valid code takes over -> OK", line(b2).equals("OK"));
        Thread.sleep(300);
        check("old session cut by takeover", a.getInputStream().read() == -1);
        b2.close();
        a.close();
        Thread.sleep(300);
        // replay
        check("replay -> NO", attempt(port, used).equals("NO") || !code.get().equals(used));
        // adb off
        adbDown.set(true);
        check("adb down -> OFF", attempt(port, code.get()).equals("OFF"));
        adbDown.set(false);
        // lockout: 5 wrong codes
        String bad = code.get().equals("000000") ? "111111" : "000000";
        boolean allNo = true;
        for (int i = 0; i < 5; i++) allNo &= attempt(port, bad).equals("NO");
        check("5 wrong codes -> NO each", allNo);
        check("correct code while locked -> LOCKED", attempt(port, code.get()).equals("LOCKED"));
        clock.addAndGet(11 * 60 * 1000L);
        Socket b = open(port);
        b.getOutputStream().write((code.get() + "\n").getBytes());
        check("after lockout correct code -> OK", line(b).equals("OK"));
        b.close();
        srv.close();
        fake.close();

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("RemoteGateTest OK");
        System.exit(0);
    }
}
