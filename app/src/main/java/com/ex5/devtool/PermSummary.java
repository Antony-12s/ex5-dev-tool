package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Read-only view model for the Permissions page: per-app counts, filtering and sorting. No Android APIs. */
public final class PermSummary {
    public static final class Perm {
        public final String name;
        public final boolean granted;
        public final boolean dangerous;
        public Perm(String name, boolean granted, boolean dangerous) { this.name = name; this.granted = granted; this.dangerous = dangerous; }
        /** android.permission.CAMERA -> CAMERA; vendor names keep their package. */
        public String shortName() { return name.startsWith("android.permission.") ? name.substring(19) : name; }
    }

    public static final class App {
        public final String pkg;
        public final String label;
        public final boolean system;
        public final List<Perm> perms;
        public final int granted, denied, dangerousGranted;

        public App(String pkg, String label, boolean system, List<Perm> perms) {
            this.pkg = pkg; this.label = label == null || label.isEmpty() ? pkg : label; this.system = system;
            List<Perm> sorted = new ArrayList<>(perms);
            // granted dangerous first, then granted, then denied; alphabetical inside each group
            Collections.sort(sorted, (a, b) -> rank(a) != rank(b) ? rank(a) - rank(b) : a.shortName().compareToIgnoreCase(b.shortName()));
            this.perms = Collections.unmodifiableList(sorted);
            int g = 0, d = 0, dg = 0;
            for (Perm p : perms) { if (p.granted) { g++; if (p.dangerous) dg++; } else d++; }
            granted = g; denied = d; dangerousGranted = dg;
        }

        private static int rank(Perm p) { return p.granted ? (p.dangerous ? 0 : 1) : 2; }
    }

    private PermSummary() {}

    /**
     * Apps to show: user apps only unless {@code includeSystem}; {@code query} matches label, package or any permission
     * name. Apps holding dangerous permissions come first, then by label.
     */
    public static List<App> filter(List<App> apps, String query, boolean includeSystem) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<App> out = new ArrayList<>();
        for (App a : apps) {
            if (a.system && !includeSystem) continue;
            if (!q.isEmpty() && !matches(a, q)) continue;
            out.add(a);
        }
        Collections.sort(out, (a, b) -> a.dangerousGranted != b.dangerousGranted ? b.dangerousGranted - a.dangerousGranted
                : a.label.compareToIgnoreCase(b.label));
        return out;
    }

    private static boolean matches(App a, String q) {
        if (a.label.toLowerCase(Locale.ROOT).contains(q) || a.pkg.toLowerCase(Locale.ROOT).contains(q)) return true;
        for (Perm p : a.perms) if (p.name.toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }
}
