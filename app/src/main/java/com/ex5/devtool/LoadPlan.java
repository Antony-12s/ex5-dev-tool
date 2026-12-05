package com.ex5.devtool;

/**
 * Pure choices for the page loaders (no Android): the Apps cold-open checklist states from the real progress points
 * of the load, and the sentence a loader shows before and after the 8 s rule ({@link LoadTiming}).
 */
public final class LoadPlan {
    /** Apps page cold open, in the order the load reaches them; checklist wording that reads right pending, active and done. */
    public static final String[] APPS_STEPS = {"Connect to root helper", "Read the app list", "Measure app sizes", "Read the USB drive"};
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
        return sentence(elapsedMs, changesState, normal, slowRead, 0L);
    }

    /**
     * Same, for a job with a visible countdown: the slow sentence waits for the countdown's own limit
     * ({@link LoadTiming#slowAfterMs}), because the moving ring already shows the job is alive.
     */
    public static String sentence(long elapsedMs, boolean changesState, String normal, String slowRead, long visibleLimitMs) {
        if (!LoadTiming.isSlow(elapsedMs, LoadTiming.slowAfterMs(visibleLimitMs))) return normal;
        return LoadTiming.mayRetry(changesState) ? slowRead : SLOW_SEND;
    }

    // ---- Terminal cursor lines (Signals and Log while nothing has arrived yet) ----

    public static final String SIGNALS_LIVE = "Waiting for the first signal";
    public static final String LOG_LIVE = "Waiting for the first log line";

    /**
     * Lines for the Signals cursor from the stream's real progress points, oldest first.
     * apvp: the APVP source (table read first); tableSignals: signals in the APVP table (0 = not read);
     * open: the socket to the service is connected; subscribed: the subscription request went out.
     */
    public static java.util.List<String> signalLines(boolean apvp, int tableSignals, boolean open, boolean subscribed) {
        java.util.List<String> l = new java.util.ArrayList<>();
        if (apvp && tableSignals > 0) l.add("Read the APVP table \u00b7 " + tableSignals + " signals");
        if (!open) return l;
        l.add(apvp ? "Connected to APVP :40005" : "Connected to VHAL :40004");
        if (subscribed) l.add(apvp && tableSignals > 0 ? "Subscribed to " + tableSignals + " signals" : "Subscribed to all properties");
        return l;
    }

    /**
     * Lines for the Log cursor. recording: the page reads the background recording file; alreadyRunning: the live
     * script was found running at the first look; started: this visit sent the start command.
     */
    public static java.util.List<String> logLines(boolean recording, boolean alreadyRunning, boolean started) {
        java.util.List<String> l = new java.util.ArrayList<>();
        if (recording) l.add("Reading the background recording");
        else if (alreadyRunning) l.add("Logcat already running");
        else if (started) l.add("Started logcat");
        return l;
    }

    /**
     * How to bring a cursor showing {@code shown} to {@code want}: the index of the first line to add when
     * {@code shown} is the start of {@code want}; -1 when the cursor must be cleared and rebuilt.
     */
    public static int cursorAddFrom(java.util.List<String> shown, java.util.List<String> want) {
        if (shown.size() > want.size()) return -1;
        for (int i = 0; i < shown.size(); i++) if (!shown.get(i).equals(want.get(i))) return -1;
        return shown.size();
    }

    /** What a value slot shows: the value, a placeholder chip while its read runs, or a dash when the read failed. */
    public static final int SHOW_VALUE = 0, SHOW_CHIP = 1, SHOW_DASH = 2;

    /**
     * A value slot (About's car facts): a value that was read stays (also during a re-read); without one, a chip while
     * the read runs and a dash once it has ended without the value.
     */
    public static int valueSlot(boolean hasValue, boolean reading) {
        if (hasValue) return SHOW_VALUE;
        return reading ? SHOW_CHIP : SHOW_DASH;
    }

    /** Old data stays on screen during a refresh (top line); only an empty card gets placeholders. */
    public static boolean usePlaceholders(boolean hasOldData, boolean loading) {
        return loading && !hasOldData;
    }
}
