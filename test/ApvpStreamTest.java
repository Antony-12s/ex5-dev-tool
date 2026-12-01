package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Fake transfer server: grants only a 16 KB stream window, so the client must wait for WINDOW_UPDATE frames to send a
 * request larger than 64 KB. Then it answers with one update and checks the whole request arrived intact.
 */
public final class ApvpStreamTest {
    private static int failures = 0;
    private static void check(String name, boolean ok) { System.out.println((ok ? "PASS " : "FAIL ") + name); if (!ok) failures++; }

    public static void main(String[] args) throws Exception {
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < 3200; i++) {
            if (i > 0) json.append(',');
            json.append("{\"id\":{\"name\":\"SignalNumber").append(i).append("\",\"value\":").append(306100000 + i)
                .append("},\"module\":\"M\",\"readOnly\":true,\"valueType\":4194304}");
        }
        ApvpConfig cfg = ApvpConfig.parse(json.append(']').toString());
        byte[] expected = ApvpCodec.subscription(cfg.signals);
        check("request is above 64 KB", expected.length > 65535);

        ServerSocket server = new ServerSocket(0);
        final byte[][] received = new byte[1][];
        final int[] windowUpdatesSent = {0};
        Thread fake = new Thread(() -> {
            try (Socket c = server.accept()) {
                DataInputStream in = new DataInputStream(c.getInputStream());
                OutputStream out = c.getOutputStream();
                in.readFully(new byte[24]); // preface
                out.write(VhalStream.frame(4, 0, 0, ByteBuffer.allocate(6).putShort((short) 4).putInt(16384).array()));
                out.flush();
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                int sinceUpdate = 0;
                while (true) {
                    int len = (in.readUnsignedByte() << 16) | in.readUnsignedShort();
                    int type = in.readUnsignedByte(); in.readUnsignedByte(); int stream = in.readInt();
                    byte[] p = new byte[len]; in.readFully(p);
                    if (type != 0 || stream != 1) continue;
                    body.write(p);
                    sinceUpdate += len;
                    if (body.size() >= 5 && body.size() - 5 >= ByteBuffer.wrap(body.toByteArray(), 1, 4).getInt()) break;
                    if (sinceUpdate >= 16384) { // window used up: grant the next 16 KB on both levels
                        byte[] inc = ByteBuffer.allocate(4).putInt(sinceUpdate).array();
                        out.write(VhalStream.frame(8, 0, 0, inc)); out.write(VhalStream.frame(8, 0, 1, inc)); out.flush();
                        windowUpdatesSent[0]++; sinceUpdate = 0;
                    }
                }
                byte[] all = body.toByteArray();
                received[0] = java.util.Arrays.copyOfRange(all, 5, all.length);
                byte[] update = ApvpLogicTest.update(ApvpLogicTest.sig(306100007, "SignalNumber7", 3, new byte[] {(byte) 0x80, 0x0a}));
                byte[] msg = ByteBuffer.allocate(5 + update.length).put((byte) 0).putInt(update.length).put(update).array();
                out.write(VhalStream.frame(0, 0, 1, msg)); out.flush();
                Thread.sleep(500);
            } catch (Exception e) { e.printStackTrace(); }
        });
        fake.start();

        CountDownLatch got = new CountDownLatch(1);
        List<String> seen = new ArrayList<>();
        ApvpStream stream = new ApvpStream("127.0.0.1", server.getLocalPort(), cfg, new ApvpStream.Listener() {
            public void onReadings(List<ApvpCodec.Reading> readings) { for (ApvpCodec.Reading r : readings) seen.add(r.name + "=" + r.display); got.countDown(); }
            public void onConnected(boolean connected) { }
        });
        stream.start();
        boolean ok = got.await(10, TimeUnit.SECONDS);
        stream.stop();
        server.close();
        check("client waited for WINDOW_UPDATE and finished the request", windowUpdatesSent[0] >= 4);
        check("server got the exact request", received[0] != null && java.util.Arrays.equals(received[0], expected));
        check("update decoded", ok && seen.size() == 1 && seen.get(0).equals("SignalNumber7=640 (0x280)"));
        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
