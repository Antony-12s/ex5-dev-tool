package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Mock 6: a graph frame waiting for its first samples. A grid (3 horizontal, 3 vertical lines) and a pre-computed
 * placeholder trace that draws itself left to right with a glowing head dot, then fades (3.6 s loop).
 * Geometry is the mock's 260 x 110 viewBox, scaled uniformly and centred, with a margin so the head glow fits.
 * Reduced motion / stopped: the full line with the head dot resting at its right end.
 */
public class LoadTrace extends View {
    private static final float MARGIN = LoadTraceMath.MARGIN;
    private static final float HEAD_R = LoadTraceMath.HEAD_R, RING_W = LoadTraceMath.RING_W, GLOW = LoadTraceMath.GLOW;
    /** The mock shows the 260 x 110 graph at scale 1.2 (312 x 132). */
    private static final float DEFAULT_SCALE_DP = 1.2f;

    private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint headPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float[] pt = new float[2];
    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    private final float density;
    private float[] xs, ys, cum;
    private int accent;
    private float phase;
    private boolean wanted = true;

    /** Mock colours: accent #5aa2ff, grid #2c2c28; deterministic default trace. */
    public LoadTrace(Context ctx) {
        this(ctx, 0xff5aa2ff, 0xff2c2c28);
    }

    public LoadTrace(Context ctx, int accentColor, int gridColor) {
        super(ctx);
        density = ctx.getResources().getDisplayMetrics().density;
        gridPaint.setStyle(Paint.Style.STROKE);
        gridPaint.setStrokeWidth(LoadTraceMath.GRID_W); // viewBox units: onDraw scales the canvas to the view
        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeWidth(LoadTraceMath.LINE_W);
        linePaint.setStrokeJoin(Paint.Join.ROUND);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        setColors(accentColor, gridColor);
        setPoints(LoadTraceMath.generate(LoadTraceMath.DEFAULT_POINTS, LoadTraceMath.DEFAULT_SEED));
        anim.setDuration(LoadTraceMath.CYCLE_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.RESTART);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
        setContentDescription("Waiting for the first sample");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    public void setColors(int accentColor, int gridColor) {
        accent = accentColor;
        gridPaint.setColor(gridColor);
        linePaint.setColor(accentColor);
        headPaint.setColor(accentColor);
        int rgb = accentColor & 0x00ffffff;
        ringPaint.setColor(0x38000000 | rgb); // rgba(...,.22)
        // box-shadow 0 0 14px rgba(...,.7): radial falloff from the dot edge, centred at 0,0 (canvas translates)
        glowPaint.setShader(new RadialGradient(0f, 0f, HEAD_R + GLOW,
                new int[]{0xb3000000 | rgb, 0xb3000000 | rgb, 0x00000000 | rgb},
                new float[]{0f, HEAD_R / (HEAD_R + GLOW), 1f}, Shader.TileMode.CLAMP));
        invalidate();
    }

    /** Replace the placeholder trace: y values as fractions of the frame height (0 = top), at least 2. */
    public void setPoints(float[] yFractions) {
        if (yFractions == null || yFractions.length < 2) return;
        xs = LoadTraceMath.xs(yFractions.length);
        ys = LoadTraceMath.ys(yFractions);
        cum = LoadTraceMath.cumulative(xs, ys);
        invalidate();
    }

    public void start() { wanted = true; update(); }

    /** Stop the drawing loop; the view shows the full line with the head at its end. */
    public void stop() { wanted = false; update(); }

    public boolean isRunning() { return anim.isStarted(); }

    private void update() {
        boolean shown = isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown();
        boolean reduced = !ValueAnimator.areAnimatorsEnabled();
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
        float s = DEFAULT_SCALE_DP * density;
        int w = Math.round((LoadTraceMath.VIEW_W + 2 * MARGIN) * s) + getPaddingLeft() + getPaddingRight();
        int h = Math.round((LoadTraceMath.VIEW_H + 2 * MARGIN) * s) + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    @Override protected void onDraw(Canvas c) {
        float aw = getWidth() - getPaddingLeft() - getPaddingRight();
        float ah = getHeight() - getPaddingTop() - getPaddingBottom();
        // px per viewBox unit from the drawn size: lines, grid and head dot all scale with the view
        float s = LoadTraceMath.fitScale(aw, ah);
        if (s <= 0f) return;
        c.save();
        c.translate(getPaddingLeft() + (aw - LoadTraceMath.VIEW_W * s) / 2f,
                getPaddingTop() + (ah - LoadTraceMath.VIEW_H * s) / 2f);
        c.scale(s, s);

        for (float y : LoadTraceMath.GRID_H) c.drawLine(0f, y, LoadTraceMath.VIEW_W, y, gridPaint);
        for (float x : LoadTraceMath.GRID_V) c.drawLine(x, LoadTraceMath.GRID_Y0, x, LoadTraceMath.GRID_Y1, gridPaint);

        boolean moving = anim.isStarted();
        float p = moving ? phase : 0.8f; // .rm: full line, head at 100%, both opaque
        float drawn = LoadTraceMath.drawnFraction(p);
        float lineA = LoadTraceMath.lineAlpha(p), headA = LoadTraceMath.headAlpha(p);

        int last = LoadTraceMath.pointAt(xs, ys, cum, drawn, pt);
        if (lineA > 0f && drawn > 0f) {
            path.reset();
            path.moveTo(xs[0], ys[0]);
            for (int i = 1; i <= last; i++) path.lineTo(xs[i], ys[i]);
            path.lineTo(pt[0], pt[1]);
            linePaint.setAlpha(alphaOf(accent, lineA));
            c.drawPath(path, linePaint);
        }
        if (headA > 0f) {
            int a = Math.round(headA * 255);
            c.translate(pt[0], pt[1]);
            glowPaint.setAlpha(a);
            c.drawCircle(0f, 0f, HEAD_R + GLOW, glowPaint);
            ringPaint.setAlpha(Math.round(headA * 0x38));
            c.drawCircle(0f, 0f, HEAD_R + RING_W, ringPaint);
            headPaint.setAlpha(alphaOf(accent, headA));
            c.drawCircle(0f, 0f, HEAD_R, headPaint);
        }
        c.restore();
    }

    private static int alphaOf(int color, float f) {
        return Math.round(((color >>> 24) & 0xff) * Math.max(0f, Math.min(1f, f)));
    }
}
