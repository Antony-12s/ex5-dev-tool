package ecarx.carext.vehicle;

import java.util.List;

/** Test-only fake. */
public interface ICarManager {
    interface CarEventCallback {
        void onChangeEvent(ICarValue value);
        void onChangeEvent(List<ICarValue> values);
        void onErrorEvent(int propId, int areaId, int code, String message);
    }

    <E> ICarValue<E> getFuncValue(int propId, int areaId);
    boolean isPropertyAvailable(int propId, int areaId);
    String getModuleName();
    boolean registerCallback(CarEventCallback callback, int[] propIds, float rate);
    boolean unregisterCallback(CarEventCallback callback);
    <E> boolean setFuncValue(Class<E> cls, int propId, int areaId, E value);
    default void disconnect() { }
}
