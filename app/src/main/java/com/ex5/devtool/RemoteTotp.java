package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class RemoteTotp {
    private static final String ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private RemoteTotp() {}

    public static byte[] base32Decode(String s) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int buf = 0, bits = 0;
        for (char ch : s.toCharArray()) {
            if (ch == ' ' || ch == '-' || ch == '=') continue;
            int v = ALPHA.indexOf(Character.toUpperCase(ch));
            if (v < 0) throw new IllegalArgumentException("bad base32 char");
            buf = (buf << 5) | v;
            bits += 5;
            if (bits >= 8) {
                bits -= 8;
                out.write((buf >> bits) & 0xFF);
                buf &= (1 << bits) - 1;
            }
        }
        return out.toByteArray();
    }

    public static String base32Encode(byte[] b) {
        StringBuilder sb = new StringBuilder();
        int buf = 0, bits = 0;
        for (byte x : b) {
            buf = (buf << 8) | (x & 0xFF);
            bits += 8;
            while (bits >= 5) {
                bits -= 5;
                sb.append(ALPHA.charAt((buf >> bits) & 31));
            }
            buf &= (1 << bits) - 1;
        }
        if (bits > 0) sb.append(ALPHA.charAt((buf << (5 - bits)) & 31));
        return sb.toString();
    }

    public static String code(byte[] key, long step) {
        try {
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] h = mac.doFinal(ByteBuffer.allocate(8).putLong(step).array());
            int o = h[h.length - 1] & 0xF;
            int bin = ((h[o] & 0x7F) << 24) | ((h[o + 1] & 0xFF) << 16)
                    | ((h[o + 2] & 0xFF) << 8) | (h[o + 3] & 0xFF);
            return String.format("%06d", bin % 1_000_000);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static long matchStep(byte[] key, String code, long nowMs, long lastUsedStep) {
        if (code == null || code.length() != 6) return -1;
        for (int i = 0; i < 6; i++) if (code.charAt(i) < '0' || code.charAt(i) > '9') return -1;
        byte[] given = code.getBytes(java.nio.charset.StandardCharsets.US_ASCII);
        long base = nowMs / 30000L;
        for (long d = -1; d <= 1; d++) {
            long step = base + d;
            byte[] want = code(key, step).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            if (MessageDigest.isEqual(want, given) && step > lastUsedStep) return step;
        }
        return -1;
    }
}
