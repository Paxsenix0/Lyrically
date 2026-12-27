package com.paxsenix.lyrically.lyrics.view;

import android.content.Context;

import androidx.recyclerview.widget.LinearLayoutManager;

/**
 * LinearLayoutManager for the moving lyrics list, mirroring Apple Music
 * {@code PlayerLyricsViewFragment$w}.
 *
 * <p>Apple Music positions the active line with {@link #scrollToPositionWithOffset(int, int)},
 * flags the next layout pass for simple animations so {@link LyricsItemAnimator} glides every
 * visible line into place with the cascading wave stagger, and temporarily locks vertical scroll
 * ({@link #setScrollEnabled(boolean)}) while instrumental dots perform their 1000ms removal.
 */
public class LyricsLayoutManager extends LinearLayoutManager {

	private boolean scrollEnabled = true;

	public LyricsLayoutManager(Context context) {
		super(context);
	}

	public void setScrollEnabled(boolean enabled) {
		this.scrollEnabled = enabled;
	}

	public void requestLineMoveAnimations() {
		requestSimpleAnimationsInNextLayout();
	}

	@Override
	public boolean canScrollVertically() {
		return scrollEnabled && super.canScrollVertically();
	}

	@Override
	public void scrollToPositionWithOffset(int position, int offset) {
		super.scrollToPositionWithOffset(position, offset);
	}

	@Override
	public boolean supportsPredictiveItemAnimations() {
		return true;
	}
}
