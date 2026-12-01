package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class RemoteIdentity {
    private static final String ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    private RemoteIdentity() {}

    static String base32Encode(byte[] b) {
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

    public static String deviceId(String tailcatAddress) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(tailcatAddress.getBytes(StandardCharsets.UTF_8));
            String b = base32Encode(h).substring(0, 8);
            return b.substring(0, 4) + "-" + b.substring(4);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static String normalize(String input) {
        if (input == null) return null;
        String s = input.trim().replace(" ", "").replace("-", "").toUpperCase();
        return s.matches("[A-Z2-7]{8}") ? s : null;
    }
}
