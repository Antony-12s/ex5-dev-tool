package com.ex5.devtool;

public final class LoadRadarMathTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static boolean near(float a, float b) { return Math.abs(a - b) < 0.02f; }

    public static void main(String[] args) {
        check("sweep starts at 12 o'clock", LoadRadarMath.sweepDegrees(0) == 0f);
        check("sweep is a quarter turn after 600 ms", near(LoadRadarMath.sweepDegrees(600), 90f));
        check("sweep wraps every 2.4 s", near(LoadRadarMath.sweepDegrees(2400 + 1200), 180f));
        check("sweep handles a negative time", near(LoadRadarMath.sweepDegrees(-600), 270f));

        check("pulse starts small and strong", near(LoadRadarMath.pulseScale(0), 0.15f) && near(LoadRadarMath.pulseAlpha(0), 0.85f));
        check("pulse ends full size and gone", near(LoadRadarMath.pulseScale(2399), 1f) && LoadRadarMath.pulseAlpha(2399) < 0.01f);
        check("pulse eases out: past the linear midpoint at half time", LoadRadarMath.pulseScale(1200) > 0.575f + 0.1f);

        check("ease-out ends are 0 and 1", LoadRadarMath.easeOut(0f) == 0f && LoadRadarMath.easeOut(1f) == 1f);
        check("ease-in-out is symmetric at the middle", near(LoadRadarMath.easeInOut(0.5f), 0.5f));
        check("ease-in-out starts slow", LoadRadarMath.easeInOut(0.1f) < 0.1f);
        boolean mono = true;
        float prev = 0f;
        for (int i = 1; i <= 100; i++) { float v = LoadRadarMath.easeOut(i / 100f); if (v < prev) mono = false; prev = v; }
        check("ease-out never goes backwards", mono);

        check("cycle order is USB, PC, Wi-Fi, phone",
                LoadRadarMath.kindAt(0) == LoadRadarMath.Kind.USB && LoadRadarMath.kindAt(2400) == LoadRadarMath.Kind.PC
                        && LoadRadarMath.kindAt(4800) == LoadRadarMath.Kind.WIFI && LoadRadarMath.kindAt(9599) == LoadRadarMath.Kind.PHONE
                        && LoadRadarMath.kindAt(9600) == LoadRadarMath.Kind.USB);
        check("only USB is green", LoadRadarMath.Kind.USB.green() && !LoadRadarMath.Kind.PC.green()
                && !LoadRadarMath.Kind.WIFI.green() && !LoadRadarMath.Kind.PHONE.green());

        check("icon phase is delayed one sweep per icon",
                LoadRadarMath.iconPhase(2400, LoadRadarMath.Kind.PC) == 0f && near(LoadRadarMath.iconPhase(0, LoadRadarMath.Kind.PC), 0.75f));
        check("icon hidden and tilted -14 at keyframe 0",
                LoadRadarMath.iconAlpha(0f) == 0f && near(LoadRadarMath.iconScale(0f), 0.55f) && near(LoadRadarMath.iconRotation(0f), -14f));
        check("icon fully shown between 4 and 21 %",
                LoadRadarMath.iconAlpha(0.1f) == 1f && LoadRadarMath.iconScale(0.2f) == 1f && LoadRadarMath.iconRotation(0.05f) == 0f);
        check("icon leaves towards +14 and is gone by 25 %",
                LoadRadarMath.iconAlpha(0.25f) == 0f && near(LoadRadarMath.iconRotation(0.3f), 14f) && near(LoadRadarMath.iconScale(0.9f), 0.55f));
        check("icon half faded in the middle of its exit", near(LoadRadarMath.iconAlpha(0.23f), 0.5f));
        int shown = 0;
        for (LoadRadarMath.Kind k : LoadRadarMath.Kind.values())
            if (LoadRadarMath.iconAlpha(LoadRadarMath.iconPhase(3600, k)) > 0f) shown++;
        check("one icon visible in the middle of a sweep", shown == 1);

        check("tint green at the start", LoadRadarMath.tintToBlue(0) == 0f && LoadRadarMath.tintToBlue(1824) == 0f);
        check("tint half way at 23 %", near(LoadRadarMath.tintToBlue(2208), 0.5f));
        check("tint blue for PC, Wi-Fi, phone", LoadRadarMath.tintToBlue(3000) == 1f && LoadRadarMath.tintToBlue(9000) == 1f);
        check("tint back to green at the loop end", LoadRadarMath.tintToBlue(9599) < 0.01f);

        check("mix 0 and 1 give the ends", LoadRadarMath.mix(0xff7fe0a0, 0xff5aa2ff, 0f) == 0xff7fe0a0
                && LoadRadarMath.mix(0xff7fe0a0, 0xff5aa2ff, 1f) == 0xff5aa2ff);
        check("mix half way per channel", LoadRadarMath.mix(0x00000000, 0xc8646464, 0.5f) == 0x64323232);
        check("withAlpha 38 % keeps the colour", LoadRadarMath.withAlpha(0xff5aa2ff, 0.38f) == 0x615aa2ff);
        check("withAlpha clamps", LoadRadarMath.withAlpha(0xff5aa2ff, 2f) == 0xff5aa2ff && LoadRadarMath.withAlpha(0xff5aa2ff, -1f) == 0x005aa2ff);

        float[] big = LoadRadarMath.svgArc(2.8f, 9.2f, 21.2f, 9.2f, 13f);
        check("Wi-Fi outer arc centre sits below the chord", near(big[0], 12f) && near(big[1], 18.385f));
        check("Wi-Fi outer arc goes over the top clockwise", near(big[2], -135.05f) && near(big[3], 90.1f));
        float[] small = LoadRadarMath.svgArc(9.2f, 16f, 14.8f, 16f, 3.8f);
        check("Wi-Fi inner arc centre", near(small[0], 12f) && near(small[1], 18.569f));
        float[] half = LoadRadarMath.svgArc(0f, 0f, 10f, 0f, 5f);
        check("chord equal to the diameter gives a half circle", near(half[1], 0f) && near(half[3], 180f));

        // strokes follow the drawn diameter (mock units, 132 across)
        check("unit is 1 at the mock's 132 px", near(LoadRadarMath.unit(132f), 1f));
        check("unit is 0 for an empty view", LoadRadarMath.unit(0f) == 0f && LoadRadarMath.unit(-5f) == 0f);
        check("rim and rings are 1 unit at the mock size", near(LoadRadarMath.hairline(132f), 1f));
        check("rim and rings grow with the drawn size", near(LoadRadarMath.hairline(264f), 2f)
                && near(LoadRadarMath.hairline(330f), 2.5f));
        check("rim never thinner than one pixel", LoadRadarMath.hairline(66f) == 1f && LoadRadarMath.hairline(0f) == 1f);
        check("sweep line is 2 units", near(LoadRadarMath.sweepLineWidth(132f), 2f)
                && near(LoadRadarMath.sweepLineWidth(396f), 6f));
        check("pulse border is 2 units times the pulse scale", near(LoadRadarMath.pulseStroke(132f, 1f), 2f)
                && near(LoadRadarMath.pulseStroke(264f, 0.5f), 2f) && near(LoadRadarMath.pulseStroke(264f, 1f), 4f));
        check("icon is 26 units from a 24-unit viewBox", near(LoadRadarMath.iconUnit(132f), 26f / 24f));
        check("icon stroke is 1.8 viewBox units drawn", near(LoadRadarMath.iconStrokePx(132f), 1.95f)
                && near(LoadRadarMath.iconStrokePx(264f), 3.9f));
        float dense = 112f * 1.65f; // the app's dp(112) radar on the car
        check("every radar width keeps its ratio to the diameter",
                near(LoadRadarMath.sweepLineWidth(dense) / dense, 2f / 132f)
                        && near(LoadRadarMath.iconStrokePx(dense) / dense, 1.95f / 132f)
                        && near(LoadRadarMath.hairline(dense) / dense, 1f / 132f));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadRadarMathTest OK");
    }
}
