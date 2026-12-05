package com.ex5.devtool;

public final class LoadCursorMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 1e-3f;
    }

    public static void main(String[] args) {
        check("caret on at 0 ms", LoadCursorMath.caretVisible(0));
        check("caret on at 499 ms", LoadCursorMath.caretVisible(499));
        check("caret off at 500 ms", !LoadCursorMath.caretVisible(500));
        check("caret off at 999 ms", !LoadCursorMath.caretVisible(999));
        check("caret on again at 1000 ms", LoadCursorMath.caretVisible(1000));
        check("caret handles negative time", LoadCursorMath.caretVisible(-600));

        check("pulse starts at .35", near(LoadCursorMath.pulseAlpha(0), 0.35f));
        check("pulse peaks at 1 half way", near(LoadCursorMath.pulseAlpha(700), 1f));
        check("pulse is back at .35 after a period", near(LoadCursorMath.pulseAlpha(1400), 0.35f));
        check("pulse is symmetric", near(LoadCursorMath.pulseAlpha(350), LoadCursorMath.pulseAlpha(1050)));
        check("pulse quarter is half way (ease-in-out is symmetric)", near(LoadCursorMath.pulseAlpha(350), 0.675f));
        check("pulse eases in (slow start)", LoadCursorMath.pulseAlpha(70) < 0.35f + 0.65f * 0.2f);

        check("seamless shared loop: 7 s holds whole blinks", LoadCursorMath.CLOCK_PERIOD_MS % LoadCursorMath.BLINK_PERIOD_MS == 0);
        check("seamless shared loop: 7 s holds whole pulses", LoadCursorMath.CLOCK_PERIOD_MS % LoadCursorMath.PULSE_PERIOD_MS == 0);
        check("clock at half the loop", LoadCursorMath.clockMs(0.5f) == 3500);
        check("clock wraps above 1", LoadCursorMath.clockMs(1.0f) == 0);

        check("new line is invisible", LoadCursorMath.lineAlpha(0) == 0f);
        check("line from the future is invisible", LoadCursorMath.lineAlpha(-5) == 0f);
        check("line fully shown at 200 ms", LoadCursorMath.lineAlpha(200) == 1f);
        check("line fade is part way at 100 ms", LoadCursorMath.lineAlpha(100) > 0.5f && LoadCursorMath.lineAlpha(100) < 1f);

        check("bezier linear is identity", near(LoadCursorMath.cubicBezier(0f, 0f, 1f, 1f, 0.3f), 0.3f));
        check("css ease at 0.5 is about .8024", Math.abs(LoadCursorMath.cubicBezier(0.25f, 0.1f, 0.25f, 1f, 0.5f) - 0.8024f) < 2e-3f);
        check("bezier clamps below 0", LoadCursorMath.cubicBezier(0.42f, 0f, 0.58f, 1f, -1f) == 0f);
        check("bezier clamps above 1", LoadCursorMath.cubicBezier(0.42f, 0f, 0.58f, 1f, 2f) == 1f);

        check("keep all when under the limit", LoadCursorMath.firstKept(3, 5) == 0);
        check("keep newest when over the limit", LoadCursorMath.firstKept(8, 5) == 3);
        check("limit 0 keeps all", LoadCursorMath.firstKept(8, 0) == 0);

        check("describe the mock frame",
                LoadCursorMath.describe("> waiting for the first signal", "Live \u00b7 nothing yet", true)
                        .equals("waiting for the first signal. Live, nothing yet"));
        check("describe without the live row", LoadCursorMath.describe("VHAL service found", "Live", false).equals("VHAL service found"));
        check("describe with no lines", LoadCursorMath.describe(null, "Live", true).equals("Live"));
        check("describe nothing", LoadCursorMath.describe(null, null, false).equals("Loading"));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadCursorMathTest OK");
    }
}
