package com.ex5.devtool;

public final class LoadSpinnerMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 1e-3f;
    }

    public static void main(String[] args) {
        check("ring and dot periods match the mock", LoadSpinnerMath.RING_PERIOD_MS == 900 && LoadSpinnerMath.DOTS_PERIOD_MS == 1100
                && LoadSpinnerMath.DOT_DELAY_MS == 160);

        check("ring rotation starts at 0", near(LoadSpinnerMath.ringRotation(0f), 0f));
        check("ring rotation is linear", near(LoadSpinnerMath.ringRotation(0.25f), 90f));
        check("ring rotation wraps past 1", near(LoadSpinnerMath.ringRotation(1.5f), 180f));
        check("moving ring shows the top quarter", LoadSpinnerMath.ringSweep(false) == 90f);
        check("reduced motion ring shows top and right", LoadSpinnerMath.ringSweep(true) == 180f);
        check("arc starts on the upper left diagonal", LoadSpinnerMath.RING_ARC_START == -135f);
        check("ring radius sits on the stroke centre", LoadSpinnerMath.ringRadius(56, 5) == 25.5f);
        check("ring radius never negative", LoadSpinnerMath.ringRadius(2, 5) == 0f);

        check("ease-in-out ends", LoadSpinnerMath.easeInOut(0f) == 0f && LoadSpinnerMath.easeInOut(1f) == 1f);
        check("ease-in-out middle is half", near(LoadSpinnerMath.easeInOut(0.5f), 0.5f));
        check("ease-in-out is slow at the start", LoadSpinnerMath.easeInOut(0.1f) < 0.05f);
        check("ease-in-out is symmetric", near(LoadSpinnerMath.easeInOut(0.2f) + LoadSpinnerMath.easeInOut(0.8f), 1f));
        check("ease-in-out clamps", LoadSpinnerMath.easeInOut(-1f) == 0f && LoadSpinnerMath.easeInOut(2f) == 1f);
        boolean mono = true;
        float prev = 0f;
        for (int i = 1; i <= 100; i++) { float v = LoadSpinnerMath.easeInOut(i / 100f); if (v < prev) mono = false; prev = v; }
        check("ease-in-out never goes backwards", mono);

        check("first dot rests at 0 ms", near(LoadSpinnerMath.dotBounce(0, 0), 0f));
        check("first dot tops out at 40% (440 ms)", near(LoadSpinnerMath.dotBounce(440, 0), 1f));
        check("first dot is back down at 80% (880 ms)", near(LoadSpinnerMath.dotBounce(880, 0), 0f));
        check("first dot rests between 80% and 100%", LoadSpinnerMath.dotBounce(1000, 0) == 0f);
        check("second dot tops out 160 ms later", near(LoadSpinnerMath.dotBounce(600, 1), 1f));
        check("third dot tops out 320 ms later", near(LoadSpinnerMath.dotBounce(760, 2), 1f));
        check("third dot wraps into the previous loop at 0 ms", near(LoadSpinnerMath.dotBounce(0, 2),
                LoadSpinnerMath.dotBounce(1100 - 320, 0)));
        check("bounce repeats every period", near(LoadSpinnerMath.dotBounce(300, 1), LoadSpinnerMath.dotBounce(300 + 1100 * 7, 1)));
        check("rise is half way at 20%", near(LoadSpinnerMath.dotBounce(220, 0), 0.5f));

        check("dot alpha at rest is .35", near(LoadSpinnerMath.dotAlpha(0f), 0.35f));
        check("dot alpha at the top is 1", near(LoadSpinnerMath.dotAlpha(1f), 1f));
        check("dot alpha clamps", near(LoadSpinnerMath.dotAlpha(3f), 1f) && near(LoadSpinnerMath.dotAlpha(-1f), 0.35f));

        check("dot row width is 3 dots + 2 gaps", LoadSpinnerMath.dotsWidth(9, 6) == 39);
        check("dot row height leaves room for the hop", LoadSpinnerMath.dotsHeight(9, 9) == 18);
        check("dot row fits in a 48 dp button", LoadSpinnerMath.dotsHeight(9, 9) < 48);
        check("dot centres step by dot + gap", LoadSpinnerMath.dotCenterX(0, 9, 6) == 4.5f && LoadSpinnerMath.dotCenterX(2, 9, 6) == 34.5f);

        check("float ring radius sits on the stroke centre", LoadSpinnerMath.ringRadius(28f, 2.5f) == 12.75f);
        check("ring stroke as set at the set size", LoadSpinnerMath.ringStroke(56, 56, 5) == 5f);
        check("bigger area does not enlarge the ring or its stroke", LoadSpinnerMath.ringStroke(80, 56, 5) == 5f);
        check("smaller drawn ring keeps the stroke ratio", near(LoadSpinnerMath.ringStroke(28, 56, 5), 2.5f)
                && near(LoadSpinnerMath.ringStroke(15, 30, 5), 2.5f));
        check("shrunk stroke never under 1 px", LoadSpinnerMath.ringStroke(4, 56, 5) == 1f
                && LoadSpinnerMath.ringStroke(0, 56, 5) == 1f);
        check("zero set size keeps the stroke", LoadSpinnerMath.ringStroke(10, 0, 3) == 3f);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadSpinnerMathTest OK");
    }
}
