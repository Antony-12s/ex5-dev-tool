package com.ex5.devtool;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;

/**
 * PIN rules for the ADB toggle, with no Android APIs. Holds state only in the {@link Store} it is given.
 * A PIN guards the UI switch only: anyone who already has root (GMW, adb root) can bypass it.
 */
public final class PinStore {
    public static final int MIN_DIGITS = 4;
    public static final int MAX_DIGITS = 8;
    public static final int MAX_FAILURES = 5;
    public static final long LOCKOUT_MS = 30_000;

    /** Minimal key/value persistence so tests can use a map and the app can use SharedPreferences. */
    public interface Store {
        String get(String key);
        void put(String key, String value);
    }

    public interface Clock { long now(); }

    private static final String SALT = "pin_salt";
    private static final String HASH = "pin_hash";
    private static final String FAILS = "pin_fails";
    private static final String LOCKED_UNTIL = "pin_locked_until";
    private static final String DISABLED = "pin_disabled";

    private final Store store;
    private final Clock clock;

    public PinStore(Store store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    public static boolean isValidFormat(String pin) {
        return pin != null && pin.matches("[0-9]{" + MIN_DIGITS + "," + MAX_DIGITS + "}");
    }

    public boolean isSet() {
        return store.get(HASH) != null;
    }

    /** False only after the owner chose "no PIN" (the UI must warn every time ADB is turned on that way). */
    public boolean isRequired() {
        return !"1".equals(store.get(DISABLED));
    }

    /** Turning the PIN off keeps the stored hash, so turning it back on needs no new PIN. */
    public void setRequired(boolean required) {
        store.put(DISABLED, required ? "0" : "1");
    }

    /** What turning ADB on needs right now. */
    public enum Gate { CREATE_PIN, ENTER_PIN, WARN_ONLY }

    public Gate gate() {
        if (!isRequired()) return Gate.WARN_ONLY;
        return isSet() ? Gate.ENTER_PIN : Gate.CREATE_PIN;
    }

    /** Sets or replaces the PIN. Returns false when the format is invalid. */
    public boolean set(String pin) {
        if (!isValidFormat(pin)) return false;
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        String saltHex = hex(salt);
        store.put(SALT, saltHex);
        store.put(HASH, hash(saltHex, pin));
        store.put(FAILS, "0");
        store.put(LOCKED_UNTIL, "0");
        return true;
    }

    /** Milliseconds left in a lockout, 0 when not locked. */
    public long lockedForMs() {
        long left = parse(store.get(LOCKED_UNTIL)) - clock.now();
        return Math.max(0, left);
    }

    /** True only for the right PIN while not locked out. Wrong guesses count toward a lockout. */
    public boolean verify(String pin) {
        if (!isSet() || lockedForMs() > 0) return false;
        boolean ok = pin != null && constantTimeEquals(hash(store.get(SALT), pin), store.get(HASH));
        if (ok) {
            store.put(FAILS, "0");
            return true;
        }
        long fails = parse(store.get(FAILS)) + 1;
        if (fails >= MAX_FAILURES) {
            store.put(FAILS, "0");
            store.put(LOCKED_UNTIL, String.valueOf(clock.now() + LOCKOUT_MS));
        } else {
            store.put(FAILS, String.valueOf(fails));
        }
        return false;
    }

    private static String hash(String saltHex, String pin) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return hex(digest.digest((saltHex + ":" + pin).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean constantTimeEquals(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    private static long parse(String value) {
        try { return value == null ? 0 : Long.parseLong(value); } catch (NumberFormatException e) { return 0; }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
