package com.paxsenix.lyrically.lyrics.view;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.text.PrecomputedText;
import android.text.TextPaint;
import android.util.AttributeSet;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatTextView;

/**
 * Portable version of Apple Music's custom lyrics text view.
 *
 * <p>The original class also injects Apple-specific explicit/favorite badge spans through internal
 * utility packages. Those APIs are kept as stateful compatibility hooks here, while text rendering,
 * monospaced digits, smooth scaling, precomputed-text handling, and marquee accessibility behavior
 * are implemented with platform APIs.
 */
public class CustomTextView extends AppCompatTextView {

	public interface MarqueeListener {
		void onMarqueeFadeVisible(CustomTextView view);
	}

	private CharSequence baseText = "";
	private boolean explicitBadgeEnabled;
	private boolean favoriteBadgeEnabled;
	private boolean pendingBadgeRefresh;
	@Nullable
	private Integer explicitBadgeColor;
	@Nullable
	private Integer favoriteTintColor;
	@Nullable
	private MarqueeListener marqueeListener;
	private boolean blockAccessibilityAnnounceForMarquee;

	public CustomTextView(Context context) {
		this(context, null);
	}

	public CustomTextView(Context context, @Nullable AttributeSet attrs) {
		this(context, attrs, android.R.attr.textViewStyle);
	}

	public CustomTextView(Context context, @Nullable AttributeSet attrs, int defStyleAttr) {
		super(context, attrs, defStyleAttr);
		baseText = getText();
		setSubPixelPositioningFlag(true);
	}

	public boolean hasAnyHorizontalFade() {
		return getLeftFadingEdgeStrength() > 0f || getRightFadingEdgeStrength() > 0f;
	}

	public boolean hasOnlyOneHorizontalFade() {
		boolean left = getLeftFadingEdgeStrength() != 0f;
		boolean right = getRightFadingEdgeStrength() != 0f;
		return left ^ right;
	}

	public void setExplicitBadgeEnabled(boolean enabled, CharSequence text) {
		explicitBadgeEnabled = enabled;
		baseText = text != null ? text : "";
		refreshBadgeTextWhenLaidOut();
	}

	public void setFavoriteBadgeEnabled(boolean enabled, CharSequence text) {
		favoriteBadgeEnabled = enabled;
		baseText = text != null ? text : "";
		refreshBadgeTextWhenLaidOut();
	}

	public void h(boolean enabled, CharSequence text) {
		setExplicitBadgeEnabled(enabled, text);
	}

	public void i(boolean enabled, CharSequence text) {
		setFavoriteBadgeEnabled(enabled, text);
	}

	private void refreshBadgeTextWhenLaidOut() {
		if (getLayout() != null) {
			applyBadgeText();
		} else {
			post(this::applyBadgeText);
		}
	}

	private void applyBadgeText() {
		pendingBadgeRefresh = false;
		CharSequence next = baseText != null ? baseText : "";
		if (!next.equals(getText())) {
			super.setText(next, TextView.BufferType.NORMAL);
		}
	}

	@Override
	protected void onDraw(Canvas canvas) {
		super.onDraw(canvas);
		if (marqueeListener != null && hasAnyHorizontalFade() && hasOnlyOneHorizontalFade()) {
			removeCallbacks(marqueeCallback);
			postDelayed(marqueeCallback, 3000L);
		}
	}

	private final Runnable marqueeCallback = () -> {
		if (marqueeListener != null) {
			marqueeListener.onMarqueeFadeVisible(this);
		}
	};

	@Override
	public void sendAccessibilityEvent(int eventType) {
		if (eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED && blockAccessibilityAnnounceForMarquee) {
			return;
		}
		super.sendAccessibilityEvent(eventType);
	}

	public void setBlockAccessibilityAnnounceForMarquee(boolean block) {
		blockAccessibilityAnnounceForMarquee = block;
	}

	public void setExplicitBadgeColor(@Nullable Integer color) {
		if ((color == null && explicitBadgeColor != null)
				|| (color != null && !color.equals(explicitBadgeColor))) {
			explicitBadgeColor = color;
			pendingBadgeRefresh = true;
			invalidate();
		}
	}

	public void setFavoriteTintColor(@Nullable Integer color) {
		if ((color == null && favoriteTintColor != null)
				|| (color != null && !color.equals(favoriteTintColor))) {
			favoriteTintColor = color;
			pendingBadgeRefresh = true;
			invalidate();
		}
	}

	public boolean isExplicitBadgeEnabled() {
		return explicitBadgeEnabled;
	}

	public boolean isFavoriteBadgeEnabled() {
		return favoriteBadgeEnabled;
	}

	public boolean hasPendingBadgeRefresh() {
		return pendingBadgeRefresh;
	}

	public void setMarqueeListener(@Nullable MarqueeListener listener) {
		marqueeListener = listener;
	}

	public void setMonospacedDigitsEnabled(boolean enabled) {
		TextPaint paint = getPaint();
		paint.setFontFeatureSettings("tnum " + (enabled ? "1" : "0"));
		invalidate();
	}

	public void setSmoothScalingPaintFlags(boolean enabled) {
		if (enabled) {
			setPaintFlags(getPaintFlags() | Paint.FILTER_BITMAP_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
		} else {
			setPaintFlags(getPaintFlags() & ~Paint.FILTER_BITMAP_FLAG & ~Paint.SUBPIXEL_TEXT_FLAG);
		}
	}

	public void setSubPixelPositioningFlag(boolean enabled) {
		if (enabled) {
			setPaintFlags(getPaintFlags() | Paint.SUBPIXEL_TEXT_FLAG);
		} else {
			setPaintFlags(getPaintFlags() & ~Paint.SUBPIXEL_TEXT_FLAG);
		}
	}

	public void resetPivot() {
		setPivotX(getWidth() / 2f);
		setPivotY(getHeight() / 2f);
	}

	@Override
	public void setText(CharSequence text, TextView.BufferType type) {
		baseText = text != null ? text : "";
		if (Build.VERSION.SDK_INT >= 28 && text instanceof PrecomputedText) {
			PrecomputedText precomputedText = (PrecomputedText) text;
			PrecomputedText.Params current = getTextMetricsParams();
			PrecomputedText.Params incoming = precomputedText.getParams();
			if (!incoming.getTextPaint().equalsForTextMeasurement(current.getTextPaint())
					|| incoming.getBreakStrategy() != current.getBreakStrategy()
					|| incoming.getHyphenationFrequency() != current.getHyphenationFrequency()
					|| incoming.getTextDirection() != current.getTextDirection()) {
				setTextMetricsParams(incoming);
			}
		}
		super.setText(text, type);
	}

	@Override
	protected void onDetachedFromWindow() {
		removeCallbacks(marqueeCallback);
		super.onDetachedFromWindow();
	}
}
