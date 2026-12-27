package com.paxsenix.lyrically.lyrics.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.util.SparseArray;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.flexbox.FlexLine;
import com.google.android.flexbox.FlexboxLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Faithful re-creation of Apple Music {@code FullWidthAlphaGradientFlexboxLayout}.
 *
 * <p>Supports dual-band vertical mask splitting ({@link MaskBand#TOP} for primary words and
 * {@link MaskBand#BOTTOM} for per-word pronunciation stacked directly beneath them), while keeping
 * unsplit rows (including translation lines wrapped at the bottom) in {@link MaskBand#TOP}.
 */
public class FullWidthAlphaGradientFlexboxLayout extends FlexboxLayout {

	/** Mirrors Apple Music {@code FullWidthAlphaGradientFlexboxLayout$b}. */
	public enum MaskBand {
		TOP,
		BOTTOM
	}

	/** Predicate deciding whether a {@link FlexLine} should be split into TOP and BOTTOM masks. */
	public interface SplitPredicate {
		boolean shouldSplit(@NonNull FlexLine flexLine);
	}

	/** A per-flex-row alpha mask. Keyed by the row's first child index. */
	public static final class Mask {
		public final int lineTop;
		public final int lineBottom;
		public final int firstChildIndex;
		public final int lastChildIndex;
		public final MaskBand band;

		private final FullWidthAlphaGradientFlexboxLayout owner;
		private final Rect rect = new Rect();
		private final Paint paint;
		// Default to 18% dim white (Apple player_vibrant_tertiary) instead of 0xFF000000 so a freshly
		// rebuilt mask can NEVER flash unmasked solid white (#FFFFFFFF) for a frame before sweep runs!
		private int[] colors = {0x2EFFFFFF, 0x2EFFFFFF};
		private float[] positions = null;
		private float sweepFraction;
		private boolean dirty = true;

		Mask(FullWidthAlphaGradientFlexboxLayout owner, int lineTop, int lineBottom,
			 int firstChildIndex, int lastChildIndex, MaskBand band) {
			this.owner = owner;
			this.lineTop = lineTop;
			this.lineBottom = lineBottom;
			this.firstChildIndex = firstChildIndex;
			this.lastChildIndex = lastChildIndex;
			this.band = band;
			paint = new Paint(Paint.ANTI_ALIAS_FLAG);
			paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
		}

		public void setGradient(int[] colors, @Nullable float[] positions) {
			setGradient(colors, positions, null);
		}

		public void setGradient(int[] colors, @Nullable float[] positions, @Nullable Float fraction) {
			setGradient(colors, positions, fraction, fraction);
		}

		public void setGradient(int[] colors, @Nullable float[] positions,
								@Nullable Float fraction, @Nullable Float visualFraction) {
			if (colors == null || colors.length < 2) {
				throw new IllegalArgumentException("needs >= 2 colors");
			}
			if (positions != null && positions.length != colors.length) {
				throw new IllegalArgumentException("color and position arrays must be equal length");
			}
			this.colors = colors;
			this.positions = positions;
			if (fraction != null) this.sweepFraction = fraction;
			this.dirty = true;
			owner.invalidate();
		}

		public void resetToEdge(boolean rtl) {
			this.sweepFraction = rtl ? 1f : 0f;
			this.dirty = true;
			owner.invalidate();
		}

		public float sweepFraction() {
			return sweepFraction;
		}

		public float visualSweepFraction() {
			return sweepFraction;
		}

		public int[] colors() {
			return colors;
		}

		public float[] positions() {
			return positions;
		}
	}

	/** Primary masks ({@code T} in Apple Music). */
	private final SparseArray<Mask> topMasks = new SparseArray<>();
	/** Secondary bottom-band pronunciation masks ({@code U} in Apple Music). */
	private final SparseArray<Mask> bottomMasks = new SparseArray<>();
	private int lastMaskWidth = -1;
	private int lastMaskFlexLineCount = -1;
	private int lastMaskTopologyHash = 0;
	private final Paint fallbackDimMaskPaint;
	@Nullable
	private Paint canvasLayerPaint;

	public FullWidthAlphaGradientFlexboxLayout(@NonNull Context context) {
		super(context);
		fallbackDimMaskPaint = createFallbackDimPaint();
	}

	public FullWidthAlphaGradientFlexboxLayout(@NonNull Context context, AttributeSet attrs) {
		super(context, attrs);
		fallbackDimMaskPaint = createFallbackDimPaint();
	}

	public FullWidthAlphaGradientFlexboxLayout(@NonNull Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		fallbackDimMaskPaint = createFallbackDimPaint();
	}

	private static Paint createFallbackDimPaint() {
		Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
		p.setColor(0x2EFFFFFF);
		p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
		return p;
	}

	public void rebuildMasks() {
		rebuildMasks(null, null);
	}

	public void rebuildMasks(boolean invalidateAfterClear) {
		if (invalidateAfterClear) {
			topMasks.clear();
			bottomMasks.clear();
			invalidate();
		}
		rebuildMasks(null, null);
	}

	/**
	 * Mirrors Apple Music {@code w(Integer splitHeight, Function1 shouldSplitLine)}:
	 * splits eligible flex lines into a TOP mask (main lyric word) and a BOTTOM mask (pronunciation).
	 */
	public void rebuildMasks(@Nullable Integer splitHeight, @Nullable SplitPredicate shouldSplitLine) {
		topMasks.clear();
		bottomMasks.clear();
		List<FlexLine> flexLines = getFlexLines();
		int cumulative = 0;
		for (FlexLine line : flexLines) {
			int first = line.getFirstIndex();
			int cross = line.getCrossSize();
			int last = (first + line.getItemCount()) - 1;
			boolean split = splitHeight != null && splitHeight > 0 && splitHeight < cross
					&& (shouldSplitLine == null || shouldSplitLine.shouldSplit(line));
			if (split) {
				topMasks.put(first, new Mask(this, cumulative, cumulative + splitHeight, first, last, MaskBand.TOP));
				bottomMasks.put(first, new Mask(this, cumulative + splitHeight, cumulative + cross, first, last, MaskBand.BOTTOM));
			} else {
				topMasks.put(first, new Mask(this, cumulative, cumulative + cross, first, last, MaskBand.TOP));
			}
			cumulative += cross;
		}
		lastMaskWidth = getWidth() > 0 ? getWidth() : getMeasuredWidth();
		lastMaskFlexLineCount = flexLines.size();
		lastMaskTopologyHash = computeFlexTopologyHash(flexLines);
		invalidate();
	}

	private static int computeFlexTopologyHash(List<FlexLine> flexLines) {
		int h = 1;
		for (int i = 0; i < flexLines.size(); i++) {
			FlexLine fl = flexLines.get(i);
			h = 31 * h + fl.getFirstIndex();
			h = 31 * h + fl.getItemCount();
			h = 31 * h + fl.getCrossSize();
		}
		return h;
	}

	public boolean isMaskTopologyStale(int expectedWidth) {
		if (topMasks.size() == 0) return true;
		if (lastMaskWidth != expectedWidth) return true;
		List<FlexLine> flexLines = getFlexLines();
		if (flexLines.size() != lastMaskFlexLineCount) return true;
		return computeFlexTopologyHash(flexLines) != lastMaskTopologyHash;
	}

	public void w() {
		rebuildMasks();
	}

	public void w(@Nullable Integer splitHeight, @Nullable SplitPredicate shouldSplitLine) {
		rebuildMasks(splitHeight, shouldSplitLine);
	}

	public void v(boolean invalidate) {
		topMasks.clear();
		bottomMasks.clear();
		lastMaskWidth = -1;
		lastMaskFlexLineCount = -1;
		lastMaskTopologyHash = 0;
		if (invalidate) invalidate();
	}

	public int getLastMaskWidth() {
		return lastMaskWidth;
	}

	public int getLastMaskFlexLineCount() {
		return lastMaskFlexLineCount;
	}

	public int maskCount() {
		return topMasks.size();
	}

	public boolean hasBottomMasks() {
		return bottomMasks.size() > 0;
	}

	public Mask[] getAllMasks() {
		List<Mask> out = new ArrayList<>(topMasks.size() + bottomMasks.size());
		for (int i = 0; i < topMasks.size(); i++) {
			out.add(topMasks.valueAt(i));
		}
		for (int i = 0; i < bottomMasks.size(); i++) {
			out.add(bottomMasks.valueAt(i));
		}
		return out.toArray(new Mask[0]);
	}

	public Mask[] getMasks(@NonNull MaskBand band) {
		SparseArray<Mask> source = band == MaskBand.BOTTOM ? bottomMasks : topMasks;
		Mask[] out = new Mask[source.size()];
		for (int i = 0; i < source.size(); i++) {
			out[i] = source.valueAt(i);
		}
		return out;
	}

	/** Mirrors Apple Music {@code A(flexbox)} returns the last TOP mask (translation row). */
	@Nullable
	public Mask getLastTopMask() {
		return topMasks.size() > 0 ? topMasks.valueAt(topMasks.size() - 1) : null;
	}

	public Mask[] x(@Nullable Integer rowKey) {
		return x(rowKey, MaskBand.TOP);
	}

	public Mask[] x(@Nullable Integer rowKey, @NonNull MaskBand band) {
		SparseArray<Mask> source = band == MaskBand.BOTTOM ? bottomMasks : topMasks;
		int index = rowKey != null ? source.indexOfKey(rowKey) : -1;
		if (index < 0) return new Mask[0];
		Mask[] out = new Mask[index + 1];
		for (int i = 0; i <= index; i++) {
			out[i] = source.valueAt(i);
		}
		return out;
	}

	@Nullable
	public Integer y(int childIndex) {
		return y(childIndex, MaskBand.TOP);
	}

	@Nullable
	public Integer y(int childIndex, @NonNull MaskBand band) {
		SparseArray<Mask> source = band == MaskBand.BOTTOM ? bottomMasks : topMasks;
		for (int i = 0; i < source.size(); i++) {
			Mask mask = source.valueAt(i);
			if (childIndex >= mask.firstChildIndex && childIndex <= mask.lastChildIndex) {
				return source.keyAt(i);
			}
		}
		return null;
	}

	@Nullable
	public Mask maskAt(int slot) {
		if (slot < 0 || slot >= topMasks.size()) return null;
		return topMasks.valueAt(slot);
	}

	@Nullable
	public Paint getCanvasLayerPaint() {
		return canvasLayerPaint;
	}

	public void setCanvasLayerPaint(@Nullable Paint paint) {
		canvasLayerPaint = paint;
		invalidate();
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		markAllDirty(topMasks);
		markAllDirty(bottomMasks);
	}

	@Override
	public void setPadding(int left, int top, int right, int bottom) {
		markAllDirty(topMasks);
		markAllDirty(bottomMasks);
		super.setPadding(left, top, right, bottom);
	}

	private static void markAllDirty(SparseArray<Mask> arr) {
		for (int i = 0; i < arr.size(); i++) {
			arr.valueAt(i).dirty = true;
		}
	}

	private void refreshMasks(SparseArray<Mask> arr, int width, int height) {
		int padTop = getPaddingTop();
		int padBottom = getPaddingBottom();
		int lastFlexKey = topMasks.size() > 0 ? topMasks.keyAt(topMasks.size() - 1) : -1;
		int count = arr.size();
		for (int i = 0; i < count; i++) {
			Mask mask = arr.valueAt(i);
			if (!mask.dirty) continue;
			int top = mask.lineTop > 0 ? padTop + mask.lineTop : 0;
			int bottom = padTop + mask.lineBottom;
			// Only extend the bottom-most band of the VERY LAST FlexLine to `height`.
			// Previously checking `i == count - 1` on `bottomMasks` stretched the last
			// pronunciation bottomMask all the way to `height` across the unsplit translation
			// FlexLine below it, causing the karaoke sweep to paint over the translation text!
			boolean isLastFlexLine = mask.firstChildIndex == lastFlexKey;
			boolean isBottomBandOfLastFlexLine = isLastFlexLine && (
					mask.band == MaskBand.BOTTOM
					|| bottomMasks.indexOfKey(mask.firstChildIndex) < 0);
			if (isBottomBandOfLastFlexLine && (bottom >= height - padBottom || bottom > 0)) {
				bottom = height;
			}
			mask.rect.set(0, top, width, bottom);
			mask.paint.setShader(new LinearGradient(0f, top, width, top,
					mask.colors, mask.positions, Shader.TileMode.CLAMP));
			mask.dirty = false;
		}
	}

	private static void drawMasks(Canvas canvas, SparseArray<Mask> arr) {
		for (int i = 0; i < arr.size(); i++) {
			Mask mask = arr.valueAt(i);
			Rect r = mask.rect;
			if (r.left >= r.right || r.top >= r.bottom) continue;
			canvas.drawRect(r, mask.paint);
		}
	}

	@Override
	protected void dispatchDraw(@NonNull Canvas canvas) {
		int width = getWidth();
		int height = getHeight();
		if (getVisibility() == GONE || width == 0 || height == 0) {
			super.dispatchDraw(canvas);
			return;
		}
		if (topMasks.size() == 0) {
			if (getChildCount() == 0) {
				super.dispatchDraw(canvas);
				return;
			}
			// Never draw unmasked solid-white text while masks are pending rebuild: apply a
			// safe 18% dim DST_IN mask across the entire bounds instead.
			int layer = canvas.saveLayer(0f, 0f, width, height, canvasLayerPaint);
			super.dispatchDraw(canvas);
			canvas.drawRect(0f, 0f, width, height, fallbackDimMaskPaint);
			canvas.restoreToCount(layer);
			return;
		}

		refreshMasks(topMasks, width, height);
		refreshMasks(bottomMasks, width, height);

		int layer = canvas.saveLayer(0f, 0f, width, height, canvasLayerPaint);
		super.dispatchDraw(canvas);
		drawMasks(canvas, topMasks);
		drawMasks(canvas, bottomMasks);
		canvas.restoreToCount(layer);
	}
}
