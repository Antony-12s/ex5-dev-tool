package com.ex5.devtool;

import java.io.File;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Plain-main tests for AdaptSource. The ecarx classes are FAKES from test/fake, compiled to a separate folder (arg 0,
 * default out/fake) and loaded through a URLClassLoader; they are never on the app's classpath or in the APK.
 */
public final class AdaptSourceTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static AdaptSource.Reading find(List<AdaptSource.Reading> list, String name) {
        AdaptSource.Reading last = null;
        for (AdaptSource.Reading x : list) if (x.name.equals(name)) last = x;
        return last;
    }

    private static int count(List<String> calls, String prefix) {
        int n = 0;
        for (String c : calls) if (c.startsWith(prefix)) n++;
        return n;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        String fakeDir = args.length > 0 ? args[0] : "out/fake";
        List<AdaptSource.Reading> events = new ArrayList<>();
        List<Boolean> conn = new ArrayList<>();
        AdaptSource.Listener listener = new AdaptSource.Listener() {
            @Override public void onReading(AdaptSource.Reading r) { synchronized (events) { events.add(r); } }
            @Override public void onConnection(boolean connected) { conn.add(connected); }
        };

        check("platform gate: e245 token", AdaptSource.platformOk("antora1000_e245_plus") && AdaptSource.platformOk("E245")
                && !AdaptSource.platformOk("sdk_car_x86_64") && !AdaptSource.platformOk("xe2450") && !AdaptSource.platformOk(null));

        // no ecarx classes on this loader: the emulator / other devices case
        AdaptSource none = new AdaptSource(AdaptSourceTest.class.getClassLoader(), null, null);
        check("missing CarExt -> not available", !none.available());
        AdaptSource.Result nr = none.open("ICarInfo", listener);
        check("missing CarExt -> status text, empty list", nr.status.equals(AdaptSource.NOT_AVAILABLE) && nr.readings.isEmpty() && !nr.ok);
        check("missing CarExtModule -> fallback module list", none.listModules().contains("ICarInfo") && none.listModules().contains("ITripData")
                && none.listModules().size() == AdaptSource.FALLBACK_MODULES.size());
        check("missing module class -> no signals", none.listSignals("ICarInfo").isEmpty());

        ClassLoader fake = new URLClassLoader(new URL[] {new File(fakeDir).toURI().toURL()}, AdaptSourceTest.class.getClassLoader());
        Class<?> fm = Class.forName("ecarx.carext.vehicle.FakeManager", true, fake);
        List<String> calls = (List<String>) fm.getField("CALLS").get(null);
        AdaptSource src = new AdaptSource(fake, new Object(), new Object());
        check("fake CarExt -> available", src.available());
        List<String> mods = src.listModules();
        check("listModules reads CarExtModule constants without AAOS", mods.contains("ICarInfo") && mods.contains("IDenied")
                && mods.contains("IBroken") && !mods.contains("AAOS") && mods.size() == 3);

        List<AdaptSource.Signal> sigs = src.listSignals("ICarInfo");
        boolean hasXdsn = false, hasMotion = false, hasEnum = false;
        for (AdaptSource.Signal s : sigs) {
            if (s.name.equals("DEVICE_XDSN") && s.id == 66560) hasXdsn = true;
            if (s.name.equals("VEHICLE_MOTION_STATUS") && s.id == 102144) hasMotion = true;
            if (s.name.equals("BEV")) hasEnum = true;
        }
        check("listSignals finds int constants with ids", hasXdsn && hasMotion && sigs.size() == 8);
        check("listSignals skips nested enum values", !hasEnum);
        check("sensitive names", AdaptSource.isSensitive("DEVICE_XDSN") && AdaptSource.isSensitive("device_ihuid")
                && AdaptSource.isSensitive("VEHICLE_VIN") && AdaptSource.isSensitive("GNSS_POSN") && !AdaptSource.isSensitive("VEHICLE_TYPES")
                && !AdaptSource.isSensitive("VEHICLE_MOTION_STATUS"));

        List<AdaptSource.Reading> r0 = src.open("ICarInfo", listener).readings;
        AdaptSource.Result r = src.open("ICarInfo", listener);
        check("open: manager created, status connected", r.ok && r.status.equals("ADAPT ICarInfo connected") && !r.permissionDenied);
        check("open: create with wait 0, falls back to AAOS", calls.contains("create:ICarInfo:0") && calls.contains("create:AAOS:0"));
        check("one shared manager: reopening the module does not create again", count(calls, "create:") == 2 && r0.size() == 8);
        check("open: one row per signal", r.readings.size() == 8);
        check("sensitive signal shown as [hidden]", "[hidden]".equals(find(r.readings, "DEVICE_XDSN").display));
        check("sensitive signal is never read", !calls.contains("getFuncValue:66560:0"));
        check("initial read: number shown", "7".equals(find(r.readings, "VEHICLE_MOTION_STATUS").display) && calls.contains("getFuncValue:102144:0"));
        check("status 1 -> [unavailable]", "[unavailable]".equals(find(r.readings, "SIG_UNAVAILABLE").display) && find(r.readings, "SIG_UNAVAILABLE").status == 1);
        check("status 2 -> [error]", "[error]".equals(find(r.readings, "SIG_ERROR").display) && find(r.readings, "SIG_ERROR").status == 2);
        String thrown = find(r.readings, "SIG_THROWS").display;
        check("Throwable -> class + message, max 80 chars", thrown.startsWith("IllegalArgumentException: bad property 3") && thrown.length() <= 80);
        check("string value never shown", "[string]".equals(find(r.readings, "SIG_TEXT").display));
        check("boolean value shown", "true".equals(find(r.readings, "SIG_FLAG").display));
        check("null value handled", "[no value]".equals(find(r.readings, "SIG_NULL").display));

        String reg = null;
        for (String c : calls) if (c.startsWith("registerCallback:")) reg = c;
        check("registerCallback with on-change rate 0 and ids", reg != null && reg.contains(":0.0:") && reg.contains("102144") && !reg.contains("66560"));
        check("callback proxy answers equals/hashCode/toString", reg != null && reg.endsWith(":true:true"));

        // change events, no polling
        Object cb = fm.getField("CALLBACK").get(null);
        Class<?> cbType = Class.forName("ecarx.carext.vehicle.ICarManager$CarEventCallback", true, fake);
        Class<?> valueType = Class.forName("ecarx.carext.vehicle.ICarValue", true, fake);
        Class<?> v = Class.forName("ecarx.carext.vehicle.FakeManager$V", true, fake);
        java.lang.reflect.Constructor<?> mk = v.getConstructor(int.class, int.class, Object.class);
        int readsBefore = count(calls, "getFuncValue:");
        cbType.getMethod("onChangeEvent", valueType).invoke(cb, mk.newInstance(102144, 0, 9));
        check("event value delivered", events.size() == 1 && "9".equals(events.get(0).display) && events.get(0).name.equals("VEHICLE_MOTION_STATUS"));
        cbType.getMethod("onChangeEvent", List.class).invoke(cb, Arrays.asList(mk.newInstance(102144, 1, 5), mk.newInstance(5, 2, null)));
        check("event status 1/2 -> live-only [unavailable]/[error]", events.size() == 3 && "[unavailable]".equals(events.get(1).display)
                && "[error]".equals(events.get(2).display));
        cbType.getMethod("onChangeEvent", valueType).invoke(cb, mk.newInstance(66560, 0, 123));
        check("event for a sensitive id is dropped", events.size() == 3);
        cbType.getMethod("onErrorEvent", int.class, int.class, int.class, String.class).invoke(cb, 4, 0, 0, "error");
        check("error event -> [error]", events.size() == 4 && events.get(3).id == 4 && events.get(3).status == 2);
        check("events do not trigger reads (no polling)", count(calls, "getFuncValue:") == readsBefore);

        // lifecycle: disconnect then reconnect re-reads once
        Class<?> lifeType = Class.forName("ecarx.carext.vehicle.CarExt$CarExtServiceLifecycleListener", true, fake);
        Object life = Class.forName("ecarx.carext.vehicle.CarExt", true, fake).getField("LAST_LISTENER").get(null);
        Method changed = lifeType.getMethod("onLifecycleChanged", Class.forName("ecarx.carext.vehicle.ICarManager", true, fake), boolean.class);
        changed.invoke(life, null, false);
        changed.invoke(life, null, true);
        for (int i = 0; i < 100 && count(calls, "getFuncValue:102144") < 3; i++) Thread.sleep(20);
        Thread.sleep(100);
        check("lifecycle reported to listener", conn.equals(Arrays.asList(false, true)));
        check("reconnect: one initial read again", count(calls, "getFuncValue:102144") == 3);

        AdaptSource.Result d = src.open("IDenied", listener);
        check("switching module releases the old manager", calls.contains("unregisterCallback:true") && calls.contains("disconnect"));
        check("all reads SecurityException -> permission denied", d.permissionDenied && d.ok);
        check("denied rows show the exception", find(d.readings, "DENIED_A").display.startsWith("SecurityException") && "[hidden]".equals(find(d.readings, "VEHICLE_VIN").display));
        check("VIN never read", !calls.contains("getFuncValue:13:0"));

        AdaptSource.Result b = src.open("IBroken", listener);
        src.open("IBroken", listener);
        check("create failure -> status text with class + message", !b.ok && b.status.equals("ADAPT IBroken: IllegalStateException: boom")
                && b.readings.size() == 1 && b.readings.get(0).display.equals("[error]"));
        check("failed create is not retried", count(calls, "create:IBroken") == 1);

        src.open("ICarInfo", listener);
        int disconnects = count(calls, "disconnect");
        src.close();
        int creates = count(calls, "create:");
        src.open("ICarInfo", listener);
        check("close releases: unregister + disconnect, next open creates again", count(calls, "disconnect") == disconnects + 1
                && count(calls, "create:") == creates + 2);
        src.close();

        boolean wrote = false;
        for (String c : calls) if (c.startsWith("set")) wrote = true;
        check("no set* method ever invoked on the manager", !wrote && !calls.isEmpty());

        if (failures > 0) { System.out.println(failures + " failed"); System.exit(1); }
        System.out.println("all passed");
    }
}
