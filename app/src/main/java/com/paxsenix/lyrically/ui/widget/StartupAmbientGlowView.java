package com.paxsenix.lyrically.ui.widget;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.LinearInterpolator;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/**
 * Lightweight animated Material 3 Expressive ambient glow background for the Startup screen.
 * Three theme-adaptive breathing radial-gradient orbs
 * derived from {@code colorPrimary}, {@code colorSecondary}, and {@code colorTertiary}.
 */
public class StartupAmbientGlowView extends View {

	private final Paint orbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
	private final int[] orbColors = new int[3];
	private ValueAnimator driftAnimator;
	private ValueAnimator stepAnimator;
	private float phase = 0f;
	private float stepProgress = 0f;

	public StartupAmbientGlowView(@NonNull Context context) {
		this(context, null);
	}

	public StartupAmbientGlowView(@NonNull Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public StartupAmbientGlowView(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		resolveThemeColors(context);
	}

	private void resolveThemeColors(@NonNull Context ctx) {
		int primary = MaterialColors.getColor(ctx, androidx.appcompat.R.attr.colorPrimary, 0xFF38608F);
		int secondary = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorSecondary, 0xFF535F70);
		int tertiary = MaterialColors.getColor(ctx, com.google.android.material.R.attr.colorTertiary, 0xFF6C5778);
		orbColors[0] = primary;
		orbColors[1] = tertiary;
		orbColors[2] = secondary;
	}

	/** Smoothly shifts the ambient glow when moving between onboarding steps (0 -> 1). */
	public void transitionToStep(int step) {
		float target = step > 0 ? 1f : 0f;
		if (stepAnimator != null) stepAnimator.cancel();
		stepAnimator = ValueAnimator.ofFloat(stepProgress, target);
		stepAnimator.setDuration(650L);
		stepAnimator.setInterpolator(new DecelerateInterpolator(2f));
		stepAnimator.addUpdateListener(anim -> {
			stepProgress = (float) anim.getAnimatedValue();
			invalidate();
		});
		stepAnimator.start();
	}

	@Override
	protected void onAttachedToWindow() {
		super.onAttachedToWindow();
		startDrift();
	}

	@Override
	protected void onDetachedFromWindow() {
		stopDrift();
		if (stepAnimator != null) {
			stepAnimator.cancel();
			stepAnimator = null;
		}
		super.onDetachedFromWindow();
	}

	@Override
	protected void onWindowVisibilityChanged(int visibility) {
		super.onWindowVisibilityChanged(visibility);
		if (visibility == VISIBLE) {
			startDrift();
		} else {
			stopDrift();
		}
	}

	private void startDrift() {
		if (driftAnimator != null && driftAnimator.isRunning()) return;
		driftAnimator = ValueAnimator.ofFloat(0f, (float) (Math.PI * 2.0));
		driftAnimator.setDuration(11000L);
		driftAnimator.setRepeatCount(ValueAnimator.INFINITE);
		driftAnimator.setRepeatMode(ValueAnimator.RESTART);
		driftAnimator.setInterpolator(new LinearInterpolator());
		driftAnimator.addUpdateListener(anim -> {
			phase = (float) anim.getAnimatedValue();
			invalidate();
		});
		driftAnimator.start();
	}

	private void stopDrift() {
		if (driftAnimator != null) {
			driftAnimator.cancel();
			driftAnimator = null;
		}
	}

	@Override
	protected void onDraw(@NonNull Canvas canvas) {
		int w = getWidth();
		int h = getHeight();
		if (w <= 0 || h <= 0) return;

		float sin1 = (float) Math.sin(phase);
		float cos1 = (float) Math.cos(phase);
		float sin2 = (float) Math.sin(phase * 0.7f + 1.4f);

		float baseRadius = Math.max(w * 0.62f, h * 0.28f);
		float yShift = -h * 0.05f * stepProgress;

		// Left primary glow
		drawOrb(canvas,
				w * (0.16f + 0.08f * sin1 + 0.06f * stepProgress),
				h * (0.94f + 0.03f * cos1) + yShift,
				baseRadius * (1.02f + 0.06f * sin2),
				orbColors[0], 0.44f);

		// Center tertiary glow
		drawOrb(canvas,
				w * (0.52f + 0.09f * cos1 - 0.04f * stepProgress),
				h * (0.98f + 0.025f * sin2) + yShift,
				baseRadius * (1.08f + 0.05f * sin1),
				orbColors[1], 0.36f);

		// Right secondary/primary accent glow
		drawOrb(canvas,
				w * (0.86f - 0.07f * sin2 - 0.05f * stepProgress),
				h * (0.93f - 0.03f * sin1) + yShift,
				baseRadius * (0.98f + 0.06f * cos1),
				orbColors[2], 0.40f);
	}

	private void drawOrb(Canvas canvas, float cx, float cy, float radius, int color, float peakAlpha) {
		if (radius <= 1f) return;
		int r = Color.red(color);
		int g = Color.green(color);
		int b = Color.blue(color);
		int cCenter = Color.argb(Math.round(255f * peakAlpha), r, g, b);
		int cMid = Color.argb(Math.round(255f * peakAlpha * 0.38f), r, g, b);
		int cEdge = Color.argb(0, r, g, b);
		orbPaint.setShader(new RadialGradient(
				cx, cy, radius,
				new int[]{cCenter, cMid, cEdge},
				new float[]{0f, 0.52f, 1f},
				Shader.TileMode.CLAMP));
		canvas.drawCircle(cx, cy, radius, orbPaint);
	}
}
