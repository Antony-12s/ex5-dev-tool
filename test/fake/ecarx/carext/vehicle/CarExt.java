package ecarx.carext.vehicle;

/** Test-only fake of the car's CarExt (never packaged into the APK). */
public class CarExt {
    public interface CarExtServiceLifecycleListener {
        void onLifecycleChanged(ICarManager manager, boolean connected);
    }

    public static CarExtServiceLifecycleListener LAST_LISTENER;

    public static ICarManager create(Object context, Object handler, String moduleName, long waitTimeoutMs, CarExtServiceLifecycleListener listener) {
        FakeManager.CALLS.add("create:" + moduleName + ":" + waitTimeoutMs);
        LAST_LISTENER = listener;
        if ("IBroken".equals(moduleName)) throw new IllegalStateException("boom");
        if ("AAOS".equals(moduleName)) return new FakeManager();
        return null; // like the real CarExtImpl: only AAOS is served
    }
}
