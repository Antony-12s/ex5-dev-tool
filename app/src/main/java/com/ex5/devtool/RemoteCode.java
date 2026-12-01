package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/** One-time 6-digit remote code shown on the car screen. Valid 45 s, single use. */
public final class RemoteCode {
    public static final long TTL_MS = 45_000L;
    private final SecureRandom rnd = new SecureRandom();
    private String code;
    private long created;
    private boolean used;
    private boolean fresh = false;

    /** Arc sweep in degrees for the remaining code life, clamped 0..360. */
    public static float sweepDegrees(long remainingMs) {
        return Math.max(0f, Math.min(360f, 360f * remainingMs / TTL_MS));
    }

    private void renew(long now) {
        code = String.format("%06d", rnd.nextInt(1_000_000));
        created = now;
        used = false;
    }

    private boolean expired(long now) {
        return !fresh || used || now - created >= TTL_MS || now < created;
    }

    private void ensure(long now) {
        if (expired(now)) { renew(now); fresh = true; }
    }

    public synchronized String current(long nowMs) {
        ensure(nowMs);
        return code;
    }

    public synchronized long expiresInMs(long nowMs) {
        ensure(nowMs);
        return Math.max(0, TTL_MS - (nowMs - created));
    }

    public synchronized boolean consume(String input, long nowMs) {
        ensure(nowMs);
        if (input == null || !input.matches("[0-9]{6}")) return false;
        boolean ok = MessageDigest.isEqual(input.getBytes(StandardCharsets.US_ASCII), code.getBytes(StandardCharsets.US_ASCII));
        if (!ok) return false;
        used = true;
        renew(nowMs);
        return true;
    }
}
