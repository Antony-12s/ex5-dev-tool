package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

public final class RemoteIdentity {
    private RemoteIdentity() {}

    public static String deviceId(String tailcatAddress) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(tailcatAddress.getBytes(StandardCharsets.UTF_8));
            String b = RemoteTotp.base32Encode(h).substring(0, 8);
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
