package ecarx.carext.vehicle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Test-only fake manager: records every call so the test can check what was read. */
public final class FakeManager implements ICarManager {
    public static final List<String> CALLS = new ArrayList<>();
    public static CarEventCallback CALLBACK;

    @SuppressWarnings("unchecked")
    @Override public <E> ICarValue<E> getFuncValue(int propId, int areaId) {
        CALLS.add("getFuncValue:" + propId + ":" + areaId);
        if (propId >= 11 && propId < 20) throw new SecurityException("requires permission CAR_VENDOR_EXTENSION");
        switch (propId) {
            case 1: return (ICarValue<E>) new V(propId, 1, null);
            case 2: return (ICarValue<E>) new V(propId, 2, null);
            case 3: throw new IllegalArgumentException("bad property 3 xxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxxx");
            case 4: return (ICarValue<E>) new V(propId, 0, "secret text");
            case 5: return (ICarValue<E>) new V(propId, 0, Boolean.TRUE);
            case 6: return null;
            default: return (ICarValue<E>) new V(propId, 0, Integer.valueOf(7));
        }
    }
    @Override public boolean isPropertyAvailable(int propId, int areaId) { CALLS.add("isPropertyAvailable"); return true; }
    @Override public String getModuleName() { CALLS.add("getModuleName"); return "AAOS"; }
    @Override public boolean registerCallback(CarEventCallback callback, int[] propIds, float rate) {
        // like the real manager: callbacks live in a list, which uses equals/hashCode
        boolean selfEqual = callback.equals(callback) && !callback.equals(new Object());
        callback.hashCode();
        String text = callback.toString();
        CALLS.add("registerCallback:" + Arrays.toString(propIds) + ":" + rate + ":" + selfEqual + ":" + (text != null));
        CALLBACK = callback;
        return true;
    }
    @Override public boolean unregisterCallback(CarEventCallback callback) { CALLS.add("unregisterCallback:" + (callback == CALLBACK)); return true; }
    @Override public void disconnect() { CALLS.add("disconnect"); }
    @Override public <E> boolean setFuncValue(Class<E> cls, int propId, int areaId, E value) { CALLS.add("setFuncValue:" + propId); return true; }

    public static final class V implements ICarValue<Object> {
        final int id, status; final Object value;
        public V(int id, int status, Object value) { this.id = id; this.status = status; this.value = value; }
        public int getAreaId() { return 0; }
        public int getPropertyId() { return id; }
        public int getStatus() { return status; }
        public long getTimestamp() { return 0; }
        public Object getValue() { return value; }
    }
}
