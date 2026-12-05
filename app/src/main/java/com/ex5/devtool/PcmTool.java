package com.ex5.devtool;

import android.os.Binder;
import android.os.IBinder;
import android.os.Parcel;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Root helper for "Keep car awake": reads and writes the Parking Comfort timer (VHAL 0x2140705c). Not an app
 * component: the app starts it as root through GMW with app_process (see {@link KeepAwake#command}). A normal app
 * cannot write this vendor property; root can, by talking to car_service's "property" binder directly (Car.createCar
 * needs bindService, which app_process cannot do). Everything is reflection, so it compiles against android.jar.
 *
 * Usage:  get                                  prints the current value
 *         set <expected|-1> <target> [P]       writes target only if current == expected (-1 = any) and, with P,
 *                                              only in gear P; never 17, only 0,2,4,6,8,10,12
 *         restore <expected> <original>        puts the saved original back (may be the car's own 17) only if the
 *                                              current value is still the one the app wrote; never needs P
 * Prints exactly one machine-readable line: KeepAwake.resultLine (RESULT ok|aborted|failed before= after= gear= battery=).
 */
public final class PcmTool {
    private static Object property;
    private static Method getProperty;

    private PcmTool() {}

    /** Car service only needs a live binder to track the client of a write. */
    private static final class Listener extends Binder {
        @Override protected boolean onTransact(int code, Parcel data, Parcel reply, int flags) { return true; }
    }

    public static void main(String[] args) {
        try {
            run(args);
        } catch (Throwable t) {
            Throwable cause = t instanceof InvocationTargetException && t.getCause() != null ? t.getCause() : t;
            System.out.println(KeepAwake.resultLine("failed", cause.getClass().getSimpleName(), -1, -1, -1, null));
        }
        System.out.flush();
    }

    private static void run(String[] args) throws Exception {
        String verb = args.length > 0 ? args[0] : "";
        int expected = 0, target = 0;
        boolean needP = false;
        String refused;
        switch (verb) {
            case "get":
                refused = null;
                break;
            case "set":
                if (args.length < 3) { refused = "usage"; break; }
                expected = Integer.parseInt(args[1]);
                target = Integer.parseInt(args[2]);
                needP = args.length > 3 && "P".equals(args[3]);
                refused = KeepAwake.checkSet(expected, target);
                break;
            case "restore":
                if (args.length < 3) { refused = "usage"; break; }
                expected = Integer.parseInt(args[1]);
                target = Integer.parseInt(args[2]);
                refused = KeepAwake.checkRestore(expected, target);
                break;
            default:
                refused = "usage";
        }
        if (refused != null) {   // checked before touching the car
            System.out.println(KeepAwake.resultLine("aborted", refused, -1, -1, -1, null));
            return;
        }
        connect();
        int gear = readIntOr(KeepAwake.GEAR_SELECTION, -1);
        Float battery = readFloatOrNull(KeepAwake.BATTERY_PCT);
        int before = readInt(KeepAwake.PCM_TIMER);
        if ("get".equals(verb)) {
            System.out.println(KeepAwake.resultLine("ok", "", before, before, gear, battery));
            return;
        }
        if (needP && gear != KeepAwake.GEAR_PARK) {
            System.out.println(KeepAwake.resultLine("aborted", "not in P", before, before, gear, battery));
            return;
        }
        if (expected != -1 && before != expected) {
            System.out.println(KeepAwake.resultLine("aborted", "value is " + before + " not " + expected, before, before, gear, battery));
            return;
        }
        write(target);
        Thread.sleep(1500);   // the vehicle HAL needs a moment before the read-back shows the new value
        int after = readInt(KeepAwake.PCM_TIMER);
        System.out.println(KeepAwake.resultLine(after == target ? "ok" : "failed",
                after == target ? "" : "value is " + after + " after write", before, after, gear, battery));
    }

    private static void connect() throws Exception {
        Class<?> serviceManager = Class.forName("android.os.ServiceManager");
        IBinder car = (IBinder) serviceManager.getMethod("getService", String.class).invoke(null, "car_service");
        if (car == null) throw new IllegalStateException("no car_service");
        Object iCar = Class.forName("android.car.ICar$Stub").getMethod("asInterface", IBinder.class).invoke(null, car);
        IBinder prop = (IBinder) iCar.getClass().getMethod("getCarService", String.class).invoke(iCar, "property");
        if (prop == null) throw new IllegalStateException("no property service");
        property = Class.forName("android.car.hardware.property.ICarProperty$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, prop);
        getProperty = property.getClass().getMethod("getProperty", int.class, int.class);
    }

    private static Object read(int prop) throws Exception {
        Object value = getProperty.invoke(property, prop, 0);
        return value == null ? null : value.getClass().getMethod("getValue").invoke(value);
    }

    private static int readInt(int prop) throws Exception {
        Object raw = read(prop);
        if (!(raw instanceof Integer)) throw new IllegalStateException("no value for " + Integer.toHexString(prop));
        return (Integer) raw;
    }

    private static int readIntOr(int prop, int fallback) {
        try { return readInt(prop); } catch (Exception e) { return fallback; }
    }

    private static Float readFloatOrNull(int prop) {
        try {
            Object raw = read(prop);
            return raw instanceof Float ? (Float) raw : null;
        } catch (Exception e) {
            return null;   // unknown battery never blocks
        }
    }

    // The one car write in the app (ReadOnlyPolicyTest allow-lists exactly this file and this call).
    private static void write(int value) throws Exception {
        Class<?> valueClass = Class.forName("android.car.hardware.CarPropertyValue");
        Object v = valueClass.getConstructor(int.class, int.class, Object.class).newInstance(KeepAwake.PCM_TIMER, 0, value);
        Class<?> listenerIface = Class.forName("android.car.hardware.property.ICarPropertyEventListener");
        Object listener = Class.forName("android.car.hardware.property.ICarPropertyEventListener$Stub")
                .getMethod("asInterface", IBinder.class).invoke(null, new Listener());
        property.getClass().getMethod("setProperty", valueClass, listenerIface).invoke(property, v, listener);
    }
}
