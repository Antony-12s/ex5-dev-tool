package com.ex5.devtool;

import java.util.List;
import java.util.Locale;

/**
 * Writes the Signal Explorer rows in the 22-column layout the EVCC app exports, so existing tooling can open it.
 * Columns we cannot know (group, area name, description, options, write history) stay empty: this tool never writes
 * to the car. Values come from {@link VhalCodec.Value#display()}, so strings, bytes and mixed values (VIN, ...) are
 * only labelled by type, never exported.
 */
public final class SignalCsv {
    public static final String HEADER = "ID,Hex,Group,AreaType,DataType,Name,AreaID,AreaName,Access,ChangeMode,Type,Value,"
            + "OptionDesc,Description,Options,Changed,PreviousValue,LastWriteResult,LastWriteTime,LastWriteValue,"
            + "LastWriteError,Note";

    private SignalCsv() {}

    public static String build(List<SignalStore.Row> rows, VhalNames names, boolean hasSnapshot) {
        StringBuilder out = new StringBuilder(HEADER).append("\r\n");
        for (SignalStore.Row row : rows) {
            VhalNames.Info info = names.info(row.prop);
            String dataType = VhalNames.dataTypeName(row.prop);
            String name = row.name.isEmpty() ? String.format(Locale.US, "UNKNOWN_%08x", row.prop) : row.name;
            String note = row.status == 0 ? "" : "status=" + row.status + (row.status == 1 ? " (UNAVAILABLE)" : row.status == 2 ? " (ERROR)" : "");
            String[] cols = {
                    Integer.toUnsignedString(row.prop),
                    VhalNames.hex(row.prop),
                    "",
                    VhalNames.areaTypeName(row.prop),
                    dataType,
                    name,
                    Integer.toString(row.area),
                    "",
                    info == null ? "" : VhalNames.accessName(info.access),
                    info == null ? "" : VhalNames.changeModeName(info.changeMode),
                    dataType,
                    row.display,
                    "", "", "",
                    hasSnapshot ? String.valueOf(row.changedSnapshot) : "",
                    hasSnapshot && row.changedSnapshot && row.snapshot != null ? row.snapshot : "",
                    "", "", "", "",
                    note
            };
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) out.append(',');
                out.append(escape(cols[i]));
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    /** APVP rows in the same 22 columns: Group = module, Type = value type, OptionDesc = enum item, Options = enum list. */
    public static String buildApvp(List<SignalStore.Row> rows, ApvpConfig config, boolean hasSnapshot) {
        StringBuilder out = new StringBuilder(HEADER).append("\r\n");
        for (SignalStore.Row row : rows) {
            ApvpConfig.Signal s = config.byId(row.prop);
            if (s == null || s.isPrivate()) continue;
            String option = "";
            StringBuilder options = new StringBuilder();
            for (java.util.Map.Entry<Integer, String> e : s.enums.entrySet()) {
                if (options.length() > 0) options.append(';');
                options.append(e.getKey()).append('=').append(e.getValue().trim());
            }
            int open = row.display.indexOf(" (");
            if (!s.enums.isEmpty() && open > 0 && row.display.endsWith(")")) option = row.display.substring(open + 2, row.display.length() - 1);
            String[] cols = {
                    Integer.toString(s.id), String.format(Locale.US, "0x%08X", s.id), s.module, "", s.typeName(), s.name, "0", "",
                    s.readOnly ? "READ" : "READ_WRITE", "", s.typeName(), row.display, option, "", options.toString(),
                    hasSnapshot ? String.valueOf(row.changedSnapshot) : "",
                    hasSnapshot && row.changedSnapshot && row.snapshot != null ? row.snapshot : "",
                    "", "", "", "",
                    row.display.startsWith("[") && row.display.endsWith(" bytes]") ? "struct size mismatch" : ""
            };
            for (int i = 0; i < cols.length; i++) {
                if (i > 0) out.append(',');
                out.append(escape(cols[i]));
            }
            out.append("\r\n");
        }
        return out.toString();
    }

    static String escape(String value) {
        if (value.indexOf(',') < 0 && value.indexOf('"') < 0 && value.indexOf('\n') < 0 && value.indexOf('\r') < 0) return value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
