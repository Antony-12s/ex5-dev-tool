package com.ex5.devtool;

public final class LoadTraceMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

    public static void main(String[] args) {
        float[] a = LoadTraceMath.generate(44, LoadTraceMath.DEFAULT_SEED);
        float[] b = LoadTraceMath.generate(44, LoadTraceMath.DEFAULT_SEED);
        float[] c = LoadTraceMath.generate(44, 7L);
        check("generator gives the asked point count", a.length == 44);
        check("generator is deterministic", java.util.Arrays.equals(a, b));
        check("another seed gives another trace", !java.util.Arrays.equals(a, c));
        boolean inBand = true, moves = false;
        for (int i = 0; i < a.length; i++) {
            if (a[i] < 0.25f || a[i] > 0.65f) inBand = false;
            if (i > 0 && Math.abs(a[i] - a[i - 1]) > 0.005f) moves = true;
        }
        check("trace stays inside the mock's band", inBand);
        check("trace is not flat", moves);
        check("count below 2 is raised to 2", LoadTraceMath.generate(0, 1L).length == 2);

        float[] x = LoadTraceMath.xs(44);
        check("x spans the frame", x[0] == 0f && near(x[43], 260f));
        check("x step matches the mock (6.05)", near(x[1], 260f / 43f));

        float[] sx = {0f, 3f, 3f}, sy = {0f, 4f, 14f};
        float[] cum = LoadTraceMath.cumulative(sx, sy);
        check("arc length sums segments", near(cum[1], 5f) && near(cum[2], 15f));
        float[] out = new float[2];
        int i = LoadTraceMath.pointAt(sx, sy, cum, 1f / 6f, out);
        check("point at 1/6 is half of the first segment", i == 0 && near(out[0], 1.5f) && near(out[1], 2f));
        i = LoadTraceMath.pointAt(sx, sy, cum, 0.5f, out);
        check("point at half is on the second segment", i == 1 && near(out[0], 3f) && near(out[1], 6.5f));
        i = LoadTraceMath.pointAt(sx, sy, cum, 1f, out);
        check("point at 1 is the last vertex", i == 2 && near(out[1], 14f));
        i = LoadTraceMath.pointAt(sx, sy, cum, -1f, out);
        check("point below 0 is the first vertex", i == 0 && out[0] == 0f && out[1] == 0f);

        check("nothing drawn at phase 0", LoadTraceMath.drawnFraction(0f) == 0f);
        check("half drawn at 40%", near(LoadTraceMath.drawnFraction(0.4f), 0.5f));
        check("fully drawn at 80%", LoadTraceMath.drawnFraction(0.8f) == 1f);
        check("line opaque while drawing", LoadTraceMath.lineAlpha(0.5f) == 1f);
        check("line half faded at 86%", near(LoadTraceMath.lineAlpha(0.86f), 0.5f));
        check("line hidden after 92%", LoadTraceMath.lineAlpha(0.95f) == 0f);
        check("head half faded at 83%", near(LoadTraceMath.headAlpha(0.83f), 0.5f));
        check("head hidden after 86%", LoadTraceMath.headAlpha(0.9f) == 0f);
        check("static frame (80%) shows full line and head",
                LoadTraceMath.drawnFraction(0.8f) == 1f && LoadTraceMath.lineAlpha(0.8f) == 1f
                        && LoadTraceMath.headAlpha(0.8f) == 1f);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadTraceMathTest OK");
    }
}
