package com.ex5.devtool;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Hand-rolled wire format for the read-only APVP transfer stream (no .proto, no gRPC library). */
public final class ApvpCodec {
    private ApvpCodec() {}

    /** One decoded reading. {@code display} follows the EVCC export format. */
    public static final class Reading {
        public final int id;
        public final String name;
        public final String display;
        public final String option;   // enum item name, "" otherwise
        Reading(int id, String name, String display, String option) { this.id = id; this.name = name; this.display = display; this.option = option; }
    }

    /** ListenerRequest: repeated field 2 = SignalIdentify{1: id, 2: name}. Private signals are never subscribed. */
    public static byte[] subscription(List<ApvpConfig.Signal> signals) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (ApvpConfig.Signal s : signals) {
            if (s.isPrivate()) continue;
            ByteArrayOutputStream ident = new ByteArrayOutputStream();
            varint(ident, 8); varint(ident, s.id);
            field(ident, 2, s.name.getBytes(StandardCharsets.UTF_8));
            field(out, 2, ident.toByteArray());
        }
        return out.toByteArray();
    }

    /** Stream message: repeated update at field 1, repeated Signal at update field 3. Unknown or private signals are dropped. */
    public static List<Reading> decode(byte[] raw, ApvpConfig config) {
        List<Reading> out = new ArrayList<>();
        for (Pb f : fields(raw)) {
            if (f.tag != 1 || f.bytes == null) continue;
            for (Pb sig : fields(f.bytes)) if (sig.tag == 3 && sig.bytes != null) {
                Reading r = signal(sig.bytes, config);
                if (r != null) out.add(r);
            }
        }
        return out;
    }

    static Reading signal(byte[] raw, ApvpConfig config) {
        int id = 0; String name = ""; byte[] ints = null, floats = null, struct = null;
        for (Pb f : fields(raw)) {
            if (f.tag == 1 && f.bytes != null) {
                for (Pb ident : fields(f.bytes)) {
                    if (ident.tag == 1 && ident.bytes == null) id = (int) ident.number;
                    if (ident.tag == 2 && ident.bytes != null) name = new String(ident.bytes, StandardCharsets.UTF_8);
                }
            } else if (f.tag == 3 && f.bytes != null) ints = f.bytes;
            else if (f.tag == 5 && f.bytes != null) floats = f.bytes;
            else if (f.tag == 7 && f.bytes != null) struct = f.bytes;
        }
        // match by name first: firmware 1.3 replies with shifted ids (seen in Catfish Battery)
        ApvpConfig.Signal s = name.isEmpty() ? null : config.byName(name);
        if (s == null) s = config.byId(id);
        if (s == null || s.isPrivate()) return null;
        String option = "";
        String display;
        if (s.valueType == ApvpConfig.TYPE_FLOAT && floats != null && floats.length == 4) {
            display = Float.toString(ByteBuffer.wrap(floats).order(ByteOrder.LITTLE_ENDIAN).getFloat());
        } else if (s.valueType == ApvpConfig.TYPE_INT && ints != null) {
            long[] v = zigzagAll(ints);
            if (v.length != 1) return new Reading(s.id, s.name, "[" + ints.length + " bytes]", "");
            if (!s.enums.isEmpty()) {
                String item = s.enums.get((int) v[0]);
                option = item == null ? "?" : item;
                display = v[0] + " (" + option + ")";
            } else display = intText(v[0]);
        } else if (s.valueType == ApvpConfig.TYPE_INT_ARRAY && ints != null) {
            long[] v = zigzagAll(ints);
            StringBuilder b = new StringBuilder("[");
            for (int i = 0; i < v.length; i++) b.append(i == 0 ? "" : ", ").append(v[i]);
            display = b.append(']').toString();
        } else if (s.valueType == ApvpConfig.TYPE_STRUCT && struct != null) {
            display = structText(s, struct);
        } else {
            return null; // no value of the declared kind in this update: leave the row empty rather than invent one
        }
        return new Reading(s.id, s.name, display, option);
    }

    /** EVCC style: {@code 400 (0x190)}, negative {@code -30 (0x-1E)}. */
    static String intText(long v) {
        return v + " (0x" + (v < 0 ? "-" + Long.toHexString(-v) : Long.toHexString(v)).toUpperCase(Locale.ROOT).replace("0X", "") + ")";
    }

    /** Little-endian fields; sizes 0=u8, 3=i16, 4/5=i32; arrayLen repeats. A size mismatch shows {@code [N bytes]}. */
    static String structText(ApvpConfig.Signal s, byte[] bytes) {
        int need = 0;
        for (ApvpConfig.Field f : s.fields) need += size(f.type) * Math.max(1, f.arrayLen);
        int padded = 0; // some servers pad each u8 array to a 4-byte boundary
        for (ApvpConfig.Field f : s.fields) { int n = size(f.type) * Math.max(1, f.arrayLen); padded += (n + 3) & ~3; }
        boolean pad;
        if (bytes.length == need) pad = false; else if (bytes.length == padded) pad = true; else return "[" + bytes.length + " bytes]";
        ByteBuffer b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        StringBuilder out = new StringBuilder();
        for (ApvpConfig.Field f : s.fields) {
            int count = Math.max(1, f.arrayLen), start = b.position();
            StringBuilder v = new StringBuilder();
            for (int i = 0; i < count; i++) {
                long x = f.type == 0 ? (b.get() & 0xFF) : f.type == 3 ? b.getShort() : b.getInt();
                v.append(i == 0 ? "" : ",").append(x);
            }
            if (pad) b.position(start + (((b.position() - start) + 3) & ~3));
            if (out.length() > 0) out.append(", ");
            out.append(f.name).append('=').append(f.arrayLen > 0 ? "[" + v + "]" : v);
        }
        return out.toString();
    }

    private static int size(int type) { return type == 0 ? 1 : type == 3 ? 2 : 4; }

    static long[] zigzagAll(byte[] bytes) {
        List<Long> vals = new ArrayList<>();
        int[] pos = {0};
        while (pos[0] < bytes.length) { long n = readVarint(bytes, pos); vals.add((n >>> 1) ^ -(n & 1)); }
        long[] out = new long[vals.size()];
        for (int i = 0; i < out.length; i++) out[i] = vals.get(i);
        return out;
    }

    // ---- protobuf primitives ----
    static final class Pb { int tag; long number; byte[] bytes; }

    static List<Pb> fields(byte[] b) {
        List<Pb> out = new ArrayList<>();
        int[] pos = {0};
        while (pos[0] < b.length) {
            long key = readVarint(b, pos);
            Pb f = new Pb(); f.tag = (int) (key >>> 3); int wire = (int) (key & 7);
            if (f.tag == 0) throw new IllegalArgumentException("invalid field");
            if (wire == 0) f.number = readVarint(b, pos);
            else if (wire == 1 || wire == 2 || wire == 5) {
                long len = wire == 2 ? readVarint(b, pos) : wire == 1 ? 8 : 4;
                if (len < 0 || len > b.length - pos[0]) throw new IllegalArgumentException("truncated field");
                f.bytes = new byte[(int) len]; System.arraycopy(b, pos[0], f.bytes, 0, (int) len); pos[0] += (int) len;
            } else throw new IllegalArgumentException("unsupported wire type " + wire);
            out.add(f);
        }
        return out;
    }

    static long readVarint(byte[] b, int[] pos) {
        long n = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            if (pos[0] >= b.length) throw new IllegalArgumentException("truncated varint");
            int v = b[pos[0]++] & 0xFF; n |= (long) (v & 0x7F) << shift;
            if ((v & 0x80) == 0) return n;
        }
        throw new IllegalArgumentException("invalid varint");
    }

    static void varint(ByteArrayOutputStream out, long value) {
        do { int b = (int) (value & 0x7F); value >>>= 7; out.write(b | (value != 0 ? 0x80 : 0)); } while (value != 0);
    }

    static void field(ByteArrayOutputStream out, int tag, byte[] value) {
        varint(out, tag * 8L + 2); varint(out, value.length); out.write(value, 0, value.length);
    }
}
