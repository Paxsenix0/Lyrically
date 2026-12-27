package com.paxsenix.lyrically.lyrics.view;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.widget.FrameLayout;

import androidx.annotation.Nullable;

import com.paxsenix.lyrically.R;

/**
 * Portable cleanup of Apple Music's alpha-gradient container.
 *
 * <p>Children are drawn into a layer, then edge gradients are painted with
 * {@link PorterDuff.Mode#DST_IN}. The gradient alpha becomes a mask: transparent edges fade the
 * child content out while opaque areas keep it visible.
 */
public class AlphaGradientFrameLayout extends FrameLayout {

	private static final int EDGE_TOP = 1;
	private static final int EDGE_BOTTOM = 2;
	private static final int EDGE_LEFT = 4;
	private static final int EDGE_RIGHT = 8;

	private static final int[] TOP_LEFT_COLORS = {0x00000000, 0xFF000000};
	private static final int[] BOTTOM_RIGHT_COLORS = {0xFF000000, 0x00000000};

	private final Paint topPaint = maskPaint();
	private final Paint bottomPaint = maskPaint();
	private final Paint leftPaint = maskPaint();
	private final Paint rightPaint = maskPaint();
	private final RectF topRect = new RectF();
	private final RectF bottomRect = new RectF();
	private final RectF leftRect = new RectF();
	private final RectF rightRect = new RectF();

	@Nullable
	private Paint canvasLayerPaint;
	private int[] topColors = TOP_LEFT_COLORS;
	private int[] bottomColors = BOTTOM_RIGHT_COLORS;
	private int[] leftColors = TOP_LEFT_COLORS;
	private int[] rightColors = BOTTOM_RIGHT_COLORS;
	@Nullable
	private float[] topPositions;
	@Nullable
	private float[] bottomPositions;
	@Nullable
	private float[] leftPositions;
	@Nullable
	private float[] rightPositions;

	private boolean fadeTop;
	private boolean fadeBottom;
	private boolean fadeLeft;
	private boolean fadeRight;
	private int topSize;
	private int bottomSize;
	private int leftSize;
	private int rightSize;
	private boolean topDirty = true;
	private boolean bottomDirty = true;
	private boolean leftDirty = true;
	private boolean rightDirty = true;

	public AlphaGradientFrameLayout(Context context) {
		this(context, null);
	}

	public AlphaGradientFrameLayout(Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public AlphaGradientFrameLayout(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		init(context, attrs, defStyleAttr);
	}

	private void init(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		setWillNotDraw(false);
		if (attrs == null) return;

		TypedArray a = context.obtainStyledAttributes(attrs,
				R.styleable.AlphaGradientFrameLayout, defStyleAttr, 0);
		int edges = a.getInt(R.styleable.AlphaGradientFrameLayout_gradient_edge, 0);
		fadeTop = (edges & EDGE_TOP) != 0;
		fadeBottom = (edges & EDGE_BOTTOM) != 0;
		fadeLeft = (edges & EDGE_LEFT) != 0;
		fadeRight = (edges & EDGE_RIGHT) != 0;
		topSize = a.getDimensionPixelSize(
				R.styleable.AlphaGradientFrameLayout_gradient_size_top, 0);
		bottomSize = a.getDimensionPixelSize(
				R.styleable.AlphaGradientFrameLayout_gradient_size_bottom, 0);
		leftSize = a.getDimensionPixelSize(
				R.styleable.AlphaGradientFrameLayout_gradient_size_left, 0);
		rightSize = a.getDimensionPixelSize(
				R.styleable.AlphaGradientFrameLayout_gradient_size_right, 0);
		a.recycle();
	}

	private static Paint maskPaint() {
		Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
		paint.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
		return paint;
	}

	@Override
	protected void dispatchDraw(Canvas canvas) {
		int width = getWidth();
		int height = getHeight();
		if (getVisibility() == View.GONE || width == 0 || height == 0 || !hasAnyFade()) {
			super.dispatchDraw(canvas);
			return;
		}

		refreshShaders(width, height);
		int layer = canvas.saveLayer(0f, 0f, width, height, canvasLayerPaint);
		super.dispatchDraw(canvas);
		if (fadeTop && topSize > 0) canvas.drawRect(topRect, topPaint);
		if (fadeBottom && bottomSize > 0) canvas.drawRect(bottomRect, bottomPaint);
		if (fadeLeft && leftSize > 0) canvas.drawRect(leftRect, leftPaint);
		if (fadeRight && rightSize > 0) canvas.drawRect(rightRect, rightPaint);
		canvas.restoreToCount(layer);
	}

	private boolean hasAnyFade() {
		return (fadeTop && topSize > 0)
				|| (fadeBottom && bottomSize > 0)
				|| (fadeLeft && leftSize > 0)
				|| (fadeRight && rightSize > 0);
	}

	private void refreshShaders(int width, int height) {
		int contentLeft = getPaddingLeft();
		int contentTop = getPaddingTop();
		int contentRight = width - getPaddingRight();
		int contentBottom = height - getPaddingBottom();
		int contentWidth = Math.max(0, contentRight - contentLeft);
		int contentHeight = Math.max(0, contentBottom - contentTop);

		if (topDirty) {
			int fade = Math.min(topSize, contentHeight);
			topRect.set(contentLeft, contentTop, contentRight, contentTop + fade);
			topPaint.setShader(new LinearGradient(0f, topRect.top, 0f, topRect.bottom,
					topColors, topPositions, Shader.TileMode.CLAMP));
			topDirty = false;
		}
		if (bottomDirty) {
			int fade = Math.min(bottomSize, contentHeight);
			bottomRect.set(contentLeft, contentBottom - fade, contentRight, contentBottom);
			bottomPaint.setShader(new LinearGradient(0f, bottomRect.top, 0f, bottomRect.bottom,
					bottomColors, bottomPositions, Shader.TileMode.CLAMP));
			bottomDirty = false;
		}
		if (leftDirty) {
			int fade = Math.min(leftSize, contentWidth);
			leftRect.set(contentLeft, contentTop, contentLeft + fade, contentBottom);
			leftPaint.setShader(new LinearGradient(leftRect.left, 0f, leftRect.right, 0f,
					leftColors, leftPositions, Shader.TileMode.CLAMP));
			leftDirty = false;
		}
		if (rightDirty) {
			int fade = Math.min(rightSize, contentWidth);
			rightRect.set(contentRight - fade, contentTop, contentRight, contentBottom);
			rightPaint.setShader(new LinearGradient(rightRect.left, 0f, rightRect.right, 0f,
					rightColors, rightPositions, Shader.TileMode.CLAMP));
			rightDirty = false;
		}
	}

	public void setCanvasLayerPaint(@Nullable Paint paint) {
		canvasLayerPaint = paint;
		invalidate();
	}

	public void setFadeSizes(int top, int bottom, int left, int right) {
		if (topSize != top) {
			topSize = top;
			topDirty = true;
		}
		if (bottomSize != bottom) {
			bottomSize = bottom;
			bottomDirty = true;
		}
		if (leftSize != left) {
			leftSize = left;
			leftDirty = true;
		}
		if (rightSize != right) {
			rightSize = right;
			rightDirty = true;
		}
		invalidate();
	}

	public void setTopFade(int[] colors, @Nullable float[] positions) {
		validateStops(colors, positions);
		topColors = colors;
		topPositions = positions;
		topDirty = true;
		invalidate();
	}

	public void setBottomFade(int[] colors, @Nullable float[] positions) {
		validateStops(colors, positions);
		bottomColors = colors;
		bottomPositions = positions;
		bottomDirty = true;
		invalidate();
	}

	public void setLeftFade(int[] colors, @Nullable float[] positions) {
		validateStops(colors, positions);
		leftColors = colors;
		leftPositions = positions;
		leftDirty = true;
		invalidate();
	}

	public void setRightFade(int[] colors, @Nullable float[] positions) {
		validateStops(colors, positions);
		rightColors = colors;
		rightPositions = positions;
		rightDirty = true;
		invalidate();
	}

	public void setStartFade(int[] colors, @Nullable float[] positions) {
		if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
			setRightFade(colors, positions);
		} else {
			setLeftFade(colors, positions);
		}
	}

	public void setEndFade(int[] colors, @Nullable float[] positions) {
		if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) {
			setLeftFade(colors, positions);
		} else {
			setRightFade(colors, positions);
		}
	}

	private static void validateStops(int[] colors, @Nullable float[] positions) {
		if (colors == null || colors.length < 2) {
			throw new IllegalArgumentException("needs >= 2 number of colors");
		}
		if (positions != null && positions.length != colors.length) {
			throw new IllegalArgumentException("color and position arrays must be of equal length");
		}
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		topDirty = bottomDirty = leftDirty = rightDirty = true;
	}

	@Override
	public void setPadding(int left, int top, int right, int bottom) {
		if (getPaddingLeft() != left) leftDirty = true;
		if (getPaddingTop() != top) topDirty = leftDirty = rightDirty = true;
		if (getPaddingRight() != right) rightDirty = true;
		if (getPaddingBottom() != bottom) bottomDirty = leftDirty = rightDirty = true;
		super.setPadding(left, top, right, bottom);
	}
}
