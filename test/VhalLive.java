package com.ex5.devtool;

/**
 * Live, read-only check of VhalStream against a real VHAL (the car), from a PC JVM:
 *   adb -s <car> forward tcp:41004 tcp:40004
 *   java -cp out/test com.ex5.devtool.VhalLive 127.0.0.1 41004
 * Prints the properties the Live Status page uses, then exits. Not part of build.sh (needs the car).
 */
public final class VhalLive {
    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 41004;
        java.util.Map<Integer, String> wanted = new java.util.LinkedHashMap<>();
        wanted.put(VhalCodec.GEAR_SELECTION, "GEAR_SELECTION");
        wanted.put(VhalCodec.CURRENT_GEAR, "CURRENT_GEAR");
        wanted.put(VhalCodec.SPEED, "SPEED");
        wanted.put(VhalCodec.BATTERY_LEVEL, "BATTERY_LEVEL_Wh");
        wanted.put(VhalCodec.BATTERY_CAPACITY, "BATTERY_CAPACITY_Wh");
        wanted.put(VhalCodec.IGNITION, "IGNITION");
        wanted.put(VhalCodec.ODOMETER, "ODOMETER");
        wanted.put(VhalCodec.OUTSIDE_TEMP, "OUTSIDE_TEMP");
        java.util.Map<Integer, String> seen = new java.util.concurrent.ConcurrentHashMap<>();
        int[] total = {0};
        boolean[] connected = {false};
        VhalStream stream = new VhalStream(host, port, new VhalStream.Listener() {
            @Override public void onValue(VhalCodec.Value v) {
                total[0]++;
                if (wanted.containsKey(v.prop)) {
                    seen.put(v.prop, !v.available() ? "unavailable(status " + v.status + ")"
                            : v.isFloat ? String.valueOf(v.floatValue) : String.valueOf(v.intValue));
                }
            }
            @Override public void onConnected(boolean c) { connected[0] = c; System.out.println("connected=" + c); }
        });
        stream.start();
        Thread.sleep(6000);
        stream.stop();
        System.out.println("values received: " + total[0]);
        for (java.util.Map.Entry<Integer, String> e : wanted.entrySet()) {
            System.out.println(String.format("  %-22s 0x%08x = %s", e.getValue(), e.getKey(), seen.getOrDefault(e.getKey(), "(not seen)")));
        }
        System.exit(connected[0] || total[0] > 0 ? 0 : 1);
    }
}
