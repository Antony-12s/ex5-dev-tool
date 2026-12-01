package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The head unit's APVP signal table (signal_config.json): id, name, module, value type, enum and struct layouts. */
public final class ApvpConfig {
    public static final int TYPE_INT = 4194304;
    public static final int TYPE_INT_ARRAY = 4259840;
    public static final int TYPE_FLOAT = 6291456;
    public static final int TYPE_STRUCT = 7340032;

    public static final class Field {
        public final String name;
        public final int arrayLen;
        public final int type;
        Field(String name, int arrayLen, int type) { this.name = name; this.arrayLen = arrayLen; this.type = type; }
    }

    public static final class Signal {
        public final int id;
        public final String name;
        public final String module;
        public final boolean readOnly;
        public final int valueType;
        public final Map<Integer, String> enums;   // empty when not an enum
        public final String structName;            // null when not a struct
        public final List<Field> fields;           // empty when not a struct

        Signal(int id, String name, String module, boolean readOnly, int valueType, Map<Integer, String> enums,
               String structName, List<Field> fields) {
            this.id = id; this.name = name; this.module = module; this.readOnly = readOnly; this.valueType = valueType;
            this.enums = enums; this.structName = structName; this.fields = fields;
        }

        public String typeName() {
            switch (valueType) {
                case TYPE_INT: return enums.isEmpty() ? "Int32" : "Enum";
                case TYPE_INT_ARRAY: return "Int32[]";
                case TYPE_FLOAT: return "Float";
                case TYPE_STRUCT: return "Struct";
                default: return "Type" + valueType;
            }
        }

        /** Location, satellite and identity signals are never shown or exported (privacy, like the VHAL VIN rule). */
        public boolean isPrivate() {
            String n = name.toLowerCase(java.util.Locale.ROOT);
            return n.contains("posn") || n.contains("gnss") || n.contains("gps") || n.contains("satlt") || n.contains("vin")
                    || n.contains("latitude") || n.contains("longitude");
        }
    }

    public final List<Signal> signals;
    private final Map<Integer, Signal> byId = new LinkedHashMap<>();
    private final Map<String, Signal> byName = new LinkedHashMap<>();

    private ApvpConfig(List<Signal> signals) {
        this.signals = Collections.unmodifiableList(signals);
        for (Signal s : signals) { byId.putIfAbsent(s.id, s); byName.putIfAbsent(s.name, s); }
    }

    public Signal byId(int id) { return byId.get(id); }
    public Signal byName(String name) { return byName.get(name); }

    /** Parses the whole file. Malformed entries are skipped; a file that is not a JSON array throws. */
    @SuppressWarnings("unchecked")
    public static ApvpConfig parse(String json) {
        Object root = MiniJson.parse(json);
        if (!(root instanceof List)) throw new IllegalArgumentException("signal_config.json is not an array");
        List<Signal> out = new ArrayList<>();
        for (Object o : (List<Object>) root) {
            if (!(o instanceof Map)) continue;
            Map<String, Object> e = (Map<String, Object>) o;
            if (!(e.get("id") instanceof Map)) continue;
            Map<String, Object> id = (Map<String, Object>) e.get("id");
            if (!(id.get("name") instanceof String) || !(id.get("value") instanceof Long)) continue;
            long value = (Long) id.get("value");
            if (value <= 0 || value > Integer.MAX_VALUE) continue;
            Map<Integer, String> enums = new LinkedHashMap<>();
            if (e.get("enumDefine") instanceof Map) {
                Object items = ((Map<String, Object>) e.get("enumDefine")).get("items");
                if (items instanceof List) for (Object it : (List<Object>) items) {
                    if (!(it instanceof Map)) continue;
                    Map<String, Object> m = (Map<String, Object>) it;
                    if (m.get("value") instanceof Long && m.get("name") instanceof String)
                        enums.put(((Long) m.get("value")).intValue(), (String) m.get("name"));
                }
            }
            String structName = null;
            List<Field> fields = new ArrayList<>();
            if (e.get("structDefine") instanceof Map) {
                Map<String, Object> sd = (Map<String, Object>) e.get("structDefine");
                structName = sd.get("name") instanceof String ? (String) sd.get("name") : "struct";
                Object fs = sd.get("fields");
                if (fs instanceof List) for (Object f : (List<Object>) fs) {
                    if (!(f instanceof Map)) continue;
                    Map<String, Object> m = (Map<String, Object>) f;
                    fields.add(new Field(String.valueOf(m.get("name")), num(m.get("arrayLen")), num(m.get("type"))));
                }
            }
            out.add(new Signal((int) value, ((String) id.get("name")).trim(), e.get("module") instanceof String ? (String) e.get("module") : "",
                    Boolean.TRUE.equals(e.get("readOnly")), num(e.get("valueType")), Collections.unmodifiableMap(enums), structName,
                    Collections.unmodifiableList(fields)));
        }
        return new ApvpConfig(out);
    }

    private static int num(Object o) { return o instanceof Long ? ((Long) o).intValue() : o instanceof Double ? ((Double) o).intValue() : 0; }
}
