package com.ex5.devtool;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;

/** Plain-main tests for GmwClient with a fake GMW server on an ephemeral port. */
public final class GmwClientTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    /** Fake GMW: reads one request, replies with the given bytes, records the request text. */
    private static final class Fake implements Runnable {
        final ServerSocket server;
        final byte[] reply;
        volatile String received = "";
        Fake(byte[] reply) throws IOException { this.server = new ServerSocket(0); this.reply = reply; }
        int port() { return server.getLocalPort(); }
        public void run() {
            try (Socket s = server.accept()) {
                byte[] buf = new byte[2048];
                int n = s.getInputStream().read(buf);
                received = new String(buf, 0, Math.max(n, 0), "UTF-8");
                DataOutputStream out = new DataOutputStream(s.getOutputStream());
                out.write(reply);
                out.flush();
            } catch (IOException ignored) {
            }
        }
    }

    public static void main(String[] args) throws Exception {
        Fake ok = new Fake("ACK1".getBytes("US-ASCII"));
        new Thread(ok).start();
        check("ACK1 accepted", GmwClient.send("127.0.0.1", ok.port(), "id", 2000));
        check("command text sent verbatim", ok.received.equals("id"));
        ok.server.close();

        Fake bad = new Fake("NOPE".getBytes("US-ASCII"));
        new Thread(bad).start();
        check("wrong ack rejected", !GmwClient.send("127.0.0.1", bad.port(), "id", 2000));
        bad.server.close();

        Fake shortReply = new Fake("AC".getBytes("US-ASCII"));
        new Thread(shortReply).start();
        boolean threw = false;
        try { GmwClient.send("127.0.0.1", shortReply.port(), "id", 2000); } catch (IOException e) { threw = true; }
        check("short ack throws", threw);
        shortReply.server.close();

        // sendRead retries only a missing ACK: first connection accepts and stays silent, second answers
        java.net.ServerSocket flaky = new java.net.ServerSocket(0);
        Thread flakyThread = new Thread(() -> {
            try {
                java.net.Socket silent = flaky.accept();
                java.net.Socket answered = flaky.accept();
                answered.getInputStream().read(new byte[64]);
                answered.getOutputStream().write("ACK1".getBytes("US-ASCII")); answered.getOutputStream().flush();
                silent.close(); answered.close();
            } catch (IOException ignored) { }
        });
        flakyThread.start();
        check("sendRead retries after a missing ACK", GmwClient.sendRead("127.0.0.1", flaky.getLocalPort(), "id", 500, 3));
        flaky.close();
        java.net.ServerSocket mute = new java.net.ServerSocket(0);
        threw = false;
        try { GmwClient.sendRead("127.0.0.1", mute.getLocalPort(), "id", 300, 2); } catch (java.net.SocketTimeoutException e) { threw = true; }
        check("sendRead gives up after its tries", threw);
        mute.close();

        // sendChecked: a silent GMW whose command left its trace counts as sent, with no second send
        java.net.ServerSocket ranSilently = new java.net.ServerSocket(0);
        final int[] accepted = {0};
        Thread ranThread = new Thread(() -> {
            try { while (true) { java.net.Socket s = ranSilently.accept(); accepted[0]++; } } catch (IOException ignored) { }
        });
        ranThread.start();
        check("sendChecked: trace present after a lost ACK = sent", GmwClient.sendChecked("127.0.0.1", ranSilently.getLocalPort(), "id", 300, () -> true, 50, 3));
        Thread.sleep(100);
        check("sendChecked never resends a command that started", accepted[0] == 1);
        ranSilently.close();
        // no trace: sent again, and the second send answers
        java.net.ServerSocket lost = new java.net.ServerSocket(0);
        Thread lostThread = new Thread(() -> {
            try {
                java.net.Socket silent = lost.accept();
                java.net.Socket answered = lost.accept();
                answered.getInputStream().read(new byte[64]);
                answered.getOutputStream().write("ACK1".getBytes("US-ASCII")); answered.getOutputStream().flush();
                silent.close(); answered.close();
            } catch (IOException ignored) { }
        });
        lostThread.start();
        check("sendChecked: no trace = sent again", GmwClient.sendChecked("127.0.0.1", lost.getLocalPort(), "id", 300, () -> false, 50, 3));
        lost.close();

        threw = false;
        try { GmwClient.send("127.0.0.1", 1, new String(new char[1001]).replace('\0', 'x'), 500); }
        catch (IOException e) { threw = e.getMessage().contains("1..1000"); }
        check("1001-byte command refused before connecting", threw);

        threw = false;
        try { GmwClient.send("127.0.0.1", 1, "", 500); } catch (IOException e) { threw = true; }
        check("empty command refused", threw);

        ServerSocket listener = new ServerSocket(0);
        check("isListening true", GmwClient.isListening("127.0.0.1", listener.getLocalPort(), 500));
        int port = listener.getLocalPort();
        listener.close();
        check("isListening false after close", !GmwClient.isListening("127.0.0.1", port, 500));

        check("addressOf", NetInfo.addressOf("wlan0 192.0.2.112").equals("192.0.2.112"));
        check("addressOf bare", NetInfo.addressOf("10.0.0.1").equals("10.0.0.1"));

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
