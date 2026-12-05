package com.ex5.devtool;

public final class LoadLineMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

    public static void main(String[] args) {
        check("ease starts at 0", LoadLineMath.ease(0f) == 0f);
        check("ease ends at 1", LoadLineMath.ease(1f) == 1f);
        check("linear bezier is identity", near(LoadLineMath.cubicBezier(0f, 0f, 1f, 1f, 0.3f), 0.3f));
        // cubic-bezier(.4,0,.2,1) at x=0.5 is about 0.7746 (Material standard curve)
        check("standard curve mid value", Math.abs(LoadLineMath.ease(0.5f) - 0.7746f) < 0.003f);
        boolean mono = true;
        float prev = 0f;
        for (int i = 1; i <= 100; i++) {
            float v = LoadLineMath.ease(i / 100f);
            if (v < prev - 1e-5f) mono = false;
            prev = v;
        }
        check("ease never goes backwards", mono);

        check("segment starts one width left of the track", near(LoadLineMath.segmentLeft(0f), -0.38f));
        check("segment ends at 260% of its width", near(LoadLineMath.segmentLeft(0.99999f), 0.38f * 2.6f));
        check("second segment lags 0.7 s of 1.5 s",
                near(LoadLineMath.segmentPhase(1, 0.5f), 0.5f - 700f / 1500f));
        check("second segment phase wraps", near(LoadLineMath.segmentPhase(1, 0.1f), 1.1f - 700f / 1500f));
        check("wrap of 1 is 0", LoadLineMath.wrap(1f) == 0f);

        float[] s = new float[2];
        check("segment 0 is off-track at phase 0", !LoadLineMath.visibleSpan(0, 0f, s));
        check("segment 0 is on the track mid cycle", LoadLineMath.visibleSpan(0, 0.3f, s) && s[1] - s[0] > 0.37f);
        check("segment span is unclipped", LoadLineMath.visibleSpan(0, 0.05f, s) && s[0] < 0f);
        check("segment 0 ends as a sliver at the right edge (mock: 260%)",
                LoadLineMath.visibleSpan(0, 0.99999f, s) && s[0] > 0.98f);
        check("static frame is centred", near(LoadLineMath.STATIC_LEFT + LoadLineMath.SEGMENT_WIDTH / 2f, 0.5f));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadLineMathTest OK");
    }
}
