package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Indeterminate spinner from the v4 loading mock.
 * {@link #RING}: card 1, a 56 dp ring with a 5 dp track and one blue quarter arc, one turn per 0.9 s.
 * {@link #DOTS}: card 4, three 9 dp dots, 6 dp apart, hopping 9 dp in a 1.1 s wave; small enough to sit
 * inline in a 48 dp button next to its label.
 * One ValueAnimator per view; it runs only while attached, the window is visible and the view is shown.
 * With animators disabled (reduced motion) the static frame is drawn: ring with a half arc, dots at full opacity.
 */
public class LoadSpinner extends View {
    public static final int RING = 0;
    public static final int DOTS = 1;

    private final int style;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private int accent = 0xff5aa2ff;
    private int trackColor = 0xff3a3a34;
    private int ringSize, ringStroke;
    private int dotSize, dotGap, dotLift;

    private ValueAnimator anim;
    private boolean wanted = true;
    private boolean reduced;
    private float fraction;

    /** Ring spinner with the mock's sizes (56 dp, 5 dp stroke). */
    public static LoadSpinner ring(Context ctx) { return new LoadSpinner(ctx, RING); }

    /** Dots spinner with the mock's sizes (9 dp dots, 6 dp gap, 9 dp hop). */
    public static LoadSpinner dots(Context ctx) { return new LoadSpinner(ctx, DOTS); }

    /** @param style {@link #RING} or {@link #DOTS}. Sizes default to the mock, converted with the screen density. */
    public LoadSpinner(Context ctx, int style) {
        super(ctx);
        this.style = style == DOTS ? DOTS : RING;
        float d = ctx.getResources().getDisplayMetrics().density;
        ringSize = Math.round(56 * d);
        ringStroke = Math.round(5 * d);
        dotSize = Math.round(9 * d);
        dotGap = Math.round(6 * d);
        dotLift = Math.round(9 * d);
        track.setStyle(Paint.Style.STROKE);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.BUTT);
        dot.setStyle(Paint.Style.FILL);
        applyPaints();
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription("Loading");
    }

    public int getStyle() { return style; }

    /** Arc / dot colour and ring track colour (ARGB ints). */
    public void setColors(int accentColor, int trackColorArgb) {
        accent = accentColor;
        trackColor = trackColorArgb;
        applyPaints();
        invalidate();
    }

    /** Ring outer size and stroke width in px. */
    public void setRingSize(int sizePx, int strokePx) {
        ringSize = Math.max(1, sizePx);
        ringStroke = Math.max(1, strokePx);
        applyPaints();
        requestLayout();
        invalidate();
    }

    /** Dot diameter, gap between dots and hop height in px. */
    public void setDotSize(int dotPx, int gapPx, int liftPx) {
        dotSize = Math.max(1, dotPx);
        dotGap = Math.max(0, gapPx);
        dotLift = Math.max(0, liftPx);
        requestLayout();
        invalidate();
    }

    private void applyPaints() {
        track.setColor(trackColor);
        track.setStrokeWidth(ringStroke);
        arc.setColor(accent);
        arc.setStrokeWidth(ringStroke);
        dot.setColor(accent);
    }

    /** Ask the spinner to animate (it still waits until it is attached and visible). */
    public void start() {
        wanted = true;
        update();
    }

    /** Stop the animation and hold the current frame. */
    public void stop() {
        wanted = false;
        update();
    }

    public boolean isRunning() { return anim != null && anim.isRunning(); }

    private void update() {
        boolean canRun = wanted && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        boolean nowReduced = !ValueAnimator.areAnimatorsEnabled();
        if (nowReduced != reduced) { reduced = nowReduced; invalidate(); }
        if (canRun && !reduced) {
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, 1f);
                anim.setInterpolator(new LinearInterpolator());
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setRepeatMode(ValueAnimator.RESTART);
                anim.addUpdateListener(a -> { fraction = (float) a.getAnimatedValue(); invalidate(); });
            }
            anim.setDuration(style == RING ? LoadSpinnerMath.RING_PERIOD_MS : LoadSpinnerMath.DOTS_PERIOD_MS);
            if (!anim.isStarted()) anim.start();
        } else if (anim != null && anim.isStarted()) {
            anim.cancel();
        }
    }

    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); update(); }

    @Override protected void onDetachedFromWindow() {
        if (anim != null) { anim.cancel(); anim.removeAllUpdateListeners(); anim = null; }
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        update();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        update();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int w, h;
        if (style == RING) {
            w = ringSize;
            h = ringSize;
        } else {
            w = LoadSpinnerMath.dotsWidth(dotSize, dotGap);
            h = LoadSpinnerMath.dotsHeight(dotSize, dotLift);
        }
        w += getPaddingLeft() + getPaddingRight();
        h += getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(Math.max(w, getSuggestedMinimumWidth()), widthSpec),
                resolveSize(Math.max(h, getSuggestedMinimumHeight()), heightSpec));
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        int l = getPaddingLeft(), t = getPaddingTop();
        int cw = getWidth() - l - getPaddingRight();
        int ch = getHeight() - t - getPaddingBottom();
        if (cw <= 0 || ch <= 0) return;
        if (style == RING) drawRing(c, l + cw / 2f, t + ch / 2f, Math.min(cw, ch));
        else drawDots(c, l, t, cw, ch);
    }

    private void drawRing(Canvas c, float cx, float cy, int avail) {
        int size = Math.min(ringSize, avail); // an exact smaller size shrinks the ring, a bigger one centres it
        float sw = LoadSpinnerMath.ringStroke(size, ringSize, ringStroke); // stroke shrinks with the ring
        track.setStrokeWidth(sw);
        arc.setStrokeWidth(sw);
        float r = LoadSpinnerMath.ringRadius((float) size, sw);
        oval.set(cx - r, cy - r, cx + r, cy + r);
        c.drawCircle(cx, cy, r, track);
        float rot = reduced ? 0f : LoadSpinnerMath.ringRotation(fraction);
        c.drawArc(oval, LoadSpinnerMath.RING_ARC_START + rot, LoadSpinnerMath.ringSweep(reduced), false, arc);
    }

    private void drawDots(Canvas c, int l, int t, int cw, int ch) {
        int rowW = LoadSpinnerMath.dotsWidth(dotSize, dotGap);
        int rowH = LoadSpinnerMath.dotsHeight(dotSize, dotLift);
        float x0 = l + (cw - rowW) / 2f;
        // rest line: dots sit at the bottom of the row; the hop space is above them
        float restCy = t + (ch - rowH) / 2f + dotLift + dotSize / 2f;
        long phaseMs = (long) (fraction * LoadSpinnerMath.DOTS_PERIOD_MS);
        float rad = dotSize / 2f;
        for (int i = 0; i < LoadSpinnerMath.DOT_COUNT; i++) {
            float b = reduced ? 0f : LoadSpinnerMath.dotBounce(phaseMs, i);
            float a = reduced ? 1f : LoadSpinnerMath.dotAlpha(b);
            dot.setAlpha(Math.round(Color.alpha(accent) * a));
            c.drawCircle(x0 + LoadSpinnerMath.dotCenterX(i, dotSize, dotGap), restCy - b * dotLift, rad, dot);
        }
        dot.setAlpha(Color.alpha(accent));
    }

}
