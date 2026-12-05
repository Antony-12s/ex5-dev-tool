package com.ex5.devtool;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/**
 * Read-only APVP subscription (gRPC h2c on 127.0.0.1:40005, listenerSignalStream) over plain java.net.
 * Subscribing every signal makes a request above 64 KB, so the sender honours HTTP/2 flow control: it only sends
 * as much DATA as the connection and stream windows allow and waits for WINDOW_UPDATE frames for the rest.
 * Never calls writeSignal. Reconnects every 3 s while started.
 */
public final class ApvpStream {
    public interface Listener {
        void onReadings(List<ApvpCodec.Reading> readings);
        void onConnected(boolean connected);
    }

    public static final String HOST = "127.0.0.1";
    public static final int PORT = 40005;
    private static final long RETRY_MS = 3000;
    private static final int MAX_MESSAGE = 16 << 20;

    private final String host;
    private final int port;
    private final ApvpConfig config;
    private final Listener listener;
    private volatile boolean running;
    private volatile Socket socket;
    private Thread thread;

    // HTTP/2 send state, per session
    private long connWindow, streamWindow;
    private int initialWindow, maxFrame;
    private DataInputStream in;
    private OutputStream out;
    private final ByteArrayOutputStream pending = new ByteArrayOutputStream();
    private boolean gotData;

    /** Optional progress points for the loading screen: socket open, subscription sent. Called on the stream thread. */
    public interface Progress {
        void onOpen();
        void onSubscribed();
    }

    private volatile Progress progress;

    /** Set before {@link #start()}; null removes it. */
    public void setProgress(Progress p) { progress = p; }

    public ApvpStream(String host, int port, ApvpConfig config, Listener listener) {
        this.host = host; this.port = port; this.config = config; this.listener = listener;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::loop, "ApvpStream");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        closeQuietly();
        if (thread != null) thread.interrupt();
    }

    public boolean isRunning() { return running; }

    private void loop() {
        while (running) {
            try { session(); } catch (IOException | RuntimeException ignored) { /* retry */ } finally { closeQuietly(); }
            listener.onConnected(false);
            if (!running) return;
            try { Thread.sleep(RETRY_MS); } catch (InterruptedException e) { return; }
        }
    }

    /** One connection: send the subscription (flow controlled), then read updates until the stream ends. */
    void session() throws IOException {
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(host, port), 2000);
        s.setTcpNoDelay(true);
        Progress p = progress;
        if (p != null) p.onOpen();
        out = s.getOutputStream();
        in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        connWindow = 65535; streamWindow = 65535; initialWindow = 65535; maxFrame = 16384;
        pending.reset(); gotData = false;

        out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        // advertise a large receive window so the initial snapshot (~3000 values) is not throttled
        out.write(VhalStream.frame(4, 0, 0, ByteBuffer.allocate(6).putShort((short) 4).putInt(1 << 20).array()));
        out.write(VhalStream.frame(8, 0, 0, ByteBuffer.allocate(4).putInt((1 << 24)).array()));
        out.write(VhalStream.frame(1, 4, 1, headers()));
        out.flush();

        byte[] body = ApvpCodec.subscription(config.signals);
        byte[] message = ByteBuffer.allocate(5 + body.length).put((byte) 0).putInt(body.length).put(body).array();
        int sent = 0;
        while (sent < message.length) {
            long n = Math.min(Math.min(message.length - sent, maxFrame), Math.min(connWindow, streamWindow));
            if (n <= 0) { if (!readFrame()) return; continue; }
            out.write(VhalStream.frame(0, 0, 1, Arrays.copyOfRange(message, sent, sent + (int) n)));
            out.flush();
            sent += n; connWindow -= n; streamWindow -= n;
        }
        if (p != null) p.onSubscribed();
        while (running && readFrame()) { /* keep reading */ }
    }

    /** Handles one incoming frame. Returns false when the stream or connection ended. */
    private boolean readFrame() throws IOException {
        int length = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
        int type = in.readUnsignedByte();
        int flags = in.readUnsignedByte();
        int stream = in.readInt() & 0x7FFFFFFF;
        if (length > MAX_MESSAGE) throw new IOException("frame too large " + length);
        byte[] payload = new byte[length];
        in.readFully(payload);
        switch (type) {
            case 4: // SETTINGS
                if ((flags & 1) != 0) return true;
                for (int i = 0; i + 6 <= payload.length; i += 6) {
                    int id = ((payload[i] & 0xFF) << 8) | (payload[i + 1] & 0xFF);
                    int value = ByteBuffer.wrap(payload, i + 2, 4).getInt();
                    if (id == 4) { streamWindow += (long) value - initialWindow; initialWindow = value; }
                    if (id == 5) maxFrame = Math.max(16384, Math.min(value, 1 << 20));
                }
                out.write(VhalStream.frame(4, 1, 0, new byte[0]));
                out.flush();
                return true;
            case 8: // WINDOW_UPDATE
                if (payload.length == 4) {
                    long inc = ByteBuffer.wrap(payload).getInt() & 0x7FFFFFFFL;
                    if (stream == 0) connWindow += inc; else if (stream == 1) streamWindow += inc;
                }
                return true;
            case 6: // PING
                if ((flags & 1) == 0) { out.write(VhalStream.frame(6, 1, 0, payload)); out.flush(); }
                return true;
            case 3: case 7: // RST_STREAM / GOAWAY
                return false;
            case 0: // DATA
                if (stream != 1) return true;
                boolean padded = (flags & 8) != 0;
                int pad = padded ? (payload[0] & 0xFF) + 1 : 0;
                pending.write(payload, padded ? 1 : 0, Math.max(0, payload.length - pad - (padded ? 1 : 0)));
                if (length > 0) {
                    byte[] inc = ByteBuffer.allocate(4).putInt(length).array();
                    out.write(VhalStream.frame(8, 0, 0, inc));
                    out.write(VhalStream.frame(8, 0, 1, inc));
                    out.flush();
                }
                drainMessages();
                return (flags & 1) == 0;
            case 1: // HEADERS: response headers, or trailers that end the stream
                return !(stream == 1 && (flags & 1) != 0);
            default:
                return true;
        }
    }

    private void drainMessages() throws IOException {
        byte[] all = pending.toByteArray();
        int at = 0;
        while (all.length - at >= 5) {
            int size = ByteBuffer.wrap(all, at + 1, 4).getInt();
            if (size < 0 || size > MAX_MESSAGE) throw new IOException("absurd gRPC message size " + size);
            if (all.length - at - 5 < size) break;
            List<ApvpCodec.Reading> readings = ApvpCodec.decode(Arrays.copyOfRange(all, at + 5, at + 5 + size), config);
            if (!gotData) { gotData = true; listener.onConnected(true); }
            if (!readings.isEmpty()) listener.onReadings(readings);
            at += 5 + size;
        }
        pending.reset();
        pending.write(all, at, all.length - at);
    }

    private byte[] headers() {
        ByteArrayOutputStream h = new ByteArrayOutputStream();
        String[] pairs = {":method", "POST", ":scheme", "http", ":path", "/transfer_proto.TransferServer/listenerSignalStream",
                ":authority", "localhost:" + PORT, "content-type", "application/grpc", "te", "trailers"};
        for (int i = 0; i < pairs.length; i += 2) {
            h.write(0);
            for (String part : new String[] {pairs[i], pairs[i + 1]}) {
                byte[] bytes = part.getBytes(StandardCharsets.US_ASCII);
                h.write(bytes.length);
                h.write(bytes, 0, bytes.length);
            }
        }
        return h.toByteArray();
    }

    private void closeQuietly() {
        Socket s = socket;
        if (s != null) try { s.close(); } catch (IOException ignored) { }
    }
}
