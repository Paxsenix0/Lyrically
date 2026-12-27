package com.paxsenix.lyrically.ui.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.ColorInt;

public class StatusBarScrimView extends View {

	private final Paint paint = new Paint();
	private int statusBarHeight;
	private int scrimColor;
	private float alphaMultiplier = 1f;
	private boolean shaderDirty = true;

	public StatusBarScrimView(Context context) {
		super(context);
		init(context, null);
	}

	public StatusBarScrimView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init(context, attrs);
	}

	public StatusBarScrimView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		init(context, attrs);
	}

	private void init(Context context, AttributeSet attrs) {
		if (attrs != null) {
			TypedArray ta = context.obtainStyledAttributes(attrs, com.paxsenix.lyrically.R.styleable.StatusBarScrimView);
			scrimColor = ta.getColor(com.paxsenix.lyrically.R.styleable.StatusBarScrimView_scrimColor, getDefaultColor(context));
			ta.recycle();
		} else {
			scrimColor = getDefaultColor(context);
		}
	}

	private int getDefaultColor(Context context) {
		TypedArray themeAttrs = context.getTheme().obtainStyledAttributes(
				new int[]{com.google.android.material.R.attr.colorSurfaceContainer});
		int color = themeAttrs.getColor(0, 0xFF000000);
		themeAttrs.recycle();
		return color;
	}

	@Override
	protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
		int width = MeasureSpec.getSize(widthMeasureSpec);
		int heightMode = MeasureSpec.getMode(heightMeasureSpec);
		int heightSize = MeasureSpec.getSize(heightMeasureSpec);
		int height = (heightMode == MeasureSpec.AT_MOST) ? statusBarHeight : heightSize;
		setMeasuredDimension(width, height);
	}

	@Override
	protected void onSizeChanged(int w, int h, int oldw, int oldh) {
		super.onSizeChanged(w, h, oldw, oldh);
		shaderDirty = true;
	}

	@Override
	protected void onDraw(Canvas canvas) {
		int h = getHeight();
		if (h <= 0) return;
		if (shaderDirty) {
			int alpha = (int) (alphaMultiplier * ((scrimColor >> 24) & 0xFF));
			int startColor = (alpha << 24) | (scrimColor & 0x00FFFFFF);
			paint.setShader(new LinearGradient(0, 0, 0, h, startColor, 0x00000000, Shader.TileMode.CLAMP));
			shaderDirty = false;
		}
		canvas.drawRect(0, 0, getWidth(), h, paint);
	}

	public void setScrimColor(@ColorInt int color) {
		if (this.scrimColor != color) {
			this.scrimColor = color;
			shaderDirty = true;
			invalidate();
		}
	}

	public void setStatusBarHeight(int height) {
		if (this.statusBarHeight != height) {
			this.statusBarHeight = Math.max(0, height);
			shaderDirty = true;
			requestLayout();
		}
	}

	public void setAlphaMultiplier(float alpha) {
		float clamped = Math.max(0f, Math.min(1f, alpha));
		if (alphaMultiplier != clamped) {
			alphaMultiplier = clamped;
			shaderDirty = true;
			invalidate();
		}
	}
}
