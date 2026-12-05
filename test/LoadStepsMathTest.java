package com.ex5.devtool;

public final class LoadStepsMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    public static void main(String[] args) {
        int P = LoadStepsMath.PENDING, A = LoadStepsMath.ACTIVE, D = LoadStepsMath.DONE;

        int[] s = LoadStepsMath.fresh(4);
        check("new list is all pending", s.length == 4 && LoadStepsMath.count(s, P) == 4);
        check("negative count gives an empty list", LoadStepsMath.fresh(-2).length == 0);

        int[] s2 = LoadStepsMath.withState(s, 1, A);
        check("set state changes only that step", s2[1] == A && s2[0] == P && s2[2] == P);
        check("set state does not change the input", s[1] == P);
        check("out of range index is ignored", java.util.Arrays.equals(LoadStepsMath.withState(s, 9, D), s));
        check("negative index is ignored", java.util.Arrays.equals(LoadStepsMath.withState(s, -1, D), s));
        check("unknown state is ignored", java.util.Arrays.equals(LoadStepsMath.withState(s, 0, 7), s));

        int[] a = LoadStepsMath.advance(new int[] {A, P, P, P}, 0);
        check("advance marks done and the next one active", a[0] == D && a[1] == A && a[2] == P);
        int[] b = LoadStepsMath.advance(new int[] {D, A, A, P}, 1);
        check("advance leaves a later active step alone", b[1] == D && b[2] == A && b[3] == P);
        int[] c = LoadStepsMath.advance(new int[] {D, D, D, A}, 3);
        check("advance on the last step finishes the list", LoadStepsMath.allDone(c));
        int[] e = LoadStepsMath.advance(new int[] {D, D, P}, 0);
        check("advance skips done steps and activates the next pending", e[2] == A);
        check("advance out of range is a no-op", java.util.Arrays.equals(LoadStepsMath.advance(new int[] {A, P}, 5), new int[] {A, P}));

        check("any active", LoadStepsMath.anyActive(new int[] {D, A, P}));
        check("no active", !LoadStepsMath.anyActive(new int[] {D, P, P}));
        check("empty list is not all done", !LoadStepsMath.allDone(new int[0]));
        check("first active index", LoadStepsMath.firstActive(new int[] {D, D, A, A}) == 2);
        check("first active is -1 when none", LoadStepsMath.firstActive(new int[] {P}) == -1);

        check("spin 0 at fraction 0", LoadStepsMath.spinDegrees(0f) == 0f);
        check("spin 180 at half", LoadStepsMath.spinDegrees(0.5f) == 180f);
        check("spin wraps above 1", Math.abs(LoadStepsMath.spinDegrees(1.25f) - 90f) < 1e-3f);

        String[] labels = {"Root helper ready", "Reading the app list", "Measuring app sizes", "Reading the USB drive"};
        check("describe the mock frame",
                LoadStepsMath.describe(labels, new int[] {D, D, A, P}).equals("Loading, step 3 of 4: Measuring app sizes. 2 of 4 done."));
        check("describe all done", LoadStepsMath.describe(labels, new int[] {D, D, D, D}).equals("Loaded, 4 of 4 done."));
        check("describe with nothing active", LoadStepsMath.describe(labels, new int[] {P, P, P, P}).equals("Loading. 0 of 4 done."));
        check("describe empty list", LoadStepsMath.describe(new String[0], new int[0]).equals("Loading"));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadStepsMathTest OK");
    }
}
