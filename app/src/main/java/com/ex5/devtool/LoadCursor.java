package com.ex5.devtool;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * Mock 10 "Terminal cursor": monospace lines added one by one (each fades in over 200 ms), a blinking accent caret
 * after the last line, and a "Live" row with a pulsing green dot. One 7 s animator drives the 1 s blink and the
 * 1.4 s pulse (see {@link LoadCursorMath}); line fades read the same frame clock.
 */
public class LoadCursor extends View {
    private static final class Line {
        final String text;
        final boolean ok;
        final long addedAt;
        Line(String text, boolean ok, long addedAt) { this.text = text; this.ok = ok; this.addedAt = addedAt; }
    }

    private static final String CHECK = "\u2713 ";

    private final List<Line> lines = new ArrayList<>();
    private String liveText = "Live \u00b7 nothing yet";
    private boolean showLive = true;
    private boolean showCaret = true;
    private int maxLines = 0;

    private int colorText = 0xffaeaba1;   // --muted: line text and live label
    private int colorOk = 0xff8fbf8a;     // --ok: check mark and live dot (mock value)
    private int colorAccent = 0xff5aa2ff; // --accent: caret

    private int caretW, caretH, caretGap, caretDrop, liveTop, dotPx, dotGap;
    private float lineHeightMult = 1.7f;

    private final TextPaint mono = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint sans = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
    private boolean wanted = true;
    private boolean autoDescription = true;

    public LoadCursor(Context ctx) {
        super(ctx);
        caretW = dp(9);
        caretH = dp(17);
        caretGap = dp(3);
        caretDrop = dp(3);
        liveTop = dp(8);
        dotPx = dp(8);
        dotGap = dp(8);
        mono.setTypeface(Typeface.MONOSPACE);
        mono.setTextSize(sp(14));
        sans.setTypeface(Typeface.SANS_SERIF);
        sans.setTextSize(sp(13));
        anim.setDuration(LoadCursorMath.CLOCK_PERIOD_MS);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setRepeatMode(ValueAnimator.RESTART);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(a -> invalidate());
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
        refreshDescription();
    }

    // ---- public API ----

    /** Adds a line; {@code ok} prefixes a green check (mock: "✓ root helper connected"). Plain lines are drawn as given. */
    public void addLine(String text, boolean ok) {
        lines.add(new Line(text == null ? "" : text, ok, SystemClock.uptimeMillis()));
        int drop = LoadCursorMath.firstKept(lines.size(), maxLines);
        if (drop > 0) lines.subList(0, drop).clear();
        changed();
    }

    public void addOk(String text) { addLine(text, true); }

    public void addPlain(String text) { addLine(text, false); }

    public void clear() {
        lines.clear();
        changed();
    }

    public int getLineCount() { return lines.size(); }

    /** Text after the live dot, e.g. "Live · nothing yet". */
    public void setLiveText(String text) {
        liveText = text == null ? "" : text;
        changed();
    }

    public void setShowLive(boolean show) {
        showLive = show;
        changed();
    }

    public void setShowCaret(boolean show) {
        showCaret = show;
        invalidate();
    }

    /** Keep only the newest {@code max} lines (0 = keep all). */
    public void setMaxLines(int max) {
        maxLines = Math.max(0, max);
        int drop = LoadCursorMath.firstKept(lines.size(), maxLines);
        if (drop > 0) lines.subList(0, drop).clear();
        changed();
    }

    public void setColors(int text, int ok, int accent) {
        colorText = text; colorOk = ok; colorAccent = accent;
        invalidate();
    }

    /** Text sizes in px for the monospace lines and the live label. */
    public void setTextSizesPx(float monoPx, float livePx) {
        mono.setTextSize(monoPx);
        sans.setTextSize(livePx);
        requestLayout();
        invalidate();
    }

    /** Caret size, gap after the text and how far it sits below the baseline, all px. */
    public void setCaretSize(int widthPx, int heightPx, int gapPx, int dropPx) {
        caretW = Math.max(1, widthPx); caretH = Math.max(1, heightPx); caretGap = Math.max(0, gapPx); caretDrop = dropPx;
        requestLayout();
        invalidate();
    }

    /** Live row: gap above it, dot diameter and gap after the dot, all px. */
    public void setLiveSizes(int topPx, int dotPx, int dotGapPx) {
        liveTop = Math.max(0, topPx); this.dotPx = Math.max(1, dotPx); dotGap = Math.max(0, dotGapPx);
        requestLayout();
        invalidate();
    }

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
        super.setContentDescription(cd == null ? autoText() : cd);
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

    private boolean reducedMotion() {
        return !ValueAnimator.areAnimatorsEnabled();
    }

    private void updateRunning() {
        boolean run = wanted && isAttachedToWindow() && getWindowVisibility() == VISIBLE && isShown() && !reducedMotion();
        if (run) {
            if (!anim.isStarted()) anim.start();
        } else if (anim.isStarted()) {
            anim.cancel();
        }
        invalidate();
    }

    private void changed() {
        refreshDescription();
        requestLayout();
        invalidate();
    }

    private String autoText() {
        String last = lines.isEmpty() ? null : lines.get(lines.size() - 1).text;
        return LoadCursorMath.describe(last, liveText, showLive);
    }

    private void refreshDescription() {
        if (autoDescription) super.setContentDescription(autoText());
    }

    // ---- measure / draw ----

    private int lineHeight() {
        return Math.round(mono.getTextSize() * lineHeightMult);
    }

    private int liveHeight() {
        Paint.FontMetricsInt fm = sans.getFontMetricsInt();
        return Math.max(dotPx, fm.descent - fm.ascent);
    }

    private float lineWidth(Line l) {
        return (l.ok ? mono.measureText(CHECK) : 0f) + mono.measureText(l.text);
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        float w = 0f;
        for (int i = 0; i < lines.size(); i++) {
            float lw = lineWidth(lines.get(i));
            if (i == lines.size() - 1 && showCaret) lw += caretGap + caretW;
            w = Math.max(w, lw);
        }
        if (showLive) w = Math.max(w, dotPx + dotGap + sans.measureText(liveText));
        int h = lines.size() * lineHeight() + (showLive ? (lines.isEmpty() ? 0 : liveTop) + liveHeight() : 0);
        if (lines.isEmpty() && !showLive) h = lineHeight();
        int dw = getPaddingLeft() + getPaddingRight() + (int) Math.ceil(w);
        int dh = getPaddingTop() + getPaddingBottom() + h;
        setMeasuredDimension(resolveSize(Math.max(dw, getSuggestedMinimumWidth()), wSpec),
                resolveSize(Math.max(dh, getSuggestedMinimumHeight()), hSpec));
    }

    @Override
    protected void onDraw(Canvas c) {
        boolean rm = reducedMotion();
        long t = LoadCursorMath.clockMs(anim.getAnimatedFraction());
        long now = SystemClock.uptimeMillis();
        boolean fading = false;
        int left = getPaddingLeft();
        int right = getWidth() - getPaddingRight();
        int lh = lineHeight();
        Paint.FontMetrics fm = mono.getFontMetrics();
        int y = getPaddingTop();

        for (int i = 0; i < lines.size(); i++) {
            Line l = lines.get(i);
            boolean last = i == lines.size() - 1;
            float a = rm ? 1f : LoadCursorMath.lineAlpha(now - l.addedAt);
            if (a < 1f) fading = true;
            int alpha = Math.round(a * 255);
            float baseline = y + lh / 2f - (fm.ascent + fm.descent) / 2f;
            float x = left;
            if (l.ok) {
                mono.setColor(colorOk);
                mono.setAlpha(alpha);
                c.drawText(CHECK, x, baseline, mono);
                x += mono.measureText(CHECK);
            }
            float room = Math.max(0f, right - x - (last && showCaret ? caretGap + caretW : 0));
            CharSequence shown = TextUtils.ellipsize(l.text, mono, room, TextUtils.TruncateAt.END);
            mono.setColor(colorText);
            mono.setAlpha(alpha);
            c.drawText(shown, 0, shown.length(), x, baseline, mono);
            if (last && showCaret && (rm || LoadCursorMath.caretVisible(t))) {
                float cx = x + mono.measureText(shown, 0, shown.length()) + caretGap;
                fill.setColor(colorAccent);
                fill.setAlpha(alpha);
                c.drawRect(cx, baseline + caretDrop - caretH, cx + caretW, baseline + caretDrop, fill);
            }
            y += lh;
        }

        if (showLive) {
            if (!lines.isEmpty()) y += liveTop;
            int h = liveHeight();
            float cy = y + h / 2f;
            fill.setColor(colorOk);
            fill.setAlpha(Math.round((rm ? 1f : LoadCursorMath.pulseAlpha(t)) * 255));
            c.drawCircle(left + dotPx / 2f, cy, dotPx / 2f, fill);
            Paint.FontMetrics sf = sans.getFontMetrics();
            float tx = left + dotPx + dotGap;
            CharSequence shown = TextUtils.ellipsize(liveText, sans, Math.max(0f, right - tx), TextUtils.TruncateAt.END);
            sans.setColor(colorText);
            c.drawText(shown, 0, shown.length(), tx, cy - (sf.ascent + sf.descent) / 2f, sans);
        }

        // Stopped (hidden or stop()) but a line is still fading in: one more frame keeps the fade finishing; it ends
        // within 200 ms, so this is not a loop.
        if (fading && !anim.isRunning()) postInvalidateOnAnimation();
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private float sp(float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }
}
