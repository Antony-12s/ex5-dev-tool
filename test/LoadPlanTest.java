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
        check("first step is the root helper", LoadPlan.APPS_STEPS[LoadPlan.STEP_HELPER].equals("Connect to root helper"));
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

        check("countdown: send keeps its sentence at 8 s",
                LoadPlan.sentence(8_000, true, "Moving", "Slow", 90_000).equals("Moving"));
        check("countdown: slow send text at the limit",
                LoadPlan.sentence(90_000, true, "Moving", "Slow", 90_000).equals(LoadPlan.SLOW_SEND));
        check("no countdown limit falls back to 8 s",
                LoadPlan.sentence(8_000, true, "Moving", "Slow", 0).equals(LoadPlan.SLOW_SEND));
        check("countdown read gets the slow read sentence at the limit",
                LoadPlan.sentence(90_000, false, "Reading", "Slow", 90_000).equals("Slow"));

        check("signals: nothing yet", LoadPlan.signalLines(false, 0, false, false).isEmpty());
        check("signals: VHAL connected",
                LoadPlan.signalLines(false, 0, true, false).equals(Arrays.asList("Connected to VHAL :40004")));
        check("signals: VHAL subscribed",
                LoadPlan.signalLines(false, 0, true, true).equals(Arrays.asList("Connected to VHAL :40004", "Subscribed to all properties")));
        check("signals: APVP table read, not connected",
                LoadPlan.signalLines(true, 412, false, false).equals(Arrays.asList("Read the APVP table \u00b7 412 signals")));
        check("signals: APVP subscribed with count",
                LoadPlan.signalLines(true, 412, true, true).equals(Arrays.asList(
                        "Read the APVP table \u00b7 412 signals", "Connected to APVP :40005", "Subscribed to 412 signals")));
        check("signals: APVP without table subscribes to all",
                LoadPlan.signalLines(true, 0, true, true).equals(Arrays.asList("Connected to APVP :40005", "Subscribed to all properties")));
        check("signals: subscribed without open shows no subscribe line",
                LoadPlan.signalLines(false, 0, false, true).isEmpty());
        check("signals live text", LoadPlan.SIGNALS_LIVE.equals("Waiting for the first signal"));

        check("log: nothing known yet", LoadPlan.logLines(false, false, false).isEmpty());
        check("log: recording", LoadPlan.logLines(true, true, true).equals(Arrays.asList("Reading the background recording")));
        check("log: already running", LoadPlan.logLines(false, true, false).equals(Arrays.asList("Logcat already running")));
        check("log: started", LoadPlan.logLines(false, false, true).equals(Arrays.asList("Started logcat")));
        check("log live text", LoadPlan.LOG_LIVE.equals("Waiting for the first log line"));

        java.util.List<String> none = Arrays.asList();
        check("cursor: empty to lines adds from 0", LoadPlan.cursorAddFrom(none, Arrays.asList("a", "b")) == 0);
        check("cursor: prefix adds the rest", LoadPlan.cursorAddFrom(Arrays.asList("a"), Arrays.asList("a", "b")) == 1);
        check("cursor: same lines adds nothing", LoadPlan.cursorAddFrom(Arrays.asList("a", "b"), Arrays.asList("a", "b")) == 2);
        check("cursor: changed line rebuilds", LoadPlan.cursorAddFrom(Arrays.asList("x"), Arrays.asList("a", "b")) == -1);
        check("cursor: fewer lines rebuilds", LoadPlan.cursorAddFrom(Arrays.asList("a", "b"), Arrays.asList("a")) == -1);

        check("empty card while loading gets placeholders", LoadPlan.usePlaceholders(false, true));
        check("old data while loading keeps the data", !LoadPlan.usePlaceholders(true, true));
        check("no placeholders when not loading", !LoadPlan.usePlaceholders(false, false));

        check("value slot: read value shows", LoadPlan.valueSlot(true, false) == LoadPlan.SHOW_VALUE);
        check("value slot: old value stays during a re-read", LoadPlan.valueSlot(true, true) == LoadPlan.SHOW_VALUE);
        check("value slot: chip while the first read runs", LoadPlan.valueSlot(false, true) == LoadPlan.SHOW_CHIP);
        check("value slot: dash after a failed read", LoadPlan.valueSlot(false, false) == LoadPlan.SHOW_DASH);

        if (failures > 0) {
            System.out.println(failures + " FAILED");
            System.exit(1);
        }
        System.out.println("LoadPlanTest OK");
    }
}
