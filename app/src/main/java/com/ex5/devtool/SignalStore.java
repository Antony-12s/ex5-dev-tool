package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Live table behind the Signal Explorer: latest reading per (property, area), when each last changed, an optional
 * "before" snapshot for diffing, and filtering. Thread-safe (the VHAL thread writes, the UI thread reads).
 */
public final class SignalStore {
    public static final class Row {
        public final long key;
        public final int prop;
        public final int area;
        public final int status;
        public final String name;
        public final String display;
        public final String snapshot;          // snapshot text, null when there is no snapshot or the key was absent
        public final boolean changedSnapshot;  // differs from (or missing in) the snapshot
        public final long changedAtMs;         // last time the text changed, 0 if it never changed after first sight
        public final boolean pinned;
        public final long updatedAtMs;         // first sight or last change of the text, whichever is later

        Row(long key, int prop, int area, int status, String name, String display, String snapshot,
            boolean changedSnapshot, long changedAtMs, boolean pinned, long updatedAtMs) {
            this.key = key;
            this.prop = prop;
            this.area = area;
            this.status = status;
            this.name = name;
            this.display = display;
            this.snapshot = snapshot;
            this.changedSnapshot = changedSnapshot;
            this.changedAtMs = changedAtMs;
            this.pinned = pinned;
            this.updatedAtMs = updatedAtMs;
        }
    }

    private static final class Entry {
        int prop, area, status;
        String display;
        long changedAtMs, updatedAtMs;
    }

    private final Map<Long, Entry> live = new TreeMap<>();
    private Map<Long, String> snapshot;
    private long snapshotAtMs;

    public void update(VhalCodec.Value value, long nowMs) {
        update(value.key(), value.prop, value.area, value.status, value.display(), nowMs);
    }

    /** Source-neutral entry point (APVP rows use key = id, area 0, status 0). */
    public synchronized void update(long key, int prop, int area, int status, String text, long nowMs) {
        Entry entry = live.get(key);
        if (entry == null) {
            entry = new Entry();
            entry.updatedAtMs = nowMs;
            live.put(key, entry);
        } else if (!entry.display.equals(text)) {
            entry.changedAtMs = nowMs;
            entry.updatedAtMs = nowMs;
        }
        entry.prop = prop;
        entry.area = area;
        entry.status = status;
        entry.display = text;
    }

    public synchronized void clear() {
        live.clear();
        snapshot = null;
        snapshotAtMs = 0;
    }

    public synchronized int size() { return live.size(); }

    public synchronized void takeSnapshot(long nowMs) {
        snapshot = new HashMap<>();
        for (Map.Entry<Long, Entry> e : live.entrySet()) snapshot.put(e.getKey(), e.getValue().display);
        snapshotAtMs = nowMs;
    }

    public synchronized void clearSnapshot() {
        snapshot = null;
        snapshotAtMs = 0;
    }

    public synchronized boolean hasSnapshot() { return snapshot != null; }

    public synchronized long snapshotAtMs() { return snapshotAtMs; }

    /** Count of rows that differ from the snapshot right now (0 without a snapshot). */
    public synchronized int changedSinceSnapshot() {
        if (snapshot == null) return 0;
        int count = 0;
        for (Map.Entry<Long, Entry> e : live.entrySet()) {
            if (!e.getValue().display.equals(snapshot.get(e.getKey()))) count++;
        }
        return count;
    }

    /**
     * Rows for display: pinned first, then by property id and area. {@code filter} matches the name, the hex id (with or
     * without 0x), the decimal id or the value, case-insensitively. {@code onlyChanged} keeps rows that differ from the snapshot, or,
     * with no snapshot, rows that changed at least once since first seen.
     */
    public List<Row> rows(VhalNames names, String filter, boolean onlyChanged, Set<Long> pinned) {
        return rows((java.util.function.IntFunction<String>) names::name, filter, onlyChanged, pinned);
    }

    public synchronized List<Row> rows(java.util.function.IntFunction<String> names, String filter, boolean onlyChanged, Set<Long> pinned) {
        String needle = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        List<Row> out = new ArrayList<>();
        for (Map.Entry<Long, Entry> e : live.entrySet()) {
            Entry entry = e.getValue();
            String name = names.apply(entry.prop);
            if (name == null) name = "";
            String saved = snapshot == null ? null : snapshot.get(e.getKey());
            boolean changed = snapshot != null && !entry.display.equals(saved);
            if (onlyChanged && !(snapshot != null ? changed : entry.changedAtMs > 0)) continue;
            if (!needle.isEmpty() && !matches(needle, name, entry.prop, entry.display)) continue;
            out.add(new Row(e.getKey(), entry.prop, entry.area, entry.status, name, entry.display, saved, changed,
                    entry.changedAtMs, pinned != null && pinned.contains(e.getKey()), entry.updatedAtMs));
        }
        Collections.sort(out, (a, b) -> a.pinned != b.pinned ? (a.pinned ? -1 : 1) : Long.compare(a.key, b.key));
        return out;
    }

    private static boolean matches(String needle, String name, int prop, String display) {
        String hex = String.format(Locale.US, "%08x", prop);
        return name.toLowerCase(Locale.ROOT).contains(needle)
                || hex.contains(needle.startsWith("0x") ? needle.substring(2) : needle)
                || Integer.toUnsignedString(prop).contains(needle)
                || display.toLowerCase(Locale.ROOT).contains(needle);
    }
}
