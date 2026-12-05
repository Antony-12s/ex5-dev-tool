package com.ex5.devtool;

/**
 * Pure choices for the page loaders (no Android): the Apps cold-open checklist states from the real progress points
 * of the load, and the sentence a loader shows before and after the 8 s rule ({@link LoadTiming}).
 */
public final class LoadPlan {
    /** Apps page cold open, in the order the load reaches them. */
    public static final String[] APPS_STEPS = {"Root helper ready", "Reading the app list", "Measuring app sizes", "Reading the USB drive"};
    public static final int STEP_HELPER = 0, STEP_LIST = 1, STEP_SIZES = 2, STEP_USB = 3;

    /** After 8 s on a state-changing send: never offer to send it again. */
    public static final String SLOW_SEND = "No answer yet \u00b7 checking the result";
    public static final String SLOW_SEND_SUB = "The app will not send it twice";

    private LoadPlan() {}

    /**
     * Step states (LoadStepsMath.PENDING / ACTIVE / DONE) for the Apps cold open.
     * helperReady: GMW took both root reads (list and sizes). The two root jobs then run side by side, so list and sizes
     * are both active until each report is read. The USB read starts only after them and may be skipped (a USB job runs).
     */
    public static int[] appsSteps(boolean helperReady, boolean listDone, boolean sizesDone, boolean usbStarted, boolean usbDone) {
        int[] s = new int[APPS_STEPS.length];
        s[STEP_HELPER] = helperReady ? LoadStepsMath.DONE : LoadStepsMath.ACTIVE;
        if (!helperReady) {
            s[STEP_LIST] = s[STEP_SIZES] = s[STEP_USB] = LoadStepsMath.PENDING;
            return s;
        }
        s[STEP_LIST] = listDone ? LoadStepsMath.DONE : LoadStepsMath.ACTIVE;
        s[STEP_SIZES] = sizesDone ? LoadStepsMath.DONE : LoadStepsMath.ACTIVE;
        s[STEP_USB] = usbDone ? LoadStepsMath.DONE : usbStarted ? LoadStepsMath.ACTIVE : LoadStepsMath.PENDING;
        return s;
    }

    /**
     * The loader's sentence: {@code normal} before 8 s; after that {@code slowRead} for a read-only load, or
     * {@link #SLOW_SEND} for a state-changing send (it is never retried).
     */
    public static String sentence(long elapsedMs, boolean changesState, String normal, String slowRead) {
        if (!LoadTiming.isSlow(elapsedMs)) return normal;
        return LoadTiming.mayRetry(changesState) ? slowRead : SLOW_SEND;
    }

    /** Old data stays on screen during a refresh (top line); only an empty card gets placeholders. */
    public static boolean usePlaceholders(boolean hasOldData, boolean loading) {
        return loading && !hasOldData;
    }
}
