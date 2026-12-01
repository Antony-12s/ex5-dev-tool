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
