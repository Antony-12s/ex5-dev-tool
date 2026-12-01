package com.ex5.devtool;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Decoder for VHAL gRPC stream batches (read-only). Batch = repeated field 1 (wrapper) -> field 1 (value);
 * value: prop (1), area (4), packed sint32 (5), int64 (6), float (7), status (10, 0 = available).
 * No Android APIs, so it runs on a JVM.
 */
public final class VhalCodec {
    public static final int GEAR_SELECTION = 0x11400400;
    public static final int CURRENT_GEAR = 0x11400401;
    public static final int SPEED = 0x11600207;
    public static final int BATTERY_LEVEL = 0x11600309;     // Wh, not percent
    public static final int BATTERY_CAPACITY = 0x11600106;  // Wh
    public static final int IGNITION = 0x11400409;
    public static final int ODOMETER = 0x11600204;
    public static final int OUTSIDE_TEMP = 0x11600703;

    private VhalCodec() {}

    /** One decoded property value. Exactly one of the int/float readings is meaningful, see {@link #isFloat}. */
    public static final class Value {
        public final int prop;
        public final int area;
        public final int status;
        public final boolean isFloat;
        public final int intValue;      // first int32 value, 0 when none
        public final float floatValue;  // first float value, 0 when none
        public final int[] ints;        // every int32 value
        public final float[] floats;    // every float value

        Value(int prop, int area, int status, boolean isFloat, int intValue, float floatValue, int[] ints, float[] floats) {
            this.prop = prop;
            this.area = area;
            this.status = status;
            this.isFloat = isFloat;
            this.intValue = intValue;
            this.floatValue = floatValue;
            this.ints = ints;
            this.floats = floats;
        }

        public boolean available() { return status == 0; }

        /** Stable identity of a reading: a property can report once per area. */
        public long key() { return key(prop, area); }

        public static long key(int prop, int area) { return ((prop & 0xFFFFFFFFL) << 32) | (area & 0xFFFFFFFFL); }

        /**
         * Text for the Signal Explorer. Strings, bytes and mixed values are NEVER decoded (a string property can be the
         * VIN), only labelled by type. Booleans read ON/OFF, vectors list up to 8 elements.
         */
        public String display() {
            if (status == 1) return "(unavailable)";
            if (status != 0) return "(error " + status + ")";
            switch (prop & 0x00FF0000) {
                case 0x00100000: return "[string]";
                case 0x00700000: return "[bytes]";
                case 0x00E00000: return "[mixed]";
                case 0x00200000: return ints.length == 0 ? "—" : (ints[0] != 0 ? "ON" : "OFF");
                default: break;
            }
            int count = isFloat ? floats.length : ints.length;
            if (count == 0) return "—";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < Math.min(count, 8); i++) {
                if (i > 0) sb.append(", ");
                sb.append(isFloat ? Float.toString(floats[i]) : Integer.toString(ints[i]));
            }
            if (count > 8) sb.append(" … (").append(count).append(")");
            return sb.toString();
        }
    }

    static final class Field {
        final int tag;
        final long number;   // varint value, or fixed32/fixed64 bits
        final byte[] bytes;  // length-delimited payload, else null

        Field(int tag, long number, byte[] bytes) {
            this.tag = tag;
            this.number = number;
            this.bytes = bytes;
        }
    }

    /** Never throws: a malformed batch yields the values decoded before the damage. */
    public static List<Value> decodeBatch(byte[] batch) {
        List<Value> out = new ArrayList<>();
        try {
            for (Field wrapper : fields(batch)) {
                if (wrapper.tag != 1 || wrapper.bytes == null) continue;
                for (Field value : fields(wrapper.bytes)) {
                    if (value.tag == 1 && value.bytes != null) {
                        Value decoded = decodeValue(value.bytes);
                        if (decoded != null) out.add(decoded);
                    }
                }
            }
        } catch (IllegalArgumentException malformed) {
            // keep what we have
        }
        return out;
    }

    private static Value decodeValue(byte[] message) {
        int prop = 0, area = 0, status = 0;
        int[] ints = new int[0];
        float[] floats = new float[0];
        Long int64 = null;
        for (Field f : fields(message)) {
            switch (f.tag) {
                case 1: prop = (int) f.number; break;
                case 4: area = (int) f.number; break;
                case 10: status = (int) f.number; break;
                case 5: ints = allInts(f); break;
                case 6: if (int64 == null) int64 = firstVarint(f); break;
                case 7: floats = allFloats(f); break;
                default: break;
            }
        }
        // some properties carry a float as int64 bits; the first float wins, then that, then int32
        if (floats.length == 0 && int64 != null) floats = new float[] {Float.intBitsToFloat((int) (long) int64)};
        boolean isFloat = floats.length > 0;
        return new Value(prop, area, status, isFloat, ints.length > 0 ? ints[0] : 0, isFloat ? floats[0] : 0f, ints, floats);
    }

    /** Every sint32 of a packed field (or the single varint). A damaged tail keeps the values before it. */
    private static int[] allInts(Field f) {
        if (f.bytes == null) return new int[] {(int) zigzag(f.number)};
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        int[] at = {0};
        try {
            while (at[0] < f.bytes.length) out.add((int) zigzag(varint(f.bytes, at)));
        } catch (IllegalArgumentException damaged) {
            // keep the prefix
        }
        int[] result = new int[out.size()];
        for (int i = 0; i < result.length; i++) result[i] = out.get(i);
        return result;
    }

    /** Every little-endian float of a packed field (or the single fixed32). */
    private static float[] allFloats(Field f) {
        if (f.bytes == null) return new float[] {Float.intBitsToFloat((int) f.number)};
        float[] result = new float[f.bytes.length / 4];
        ByteBuffer buffer = ByteBuffer.wrap(f.bytes).order(ByteOrder.LITTLE_ENDIAN);
        for (int i = 0; i < result.length; i++) result[i] = buffer.getFloat();
        return result;
    }

    private static Long firstVarint(Field f) {
        if (f.bytes == null) return f.number;
        return f.bytes.length == 0 ? null : varint(f.bytes, new int[] {0});
    }

    private static Float firstFloat(Field f) {
        if (f.bytes == null) return Float.intBitsToFloat((int) f.number);
        if (f.bytes.length < 4) return null;
        return ByteBuffer.wrap(f.bytes).order(ByteOrder.LITTLE_ENDIAN).getFloat();
    }

    static long zigzag(Long n) { return n == null ? 0 : (n >>> 1) ^ -(n & 1); }

    /** Parses as far as the bytes are well formed and returns that prefix; never throws. */
    static List<Field> fields(byte[] b) {
        List<Field> out = new ArrayList<>();
        try {
            parseInto(b, out);
        } catch (IllegalArgumentException malformed) {
            // keep the prefix parsed so far
        }
        return out;
    }

    private static void parseInto(byte[] b, List<Field> out) {
        int[] at = {0};
        while (at[0] < b.length) {
            long key = varint(b, at);
            int tag = (int) (key >>> 3);
            int wire = (int) (key & 7);
            if (wire == 0) {
                out.add(new Field(tag, varint(b, at), null));
            } else if (wire == 2) {
                long length = varint(b, at);
                if (length < 0 || at[0] + length > b.length) throw new IllegalArgumentException("truncated field");
                out.add(new Field(tag, 0, java.util.Arrays.copyOfRange(b, at[0], at[0] + (int) length)));
                at[0] += (int) length;
            } else if (wire == 5) {
                if (at[0] + 4 > b.length) throw new IllegalArgumentException("truncated fixed32");
                out.add(new Field(tag, ByteBuffer.wrap(b, at[0], 4).order(ByteOrder.LITTLE_ENDIAN).getInt(), null));
                at[0] += 4;
            } else if (wire == 1) {
                if (at[0] + 8 > b.length) throw new IllegalArgumentException("truncated fixed64");
                out.add(new Field(tag, ByteBuffer.wrap(b, at[0], 8).order(ByteOrder.LITTLE_ENDIAN).getLong(), null));
                at[0] += 8;
            } else {
                throw new IllegalArgumentException("unsupported wire type " + wire);
            }
        }
    }

    static long varint(byte[] b, int[] at) {
        long v = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (at[0] >= b.length) throw new IllegalArgumentException("truncated varint");
            int x = b[at[0]++] & 0xFF;
            v |= (long) (x & 0x7F) << shift;
            if (x < 0x80) return v;
        }
        throw new IllegalArgumentException("varint too long");
    }

    // ---- display names -----------------------------------------------------------------

    /** VehicleGear bit values: 1 N, 2 R, 4 P, 8 D, 16.. manual gears. */
    public static String gearName(int gear) {
        switch (gear) {
            case 1: return "N";
            case 2: return "R";
            case 4: return "P";
            case 8: return "D";
            default: return gear >= 16 ? "D" + Integer.numberOfTrailingZeros(gear) : "?";
        }
    }

    /** VehicleIgnitionState. */
    public static String ignitionName(int state) {
        switch (state) {
            case 1: return "LOCK";
            case 2: return "OFF";
            case 3: return "ACC";
            case 4: return "ON";
            case 5: return "START";
            default: return "?";
        }
    }

    /** Percent from energy (Wh) over capacity (Wh); null when either is missing or capacity is not positive. */
    public static Integer batteryPercent(Float levelWh, Float capacityWh) {
        if (levelWh == null || capacityWh == null || capacityWh <= 0) return null;
        return Math.max(0, Math.min(100, Math.round(levelWh * 100f / capacityWh)));
    }
}
