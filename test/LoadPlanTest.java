package com.ex5.devtool;

import java.util.Arrays;

public final class LoadPlanTest {
    private static int failures = 0;

    private static void check(String name, boolean ok) {
        System.out.println((ok ? "PASS " : "FAIL ") + name);
        if (!ok) failures++;
    }

    private static final int P = LoadStepsMath.PENDING, A = LoadStepsMath.ACTIVE, D = LoadStepsMath.DONE;

    public static void main(String[] args) {
        check("four apps steps", LoadPlan.APPS_STEPS.length == 4);
        check("first step is the root helper", LoadPlan.APPS_STEPS[LoadPlan.STEP_HELPER].equals("Root helper ready"));
        check("start: helper active, rest pending",
                Arrays.equals(LoadPlan.appsSteps(false, false, false, false, false), new int[] {A, P, P, P}));
        check("helper not ready hides later progress",
                Arrays.equals(LoadPlan.appsSteps(false, true, true, true, true), new int[] {A, P, P, P}));
        check("helper ready: list and sizes both run, USB waits",
                Arrays.equals(LoadPlan.appsSteps(true, false, false, false, false), new int[] {D, A, A, P}));
        check("USB read started",
                Arrays.equals(LoadPlan.appsSteps(true, false, false, true, false), new int[] {D, A, A, A}));
        check("USB read finished before the list",
                Arrays.equals(LoadPlan.appsSteps(true, false, false, true, true), new int[] {D, A, A, D}));
        check("sizes done, list still active",
                Arrays.equals(LoadPlan.appsSteps(true, false, true, true, false), new int[] {D, A, D, A}));
        check("all done",
                Arrays.equals(LoadPlan.appsSteps(true, true, true, true, true), new int[] {D, D, D, D}));

        check("normal sentence before 8 s", LoadPlan.sentence(7_999, false, "Reading", "Slow").equals("Reading"));
        check("slow read sentence at 8 s", LoadPlan.sentence(8_000, false, "Reading", "Slow").equals("Slow"));
        check("send keeps its sentence before 8 s", LoadPlan.sentence(100, true, "Moving", "Slow").equals("Moving"));
        check("slow send never says retry", LoadPlan.sentence(8_000, true, "Moving", "Slow").equals(LoadPlan.SLOW_SEND));
        check("slow send text", LoadPlan.SLOW_SEND.equals("No answer yet \u00b7 checking the result"));
        check("negative elapsed is not slow", LoadPlan.sentence(-5, false, "Reading", "Slow").equals("Reading"));

        check("empty card while loading gets placeholders", LoadPlan.usePlaceholders(false, true));
        check("old data while loading keeps the data", !LoadPlan.usePlaceholders(true, true));
        check("no placeholders when not loading", !LoadPlan.usePlaceholders(false, false));

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadPlanTest OK");
    }
}
