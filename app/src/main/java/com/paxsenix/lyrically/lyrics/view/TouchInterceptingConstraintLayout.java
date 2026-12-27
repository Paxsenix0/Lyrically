package com.paxsenix.lyrically.lyrics.view;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;

import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;

/**
 * Clean version of Apple Music's touch-intercepting lyric row container.
 */
public class TouchInterceptingConstraintLayout extends ConstraintLayout {

	public TouchInterceptingConstraintLayout(Context context) {
		super(context);
	}

	public TouchInterceptingConstraintLayout(Context context, @Nullable AttributeSet attrs) {
		super(context, attrs);
	}

	public TouchInterceptingConstraintLayout(Context context, @Nullable AttributeSet attrs,
											 int defStyleAttr) {
		super(context, attrs, defStyleAttr);
	}

	@Override
	public boolean onInterceptTouchEvent(MotionEvent ev) {
		return true;
	}
}
