package com.ex5.devtool;

import java.util.HashMap;
import java.util.Map;

/** Plain-main tests for PinStore. */
public final class PinStoreTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static final class MapStore implements PinStore.Store {
        final Map<String, String> map = new HashMap<>();
        public String get(String key) { return map.get(key); }
        public void put(String key, String value) { map.put(key, value); }
    }

    public static void main(String[] args) {
        long[] now = {1_000_000L};
        MapStore store = new MapStore();
        PinStore pin = new PinStore(store, () -> now[0]);

        check("not set at first", !pin.isSet());
        check("verify fails when unset", !pin.verify("1234"));
        check("3 digits rejected", !pin.set("123"));
        check("9 digits rejected", !pin.set("123456789"));
        check("letters rejected", !pin.set("12a4"));
        check("null rejected", !pin.set(null));
        check("valid pin set", pin.set("2468") && pin.isSet());
        check("right pin verifies", pin.verify("2468"));
        check("wrong pin fails", !pin.verify("1111"));
        check("plain pin not stored", !store.map.values().contains("2468"));
        check("hash is 64 hex chars", store.map.get("pin_hash").length() == 64);

        // lockout: 5 wrong guesses in a row
        for (int i = 0; i < PinStore.MAX_FAILURES; i++) pin.verify("0000");
        check("locked after 5 failures", pin.lockedForMs() > 0);
        check("right pin refused while locked", !pin.verify("2468"));
        now[0] += PinStore.LOCKOUT_MS + 1;
        check("lock expires", pin.lockedForMs() == 0);
        check("right pin works after lock", pin.verify("2468"));

        // success resets the failure counter
        pin.verify("0000"); pin.verify("0000");
        pin.verify("2468");
        for (int i = 0; i < PinStore.MAX_FAILURES - 1; i++) pin.verify("0000");
        check("success reset the counter (4 more fails do not lock)", pin.lockedForMs() == 0);

        // changing the PIN uses a fresh salt and invalidates the old PIN
        String oldSalt = store.map.get("pin_salt");
        pin.set("1357");
        check("new salt on change", !oldSalt.equals(store.map.get("pin_salt")));
        check("old pin invalid", !pin.verify("2468"));
        check("new pin valid", pin.verify("1357"));

        {
            java.util.Map<String, String> m2 = new java.util.HashMap<>();
            PinStore ps = new PinStore(new PinStore.Store() {
                public String get(String k) { return m2.get(k); }
                public void put(String k, String v) { m2.put(k, v); }
            }, () -> 0L);
            check("gate: fresh install asks to create a PIN", ps.gate() == PinStore.Gate.CREATE_PIN && ps.isRequired());
            ps.set("2468");
            check("gate: PIN set asks for it", ps.gate() == PinStore.Gate.ENTER_PIN);
            ps.setRequired(false);
            check("gate: no-PIN mode only warns", ps.gate() == PinStore.Gate.WARN_ONLY && !ps.isRequired());
            ps.setRequired(true);
            check("gate: back on keeps the old PIN", ps.gate() == PinStore.Gate.ENTER_PIN && ps.verify("2468"));
        }
        check("verifier command off", WirelessAdb.verifierCommand(false).equals("settings put global verifier_verify_adb_installs 0 && settings put global package_verifier_enable 0"));
        check("verifier state", WirelessAdb.isVerifierOn(null) && WirelessAdb.isVerifierOn("1") && WirelessAdb.isVerifierOn("null") && !WirelessAdb.isVerifierOn("0\n"));


        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
