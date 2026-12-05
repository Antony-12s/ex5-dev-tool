package com.ex5.devtool;

public final class LoadSkeletonMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 1e-3f; }

    public static void main(String[] args) {
        check("ease-in-out starts at 0", LoadSkeletonMath.easeInOut(0f) == 0f);
        check("ease-in-out ends at 1", LoadSkeletonMath.easeInOut(1f) == 1f);
        check("ease-in-out is half way at the middle", near(LoadSkeletonMath.easeInOut(0.5f), 0.5f));
        check("ease-in-out is slow at the start", LoadSkeletonMath.easeInOut(0.1f) < 0.1f);
        check("ease-in-out is symmetric", near(LoadSkeletonMath.easeInOut(0.25f), 1f - LoadSkeletonMath.easeInOut(0.75f)));
        check("ease-in-out clamps outside 0..1", LoadSkeletonMath.easeInOut(-1f) == 0f && LoadSkeletonMath.easeInOut(2f) == 1f);
        // CSS ease-in-out at x = 0.25 is about 0.1291 (known value of cubic-bezier(.42,0,.58,1))
        check("ease-in-out matches CSS at 0.25", Math.abs(LoadSkeletonMath.easeInOut(0.25f) - 0.1291f) < 2e-3f);
        boolean mono = true;
        float prev = 0f;
        for (int i = 1; i <= 100; i++) {
            float v = LoadSkeletonMath.easeInOut(i / 100f);
            if (v < prev) mono = false;
            prev = v;
        }
        check("ease-in-out never goes backwards", mono);

        check("shine starts one block width to the left", LoadSkeletonMath.shimmerOffset(0f) == -1f);
        check("shine is centred on the block half way", near(LoadSkeletonMath.shimmerOffset(0.5f), 0f));
        check("shine ends one block width to the right", near(LoadSkeletonMath.shimmerOffset(0.9999f), 1f));
        check("shine phase wraps for the next sweep", near(LoadSkeletonMath.shimmerOffset(1.25f), LoadSkeletonMath.shimmerOffset(0.25f)));

        check("row title widths follow the mock", LoadSkeletonMath.lineAFraction(0) == 0.55f && LoadSkeletonMath.lineAFraction(1) == 0.42f
                && LoadSkeletonMath.lineAFraction(2) == 0.62f && LoadSkeletonMath.lineAFraction(3) == 0.48f);
        check("row widths repeat after 4 rows", LoadSkeletonMath.lineAFraction(5) == 0.42f && LoadSkeletonMath.lineBFraction(6) == 0.28f);
        check("subtitle widths follow the mock", LoadSkeletonMath.lineBFraction(0) == 0.35f && LoadSkeletonMath.lineBFraction(2) == 0.28f);

        check("negative rows clamp to 0", LoadSkeletonMath.clampRows(-3) == 0);
        check("huge row count is capped", LoadSkeletonMath.clampRows(10_000) == LoadSkeletonMath.MAX_ROWS);
        check("row height is the icon in the mock (36 > 11+7+9)", LoadSkeletonMath.rowHeight(36, 11, 7, 9, 11) == 36);
        check("row height grows for tall text lines", LoadSkeletonMath.rowHeight(20, 14, 8, 12, 11) == 34);
        check("4 mock rows are 4*36 + 3*12 tall", LoadSkeletonMath.listHeight(4, 36, 12) == 180);
        check("1 row has no trailing gap", LoadSkeletonMath.listHeight(1, 36, 12) == 36);
        check("0 rows take no height", LoadSkeletonMath.listHeight(0, 36, 12) == 0);
        check("text column is what the icon, chip and gaps leave", LoadSkeletonMath.textColumnWidth(400, 36, 12, 46) == 294);
        check("text column never goes negative", LoadSkeletonMath.textColumnWidth(50, 36, 12, 46) == 0);
        check("radius 8 on an 11 high bar is a pill", LoadSkeletonMath.cornerRadius(8f, 11f) == 5.5f);
        check("radius 8 on a 36 high block stays 8", LoadSkeletonMath.cornerRadius(8f, 36f) == 8f);

        check("animates when everything allows it", LoadSkeletonMath.shouldAnimate(true, true, true, true, true));
        check("reduced motion gives the static frame", !LoadSkeletonMath.shouldAnimate(true, true, true, true, false));
        check("hidden window stops movement", !LoadSkeletonMath.shouldAnimate(true, true, false, true, true));
        check("hidden view stops movement", !LoadSkeletonMath.shouldAnimate(true, true, true, false, true));
        check("detached view stops movement", !LoadSkeletonMath.shouldAnimate(true, false, true, true, true));
        check("stop() wins", !LoadSkeletonMath.shouldAnimate(false, true, true, true, true));
        check("shine is white at 8 percent", LoadSkeletonMath.SHINE_COLOR == 0x14ffffff);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadSkeletonMathTest OK");
    }
}
