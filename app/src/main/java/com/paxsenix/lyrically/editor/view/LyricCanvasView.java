package com.paxsenix.lyrically.editor.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.res.ResourcesCompat;

import com.google.android.material.color.MaterialColors;
import com.paxsenix.lyrically.R;

import java.util.ArrayList;
import java.util.List;
import com.paxsenix.lyrically.editor.model.SyllableData;

public final class LyricCanvasView extends View {

    private static final float DEFAULT_TEXT_SP = 22f;
    private static final float LINE_SPACING_DP = 6f;
    private static final float HIGHLIGHT_PAD_DP = 4f;
    private static final float HIGHLIGHT_RADIUS_DP = 8f;

    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint activeTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint highlightPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint nextTapPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private float textSizePx;
    private final float lineSpacingPx;
    private final float highlightPadPx;
    private final float highlightRadiusPx;

    private final Typeface boldFont;
    private final Typeface italicFont;

    @Nullable private SyllableData.Line line;
    private long playheadMs = -1;
    private boolean alignRight = false;
    private boolean backgroundVocal = false;

    private boolean isSyncTarget = false;
    private int activeWordIndex = -1;
    private int nextTapIndex = -1;

    private final List<RectF> syllableRects = new ArrayList<>();

    public LyricCanvasView(@NonNull Context c) { this(c, null); }
    public LyricCanvasView(@NonNull Context c, @Nullable AttributeSet a) { this(c, a, 0); }
    public LyricCanvasView(@NonNull Context c, @Nullable AttributeSet a, int defStyle) {
        super(c, a, defStyle);

        textSizePx = sp(DEFAULT_TEXT_SP);
        lineSpacingPx = dp(LINE_SPACING_DP);
        highlightPadPx = dp(HIGHLIGHT_PAD_DP);
        highlightRadiusPx = dp(HIGHLIGHT_RADIUS_DP);

        Typeface baseFont = null;
        try {
            baseFont = ResourcesCompat.getFont(c, R.font.regular);
        } catch (Throwable ignored) {}
        boldFont = baseFont != null
                ? Typeface.create(baseFont, Typeface.BOLD)
                : Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD);
        italicFont = Typeface.create(boldFont, Typeface.BOLD_ITALIC);

        int colorPrimary = MaterialColors.getColor(
                this, androidx.appcompat.R.attr.colorPrimary, 0xFF6750A4);
        int colorOnSurface = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorOnSurface, 0xFF1C1B1F);
        int colorOnSurfaceVariant = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorOnSurfaceVariant, 0xFF49454F);
        int colorPrimaryContainer = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorPrimaryContainer, 0xFFEADDFF);
        int colorOnPrimaryContainer = MaterialColors.getColor(
                this, com.google.android.material.R.attr.colorOnPrimaryContainer, 0xFF21005D);

        configurePaint(textPaint, boldFont, colorOnSurface);
        configurePaint(fillPaint, boldFont, colorPrimary);
        configurePaint(activeTextPaint, boldFont, colorOnPrimaryContainer);
        configurePaint(dimPaint, boldFont, colorOnSurfaceVariant);
        dimPaint.setAlpha(135);
        configurePaint(nextTapPaint, boldFont, colorOnSurface);
        nextTapPaint.setUnderlineText(true);

        highlightPaint.setColor(colorPrimaryContainer);
    }

    private void configurePaint(@NonNull Paint p, @NonNull Typeface tf, int color) {
        p.setTypeface(tf);
        p.setTextSize(textSizePx);
        p.setColor(color);
    }

    public void setTextSizeSp(float spSize) {
        float px = sp(spSize);
        if (Math.abs(px - textSizePx) < 0.5f) return;
        textSizePx = px;
        textPaint.setTextSize(px);
        fillPaint.setTextSize(px);
        activeTextPaint.setTextSize(px);
        dimPaint.setTextSize(px);
        nextTapPaint.setTextSize(px);
        requestLayout();
        invalidate();
    }

    public void setAlignRight(boolean alignRight) {
        if (this.alignRight == alignRight) return;
        this.alignRight = alignRight;
        requestLayout();
        invalidate();
    }

    public void setBackgroundVocal(boolean isBg) {
        if (this.backgroundVocal == isBg) return;
        this.backgroundVocal = isBg;
        Typeface tf = isBg ? italicFont : boldFont;
        textPaint.setTypeface(tf);
        fillPaint.setTypeface(tf);
        activeTextPaint.setTypeface(tf);
        dimPaint.setTypeface(tf);
        nextTapPaint.setTypeface(tf);
        if (getWidth() > 0) {
            int availableW = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
            layoutSyllables(availableW);
        }
        requestLayout();
        invalidate();
    }

    public void setLine(@Nullable SyllableData.Line line) {
        this.line = line;
        if (getWidth() > 0) {
            int availableW = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
            layoutSyllables(availableW);
        }
        requestLayout();
        invalidate();
    }

    public void setPlayheadMs(long ms) {
        if (this.playheadMs == ms) return;
        this.playheadMs = ms;
        invalidate();
    }

    public void setNextTapIndex(int idx) {
        if (this.nextTapIndex == idx && !this.isSyncTarget) return;
        this.isSyncTarget = false;
        this.activeWordIndex = -1;
        this.nextTapIndex = idx;
        invalidate();
    }

    public void setSyncHighlight(boolean isSyncTarget, int activeWordIndex, int nextTapIndex) {
        if (this.isSyncTarget == isSyncTarget
                && this.activeWordIndex == activeWordIndex
                && this.nextTapIndex == nextTapIndex) {
            return;
        }
        this.isSyncTarget = isSyncTarget;
        this.activeWordIndex = activeWordIndex;
        this.nextTapIndex = nextTapIndex;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int paddingH = getPaddingLeft() + getPaddingRight();
        int availableW = Math.max(0, w - paddingH);
        layoutSyllables(availableW);

        int visualLines = Math.max(1, countRenderedLines());
        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float rowHeight = fm.descent - fm.ascent;
        int contentH = (int) Math.ceil(visualLines * rowHeight
                + (visualLines - 1) * lineSpacingPx
                + 2 * highlightPadPx);
        int h = contentH + getPaddingTop() + getPaddingBottom();

        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    private int countRenderedLines() {
        if (syllableRects.isEmpty()) return 1;
        float lastTop = syllableRects.get(0).top;
        int count = 1;
        for (RectF r : syllableRects) {
            if (r.top > lastTop + 0.5f) {
                lastTop = r.top;
                count++;
            }
        }
        return count;
    }

    private void layoutSyllables(int availableW) {
        syllableRects.clear();
        if (line == null || line.syllables.isEmpty() || availableW <= 0) return;

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float lineH = fm.descent - fm.ascent;
        float startX = getPaddingLeft();
        float x = startX;
        float rowTop = getPaddingTop() + highlightPadPx;

        List<Integer> rowStartIndices = new ArrayList<>();
        rowStartIndices.add(0);

        for (int i = 0; i < line.syllables.size(); i++) {
            SyllableData.Syllable s = line.syllables.get(i);
            float w = textPaint.measureText(s.text);

            if (x + w > startX + availableW && x > startX) {
                x = startX;
                rowTop += lineH + lineSpacingPx;
                rowStartIndices.add(i);
            }

            syllableRects.add(new RectF(x, rowTop, x + w, rowTop + lineH));
            x += w;
        }

        if (alignRight && !syllableRects.isEmpty()) {
            for (int r = 0; r < rowStartIndices.size(); r++) {
                int from = rowStartIndices.get(r);
                int to = (r + 1 < rowStartIndices.size())
                        ? rowStartIndices.get(r + 1)
                        : syllableRects.size();
                if (from >= to) continue;
                float rowRight = syllableRects.get(to - 1).right;
                float shift = (startX + availableW) - rowRight;
                if (shift > 0f) {
                    for (int i = from; i < to; i++) {
                        syllableRects.get(i).offset(shift, 0f);
                    }
                }
            }
        }
    }

    @Override
    protected void onDraw(@NonNull Canvas canvas) {
        super.onDraw(canvas);
        if (line == null || line.syllables.isEmpty()) return;
        if (syllableRects.size() != line.syllables.size() && getWidth() > 0) {
            int availableW = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
            layoutSyllables(availableW);
        }
        int renderCount = Math.min(line.syllables.size(), syllableRects.size());
        if (renderCount == 0) return;

        Paint.FontMetrics fm = textPaint.getFontMetrics();

        int pillIdx = isSyncTarget ? activeWordIndex : nextTapIndex;
        if (pillIdx >= 0 && pillIdx < renderCount) {
            boolean showPill = !isSyncTarget || line.syllables.get(pillIdx).hasStarted();
            if (showPill) {
                RectF r = syllableRects.get(pillIdx);
                RectF pill = new RectF(
                        r.left - highlightPadPx * 0.6f,
                        r.top - highlightPadPx * 0.5f,
                        r.right + highlightPadPx * 0.6f,
                        r.bottom + highlightPadPx * 0.5f);
                canvas.drawRoundRect(pill, highlightRadiusPx, highlightRadiusPx, highlightPaint);
            }
        }

        for (int i = 0; i < renderCount; i++) {
            SyllableData.Syllable s = line.syllables.get(i);
            RectF r = syllableRects.get(i);
            float textY = r.bottom - fm.descent;

            if (isSyncTarget && i == activeWordIndex && s.hasStarted()) {
                canvas.drawText(s.text, r.left, textY, activeTextPaint);
                continue;
            }

            if (isSyncTarget && i == nextTapIndex && !s.hasStarted()) {
                canvas.drawText(s.text, r.left, textY, nextTapPaint);
                continue;
            }

            TimingState state = classify(i);
            switch (state) {
                case PAST:
                    canvas.drawText(s.text, r.left, textY, fillPaint);
                    break;

                case FUTURE:
                    canvas.drawText(s.text, r.left, textY, dimPaint);
                    break;

                case CURRENT:
                    canvas.drawText(s.text, r.left, textY, dimPaint);
                    float progress = currentSyllableProgress(i);
                    if (progress > 0f) {
                        float cutX = r.left + (r.right - r.left) * progress;
                        canvas.save();
                        canvas.clipRect(r.left, r.top, cutX, r.bottom);
                        canvas.drawText(s.text, r.left, textY, fillPaint);
                        canvas.restore();
                    }
                    break;
            }
        }
    }

    private enum TimingState { PAST, CURRENT, FUTURE }

    private long resolvedEndMs(int idx) {
        if (line == null) return -1;
        SyllableData.Syllable s = line.syllables.get(idx);
        if (s.endMs >= s.startMs && s.endMs >= 0) return s.endMs;
        if (idx + 1 < line.syllables.size() && line.syllables.get(idx + 1).startMs >= 0) {
            return line.syllables.get(idx + 1).startMs;
        }
        return s.startMs + 300L;
    }

    private TimingState classify(int idx) {
        if (line == null) return TimingState.FUTURE;
        SyllableData.Syllable s = line.syllables.get(idx);
        if (playheadMs < 0 || s.startMs < 0) return TimingState.FUTURE;
        long end = resolvedEndMs(idx);
        if (playheadMs < s.startMs) return TimingState.FUTURE;
        if (playheadMs >= end) return TimingState.PAST;
        return TimingState.CURRENT;
    }

    private float currentSyllableProgress(int idx) {
        if (line == null || playheadMs < 0) return 0f;
        SyllableData.Syllable s = line.syllables.get(idx);
        if (s.startMs < 0) return 0f;
        long end = resolvedEndMs(idx);
        if (end <= s.startMs) return 1f;
        float p = (playheadMs - s.startMs) / (float) (end - s.startMs);
        return Math.max(0f, Math.min(1f, p));
    }

    private float dp(float v) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private float sp(float v) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics());
    }
}
