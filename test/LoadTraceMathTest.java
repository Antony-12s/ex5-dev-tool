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

        // strokes follow the drawn size (260 x 110 frame plus a 12-unit margin)
        check("mock values in viewBox units", LoadTraceMath.LINE_W == 2.5f && LoadTraceMath.GRID_W == 1f
                && LoadTraceMath.HEAD_R == 5f && LoadTraceMath.RING_W == 4f && LoadTraceMath.GLOW == 14f
                && LoadTraceMath.MARGIN == 12f);
        check("fit scale is 1 at the frame plus margin", near(LoadTraceMath.fitScale(284f, 134f), 1f));
        check("fit scale is the mock's 1.2 at 1.2 x", near(LoadTraceMath.fitScale(284f * 1.2f, 134f * 1.2f), 1.2f));
        check("fit scale uses the tighter side", near(LoadTraceMath.fitScale(568f, 134f), 1f)
                && near(LoadTraceMath.fitScale(284f, 402f), 1f));
        check("fit scale is 0 for an empty view", LoadTraceMath.fitScale(0f, 100f) == 0f
                && LoadTraceMath.fitScale(100f, -1f) == 0f);
        float s2 = LoadTraceMath.fitScale(568f, 268f);
        check("trace line doubles in a twice-as-big view", near(LoadTraceMath.px(LoadTraceMath.LINE_W, s2), 5f));
        check("grid lines double in a twice-as-big view", near(LoadTraceMath.px(LoadTraceMath.GRID_W, s2), 2f));
        check("head dot and glow double in a twice-as-big view", near(LoadTraceMath.px(LoadTraceMath.HEAD_R, s2), 10f)
                && near(LoadTraceMath.px(LoadTraceMath.GLOW, s2), 28f));
        float car = LoadTraceMath.fitScale(1100f, 300f); // a wide graph area: height decides
        check("wide area scales by height", near(car, 300f / 134f)
                && near(LoadTraceMath.px(LoadTraceMath.LINE_W, car) / LoadTraceMath.px(LoadTraceMath.GRID_W, car), 2.5f));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadTraceMathTest OK");
    }
}
