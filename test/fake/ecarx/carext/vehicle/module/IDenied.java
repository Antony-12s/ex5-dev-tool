package ecarx.carext.vehicle.module;

/** Test-only fake: every read is refused with a SecurityException. */
public interface IDenied {
    int DENIED_A = 11;
    int DENIED_B = 12;
    int VEHICLE_VIN = 13;
}
