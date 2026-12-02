package ecarx.carext.vehicle;

/** Test-only fake. */
public interface ICarValue<T> {
    int getAreaId();
    int getPropertyId();
    int getStatus();
    long getTimestamp();
    T getValue();
}
