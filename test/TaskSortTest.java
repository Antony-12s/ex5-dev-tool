package com.ex5.devtool;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class TaskSortTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    static TaskStats.Row row(String pkg, String label, float cpu, long mem, long storage) {
        TaskStats.Row r = new TaskStats.Row();
        r.pkg = pkg;
        r.label = label;
        r.cpu = cpu;
        r.mem = mem;
        r.storage = storage;
        return r;
    }

    static TaskStats.Table table(TaskStats.Row... rows) {
        TaskStats.Table t = new TaskStats.Table();
        Collections.addAll(t.apps, rows);
        return t;
    }

    static String order(List<TaskStats.Row> rows) {
        StringBuilder b = new StringBuilder();
        for (TaskStats.Row r : rows) b.append(r.pkg);
        return b.toString();
    }

    static List<TaskStats.Row> sorted(java.util.Comparator<TaskStats.Row> c, TaskStats.Row... rows) {
        List<TaskStats.Row> l = new ArrayList<>();
        Collections.addAll(l, rows);
        Collections.sort(l, c);
        return l;
    }

    public static void main(String[] args) {
        TaskStats.Row a = row("a", "Alpha", 5f, 100, 30), b = row("b", "Bravo", 20f, 50, 10), c = row("c", "Charlie", 1f, 300, -1);

        check("CPU: biggest first", order(sorted(TaskStats.byColumn(TaskStats.SortBy.CPU), a, b, c)).equals("bac"));
        check("Memory: biggest first", order(sorted(TaskStats.byColumn(TaskStats.SortBy.MEMORY), a, b, c)).equals("cab"));
        check("Storage: biggest first, no value last", order(sorted(TaskStats.byColumn(TaskStats.SortBy.STORAGE), a, b, c)).equals("abc"));
        check("Name: A to Z", order(sorted(TaskStats.byColumn(TaskStats.SortBy.NAME), c, b, a)).equals("abc"));
        TaskStats.Row tie = row("t", "Alpha2", 5f, 100, 30);
        check("a tie falls back to the name", order(sorted(TaskStats.byColumn(TaskStats.SortBy.CPU), tie, a)).equals("at"));

        // frozen order: values change, positions do not
        TaskStats.Table first = table(b, a, c);   // already in the order the table was first built
        Map<String, Integer> rank = TaskStats.rerank(new HashMap<>(), first);
        check("first order is frozen as ranks", rank.get("b") == 0 && rank.get("a") == 1 && rank.get("c") == 2);
        TaskStats.Row a2 = row("a", "Alpha", 90f, 100, 30), b2 = row("b", "Bravo", 1f, 50, 10), c2 = row("c", "Charlie", 40f, 300, -1);
        check("numbers changed, positions kept", order(sorted(TaskStats.byRank(rank), a2, c2, b2)).equals("bac"));

        // a new app joins at the end and the others stay
        TaskStats.Row d = row("d", "Delta", 99f, 999, 99);
        check("new app goes last", order(sorted(TaskStats.byRank(rank), d, a2, b2, c2)).equals("bacd"));
        TaskStats.Table withNew = table(b2, a2, c2, d);
        TaskStats.extendRank(rank, withNew);
        check("extendRank gives the new app the next place", rank.get("d") == 3 && rank.get("b") == 0);
        TaskStats.Row e = row("e", "Echo", 1f, 1, 1);
        check("two new apps at once keep name order after the old ones",
                order(sorted(TaskStats.byRank(rank), e, row("f", "Foxtrot", 1f, 1, 1), a2, b2, c2, d)).equals("bacdef"));

        // a header click re-ranks from the sorted table; hidden packages stay after, in their old order
        Map<String, Integer> old = new HashMap<>();
        old.put("x", 0); old.put("y", 1); old.put("a", 2); old.put("b", 3);
        TaskStats.Table filtered = table(b2, a2);   // a filter hides x and y; sorted by the clicked column: b then a
        Map<String, Integer> re = TaskStats.rerank(old, filtered);
        check("click re-ranks the visible rows", re.get("b") == 0 && re.get("a") == 1);
        check("hidden packages keep their relative order after", re.get("x") == 2 && re.get("y") == 3);

        // v4 row text and soft heat pills
        TaskStats.Row g = row("com.catfish.hud", "HUD", 1f, 1, 1);
        g.group = true;
        TaskStats.Row g11 = row("com.catfish.hud", "HUD", 1f, 1, 1); g11.user = 11; g11.child = true;
        TaskStats.Row g0 = row("com.catfish.hud", "HUD", 1f, 1, 1); g0.user = 0; g0.child = true;
        g.children.add(g11); g.children.add(g0);
        check("group line lists its users ascending", "Users 0 + 11".equals(TaskStats.userLine(g)));
        TaskStats.Row sys = row("com.android.bluetooth", "Bluetooth", 1f, 1, 1); sys.user = 0; sys.system = true;
        check("system line", "System \u00b7 user 0".equals(TaskStats.userLine(sys)));
        TaskStats.Row self = row("com.ex5.devtool", "EX5 Dev Tool", 1f, 1, 1); self.user = 11; self.self = true;
        check("own row says this app", "User 11 \u00b7 this app".equals(TaskStats.userLine(self)));
        check("heat steps: none, light, mid, strong", TaskStats.heatStep(0f, 10f) == 0 && TaskStats.heatStep(0.2f, 10f) == 0
                && TaskStats.heatStep(1f, 10f) == 1 && TaskStats.heatStep(3f, 10f) == 2 && TaskStats.heatStep(9f, 10f) == 3
                && TaskStats.heatStep(Float.NaN, 10f) == 0 && TaskStats.heatStep(5f, 0f) == 0);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("TaskSortTest OK");
    }
}
