package com.paxsenix.lyrically.ui.widget;

import android.content.Context;
import android.os.Build;
import android.text.TextUtils;
import android.util.AttributeSet;

import androidx.appcompat.widget.AppCompatTextView;

public class MarqueeTextView extends AppCompatTextView {

	public MarqueeTextView(Context context) {
		super(context);
		init();
	}

	public MarqueeTextView(Context context, AttributeSet attrs) {
		super(context, attrs);
		init();
	}

	public MarqueeTextView(Context context, AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		init();
	}

	private void init() {
		float density = getResources().getDisplayMetrics().density;
		setHorizontalFadingEdgeEnabled(true);
		setFadingEdgeLength(Math.round(16f * density));
		setEllipsize(TextUtils.TruncateAt.MARQUEE);
		setMarqueeRepeatLimit(-1);
		setSingleLine(true);
		setSelected(true);
		setFocusable(false);
		setFocusableInTouchMode(false);
		setIncludeFontPadding(false);

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
			setFallbackLineSpacing(false);
		}
	}

	public void resetMarquee() {
		setSelected(false);
		post(() -> setSelected(true));
	}
}
