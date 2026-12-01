package com.ex5.devtool;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.security.SecureRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Runs the tailcat serve process and the TOTP gate. Never logs the address. */
public final class RemoteHost {
    public static final int PORT = 47001;
    private final String bin;
    private final File home;
    private Process proc;
    private ServerSocket server;
    private volatile String address;

    public RemoteHost(String bin, File home) { this.bin = bin; this.home = home; }

    public static String newSecret() {
        byte[] k = new byte[20];
        new SecureRandom().nextBytes(k);
        return RemoteTotp.base32Encode(k);
    }

    public static String otpauth(String secret) {
        return "otpauth://totp/EX5%20Dev%20Tool?secret=" + secret
                + "&issuer=EX5%20Dev%20Tool&algorithm=SHA1&digits=6&period=30";
    }

    public static boolean adbUp() {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", 5566), 500);
            return true;
        } catch (Exception e) { return false; }
    }

    public String address() { return address; }

    private ProcessBuilder pb(String... args) {
        String[] cmd = new String[args.length + 1];
        cmd[0] = bin;
        System.arraycopy(args, 0, cmd, 1, args.length);
        ProcessBuilder b = new ProcessBuilder(cmd).redirectErrorStream(true);
        b.environment().put("HOME", home.getPath());
        b.environment().put("XDG_CONFIG_HOME", new File(home, "config").getPath());
        return b;
    }

    private String run(String... args) throws Exception {
        Process p = pb(args).start();
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
        }
        p.waitFor();
        return sb.toString();
    }

    /** Blocking: call off the UI thread. Throws if the gate or tailcat cannot start. */
    public synchronized void start(String secretBase32) throws Exception {
        if (proc != null) return;
        new File(home, "config").mkdirs();
        if (!run("genkey", "--list").contains("ex5")) run("genkey", "--key=ex5");
        server = new ServerSocket(PORT, 50, InetAddress.getByName("127.0.0.1"));
        final ServerSocket srv = server;
        final RemoteGate gate = new RemoteGate(RemoteTotp.base32Decode(secretBase32), System::currentTimeMillis, () -> {
            Socket s = new Socket();
            s.connect(new InetSocketAddress("127.0.0.1", 5566), 2000);
            return s;
        });
        new Thread(() -> gate.serve(srv), "remote-serve").start();
        try {
            proc = pb("serve", "--key=ex5", String.valueOf(PORT)).start();
        } catch (Exception e) { stop(); throw e; }
        final Process p = proc;
        final Pattern pat = Pattern.compile("tc[A-Za-z0-9_-]+");
        new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String l;
                while ((l = r.readLine()) != null) {
                    if (address == null && l.contains("listening")) {
                        Matcher m = pat.matcher(l);
                        if (m.find()) address = m.group();
                    }
                }
            } catch (Exception ignored) { }
        }, "remote-tailcat").start();
        long end = System.currentTimeMillis() + 15000;
        while (address == null && System.currentTimeMillis() < end && p.isAlive()) Thread.sleep(100);
        if (address == null) { stop(); throw new Exception("tailcat did not report an address"); }
    }

    public synchronized void stop() {
        if (proc != null) { proc.destroy(); proc = null; }
        if (server != null) { try { server.close(); } catch (Exception ignored) { } server = null; }
        address = null;
    }
}
