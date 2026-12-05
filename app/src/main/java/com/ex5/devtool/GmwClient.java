package com.ex5.devtool;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/** Talks to the GMW root command daemon (raw command text in, 4-byte "ACK1" out). No Android APIs. */
public final class GmwClient {
    public static final String HOST = "127.0.0.1";
    public static final int PORT = 57577;
    public static final int MAX_COMMAND_BYTES = 1000;

    private GmwClient() {}

    /** True when GMW accepted the command. ACK only means "accepted", not "ran successfully". */
    public static boolean send(String host, int port, String command, int timeoutMs) throws IOException {
        byte[] request = command.getBytes(StandardCharsets.UTF_8);
        if (request.length == 0 || request.length > MAX_COMMAND_BYTES) {
            throw new IOException("command must be 1.." + MAX_COMMAND_BYTES + " bytes, got " + request.length);
        }
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), Math.min(timeoutMs, 2000));
            socket.setSoTimeout(timeoutMs);
            OutputStream out = socket.getOutputStream();
            out.write(request);
            out.flush();
            byte[] ack = new byte[4];
            new DataInputStream(socket.getInputStream()).readFully(ack);
            return "ACK1".equals(new String(ack, StandardCharsets.US_ASCII));
        }
    }

    public static boolean send(String command) throws IOException {
        return send(HOST, PORT, command, 8000);
    }

    /**
     * For commands that are safe to run twice (reports, stats, listings). The car's GMW sometimes runs a command but
     * never sends the ACK (about 1 in 6 sends, measured); an immediate retry then answers in under a second. A
     * command that changes things must use send() instead: a timeout there may mean it already ran.
     */
    public static boolean sendRead(String host, int port, String command, int timeoutMs, int tries) throws IOException {
        IOException last = null;
        for (int i = 0; i < tries; i++) {
            try {
                return send(host, port, command, timeoutMs);
            } catch (java.net.SocketTimeoutException e) {
                last = e;
            }
        }
        throw last;
    }

    public static boolean sendRead(String command) throws IOException {
        return sendRead(HOST, PORT, command, 4000, 3);
    }

    /**
     * For a command that changes things and leaves a trace as soon as it starts (e.g. creates its report file).
     * On a missing ACK it waits settleMs and asks ran(): if the trace is there the command ran, otherwise GMW never
     * ran it (seen on the car) and it is sent again. Never resends a command that already started.
     */
    public static boolean sendChecked(String host, int port, String command, int timeoutMs,
                                      java.util.function.BooleanSupplier ran, long settleMs, int tries) throws IOException {
        IOException last = null;
        for (int i = 0; i < tries; i++) {
            try {
                return send(host, port, command, timeoutMs);
            } catch (java.net.SocketTimeoutException e) {
                last = e;
                try { Thread.sleep(settleMs); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); throw e; }
                if (ran.getAsBoolean()) return true;
            }
        }
        throw last;
    }

    public static boolean sendChecked(String command, java.util.function.BooleanSupplier ran) throws IOException {
        return sendChecked(HOST, PORT, command, 6000, ran, 1500, 3);
    }

    /** One plain TCP connect, no protocol: is something listening? */
    public static boolean isListening(String host, int port, int timeoutMs) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), timeoutMs);
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
