package com.ex5.devtool;

/**
 * Android-free logic for {@link LoadSteps} (mock 8): step states, advancing, the spinner angle and the
 * accessibility sentence. Mock: design/ui/v4/loading/loading-gallery.html card 8.
 */
public final class LoadStepsMath {
    public static final int PENDING = 0;
    public static final int ACTIVE = 1;
    public static final int DONE = 2;

    /** Mock: .st.act .m spins once every 0.9 s, linear. */
    public static final long SPIN_PERIOD_MS = 900;

    private LoadStepsMath() {}

    public static boolean isValidState(int state) {
        return state == PENDING || state == ACTIVE || state == DONE;
    }

    /** New state array of {@code n} pending steps (negative n gives none). */
    public static int[] fresh(int n) {
        return new int[Math.max(0, n)];
    }

    /**
     * Copy of {@code states} with step {@code index} set to {@code state}. Out of range index or unknown state
     * returns an unchanged copy, so a late callback for a removed step cannot crash the page.
     */
    public static int[] withState(int[] states, int index, int state) {
        int[] out = states.clone();
        if (index < 0 || index >= out.length || !isValidState(state)) return out;
        out[index] = state;
        return out;
    }

    /**
     * Marks step {@code index} done and the next pending step active (the usual "this read finished" move).
     * Steps before {@code index} that were still active or pending stay as they are.
     */
    public static int[] advance(int[] states, int index) {
        int[] out = withState(states, index, DONE);
        if (index < 0 || index >= out.length) return out;
        for (int i = index + 1; i < out.length; i++) {
            if (out[i] == PENDING) { out[i] = ACTIVE; break; }
            if (out[i] == ACTIVE) break;
        }
        return out;
    }

    public static int count(int[] states, int state) {
        int c = 0;
        for (int s : states) if (s == state) c++;
        return c;
    }

    public static boolean anyActive(int[] states) {
        return count(states, ACTIVE) > 0;
    }

    public static boolean allDone(int[] states) {
        return states.length > 0 && count(states, DONE) == states.length;
    }

    /** First active step, or -1. */
    public static int firstActive(int[] states) {
        for (int i = 0; i < states.length; i++) if (states[i] == ACTIVE) return i;
        return -1;
    }

    /** Spinner rotation in degrees for an animator fraction 0..1 (wraps outside that range). */
    public static float spinDegrees(float fraction) {
        float f = fraction - (float) Math.floor(fraction);
        return f * 360f;
    }

    /**
     * Accessibility sentence, e.g. "Loading, step 3 of 4: Measuring app sizes. 2 done." or "Loaded, 4 of 4 done."
     */
    public static String describe(String[] labels, int[] states) {
        int n = Math.min(labels.length, states.length);
        if (n == 0) return "Loading";
        int done = 0;
        for (int i = 0; i < n; i++) if (states[i] == DONE) done++;
        if (done == n) return "Loaded, " + n + " of " + n + " done.";
        int act = -1;
        for (int i = 0; i < n; i++) if (states[i] == ACTIVE) { act = i; break; }
        StringBuilder sb = new StringBuilder("Loading");
        if (act >= 0) sb.append(", step ").append(act + 1).append(" of ").append(n).append(": ").append(labels[act]);
        sb.append(". ").append(done).append(" of ").append(n).append(" done.");
        return sb.toString();
    }
}
