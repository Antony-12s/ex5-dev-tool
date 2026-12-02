package ecarx.carext.vehicle.module;

/** Test-only fake. */
public interface ICarInfo {
    int DEVICE_XDSN = 66560;
    int VEHICLE_MOTION_STATUS = 102144;
    int SIG_UNAVAILABLE = 1;
    int SIG_ERROR = 2;
    int SIG_THROWS = 3;
    int SIG_TEXT = 4;
    int SIG_FLAG = 5;
    int SIG_NULL = 6;

    @interface VehicleTypes {
        int BEV = 8;
    }
}
