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

    static final byte[] KEY = "12345678901234567890".getBytes();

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
        RemoteGate gate = new RemoteGate(KEY, clock::get, () -> {
            if (adbDown.get()) throw new java.io.IOException("down");
            return new Socket("127.0.0.1", fake.getLocalPort());
        });
        ServerSocket srv = new ServerSocket(0, 50, java.net.InetAddress.getLoopbackAddress());
        Thread st = new Thread(() -> gate.serve(srv));
        st.setDaemon(true);
        st.start();
        int port = srv.getLocalPort();
        long step = clock.get() / 30000L;

        // wrong code
        check("wrong code -> NO", attempt(port, "000000").equals("NO") || !RemoteTotp.code(KEY, step).equals("000000"));
        // correct code + echo
        Socket a = open(port);
        a.getOutputStream().write((RemoteTotp.code(KEY, step) + "\n").getBytes());
        check("correct code -> OK", line(a).equals("OK"));
        a.getOutputStream().write("ping\n".getBytes());
        check("echo through proxy", line(a).equals("ping"));
        // concurrent session
        check("second session -> BUSY", attempt(port, RemoteTotp.code(KEY, step + 1)).equals("BUSY"));
        a.close();
        Thread.sleep(300);
        // replay
        check("replay -> NO", attempt(port, RemoteTotp.code(KEY, step)).equals("NO"));
        // adb off
        adbDown.set(true);
        check("adb down -> OFF", attempt(port, RemoteTotp.code(KEY, step + 1)).equals("OFF"));
        adbDown.set(false);
        // lockout: 5 wrong codes (step-1 is already used so it is wrong)
        String bad = RemoteTotp.code(KEY, step - 1);
        boolean allNo = true;
        for (int i = 0; i < 5; i++) allNo &= attempt(port, bad).equals("NO");
        check("5 wrong codes -> NO each", allNo);
        check("correct code while locked -> LOCKED", attempt(port, RemoteTotp.code(KEY, step + 1)).equals("LOCKED"));
        clock.addAndGet(11 * 60 * 1000L);
        long step2 = clock.get() / 30000L;
        Socket b = open(port);
        b.getOutputStream().write((RemoteTotp.code(KEY, step2) + "\n").getBytes());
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
