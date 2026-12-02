package com.ex5.devtool;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Names and metadata for VHAL property ids, from a tab-separated table: hex, name, access, changeMode. No Android APIs. */
public final class VhalNames {
    public static final class Info {
        public final String name;     // "" for vendor properties that have no standard name
        public final int access;      // 1 read, 2 write, 3 read/write
        public final int changeMode;  // 0 static, 1 on change, 2 continuous

        Info(String name, int access, int changeMode) {
            this.name = name;
            this.access = access;
            this.changeMode = changeMode;
        }
    }

    private final Map<Integer, Info> byProp = new HashMap<>();

    /** Skips malformed lines; never throws. */
    public static VhalNames parse(String tsv) {
        VhalNames names = new VhalNames();
        if (tsv == null) return names;
        for (String line : tsv.split("\n")) {
            String[] cols = line.split("\t", -1);
            if (cols.length < 4) continue;
            try {
                int prop = (int) Long.parseLong(cols[0].trim(), 16);
                names.byProp.put(prop, new Info(cols[1].trim(), Integer.parseInt(cols[2].trim()), Integer.parseInt(cols[3].trim())));
            } catch (NumberFormatException skip) {
                // bad line
            }
        }
        return names;
    }

    public int size() { return byProp.size(); }

    public Info info(int prop) { return byProp.get(prop); }

    /** Standard name, or "" when unknown. */
    public String name(int prop) {
        Info info = byProp.get(prop);
        return info == null ? "" : info.name;
    }

    public static String hex(int prop) { return String.format(Locale.US, "0x%08X", prop); }

    /** AOSP VehicleArea: id & 0x0F000000. */
    public static String areaTypeName(int prop) {
        switch (prop & 0x0F000000) {
            case 0x01000000: return "GLOBAL";
            case 0x03000000: return "WINDOW";
            case 0x04000000: return "MIRROR";
            case 0x05000000: return "SEAT";
            case 0x06000000: return "DOOR";
            case 0x07000000: return "WHEEL";
            default: return "UNKNOWN";
        }
    }

    /** AOSP VehiclePropertyType: id & 0x00FF0000. */
    public static String dataTypeName(int prop) {
        switch (prop & 0x00FF0000) {
            case 0x00100000: return "STRING";
            case 0x00200000: return "BOOLEAN";
            case 0x00400000: return "INT32";
            case 0x00410000: return "INT32_VEC";
            case 0x00500000: return "INT64";
            case 0x00510000: return "INT64_VEC";
            case 0x00600000: return "FLOAT";
            case 0x00610000: return "FLOAT_VEC";
            case 0x00700000: return "BYTES";
            case 0x00E00000: return "MIXED";
            default: return "UNKNOWN";
        }
    }

    public static String accessName(int access) {
        switch (access) {
            case 1: return "READ";
            case 2: return "WRITE";
            case 3: return "READ_WRITE";
            default: return "";
        }
    }

    /** Table cell: "R", "W", "RW", or "" when unknown. */
    public static String accessShort(int access) {
        switch (access) {
            case 1: return "R";
            case 2: return "W";
            case 3: return "RW";
            default: return "";
        }
    }

    /** Table cell: "static", "on change", "continuous", or "" when unknown. */
    public static String modeShort(int mode) {
        switch (mode) {
            case 0: return "static";
            case 1: return "on change";
            case 2: return "continuous";
            default: return "";
        }
    }

    /** "0x18F00": hex without padding, for APVP and ADAPT ids. */
    public static String shortHex(int id) { return "0x" + Integer.toHexString(id).toUpperCase(Locale.ROOT); }

    public static String changeModeName(int mode) {
        switch (mode) {
            case 0: return "STATIC";
            case 1: return "ON_CHANGE";
            case 2: return "CONTINUOUS";
            default: return "";
        }
    }
}
