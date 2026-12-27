package com.paxsenix.lyrically.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.LayoutInflater;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.paxsenix.lyrically.R;

public class SafeLoadingIndicator extends FrameLayout {

	public SafeLoadingIndicator(@NonNull Context context) {
		this(context, null);
	}

	public SafeLoadingIndicator(@NonNull Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, 0);
	}

	public SafeLoadingIndicator(@NonNull Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		LayoutInflater.from(context).inflate(R.layout.view_contained_loading_indicator, this, true);
	}
}
