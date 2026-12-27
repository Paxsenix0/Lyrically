package com.paxsenix.lyrically.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

public class CubicBezierCurveView extends View {

	public interface OnCurveChangedListener {
		void onCurveChanged(float x1, float y1, float x2, float y2, boolean fromUser);
		default void onCurveChangeFinished(float x1, float y1, float x2, float y2) {}
	}

	private static final float MIN_Y = -0.35f;
	private static final float MAX_Y = 1.35f;
	private static final int HANDLE_NONE = 0;
	private static final int HANDLE_P1 = 1;
	private static final int HANDLE_P2 = 2;

	private float x1 = 0.40f;
	private float y1 = 0.10f;
	private float x2 = 0.00f;
	private float y2 = 1.00f;

	private int activeHandle = HANDLE_NONE;
	private float previewProgress = -1f;
	private long previewDurationMs = 750L;
	@Nullable
	private ValueAnimator previewAnimator;
	@Nullable
	private OnCurveChangedListener listener;

	private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint gridPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint diagonalPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint handleLinePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint curvePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint anchorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint p1FillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint p2FillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint handleStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint haloPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final Paint previewDotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

	private final Path curvePath = new Path();
	private final RectF bgRect = new RectF();
	private final RectF unitRect = new RectF();

	private float density;
	private float cornerRadius;
	private float padH;
	private float padV;
	private float handleRadius;
	private float touchSlopRadius;

	public CubicBezierCurveView(@NonNull Context context) {
		this(context, null);
	}

	public CubicBezierCurveView(@NonNull Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public CubicBezierCurveView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		init(context);
	}

	private void init(Context context) {
		density = context.getResources().getDisplayMetrics().density;
		cornerRadius = 16f * density;
		padH = 22f * density;
		padV = 18f * density;
		handleRadius = 9f * density;
		touchSlopRadius = 28f * density;

		int surfaceVariant = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorSurfaceContainerHighest, 0xFF2B2930);
		int outlineVariant = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOutlineVariant, 0xFF49454F);
		int outline = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOutline, 0xFF938F99);
		int primary = MaterialColors.getColor(this,
				androidx.appcompat.R.attr.colorPrimary, 0xFFD0BCFF);
		int tertiary = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorTertiary, 0xFFEFB8C8);
		int onPrimary = MaterialColors.getColor(this,
				com.google.android.material.R.attr.colorOnPrimary, 0xFF381E72);

		bgPaint.setStyle(Paint.Style.FILL);
		bgPaint.setColor(surfaceVariant);

		boxPaint.setStyle(Paint.Style.STROKE);
		boxPaint.setStrokeWidth(1.25f * density);
		boxPaint.setColor(outline);
		boxPaint.setAlpha(110);

		gridPaint.setStyle(Paint.Style.STROKE);
		gridPaint.setStrokeWidth(1f * density);
		gridPaint.setColor(outlineVariant);
		gridPaint.setAlpha(110);

		diagonalPaint.setStyle(Paint.Style.STROKE);
		diagonalPaint.setStrokeWidth(1.25f * density);
		diagonalPaint.setColor(outline);
		diagonalPaint.setAlpha(90);
		diagonalPaint.setPathEffect(new DashPathEffect(new float[]{5f * density, 5f * density}, 0f));

		handleLinePaint.setStyle(Paint.Style.STROKE);
		handleLinePaint.setStrokeWidth(1.75f * density);
		handleLinePaint.setColor(outline);
		handleLinePaint.setAlpha(190);

		curvePaint.setStyle(Paint.Style.STROKE);
		curvePaint.setStrokeWidth(3.2f * density);
		curvePaint.setStrokeCap(Paint.Cap.ROUND);
		curvePaint.setColor(primary);

		anchorPaint.setStyle(Paint.Style.FILL);
		anchorPaint.setColor(outline);

		p1FillPaint.setStyle(Paint.Style.FILL);
		p1FillPaint.setColor(primary);

		p2FillPaint.setStyle(Paint.Style.FILL);
		p2FillPaint.setColor(tertiary);

		handleStrokePaint.setStyle(Paint.Style.STROKE);
		handleStrokePaint.setStrokeWidth(2.2f * density);
		handleStrokePaint.setColor(onPrimary);

		haloPaint.setStyle(Paint.Style.FILL);
		haloPaint.setColor(primary);
		haloPaint.setAlpha(48);

		previewDotPaint.setStyle(Paint.Style.FILL);
		previewDotPaint.setColor(primary);
	}

	public void setOnCurveChangedListener(@Nullable OnCurveChangedListener listener) {
		this.listener = listener;
	}

	public void setPreviewDurationMs(long durationMs) {
		this.previewDurationMs = Math.max(300L, Math.min(1200L, durationMs));
	}

	public void setCurve(float x1, float y1, float x2, float y2, boolean animatePreview) {
		this.x1 = clamp(x1, 0f, 1f);
		this.y1 = clamp(y1, MIN_Y, MAX_Y);
		this.x2 = clamp(x2, 0f, 1f);
		this.y2 = clamp(y2, MIN_Y, MAX_Y);
		invalidate();
		if (animatePreview) {
			playPreview();
		}
	}

	public float getX1() { return x1; }
	public float getY1() { return y1; }
	public float getX2() { return x2; }
	public float getY2() { return y2; }

	public void playPreview() {
		if (previewAnimator != null) {
			previewAnimator.cancel();
		}
		previewAnimator = ValueAnimator.ofFloat(0f, 1f);
		previewAnimator.setDuration(previewDurationMs);
		previewAnimator.setInterpolator(new LinearInterpolator());
		previewAnimator.addUpdateListener(anim -> {
			previewProgress = (float) anim.getAnimatedValue();
			invalidate();
		});
		previewAnimator.addListener(new android.animation.AnimatorListenerAdapter() {
			@Override
			public void onAnimationEnd(android.animation.Animator animation) {
				previewProgress = -1f;
				invalidate();
			}
		});
		previewAnimator.start();
	}

	@Override
	protected void onDetachedFromWindow() {
		super.onDetachedFromWindow();
		if (previewAnimator != null) {
			previewAnimator.cancel();
			previewAnimator = null;
		}
	}

	private void computePlotBounds() {
		float w = getWidth();
		float h = getHeight();
		bgRect.set(0f, 0f, w, h);

		float innerLeft = padH;
		float innerRight = Math.max(innerLeft + 1f, w - padH);
		float innerTop = padV;
		float innerBottom = Math.max(innerTop + 1f, h - padV);
		float totalYRange = MAX_Y - MIN_Y;
		float topHeadroom = ((MAX_Y - 1f) / totalYRange) * (innerBottom - innerTop);
		float bottomHeadroom = ((0f - MIN_Y) / totalYRange) * (innerBottom - innerTop);
		unitRect.set(innerLeft, innerTop + topHeadroom, innerRight, innerBottom - bottomHeadroom);
	}

	private float toPxX(float normX) {
		return unitRect.left + normX * unitRect.width();
	}

	private float toPxY(float normY) {
		return unitRect.bottom - normY * unitRect.height();
	}

	private float fromPxX(float px) {
		float w = Math.max(1f, unitRect.width());
		return clamp((px - unitRect.left) / w, 0f, 1f);
	}

	private float fromPxY(float py) {
		float h = Math.max(1f, unitRect.height());
		return clamp((unitRect.bottom - py) / h, MIN_Y, MAX_Y);
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		super.onDraw(canvas);
		if (getWidth() <= 0 || getHeight() <= 0) return;
		computePlotBounds();

		// Rounded card background
		canvas.drawRoundRect(bgRect, cornerRadius, cornerRadius, bgPaint);

		// Unit [0,1] grid
		for (int i = 1; i <= 3; i++) {
			float f = i * 0.25f;
			float gx = toPxX(f);
			float gy = toPxY(f);
			canvas.drawLine(gx, unitRect.top, gx, unitRect.bottom, gridPaint);
			canvas.drawLine(unitRect.left, gy, unitRect.right, gy, gridPaint);
		}
		canvas.drawRect(unitRect, boxPaint);

		float startX = toPxX(0f);
		float startY = toPxY(0f);
		float endX = toPxX(1f);
		float endY = toPxY(1f);
		float p1x = toPxX(x1);
		float p1y = toPxY(y1);
		float p2x = toPxX(x2);
		float p2y = toPxY(y2);

		// Linear diagonal guide
		canvas.drawLine(startX, startY, endX, endY, diagonalPaint);

		// Tangent handles
		canvas.drawLine(startX, startY, p1x, p1y, handleLinePaint);
		canvas.drawLine(endX, endY, p2x, p2y, handleLinePaint);

		// Cubic bezier curve
		curvePath.reset();
		curvePath.moveTo(startX, startY);
		curvePath.cubicTo(p1x, p1y, p2x, p2y, endX, endY);
		canvas.drawPath(curvePath, curvePaint);

		// Endpoints
		float anchorR = 3.5f * density;
		canvas.drawCircle(startX, startY, anchorR, anchorPaint);
		canvas.drawCircle(endX, endY, anchorR, anchorPaint);

		// Preview dot traveling along the curve
		if (previewProgress >= 0f && previewProgress <= 1f) {
			try {
				PathInterpolator interp = new PathInterpolator(x1, y1, x2, y2);
				float evalY = interp.getInterpolation(previewProgress);
				float dotX = toPxX(previewProgress);
				float dotY = toPxY(evalY);
				haloPaint.setAlpha(70);
				canvas.drawCircle(dotX, dotY, 10f * density, haloPaint);
				canvas.drawCircle(dotX, dotY, 5.5f * density, previewDotPaint);
			} catch (Exception ignored) {
			}
		}

		// Draggable control handles
		if (activeHandle == HANDLE_P1) {
			haloPaint.setColor(p1FillPaint.getColor());
			haloPaint.setAlpha(55);
			canvas.drawCircle(p1x, p1y, handleRadius * 2.1f, haloPaint);
		}
		canvas.drawCircle(p1x, p1y, handleRadius, p1FillPaint);
		canvas.drawCircle(p1x, p1y, handleRadius, handleStrokePaint);

		if (activeHandle == HANDLE_P2) {
			haloPaint.setColor(p2FillPaint.getColor());
			haloPaint.setAlpha(55);
			canvas.drawCircle(p2x, p2y, handleRadius * 2.1f, haloPaint);
		}
		canvas.drawCircle(p2x, p2y, handleRadius, p2FillPaint);
		canvas.drawCircle(p2x, p2y, handleRadius, handleStrokePaint);
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		computePlotBounds();
		float tx = event.getX();
		float ty = event.getY();

		switch (event.getActionMasked()) {
			case MotionEvent.ACTION_DOWN: {
				float d1 = dist(tx, ty, toPxX(x1), toPxY(y1));
				float d2 = dist(tx, ty, toPxX(x2), toPxY(y2));
				if (d1 <= touchSlopRadius && d1 <= d2) {
					activeHandle = HANDLE_P1;
				} else if (d2 <= touchSlopRadius) {
					activeHandle = HANDLE_P2;
				} else {
					activeHandle = HANDLE_NONE;
					playPreview();
					return true;
				}
				disallowParentIntercept(true);
				invalidate();
				return true;
			}
			case MotionEvent.ACTION_MOVE: {
				if (activeHandle == HANDLE_NONE) return false;
				float nx = round2(fromPxX(tx));
				float ny = round2(fromPxY(ty));
				if (activeHandle == HANDLE_P1) {
					x1 = nx;
					y1 = ny;
				} else if (activeHandle == HANDLE_P2) {
					x2 = nx;
					y2 = ny;
				}
				invalidate();
				if (listener != null) {
					listener.onCurveChanged(x1, y1, x2, y2, true);
				}
				return true;
			}
			case MotionEvent.ACTION_UP:
			case MotionEvent.ACTION_CANCEL: {
				if (activeHandle != HANDLE_NONE) {
					activeHandle = HANDLE_NONE;
					disallowParentIntercept(false);
					invalidate();
					if (listener != null) {
						listener.onCurveChangeFinished(x1, y1, x2, y2);
					}
					playPreview();
				}
				return true;
			}
			default:
				return super.onTouchEvent(event);
		}
	}

	private void disallowParentIntercept(boolean disallow) {
		ViewParent parent = getParent();
		if (parent != null) {
			parent.requestDisallowInterceptTouchEvent(disallow);
		}
	}

	private static float dist(float ax, float ay, float bx, float by) {
		float dx = ax - bx;
		float dy = ay - by;
		return (float) Math.hypot(dx, dy);
	}

	private static float round2(float v) {
		return Math.round(v * 100f) / 100f;
	}

	private static float clamp(float v, float min, float max) {
		return Math.max(min, Math.min(max, v));
	}
}
