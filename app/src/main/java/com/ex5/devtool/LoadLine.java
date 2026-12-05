package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Mock 3: thin indeterminate line for a refresh that keeps the old values on screen. Two accent segments sweep
 * across a dim track (1.5 s, cubic-bezier(.4,0,.2,1), second one 0.7 s behind). Width fills the parent when
 * wrap_content; height defaults to 3 dp. One ValueAnimator drives both segments.
 */
public class LoadLine extends View {
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float[] span = new float[2];
    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    private final int defaultHeight;
    private float phase;
    private boolean wanted = true;
    private boolean reduced;

    /** Mock colours: track #2c2c28, accent #5aa2ff, 3 dp high. */
    public LoadLine(Context ctx) {
        this(ctx, 0xff2c2c28, 0xff5aa2ff, Math.round(3 * ctx.getResources().getDisplayMetrics().density));
    }

    /** @param heightPx line height in px (the caller converts dp) */
    public LoadLine(Context ctx, int trackColor, int accentColor, int heightPx) {
        super(ctx);
        trackPaint.setColor(trackColor);
        barPaint.setColor(accentColor);
        defaultHeight = Math.max(1, heightPx);
        anim.setDuration(LoadLineMath.CYCLE_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.RESTART);
        anim.setInterpolator(new LinearInterpolator()); // easing is applied per segment in LoadLineMath
        anim.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
        setContentDescription("Refreshing, showing the last result");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setColors(int trackColor, int accentColor) {
        trackPaint.setColor(trackColor);
        barPaint.setColor(accentColor);
        invalidate();
    }

    /** Start (or resume) the sweep; the line only moves while attached, visible and animations are enabled. */
    public void start() { wanted = true; update(); }

    /** Stop the sweep; the view shows the static reduced-motion frame (track + one parked segment). */
    public void stop() { wanted = false; update(); }

    public boolean isRunning() { return anim.isStarted(); }

    private void update() {
        boolean shown = isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        reduced = !ValueAnimator.areAnimatorsEnabled();
        if (wanted && shown && !reduced) {
            if (!anim.isStarted()) anim.start();
        } else if (anim.isStarted()) {
            anim.cancel();
        }
        invalidate();
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); update(); }
    @Override protected void onDetachedFromWindow() { anim.cancel(); super.onDetachedFromWindow(); }
    @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(v); update(); }
    @Override protected void onVisibilityChanged(View changed, int v) {
        super.onVisibilityChanged(changed, v);
        if (isAttachedToWindow()) update();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int wMode = MeasureSpec.getMode(wSpec), wSize = MeasureSpec.getSize(wSpec);
        int w = wMode == MeasureSpec.UNSPECIFIED ? getSuggestedMinimumWidth() : wSize; // fill what we are given
        int h = resolveSize(defaultHeight + getPaddingTop() + getPaddingBottom(), hSpec);
        setMeasuredDimension(w, h);
    }

    @Override protected void onDraw(Canvas c) {
        float l = getPaddingLeft(), t = getPaddingTop();
        float w = getWidth() - l - getPaddingRight(), h = getHeight() - t - getPaddingBottom();
        if (w <= 0 || h <= 0) return;
        c.drawRect(l, t, l + w, t + h, trackPaint);
        float r = Math.min(h * 0.67f, h / 2f); // 2 px on a 3 px line
        if (!anim.isStarted()) { // reduced motion, stopped or hidden: the mock's .rm frame
            rect.set(l + w * LoadLineMath.STATIC_LEFT, t,
                    l + w * (LoadLineMath.STATIC_LEFT + LoadLineMath.SEGMENT_WIDTH), t + h);
            c.drawRoundRect(rect, r, r, barPaint);
            return;
        }
        c.save();
        c.clipRect(l, t, l + w, t + h); // overflow:hidden
        for (int i = 0; i < 2; i++) {
            if (!LoadLineMath.visibleSpan(i, phase, span)) continue;
            rect.set(l + w * span[0], t, l + w * span[1], t + h);
            c.drawRoundRect(rect, r, r, barPaint);
        }
        c.restore();
    }
}
