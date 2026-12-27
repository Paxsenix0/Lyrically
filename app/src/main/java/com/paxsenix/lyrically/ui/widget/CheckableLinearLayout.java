package com.paxsenix.lyrically.ui.widget;

import android.content.Context;
import android.os.Build;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Checkable;
import android.widget.LinearLayout;

import androidx.dynamicanimation.animation.SpringForce;

import com.paxsenix.lyrically.util.ExpressiveMotion;

public class CheckableLinearLayout extends LinearLayout implements Checkable {

	private static final int[] CHECKED_STATE_SET = {android.R.attr.state_checked};

	private boolean checked = false;

	public CheckableLinearLayout(Context context) {
		super(context);
	}

	public CheckableLinearLayout(Context context, AttributeSet attrs) {
		super(context, attrs);
	}

	public CheckableLinearLayout(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	public boolean onTouchEvent(MotionEvent event) {
		if (isClickable() && isEnabled()) {
			int action = event.getActionMasked();
			if (action == MotionEvent.ACTION_DOWN) {
				ExpressiveMotion.animateScale(this, 0.975f, 1400f, SpringForce.DAMPING_RATIO_NO_BOUNCY);
			} else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
				ExpressiveMotion.animateScale(this, 1f, 550f, 0.62f);
			}
		}
		return super.onTouchEvent(event);
	}

	@Override
	public void setChecked(boolean checked) {
		if (this.checked != checked) {
			this.checked = checked;
			refreshDrawableState();
		}
	}

	@Override
	public boolean isChecked() {
		return checked;
	}

	@Override
	public void toggle() {
		setChecked(!checked);
	}

	@Override
	protected int[] onCreateDrawableState(int extraSpace) {
		final int[] drawableState = super.onCreateDrawableState(extraSpace + 1);
		if (checked) {
			mergeDrawableStates(drawableState, CHECKED_STATE_SET);
		}
		return drawableState;
	}

	@Override
	public void onInitializeAccessibilityEvent(AccessibilityEvent event) {
		super.onInitializeAccessibilityEvent(event);
		event.setChecked(checked);
	}

	@Override
	@SuppressWarnings("deprecation")
	public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
		super.onInitializeAccessibilityNodeInfo(info);
		info.setCheckable(true);
		if (Build.VERSION.SDK_INT >= 36) {
			info.setChecked(checked ? AccessibilityNodeInfo.CHECKED_STATE_TRUE
					: AccessibilityNodeInfo.CHECKED_STATE_FALSE);
		} else {
			info.setChecked(checked);
		}
	}
}
