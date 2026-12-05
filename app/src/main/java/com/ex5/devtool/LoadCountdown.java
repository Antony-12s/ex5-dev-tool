package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Countdown ring loader (mock 9): a track ring, a green progress arc that fills clockwise from 12 o'clock over the
 * job's known limit, and the elapsed time as m:ss in the middle. Real time from {@link SystemClock#elapsedRealtime()}:
 * the clock keeps running while the view is hidden or stopped; only the redraws stop.
 * Sizes follow the 120 dp mock (viewBox 100, r 44, stroke 8, text 22 px), scaled to the view's diameter.
 */
public class LoadCountdown extends View {
    private static final float BASE = 120f;

    private final int defaultSize;
    private int track = 0xff3a3a34, progress = 0xff7fe0a0, textColor = 0xffecebe5;
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);

    private long limitMs = 0, startedAt = -1, lastKey = -1, lastDescSec = -1;
    private boolean wanted = true, customDesc = false;

    /** @param sizePx ring diameter used for wrap_content (mock: 120 dp). */
    public LoadCountdown(Context ctx, int sizePx) {
        super(ctx);
        defaultSize = Math.max(1, sizePx);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeCap(Paint.Cap.ROUND);
        text.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        text.setTextAlign(Paint.Align.CENTER);
        // One animator as a frame clock; frames that would look the same are skipped.
        anim.setDuration(1000);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            long key = LoadCountdownMath.frameKey(getElapsedMs(), limitMs);
            if (key != lastKey) { lastKey = key; invalidate(); }
        });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateDescription(0);
    }

    /** Known upper limit of the job; 0 means unknown (the ring stays empty, the time still counts). */
    public void setLimitMs(long ms) {
        limitMs = Math.max(0L, ms);
        lastKey = -1;
        invalidate();
    }

    public long getLimitMs() { return limitMs; }

    /** Start the clock at 0 now. {@link #start()} does this by itself the first time. */
    public void restart() {
        startedAt = SystemClock.elapsedRealtime();
        lastKey = -1;
        invalidate();
    }

    /** Use the job's own start time ({@link SystemClock#elapsedRealtime()} base) so the ring matches the job. */
    public void setStartedAt(long elapsedRealtimeMs) {
        startedAt = elapsedRealtimeMs;
        lastKey = -1;
        invalidate();
    }

    public long getElapsedMs() {
        return startedAt < 0 ? 0 : Math.max(0L, SystemClock.elapsedRealtime() - startedAt);
    }

    public boolean isOverLimit() { return LoadCountdownMath.overLimit(getElapsedMs(), limitMs); }

    /** Colours as ARGB ints: track ring, progress arc, time text. */
    public void setColors(int trackColor, int progressColor, int timeColor) {
        track = trackColor; progress = progressColor; textColor = timeColor;
        invalidate();
    }

    /** Starts the clock if it never ran, then the redraws. */
    public void start() {
        if (startedAt < 0) startedAt = SystemClock.elapsedRealtime();
        wanted = true;
        update();
    }

    /** Stops the redraws (the clock is real time and is not paused). */
    public void stop() { wanted = false; update(); }

    @Override public void setContentDescription(CharSequence d) {
        customDesc = d != null;
        super.setContentDescription(d != null ? d : LoadCountdownMath.describe(getElapsedMs(), limitMs));
    }

    private void updateDescription(long elapsed) {
        long sec = elapsed / 1000L;
        if (customDesc || sec == lastDescSec) return;
        lastDescSec = sec;
        super.setContentDescription(LoadCountdownMath.describe(elapsed, limitMs));
    }

    private void update() {
        if (anim == null) return;
        boolean run = wanted && ValueAnimator.areAnimatorsEnabled() && isAttachedToWindow()
                && getWindowVisibility() == VISIBLE && isShown();
        if (run && !anim.isStarted()) anim.start();
        else if (!run && anim.isStarted()) anim.cancel();
        lastKey = -1;
        invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); update(); }

    @Override protected void onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow(); }

    @Override protected void onVisibilityChanged(View changed, int visibility) {
        super.onVisibilityChanged(changed, visibility);
        update();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        update();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = resolveSize(defaultSize + getPaddingLeft() + getPaddingRight(), wSpec);
        int h = resolveSize(defaultSize + getPaddingTop() + getPaddingBottom(), hSpec);
        setMeasuredDimension(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        int w = getWidth() - getPaddingLeft() - getPaddingRight();
        int h = getHeight() - getPaddingTop() - getPaddingBottom();
        float d = Math.min(w, h);
        if (d <= 0) return;
        float cx = getPaddingLeft() + w / 2f, cy = getPaddingTop() + h / 2f;
        float unit = d / 100f;            // svg viewBox 0 0 100 100
        float radius = 44f * unit;
        long elapsed = getElapsedMs();

        ring.setStrokeWidth(8f * unit);
        ring.setColor(track);
        c.drawCircle(cx, cy, radius, ring);

        // Reduced motion: no redraw clock runs, so this frame shows the real state at its last draw.
        float sweep = LoadCountdownMath.sweepDegrees(elapsed, limitMs);
        if (sweep > 0f) {
            ring.setColor(progress);
            oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
            c.drawArc(oval, -90f, sweep, false, ring);
        }

        text.setColor(textColor);
        text.setTextSize(22f * d / BASE);
        float baseline = cy - (text.ascent() + text.descent()) / 2f;
        c.drawText(LoadCountdownMath.format(elapsed), cx, baseline, text);
        updateDescription(elapsed);
    }
}
