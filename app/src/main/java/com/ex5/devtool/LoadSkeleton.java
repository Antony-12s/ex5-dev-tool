package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Skeleton placeholders with a shimmer sweep.
 * <ul>
 *   <li>List mode (mock 2): rows of a round icon, a title bar, a subtitle bar and a short trailing bar. {@link #setRows(int)}.</li>
 *   <li>Chip mode (mock 5): one rounded value placeholder, made with {@link #chip(Context, int, int)}.</li>
 * </ul>
 * One shared gradient shader (transparent, white 8 %, transparent) is translated by the animation phase. Each block gets the
 * band at its own width, like the mock's per-element {@code ::after}. One ValueAnimator, 1.4 s, ease-in-out per sweep.
 * Reduced motion: the blocks stay, the shine is not drawn.
 * Sizes are px; the defaults are the mock's dp values times the display density.
 */
public class LoadSkeleton extends View {
    private static final int MODE_LIST = 0;
    private static final int MODE_CHIP = 1;

    private final int mode;
    private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Matrix shineMatrix = new Matrix();
    private final RectF rect = new RectF();
    private LinearGradient shader;

    private int rows = 4;
    // list geometry (px)
    private int icon, gap, lineA, lineB, lineGap, trailingW, trailingH, rowGap;
    private float radius;
    // chip geometry (px)
    private int chipW, chipH;

    private ValueAnimator anim;
    private float phase;           // linear 0..1 from the animator
    private boolean wanted = true; // start() / stop()
    private boolean attached;
    private boolean moving;        // animator running and shine drawn

    /** List skeleton with the mock's base colour {@code #24241f} and 4 rows. */
    public LoadSkeleton(Context ctx) { this(ctx, 0xff24241f); }

    /** List skeleton with a custom block colour. */
    public LoadSkeleton(Context ctx, int baseColor) { this(ctx, baseColor, MODE_LIST, 0, 0); }

    private LoadSkeleton(Context ctx, int baseColor, int mode, int w, int h) {
        super(ctx);
        this.mode = mode;
        float d = ctx.getResources().getDisplayMetrics().density;
        icon = px(36, d); gap = px(12, d); lineA = px(11, d); lineB = px(9, d); lineGap = px(7, d);
        trailingW = px(46, d); trailingH = px(11, d); rowGap = px(12, d); radius = 8 * d;
        chipW = w > 0 ? w : px(54, d);
        chipH = h > 0 ? h : px(16, d);
        basePaint.setColor(baseColor);
        setShineColor(LoadSkeletonMath.SHINE_COLOR);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        setContentDescription(mode == MODE_CHIP ? "Loading value" : "Loading list");
    }

    /** Value placeholder chip (mock 5), block colour {@code #24241f}. Size in px; 0 means the mock default 54 x 16 dp. */
    public static LoadSkeleton chip(Context ctx, int widthPx, int heightPx) {
        return chip(ctx, widthPx, heightPx, 0xff24241f);
    }

    /** Value placeholder chip with a custom block colour. */
    public static LoadSkeleton chip(Context ctx, int widthPx, int heightPx, int baseColor) {
        return new LoadSkeleton(ctx, baseColor, MODE_CHIP, widthPx, heightPx);
    }

    private static int px(float dp, float d) { return Math.round(dp * d); }

    // ---- setters -------------------------------------------------------------------------------------------------

    /** Number of placeholder rows (list mode), clamped to 0..40. */
    public void setRows(int n) {
        int c = LoadSkeletonMath.clampRows(n);
        if (c == rows) return;
        rows = c;
        requestLayout();
        invalidate();
    }

    public int getRows() { return rows; }

    /** Block colour and shine colour (shine default white at 8 % alpha). */
    public void setColors(int baseColor, int shineColor) {
        basePaint.setColor(baseColor);
        setShineColor(shineColor);
        invalidate();
    }

    private void setShineColor(int shine) {
        // Unit gradient 0..1 along x; scaled to each block's width by the local matrix.
        shader = new LinearGradient(0f, 0f, 1f, 0f, new int[] {shine & 0x00ffffff, shine, shine & 0x00ffffff},
                null, Shader.TileMode.CLAMP);
        shinePaint.setShader(shader);
    }

    /** List row sizes in px: icon diameter, gaps, the two bar heights, trailing bar size, gap between rows. */
    public void setRowSizes(int iconPx, int gapPx, int lineAPx, int lineGapPx, int lineBPx,
                            int trailingWPx, int trailingHPx, int rowGapPx) {
        icon = iconPx; gap = gapPx; lineA = lineAPx; lineGap = lineGapPx; lineB = lineBPx;
        trailingW = trailingWPx; trailingH = trailingHPx; rowGap = rowGapPx;
        requestLayout();
        invalidate();
    }

    /** Wanted corner radius in px (capped at half of each block's height). Default 8 dp. */
    public void setCornerRadius(float px) { radius = px; invalidate(); }

    /** Chip size in px (chip mode). */
    public void setChipSize(int widthPx, int heightPx) {
        chipW = widthPx; chipH = heightPx;
        requestLayout();
        invalidate();
    }

    // ---- animation lifecycle -------------------------------------------------------------------------------------

    /** Ask for movement. Runs only while attached, visible and with system animations on. */
    public void start() { wanted = true; update(); }

    /** Stop movement; the static blocks stay. */
    public void stop() { wanted = false; update(); }

    private void update() {
        boolean run = LoadSkeletonMath.shouldAnimate(wanted, attached,
                getWindowVisibility() == VISIBLE, isShown(), ValueAnimator.areAnimatorsEnabled());
        if (run) {
            if (anim == null) {
                anim = ValueAnimator.ofFloat(0f, 1f);
                anim.setDuration(LoadSkeletonMath.PERIOD_MS);
                anim.setRepeatCount(ValueAnimator.INFINITE);
                anim.setRepeatMode(ValueAnimator.RESTART);
                anim.setInterpolator(new LinearInterpolator()); // easing is applied per sweep in LoadSkeletonMath
                anim.addUpdateListener(a -> {
                    phase = (float) a.getAnimatedValue();
                    invalidate();
                });
            }
            if (!anim.isStarted()) anim.start();
            moving = true;
        } else {
            if (anim != null) anim.cancel();
            moving = false;
            invalidate();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        update();
    }

    @Override protected void onDetachedFromWindow() {
        attached = false;
        update();
        super.onDetachedFromWindow();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (attached) update();
    }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (attached) update();
    }

    // ---- measure and draw ----------------------------------------------------------------------------------------

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int padW = getPaddingLeft() + getPaddingRight();
        int padH = getPaddingTop() + getPaddingBottom();
        int w, h;
        if (mode == MODE_CHIP) {
            w = chipW + padW;
            h = chipH + padH;
        } else {
            float d = getResources().getDisplayMetrics().density;
            w = icon + 2 * gap + trailingW + px(200, d) + padW; // wrap_content: room for a readable title bar
            h = LoadSkeletonMath.listHeight(rows, rowHeight(), rowGap) + padH;
        }
        setMeasuredDimension(resolveSize(Math.max(w, getSuggestedMinimumWidth()), widthSpec),
                resolveSize(Math.max(h, getSuggestedMinimumHeight()), heightSpec));
    }

    private int rowHeight() { return LoadSkeletonMath.rowHeight(icon, lineA, lineGap, lineB, trailingH); }

    @Override protected void onDraw(Canvas c) {
        float offset = LoadSkeletonMath.shimmerOffset(phase);
        int left = getPaddingLeft(), top = getPaddingTop();
        int right = getWidth() - getPaddingRight();
        if (mode == MODE_CHIP) {
            block(c, left, top, Math.min(right, left + chipW), top + chipH, offset);
            return;
        }
        int contentW = Math.max(0, right - left);
        int text = LoadSkeletonMath.textColumnWidth(contentW, icon, gap, trailingW);
        int rh = rowHeight();
        int bottomLimit = getHeight() - getPaddingBottom();
        for (int i = 0; i < rows; i++) {
            int y = top + i * (rh + rowGap);
            if (y >= bottomLimit) break;
            float cy = y + rh / 2f;
            // round icon
            block(c, left, cy - icon / 2f, left + icon, cy + icon / 2f, offset, icon / 2f);
            // two text bars, centred as a group
            float tx = left + icon + gap;
            float ty = cy - (lineA + lineGap + lineB) / 2f;
            block(c, tx, ty, tx + text * LoadSkeletonMath.lineAFraction(i), ty + lineA, offset);
            float by = ty + lineA + lineGap;
            block(c, tx, by, tx + text * LoadSkeletonMath.lineBFraction(i), by + lineB, offset);
            // trailing short bar (size / date column)
            float zx = right - trailingW;
            block(c, zx, cy - trailingH / 2f, right, cy + trailingH / 2f, offset);
        }
    }

    private void block(Canvas c, float l, float t, float r, float b, float offset) {
        block(c, l, t, r, b, offset, LoadSkeletonMath.cornerRadius(radius, b - t));
    }

    private void block(Canvas c, float l, float t, float r, float b, float offset, float rad) {
        if (r <= l || b <= t) return;
        rect.set(l, t, r, b);
        c.drawRoundRect(rect, rad, rad, basePaint);
        if (!moving) return; // reduced motion / stopped: blocks only, like the mock's .rm rule
        float w = r - l;
        shineMatrix.setScale(w, 1f);
        shineMatrix.postTranslate(l + offset * w, 0f);
        shader.setLocalMatrix(shineMatrix);
        c.drawRoundRect(rect, rad, rad, shinePaint);
    }
}
