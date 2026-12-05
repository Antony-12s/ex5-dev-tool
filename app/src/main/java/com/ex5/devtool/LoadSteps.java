package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Mock 8 "Steps": a vertical checklist for a cold start with several reads. Each row is a 22 dp mark and a label.
 * Pending = grey ring + dim label, active = ring with a spinning accent arc + bright label, done = green disc with a
 * check + muted label. State logic lives in {@link LoadStepsMath}. The one animator runs only while a step is active.
 */
public class LoadSteps extends View {
    public static final int PENDING = LoadStepsMath.PENDING;
    public static final int ACTIVE = LoadStepsMath.ACTIVE;
    public static final int DONE = LoadStepsMath.DONE;

    private String[] labels = new String[0];
    private int[] states = new int[0];

    private int colorTrack = 0xff3a3a34;   // --line2: ring
    private int colorAccent = 0xff5aa2ff;  // --accent: spinning arc
    private int colorOk = 0xff8fbf8a;      // --ok: done disc (mock value)
    private int colorOnOk = 0xff131312;    // --on-accent: check stroke
    private int colorPending = 0xff77746b; // --ink3: pending label
    private int colorActive = 0xffecebe5;  // --text: active label
    private int colorDone = 0xffaeaba1;    // --muted: done label

    private int markPx, strokePx, gapPx, rowGapPx;

    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint check = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();
    private final Path checkPath = new Path();

    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    private boolean wanted = true;
    private boolean autoDescription = true;

    public LoadSteps(Context ctx) {
        super(ctx);
        markPx = dp(22);
        strokePx = dp(2);
        gapPx = dp(12);
        rowGapPx = dp(12);
        text.setTextSize(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 15, getResources().getDisplayMetrics()));
        ring.setStyle(Paint.Style.STROKE);
        disc.setStyle(Paint.Style.FILL);
        check.setStyle(Paint.Style.STROKE);
        check.setStrokeCap(Paint.Cap.ROUND);
        check.setStrokeJoin(Paint.Join.ROUND);
        anim.setDuration(LoadStepsMath.SPIN_PERIOD_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.RESTART);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> invalidate());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        refreshDescription();
    }

    /** Convenience: steps given up front, all pending. */
    public LoadSteps(Context ctx, String... steps) {
        this(ctx);
        setSteps(steps);
    }

    // ---- public API ----

    /** Replaces the list; every step starts PENDING. */
    public void setSteps(String... steps) {
        labels = steps == null ? new String[0] : steps.clone();
        for (int i = 0; i < labels.length; i++) if (labels[i] == null) labels[i] = "";
        states = LoadStepsMath.fresh(labels.length);
        changed(true);
    }

    /** Sets one step to PENDING, ACTIVE or DONE. Out of range index or unknown state is ignored. */
    public void setState(int index, int state) {
        states = LoadStepsMath.withState(states, index, state);
        changed(false);
    }

    /** Marks {@code index} DONE and the next pending step ACTIVE. */
    public void advance(int index) {
        states = LoadStepsMath.advance(states, index);
        changed(false);
    }

    public int getState(int index) {
        return index >= 0 && index < states.length ? states[index] : PENDING;
    }

    public int getStepCount() {
        return labels.length;
    }

    public void setColors(int track, int accent, int ok, int onOk) {
        colorTrack = track; colorAccent = accent; colorOk = ok; colorOnOk = onOk;
        invalidate();
    }

    public void setTextColors(int pending, int active, int done) {
        colorPending = pending; colorActive = active; colorDone = done;
        invalidate();
    }

    /** Sizes in px: mark diameter, ring stroke, gap between mark and label, gap between rows. */
    public void setSizes(int markPx, int strokePx, int gapPx, int rowGapPx) {
        this.markPx = Math.max(1, markPx);
        this.strokePx = Math.max(1, strokePx);
        this.gapPx = Math.max(0, gapPx);
        this.rowGapPx = Math.max(0, rowGapPx);
        requestLayout();
        invalidate();
    }

    /** Label text size in px. */
    public void setTextSizePx(float px) {
        text.setTextSize(px);
        requestLayout();
        invalidate();
    }

    /** Lets the spinner run (the default). It still only runs while attached, shown and a step is active. */
    public void start() {
        wanted = true;
        updateRunning();
    }

    public void stop() {
        wanted = false;
        updateRunning();
    }

    /** A non-null text replaces the automatic description; null goes back to the automatic one. */
    @Override
    public void setContentDescription(CharSequence cd) {
        autoDescription = cd == null;
        super.setContentDescription(cd == null ? LoadStepsMath.describe(labels, states) : cd);
    }

    // ---- lifecycle ----

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        updateRunning();
    }

    @Override
    protected void onDetachedFromWindow() {
        anim.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        updateRunning();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        updateRunning();
    }

    private void updateRunning() {
        boolean run = wanted && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown()
                && LoadStepsMath.anyActive(states) && ValueAnimator.areAnimatorsEnabled();
        if (run) {
            if (!anim.isStarted()) anim.start();
        } else if (anim.isStarted()) {
            anim.cancel();
        }
        invalidate();
    }

    private void changed(boolean layout) {
        refreshDescription();
        if (layout) requestLayout();
        updateRunning();
    }

    private void refreshDescription() {
        if (autoDescription) super.setContentDescription(LoadStepsMath.describe(labels, states));
    }

    // ---- measure / draw ----

    private int rowHeight() {
        Paint.FontMetricsInt fm = text.getFontMetricsInt();
        return Math.max(markPx, fm.descent - fm.ascent);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        float maxText = 0f;
        for (String l : labels) maxText = Math.max(maxText, text.measureText(l));
        int n = labels.length;
        int w = getPaddingLeft() + getPaddingRight() + markPx + gapPx + (int) Math.ceil(maxText);
        int h = getPaddingTop() + getPaddingBottom() + (n == 0 ? markPx : n * rowHeight() + (n - 1) * rowGapPx);
        setMeasuredDimension(resolveSize(Math.max(w, getSuggestedMinimumWidth()), wSpec),
                resolveSize(Math.max(h, getSuggestedMinimumHeight()), hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        int row = rowHeight();
        int left = getPaddingLeft();
        int textLeft = left + markPx + gapPx;
        float textRoom = Math.max(0, getWidth() - getPaddingRight() - textLeft);
        Paint.FontMetrics fm = text.getFontMetrics();
        boolean moving = anim.isRunning();
        float deg = moving ? LoadStepsMath.spinDegrees(anim.getAnimatedFraction()) : 0f;
        float r = (markPx - strokePx) / 2f;
        ring.setStrokeWidth(strokePx);
        check.setStrokeWidth(Math.max(1f, strokePx));

        for (int i = 0; i < labels.length; i++) {
            int top = getPaddingTop() + i * (row + rowGapPx);
            float cy = top + row / 2f;
            float cx = left + markPx / 2f;
            int s = states[i];
            oval.set(cx - r, cy - r, cx + r, cy + r);
            if (s == DONE) {
                disc.setColor(colorOk);
                c.drawCircle(cx, cy, markPx / 2f, disc);
                float x0 = cx - markPx / 2f, y0 = cy - markPx / 2f;
                checkPath.reset();
                checkPath.moveTo(x0 + markPx * 0.29f, y0 + markPx * 0.52f);
                checkPath.lineTo(x0 + markPx * 0.44f, y0 + markPx * 0.67f);
                checkPath.lineTo(x0 + markPx * 0.72f, y0 + markPx * 0.36f);
                check.setColor(colorOnOk);
                c.drawPath(checkPath, check);
            } else {
                ring.setColor(colorTrack);
                c.drawCircle(cx, cy, r, ring);
                if (s == ACTIVE) {
                    // CSS border-top-color: the top quarter (-135..-45 deg); static at that spot under reduced motion.
                    ring.setColor(colorAccent);
                    c.drawArc(oval, -135f + deg, 90f, false, ring);
                }
            }
            text.setColor(s == DONE ? colorDone : s == ACTIVE ? colorActive : colorPending);
            CharSequence shown = TextUtils.ellipsize(labels[i], text, textRoom, TextUtils.TruncateAt.END);
            float baseline = cy - (fm.ascent + fm.descent) / 2f;
            c.drawText(shown, 0, shown.length(), textLeft, baseline, text);
        }
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
