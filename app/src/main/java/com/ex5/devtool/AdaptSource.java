package com.ex5.devtool;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Read-only access to the ECarX adapt API (ecarx.adaptapi.jar on the car's boot classpath), by reflection only: the
 * jar is proprietary and never compiled in. Android-free: the caller passes the Context and Handler as plain objects.
 * No polling: one initial read per signal when a module opens, then change events (registerCallback, on-change rate).
 * There is no write path: the manager's write method is never looked up or invoked.
 */
public final class AdaptSource {
    public static final String PKG = "ecarx.carext.vehicle.";
    public static final String NOT_AVAILABLE = "ADAPT API not available on this device";
    public static final String PERMISSION_DENIED = "Permission denied: this app is not allowed to use the adapt API";
    static final List<String> FALLBACK_MODULES = Arrays.asList(
            "ICarInfo", "IBcm", "IHvac", "IDriveMode", "ICharging", "ISeat", "ISensor", "ITripData");
    private static final Pattern SENSITIVE = Pattern.compile(
            "XDSN|IHUID|VIN|SERIAL|IMEI|IMSI|ICCID|MAC|SSID|GNSS|POSN|GPS|LAT|LON|ALTITUDE|PHONE|BIND", Pattern.CASE_INSENSITIVE);
    private static final Pattern PLATFORM = Pattern.compile("(?<![a-z0-9])e245(?![a-z0-9])");

    public static final class Signal {
        public final String name;
        public final int id;
        Signal(String name, int id) { this.name = name; this.id = id; }
    }

    public static final class Reading {
        public final String name;
        public final int id;
        public final int status;     // 0 ok, 1 unavailable, 2 error / exception
        public final String display;
        Reading(String name, int id, int status, String display) {
            this.name = name; this.id = id; this.status = status; this.display = display;
        }
    }

    public static final class Result {
        public final List<Reading> readings = new ArrayList<>();
        public String status = "";       // status line text
        public boolean ok;               // manager created
        public boolean permissionDenied; // every read failed with a permission error
    }

    /** Called from the API's event thread (the Handler's looper). */
    public interface Listener {
        void onReading(Reading reading);
        void onConnection(boolean connected);
    }

    private final ClassLoader loader;
    private final Object context, handler;
    // one shared manager per module, created once and reused until close(); a failed create is not retried
    private final Map<String, Object> managers = new HashMap<>();
    private final Map<String, String> createFailures = new HashMap<>();
    private String module;
    private Map<Integer, String> names = new LinkedHashMap<>(); // readable (non-sensitive) signals of the open module
    private Listener listener;
    private Object callback;

    public AdaptSource(ClassLoader loader, Object context, Object handler) {
        this.loader = loader;
        this.context = context;
        this.handler = handler;
    }

    public static boolean platformOk(String product) {
        return product != null && PLATFORM.matcher(product.toLowerCase(Locale.ROOT)).find();
    }

    public boolean available() { return load("CarExt") != null; }

    private Class<?> load(String simple) {
        try { return Class.forName(PKG + simple, false, loader); } catch (Throwable t) { return null; }
    }

    public static boolean isSensitive(String name) { return name != null && SENSITIVE.matcher(name).find(); }

    /** Module names from CarExtModule's String constants (minus AAOS, which has no signal list), or a fixed list. */
    public List<String> listModules() {
        List<String> out = new ArrayList<>();
        Class<?> c = load("CarExtModule");
        if (c != null) {
            try {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getType() == String.class && Modifier.isStatic(f.getModifiers())) {
                        String v = (String) f.get(null);
                        if (v != null && !"AAOS".equals(v) && !out.contains(v)) out.add(v);
                    }
                }
            } catch (Throwable ignored) { out.clear(); }
        }
        if (out.isEmpty()) out.addAll(FALLBACK_MODULES);
        out.sort(String.CASE_INSENSITIVE_ORDER);
        return out;
    }

    /** Int constants declared directly on the module interface (nested enum interfaces are skipped). */
    public List<Signal> listSignals(String module) {
        List<Signal> out = new ArrayList<>();
        Class<?> c = load("module." + module);
        if (c == null) return out;
        try {
            for (Field f : c.getDeclaredFields()) {
                if (f.getType() == int.class && Modifier.isStatic(f.getModifiers())) out.add(new Signal(f.getName(), f.getInt(null)));
            }
        } catch (Throwable ignored) { }
        out.sort((a, b) -> Integer.compare(a.id, b.id));
        return out;
    }

    /** Proxy for an API interface; answers equals/hashCode/toString itself (the API keeps callbacks in a list). */
    private Object proxy(Class<?> type, java.util.function.BiConsumer<String, Object[]> onCall) {
        return Proxy.newProxyInstance(loader, new Class<?>[] {type}, (self, m, args) -> {
            switch (m.getName()) {
                case "equals": return args != null && args.length == 1 && self == args[0];
                case "hashCode": return System.identityHashCode(self);
                case "toString": return "DevToolAdaptProxy@" + Integer.toHexString(System.identityHashCode(self));
                default:
                    onCall.accept(m.getName(), args == null ? new Object[0] : args);
                    return m.getReturnType() == boolean.class ? Boolean.FALSE : null;
            }
        });
    }

    private Object manager(String module) throws Throwable {
        Object m = managers.get(module);
        if (m != null) return m;
        String failed = createFailures.get(module);
        if (failed != null) throw new IllegalStateException(failed);
        try {
            Class<?> carExt = load("CarExt");
            Method create = null;
            for (Method x : carExt.getMethods()) {
                if (x.getName().equals("create") && x.getParameterCount() == 5 && Modifier.isStatic(x.getModifiers())) create = x;
            }
            if (create == null) throw new NoSuchMethodException("CarExt.create");
            Object life = proxy(load("CarExt$CarExtServiceLifecycleListener"), (name, args) -> {
                if (name.equals("onLifecycleChanged") && args.length == 2) onLifecycle(Boolean.TRUE.equals(args[1]));
            });
            // wait 0 = do not block; the car only serves "AAOS", other names return null
            m = invoke(create, null, context, handler, module, 0L, life);
            if (m == null) m = invoke(create, null, context, handler, "AAOS", 0L, life);
            if (m == null) throw new IllegalStateException("CarExt.create returned null");
        } catch (Throwable t) {
            createFailures.put(module, error(t));
            throw t;
        }
        managers.put(module, m);
        return m;
    }

    private static Object invoke(Method m, Object target, Object... args) throws Throwable {
        try { return m.invoke(target, args); } catch (InvocationTargetException e) { throw e.getCause() == null ? e : e.getCause(); }
    }

    /** Opens a module: one read of every signal, then change events go to {@code l}. Sensitive names are never read. */
    public synchronized Result open(String module, Listener l) {
        if (!module.equals(this.module)) close();
        Result r = new Result();
        if (!available()) { r.status = NOT_AVAILABLE; return r; }
        List<Signal> signals = listSignals(module);
        Map<Integer, String> readable = new LinkedHashMap<>();
        for (Signal s : signals) if (!isSensitive(s.name)) readable.put(s.id, s.name);
        Object manager;
        this.module = module; // a failed create stays cached for this module until close()
        try {
            manager = manager(module);
        } catch (Throwable t) {
            r.status = "ADAPT " + module + ": " + error(t);
            r.permissionDenied = isPermission(t);
            for (Signal s : signals) r.readings.add(new Reading(s.name, s.id, 2, isSensitive(s.name) ? "[hidden]" : "[error]"));
            return r;
        }
        this.names = readable;
        this.listener = l;
        r.ok = true;
        r.status = "ADAPT " + module + " connected";
        for (Signal s : signals) if (isSensitive(s.name)) r.readings.add(new Reading(s.name, s.id, 0, "[hidden]"));
        int denied = initialRead(manager, r.readings);
        r.permissionDenied = !readable.isEmpty() && denied == readable.size();
        String reg = register(manager);
        if (reg != null) r.status += " · events: " + reg;
        return r;
    }

    /** One getFuncValue per readable signal; returns how many failed with a permission error. */
    private int initialRead(Object manager, List<Reading> out) {
        Method get;
        try { get = load("ICarManager").getMethod("getFuncValue", int.class, int.class); } catch (Throwable t) { return 0; }
        int denied = 0;
        for (Map.Entry<Integer, String> e : names.entrySet()) {
            try {
                out.add(fromValue(e.getValue(), e.getKey(), invoke(get, manager, e.getKey(), 0)));
            } catch (Throwable t) {
                if (isPermission(t)) denied++;
                out.add(new Reading(e.getValue(), e.getKey(), 2, error(t)));
            }
        }
        return denied;
    }

    /** registerCallback(callback, ids, on-change rate 0); returns null on success or a short problem text. */
    private String register(Object manager) {
        if (names.isEmpty()) return null;
        try {
            Class<?> cbType = load("ICarManager$CarEventCallback");
            if (callback == null) callback = proxy(cbType, this::onEvent);
            int[] ids = new int[names.size()];
            int i = 0;
            for (int id : names.keySet()) ids[i++] = id;
            Object ok = invoke(load("ICarManager").getMethod("registerCallback", cbType, int[].class, float.class), manager, callback, ids, 0f);
            return Boolean.TRUE.equals(ok) ? null : "not registered yet";
        } catch (Throwable t) {
            return error(t);
        }
    }

    private Reading fromValue(String name, int id, Object cv) throws Throwable {
        if (cv == null) return new Reading(name, id, 1, "[no value]");
        Class<?> v = load("ICarValue");
        int st = (Integer) invoke(v.getMethod("getStatus"), cv);
        if (st == 1) return new Reading(name, id, 1, "[unavailable]");
        if (st == 2) return new Reading(name, id, 2, "[error]");
        return new Reading(name, id, 0, display(invoke(v.getMethod("getValue"), cv)));
    }

    private void onEvent(String method, Object[] args) {
        Listener l;
        Map<Integer, String> known;
        synchronized (this) { l = listener; known = names; }
        if (l == null) return;
        try {
            if (method.equals("onChangeEvent") && args.length == 1) {
                List<?> values = args[0] instanceof List ? (List<?>) args[0] : java.util.Collections.singletonList(args[0]);
                for (Object cv : values) {
                    if (cv == null) continue;
                    int id = (Integer) invoke(load("ICarValue").getMethod("getPropertyId"), cv);
                    String name = known.get(id);
                    if (name != null) l.onReading(fromValue(name, id, cv));
                }
            } else if (method.equals("onErrorEvent") && args.length >= 1 && args[0] instanceof Integer) {
                String name = known.get((Integer) args[0]);
                if (name != null) l.onReading(new Reading(name, (Integer) args[0], 2, "[error]"));
            }
        } catch (Throwable ignored) { }
    }

    /** Car service (re)connected: read once again and register; disconnected: the caller drops all values. */
    private void onLifecycle(boolean connected) {
        Listener l;
        synchronized (this) { l = listener; }
        if (l == null) return;
        l.onConnection(connected);
        if (!connected) return;
        new Thread(() -> {
            List<Reading> out = new ArrayList<>();
            synchronized (this) {
                Object m = module == null ? null : managers.get(module);
                if (m == null || listener != l) return;
                initialRead(m, out);
                register(m);
            }
            for (Reading x : out) l.onReading(x);
        }, "adapt-reconnect").start();
    }

    /** Unregisters the callback, disconnects and releases the managers. Safe to call more than once. */
    public synchronized void close() {
        for (Object m : managers.values()) {
            try {
                Class<?> cm = load("ICarManager");
                if (callback != null) invoke(cm.getMethod("unregisterCallback", load("ICarManager$CarEventCallback")), m, callback);
                invoke(cm.getMethod("disconnect"), m);
            } catch (Throwable ignored) { }
        }
        managers.clear();
        createFailures.clear();
        listener = null;
        module = null;
        names = new LinkedHashMap<>();
    }

    /** Same rule as VHAL: string values are never shown. */
    static String display(Object v) {
        if (v == null) return "[null]";
        if (v instanceof String) return "[string]";
        if (v instanceof Number || v instanceof Boolean) return v.toString();
        if (v instanceof byte[]) return "[bytes " + ((byte[]) v).length + "]";
        if (v instanceof Object[]) {
            for (Object o : (Object[]) v) if (o instanceof String) return "[string]";
            return trim(Arrays.deepToString((Object[]) v), 40);
        }
        if (v.getClass().isArray()) return "[array]";
        return "[" + v.getClass().getSimpleName() + "]";
    }

    static String error(Throwable t) {
        return trim(t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage()), 80);
    }

    static boolean isPermission(Throwable t) {
        String s = (t.getClass().getName() + " " + t.getMessage()).toLowerCase(Locale.ROOT);
        return t instanceof SecurityException || s.contains("permission") || s.contains("securityexception");
    }

    private static String trim(String s, int max) { return s.length() <= max ? s : s.substring(0, max - 1) + "…"; }
}
