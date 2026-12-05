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
import java.util.UUID;

/**
 * Read-only VHAL gRPC client over plain java.net (HTTP/2 prior-knowledge, no gRPC library).
 * Opens StartPropertyValuesStream, then asks the server to push every current value into it with
 * SendAllPropertyValuesToStream on the SAME session id (a new session is refused). Values then arrive on every
 * change, so nothing is polled. Never calls a setter. Reconnects every 3 s while started.
 */
public final class VhalStream {
    public interface Listener {
        void onValue(VhalCodec.Value value);
        void onConnected(boolean connected);
    }

    public static final String HOST = "127.0.0.1";
    public static final int PORT = 40004;
    private static final long RETRY_MS = 3000;
    private static final byte[] EMPTY_MESSAGE = {0, 0, 0, 0, 0}; // one empty gRPC message: request has no fields

    private final String host;
    private final int port;
    private final Listener listener;
    private volatile boolean running;
    private volatile Socket socket;
    private Thread thread;

    /** Optional progress points for the loading screen: socket open, subscription sent. Called on the stream thread. */
    public interface Progress {
        void onOpen();
        void onSubscribed();
    }

    private volatile Progress progress;

    /** Set before {@link #start()}; null removes it. */
    public void setProgress(Progress p) { progress = p; }

    public VhalStream(String host, int port, Listener listener) {
        this.host = host;
        this.port = port;
        this.listener = listener;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        thread = new Thread(this::loop, "VhalStream");
        thread.setDaemon(true);
        thread.start();
    }

    public synchronized void stop() {
        running = false;
        closeQuietly();
        if (thread != null) thread.interrupt();
    }

    private void loop() {
        while (running) {
            boolean connected = false;
            try {
                connected = session();
            } catch (IOException ignored) {
                // fall through to retry
            } finally {
                closeQuietly();
            }
            listener.onConnected(false);
            if (!running) return;
            try { Thread.sleep(RETRY_MS); } catch (InterruptedException e) { return; }
        }
    }

    /** Runs one connection until it ends. Returns whether any batch was received. */
    private boolean session() throws IOException {
        Socket s = new Socket();
        socket = s;
        s.connect(new InetSocketAddress(host, port), 2000);
        s.setTcpNoDelay(true);
        Progress p = progress;
        if (p != null) p.onOpen();
        String session = UUID.randomUUID().toString();
        String client = "ex5_devtool_" + Long.toHexString(System.nanoTime());
        OutputStream out = s.getOutputStream();
        out.write("PRI * HTTP/2.0\r\n\r\nSM\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
        out.write(frame(4, 0, 0, new byte[0]));
        out.write(frame(1, 4, 1, headers("StartPropertyValuesStream", session, client)));
        out.write(frame(0, 1, 1, EMPTY_MESSAGE));
        out.write(frame(1, 4, 3, headers("SendAllPropertyValuesToStream", session, client)));
        out.write(frame(0, 1, 3, EMPTY_MESSAGE));
        out.flush();
        if (p != null) p.onSubscribed();

        DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
        ByteArrayOutputStream pending = new ByteArrayOutputStream();
        boolean gotBatch = false;
        while (running) {
            int length = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
            int type = in.readUnsignedByte();
            int flags = in.readUnsignedByte();
            int stream = in.readInt() & 0x7FFFFFFF;
            byte[] payload = new byte[length];
            in.readFully(payload);
            if (type == 4 && (flags & 1) == 0) {
                out.write(frame(4, 1, 0, new byte[0]));   // settings ack
            } else if (type == 6 && (flags & 1) == 0) {
                out.write(frame(6, 1, 0, payload));        // ping ack
            } else if (type == 3 || type == 7) {
                return gotBatch;                           // RST_STREAM / GOAWAY
            } else if (stream == 1 && (flags & 1) != 0 && type != 0) {
                return gotBatch;                           // stream ended by trailers
            } else if (type == 0 && stream == 1) {
                boolean padded = (flags & 8) != 0;
                int pad = padded ? (payload[0] & 0xFF) + 1 : 0;
                pending.write(payload, padded ? 1 : 0, Math.max(0, payload.length - pad - (padded ? 1 : 0)));
                if (length > 0) {                          // keep the HTTP/2 receive windows open
                    byte[] increment = ByteBuffer.allocate(4).putInt(length).array();
                    out.write(frame(8, 0, 0, increment));
                    out.write(frame(8, 0, 1, increment));
                }
                out.flush();
                byte[] all = pending.toByteArray();
                int at = 0;
                while (all.length - at >= 5) {             // gRPC message: 1 flag byte + 4 length bytes
                    int size = ByteBuffer.wrap(all, at + 1, 4).getInt();
                    if (size < 0 || size > (16 << 20)) throw new IOException("absurd gRPC message size " + size);
                    if (all.length - at - 5 < size) break;
                    List<VhalCodec.Value> values = VhalCodec.decodeBatch(Arrays.copyOfRange(all, at + 5, at + 5 + size));
                    if (!gotBatch) { gotBatch = true; listener.onConnected(true); }
                    for (VhalCodec.Value v : values) listener.onValue(v);
                    at += 5 + size;
                }
                pending.reset();
                pending.write(all, at, all.length - at);
            }
        }
        return gotBatch;
    }

    private void closeQuietly() {
        Socket s = socket;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }

    static byte[] frame(int type, int flags, int stream, byte[] payload) {
        return ByteBuffer.allocate(9 + payload.length).put((byte) (payload.length >>> 16))
                .putShort((short) payload.length).put((byte) type).put((byte) flags).putInt(stream).put(payload).array();
    }

    /** HPACK literal headers without indexing; every name/value is short, so one-byte lengths suffice. */
    static byte[] headers(String method, String session, String client) {
        ByteArrayOutputStream h = new ByteArrayOutputStream();
        String[] pairs = {":method", "POST", ":scheme", "http", ":path", "/vhal_proto.VehicleServer/" + method,
                ":authority", "localhost:40004", "content-type", "application/grpc", "te", "trailers",
                "session_id", session, "client_id", client};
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
}
