package com.paxsenix.lyrically.util;

import android.annotation.SuppressLint;
import android.view.MotionEvent;
import android.view.View;

import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;

public final class ExpressiveMotion {

	private static final float DEFAULT_PRESSED_SCALE = 0.975f;
	private static final float STIFFNESS_PRESS = 1400f;
	private static final float DAMPING_PRESS = SpringForce.DAMPING_RATIO_NO_BOUNCY;
	private static final float STIFFNESS_RELEASE = 550f;
	private static final float DAMPING_RELEASE = 0.62f;

	private ExpressiveMotion() {
	}

	public static void attachSpringPress(View view) {
		attachSpringPress(view, DEFAULT_PRESSED_SCALE);
	}

	@SuppressLint("ClickableViewAccessibility")
	public static void attachSpringPress(View view, float pressedScale) {
		if (view == null) return;
		view.setOnTouchListener((v, event) -> {
			int action = event.getActionMasked();
			if (action == MotionEvent.ACTION_DOWN) {
				animateScale(v, pressedScale, STIFFNESS_PRESS, DAMPING_PRESS);
			} else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
				animateScale(v, 1f, STIFFNESS_RELEASE, DAMPING_RELEASE);
			}
			return false;
		});
	}

	public static void springPop(View view) {
		if (view == null) return;
		view.setScaleX(0.95f);
		view.setScaleY(0.95f);
		animateScale(view, 1f, STIFFNESS_RELEASE, DAMPING_RELEASE);
	}

	public static void animateScale(View view, float targetScale, float stiffness, float dampingRatio) {
		if (view == null) return;
		SpringAnimation animX = new SpringAnimation(view, DynamicAnimation.SCALE_X, targetScale);
		animX.getSpring().setStiffness(stiffness);
		animX.getSpring().setDampingRatio(dampingRatio);
		animX.start();

		SpringAnimation animY = new SpringAnimation(view, DynamicAnimation.SCALE_Y, targetScale);
		animY.getSpring().setStiffness(stiffness);
		animY.getSpring().setDampingRatio(dampingRatio);
		animY.start();
	}

	public static void swapToolbarContent(View toHide, View toShow) {
		if (toShow == null || toHide == null) return;
		if (toShow.getVisibility() == View.VISIBLE && toHide.getVisibility() != View.VISIBLE) {
			return;
		}
		toHide.setVisibility(View.GONE);
		toShow.setVisibility(View.VISIBLE);
		toShow.setAlpha(0f);
		toShow.setScaleX(0.92f);
		toShow.setScaleY(0.92f);
		toShow.animate().alpha(1f).setDuration(160).start();
		animateScale(toShow, 1f, STIFFNESS_RELEASE, DAMPING_RELEASE);
	}
}
