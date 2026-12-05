package com.ex5.devtool;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * Radar loader (mock 7): a scope with two rings and a crosshair, a sweeping conic trail with a line, an expanding
 * pulse and a centre icon frame. One fixed icon ({@link #setIcon}) or all four in turn, one per sweep ({@link #cycle}).
 * Every size and stroke follows the 132-unit mock scope, scaled to the view's drawn diameter (LoadRadarMath.unit),
 * so a bigger view gets thicker lines in the same proportion as the mock.
 */
public class LoadRadar extends View {
    /** Called on the UI thread when the shown icon changes in cycle mode, so a page can swap its sentence. */
    public interface OnKindChange { void onKindChange(LoadRadarMath.Kind kind); }

    private final int defaultSize;
    private int green = 0xff7fe0a0, blue = 0xff5aa2ff, line = 0xff2c2c28, rim = 0xff3a3a34, raised = 0xff24241f;

    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path[] iconPaths = new Path[4];
    private final Path iconDot = new Path();
    private final RectF rect = new RectF();
    private final Matrix matrix = new Matrix();

    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    private LoadRadarMath.Kind fixed = LoadRadarMath.Kind.USB;
    private boolean cycling = false, wanted = true, reduced = false, customDesc = false;
    private long t = 0;
    private int shaderTint = 0, shaderSize = -1;
    private LoadRadarMath.Kind lastKind = null;
    private OnKindChange listener;

    /** @param sizePx scope diameter used for wrap_content (mock: 132 dp). */
    public LoadRadar(Context ctx, int sizePx) {
        super(ctx);
        defaultSize = Math.max(1, sizePx);
        stroke.setStyle(Paint.Style.STROKE);
        fill.setStyle(Paint.Style.FILL);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
        icon.setStrokeWidth(LoadRadarMath.ICON_STROKE); // viewBox units; drawIcon scales the canvas to the view
        buildIcons();
        anim.setDuration(LoadRadarMath.CYCLE_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.RESTART);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> {
            t = (long) ((float) a.getAnimatedValue() * LoadRadarMath.CYCLE_MS);
            notifyKind();
            invalidate();
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator a) {
                // An infinite animator only ends by itself when the system turns animations off.
                if (!ValueAnimator.areAnimatorsEnabled()) { reduced = true; invalidate(); }
            }
        });
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        updateDescription();
    }

    /** Show one icon all the time (stops cycling). */
    public void setIcon(LoadRadarMath.Kind kind) {
        if (kind == null) kind = LoadRadarMath.Kind.USB;
        fixed = kind;
        cycling = false;
        updateDescription();
        invalidate();
    }

    /** true: USB drive, PC, Wi-Fi, phone in turn, one per 2.4 s sweep, scope tint following the icon. */
    public void cycle(boolean on) {
        cycling = on;
        lastKind = null;
        updateDescription();
        invalidate();
    }

    public boolean isCycling() { return cycling; }

    /** Icon shown now (the fixed one, or the one owning the current sweep). */
    public LoadRadarMath.Kind currentKind() {
        if (!cycling) return fixed;
        return reduced ? LoadRadarMath.Kind.USB : LoadRadarMath.kindAt(t);
    }

    public void setOnKindChange(OnKindChange l) { listener = l; }

    /** Colours as ARGB ints: USB green, blue for the other icons, inner rings and crosshair, outer rim, icon frame fill. */
    public void setColors(int usbGreen, int accentBlue, int lineColor, int rimColor, int raisedColor) {
        green = usbGreen; blue = accentBlue; line = lineColor; rim = rimColor; raised = raisedColor;
        shaderSize = -1;
        invalidate();
    }

    public void start() { wanted = true; update(); }

    public void stop() { wanted = false; update(); }

    @Override public void setContentDescription(CharSequence d) {
        customDesc = d != null;
        super.setContentDescription(d != null ? d : defaultDescription());
    }

    private String defaultDescription() {
        return cycling ? "Searching, waiting for a device" : fixed.title;
    }

    private void updateDescription() {
        if (!customDesc) super.setContentDescription(defaultDescription());
    }

    private void notifyKind() {
        if (!cycling || listener == null) return;
        LoadRadarMath.Kind k = currentKind();
        if (k != lastKind) { lastKind = k; listener.onKindChange(k); }
    }

    private void update() {
        if (anim == null) return; // called from super constructor paths
        reduced = !ValueAnimator.areAnimatorsEnabled();
        boolean run = wanted && !reduced && isAttachedToWindow()
                && getWindowVisibility() == VISIBLE && isShown();
        if (run && !anim.isStarted()) anim.start();
        else if (!run && anim.isStarted()) anim.cancel();
        notifyKind();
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
        float cx = getPaddingLeft() + w / 2f, cy = getPaddingTop() + h / 2f, r = d / 2f;
        float k = LoadRadarMath.unit(d);

        boolean moving = !reduced && anim.isStarted();
        int tint = tintNow(moving);

        // background glow: radial-gradient(circle, tint 8%, transparent 70%) clipped to the circle
        ensureShaders(tint, cx, cy, d);
        c.drawCircle(cx, cy, r, glow);

        // outer rim, two inner rings, crosshair
        stroke.setStrokeWidth(LoadRadarMath.hairline(d));
        stroke.setColor(rim);
        c.drawCircle(cx, cy, r - stroke.getStrokeWidth() / 2f, stroke);
        stroke.setColor(line);
        float inner = r - k; // inside the 1 px rim, like the mock's absolutely placed children
        c.drawCircle(cx, cy, inner - 22f * k - stroke.getStrokeWidth() / 2f, stroke);
        c.drawCircle(cx, cy, inner - 44f * k - stroke.getStrokeWidth() / 2f, stroke);
        c.drawLine(cx - inner, cy, cx + inner, cy, stroke);
        c.drawLine(cx, cy - inner, cx, cy + inner, stroke);

        // expanding pulse (hidden with reduced motion)
        if (moving) {
            float s = LoadRadarMath.pulseScale(t);
            stroke.setColor(LoadRadarMath.withAlpha(tint, LoadRadarMath.pulseAlpha(t)));
            stroke.setStrokeWidth(LoadRadarMath.pulseStroke(d, s));
            c.drawCircle(cx, cy, (inner - k) * s, stroke);
        }

        // conic trail + sweep line
        float angle = moving ? LoadRadarMath.sweepDegrees(t) : LoadRadarMath.STATIC_SWEEP_DEG;
        c.save();
        c.rotate(angle, cx, cy);
        c.drawCircle(cx, cy, inner, trail);
        fill.setColor(tint);
        float sweepHalf = LoadRadarMath.sweepLineWidth(d) / 2f;
        rect.set(cx - sweepHalf, cy - inner, cx + sweepHalf, cy);
        c.drawRoundRect(rect, sweepHalf, sweepHalf, fill);
        c.restore();

        // centre icon frame: 42 x 42, radius 12, raised fill, 1 px tint border
        float half = 21f * k;
        rect.set(cx - half, cy - half, cx + half, cy + half);
        fill.setColor(raised);
        c.drawRoundRect(rect, 12f * k, 12f * k, fill);
        stroke.setColor(tint);
        stroke.setStrokeWidth(LoadRadarMath.hairline(d));
        float in = stroke.getStrokeWidth() / 2f;
        rect.inset(in, in);
        c.drawRoundRect(rect, 12f * k - in, 12f * k - in, stroke);

        // icons: 26 x 26 from a 24-unit viewBox
        if (!cycling) {
            drawIcon(c, fixed, cx, cy, d, 1f, 1f, 0f);
        } else if (!moving) {
            drawIcon(c, LoadRadarMath.Kind.USB, cx, cy, d, 1f, 1f, 0f);
        } else {
            for (LoadRadarMath.Kind kind : LoadRadarMath.Kind.values()) {
                float p = LoadRadarMath.iconPhase(t, kind);
                float a = LoadRadarMath.iconAlpha(p);
                if (a <= 0f) continue;
                drawIcon(c, kind, cx, cy, d, a, LoadRadarMath.iconScale(p), LoadRadarMath.iconRotation(p));
            }
        }
    }

    private int tintNow(boolean moving) {
        if (!cycling) return fixed.green() ? green : blue;
        if (!moving) return green; // reduced motion: first icon (USB) and its tint
        return LoadRadarMath.mix(green, blue, LoadRadarMath.tintToBlue(t));
    }

    /** Shaders live in canvas space at the scope centre (canvas.rotate turns the trail); rebuilt only on tint or layout change. */
    private void ensureShaders(int tint, float cx, float cy, float d) {
        int size = Math.round(d) * 31 + Math.round(cx * 2f) * 7919 + Math.round(cy * 2f);
        if (tint == shaderTint && size == shaderSize && trail.getShader() != null) return;
        shaderTint = tint;
        shaderSize = size;
        int clear = tint & 0x00ffffff;
        // CSS conic-gradient starts at 12 o'clock; SweepGradient starts at 3 o'clock, so turn it back 90 degrees.
        SweepGradient sg = new SweepGradient(cx, cy,
                new int[] {clear, clear, LoadRadarMath.withAlpha(tint, LoadRadarMath.TRAIL_ALPHA), clear},
                new float[] {0f, LoadRadarMath.TRAIL_START, LoadRadarMath.TRAIL_END, 1f});
        matrix.setRotate(-90f, cx, cy);
        sg.setLocalMatrix(matrix);
        trail.setShader(sg);
        // farthest-corner of the square box is r * sqrt 2; the glow ends at 70 % of it
        float glowR = (float) (d / 2f * Math.sqrt(2) * 0.7);
        glow.setShader(new RadialGradient(cx, cy, glowR,
                LoadRadarMath.withAlpha(tint, LoadRadarMath.GLOW_ALPHA), clear, Shader.TileMode.CLAMP));
    }

    /** Draws one icon in its viewBox units on a canvas scaled to the scope, so its 1.8 stroke scales with {@code d}. */
    private void drawIcon(Canvas c, LoadRadarMath.Kind kind, float cx, float cy, float d,
                          float alpha, float scale, float rot) {
        float unit = LoadRadarMath.iconUnit(d);
        int color = kind.green() ? green : blue;
        c.save();
        c.translate(cx, cy);
        c.rotate(rot);
        c.scale(scale * unit, scale * unit);
        c.translate(-12f, -12f);
        icon.setStyle(Paint.Style.STROKE);
        icon.setColor(LoadRadarMath.withAlpha(color, alpha));
        c.drawPath(iconPaths[kind.ordinal()], icon);
        if (kind == LoadRadarMath.Kind.WIFI) {
            icon.setStyle(Paint.Style.FILL_AND_STROKE);
            c.drawPath(iconDot, icon);
            icon.setStyle(Paint.Style.STROKE);
        }
        c.restore();
    }

    /** The four mock SVG icons as Paths in their 24 x 24 viewBox (stroke 1.8, round caps and joins). */
    private void buildIcons() {
        Path usb = new Path();
        usb.addRoundRect(new RectF(7f, 10f, 17f, 21.5f), 2f, 2f, Path.Direction.CW);
        usb.moveTo(9.5f, 10f); usb.lineTo(9.5f, 3.5f); usb.lineTo(14.5f, 3.5f); usb.lineTo(14.5f, 10f);
        usb.moveTo(11f, 6.5f); usb.lineTo(11.01f, 6.5f);
        usb.moveTo(13f, 6.5f); usb.lineTo(13.01f, 6.5f);

        Path pc = new Path();
        pc.addRoundRect(new RectF(3f, 4.5f, 21f, 16.5f), 2f, 2f, Path.Direction.CW);
        pc.moveTo(8.5f, 20f); pc.lineTo(15.5f, 20f);
        pc.moveTo(12f, 16.5f); pc.lineTo(12f, 20f);

        Path wifi = new Path();
        arc(wifi, 2.8f, 9.2f, 21.2f, 9.2f, 13f);
        arc(wifi, 6f, 12.6f, 18f, 12.6f, 8.4f);
        arc(wifi, 9.2f, 16f, 14.8f, 16f, 3.8f);
        iconDot.addCircle(12f, 19.2f, 0.9f, Path.Direction.CW);

        Path phone = new Path();
        phone.addRoundRect(new RectF(7f, 2.5f, 17f, 21.5f), 2.4f, 2.4f, Path.Direction.CW);
        phone.moveTo(11f, 18.5f); phone.lineTo(13f, 18.5f);

        iconPaths[LoadRadarMath.Kind.USB.ordinal()] = usb;
        iconPaths[LoadRadarMath.Kind.PC.ordinal()] = pc;
        iconPaths[LoadRadarMath.Kind.WIFI.ordinal()] = wifi;
        iconPaths[LoadRadarMath.Kind.PHONE.ordinal()] = phone;
    }

    private static void arc(Path p, float x1, float y1, float x2, float y2, float r) {
        float[] a = LoadRadarMath.svgArc(x1, y1, x2, y2, r);
        p.arcTo(new RectF(a[0] - r, a[1] - r, a[0] + r, a[1] + r), a[2], a[3], true);
    }
}
