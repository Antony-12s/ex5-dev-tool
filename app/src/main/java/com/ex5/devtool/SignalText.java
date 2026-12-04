package com.ex5.devtool;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Plain words for the Signals page (design/ui/v4/signals.html): row labels, "was X", module names, the header sentence. */
public final class SignalText {
    private SignalText() { }

    /** Group prefixes that say nothing to a reader ("PERF_VEHICLE_SPEED" reads as "Vehicle speed"). */
    private static final Set<String> PREFIXES = new HashSet<>(Arrays.asList("PERF", "ENV", "INFO", "HVAC", "CARINFO"));
    /** Words kept in capitals inside a label. */
    private static final Set<String> ACRONYMS = new HashSet<>(Arrays.asList(
            "ABS", "AC", "ACC", "ADAS", "AVM", "BMS", "DC", "ECU", "EPB", "ESP", "EV", "GPS", "HUD", "HVAC", "ID",
            "LED", "OBC", "SOC", "TCS", "TPMS", "USB", "VIN", "VHAL", "APVP", "HU", "AUX", "IHU", "DVR", "ADB", "PM",
            "AQS", "PTC", "VCU", "ECO"));
    /** Longest value text shown after "was" before it is cut with an ellipsis. */
    public static final int WAS_MAX = 24;

    /**
     * Plain label from a property name: drops a known group prefix (or the given module prefix), splits on "_", sentence
     * case with acronyms kept. Returns "" when there is no usable name (vendor ids, UNKNOWN_ names).
     */
    public static String label(String name, String modulePrefix) {
        if (name == null) return "";
        String n = name.trim();
        if (n.isEmpty() || n.startsWith("UNKNOWN_") || n.startsWith("0x")) return "";
        String[] words = n.split("_+");
        int start = 0;
        if (words.length > 1 && (PREFIXES.contains(words[0].toUpperCase(Locale.ROOT))
                || (modulePrefix != null && words[0].equalsIgnoreCase(modulePrefix)))) start = 1;
        StringBuilder b = new StringBuilder();
        for (int i = start; i < words.length; i++) {
            String w = words[i];
            if (w.isEmpty()) continue;
            String up = w.toUpperCase(Locale.ROOT);
            String word = ACRONYMS.contains(up) ? up : w.toLowerCase(Locale.ROOT);
            if (b.length() == 0 && !ACRONYMS.contains(up)) word = Character.toUpperCase(word.charAt(0)) + word.substring(1);
            if (b.length() > 0) b.append(' ');
            b.append(word);
        }
        return b.toString();
    }

    /** The prefix ADAPT names carry for their module: "ICarInfo" -> "CARINFO". */
    public static String modulePrefix(String module) {
        if (module == null || module.isEmpty()) return "";
        String m = module.length() > 1 && module.charAt(0) == 'I' && Character.isUpperCase(module.charAt(1)) ? module.substring(1) : module;
        return m.toUpperCase(Locale.ROOT);
    }

    /** Plain name of an ADAPT module for the chooser tiles; unknown modules get their id without the leading I. */
    public static String moduleLabel(String module) {
        switch (module == null ? "" : module) {
            case "ICarInfo": return "Car info";
            case "IBcm": return "Body: doors, lights";
            case "IHvac": return "Climate";
            case "IDriveMode": return "Drive mode";
            case "ICharging": return "Charging";
            case "ISeat": return "Seats";
            case "ISensor": return "Sensors";
            case "ITripData": return "Trip data";
            default:
                String bare = module != null && module.length() > 1 && module.charAt(0) == 'I' && Character.isUpperCase(module.charAt(1))
                        ? module.substring(1) : module;
                String l = label(bare == null ? "" : bare.replaceAll("([a-z0-9])([A-Z])", "$1_$2"), null);
                return l.isEmpty() ? (module == null ? "" : module) : l;
        }
    }

    /** Line under a changed value: "was 1"; a row that was not in the snapshot says so; long values are cut. */
    public static String was(String snapshot) {
        if (snapshot == null) return "new since the snapshot";
        String s = snapshot.length() > WAS_MAX ? snapshot.substring(0, WAS_MAX - 1) + "\u2026" : snapshot;
        return "was " + s;
    }

    /**
     * Header sentence: "Live from VHAL · 622 signals · snapshot at 22:18 · 41 match". source is the state part
     * ("Live from VHAL", "VHAL not found", ...); snapTime null = no snapshot; shown < total adds the match count.
     */
    public static String headline(String source, int total, int shown, String snapTime, boolean searching) {
        StringBuilder b = new StringBuilder(source);
        b.append(" \u00b7 ").append(String.format(Locale.US, "%,d", total)).append(total == 1 ? " signal" : " signals");
        if (snapTime != null) b.append(" \u00b7 snapshot at ").append(snapTime);
        if (searching) b.append(" \u00b7 ").append(String.format(Locale.US, "%,d", shown)).append(shown == 1 ? " match" : " matches");
        return b.toString();
    }
}
