package com.paxsenix.lyrically.lyrics.view;

import android.content.res.Resources;
import android.graphics.Rect;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.paxsenix.lyrically.R;

/**
 * Mirrors Apple Music {@code PlayerLyricsViewFragment$v} / {@code $x} spacing decoration:
 * <ul>
 *   <li>Item 0: {@code outRect.top = firstItemTopPx}</li>
 *   <li>Items 0..N-2: {@code outRect.bottom = betweenLineGapPx} ({@code 32dp - 2dp - 10dp = 20dp}
 *       for synced, {@code 40dp} for static)</li>
 *   <li>Last item N-1: {@code outRect.bottom = lastItemBottomPx} so the last line can smoothly
 *       scroll all the way to the top anchor</li>
 * </ul>
 */
public final class LyricsLineSpacingDecoration extends RecyclerView.ItemDecoration {

	private final float density;
	private int syncedGapPx;
	private final int staticGapPx;
	private final int staticTopPx;
	private final int lastRowAllowancePx;
	private float anchorFraction = 0.08f;
	private int firstItemTopPx;
	private int lastItemBottomPx;
	private boolean staticMode;

	public LyricsLineSpacingDecoration(@NonNull Resources res) {
		this.density = res.getDisplayMetrics().density;
		int spacing = res.getDimensionPixelSize(R.dimen.lyrics_line_between_line_spacing);
		int paddingTop = res.getDimensionPixelSize(R.dimen.lyrics_text_padding_top);
		int paddingBottom = res.getDimensionPixelSize(R.dimen.lyrics_text_padding_bottom);
		this.syncedGapPx = Math.max(0, spacing - paddingTop - paddingBottom);
		this.staticGapPx = Math.round(40f * density);
		this.staticTopPx = Math.round(30f * density);
		this.lastRowAllowancePx = Math.round(40f * density);
		this.firstItemTopPx = res.getDimensionPixelSize(R.dimen.lyrics_first_item_top_gap);
		this.lastItemBottomPx = Math.round(520f * density);
	}

	public void setSyncedGapDp(int gapDp) {
		this.syncedGapPx = Math.max(0, Math.round(gapDp * density));
	}

	public void setAnchorFraction(float fraction) {
		this.anchorFraction = Math.max(0.05f, Math.min(0.40f, fraction));
	}

	public void configureViewport(int containerHeightPx, int textPaddingTopPx, int minAnchorPx, boolean staticMode) {
		this.staticMode = staticMode;
		if (containerHeightPx > 0) {
			this.firstItemTopPx = staticMode
					? staticTopPx
					: Math.max(minAnchorPx, Math.round(containerHeightPx * anchorFraction) - textPaddingTopPx);
			// Ensure the very last lyric line (and any instrumental dots right before the last
			// 1-2 lines) can always scroll all the way up to the 8% top anchor without hitting
			// RecyclerView's bottom scroll clamp (Apple Music achieves this via 0.2775*H +
			// controlsOverlayHeight + writers credits; our RecyclerView has no bottom controls bar).
			this.lastItemBottomPx = staticMode
					? Math.round(containerHeightPx * 0.30f)
					: Math.max(0, containerHeightPx - this.firstItemTopPx - lastRowAllowancePx);
		}
	}

	@Override
	public void getItemOffsets(@NonNull Rect outRect, @NonNull View view,
							   @NonNull RecyclerView parent,
							   @NonNull RecyclerView.State state) {
		int adapterPos = parent.getChildAdapterPosition(view);
		int position;
		int itemCount;
		if (adapterPos != RecyclerView.NO_POSITION) {
			// Mirror Apple Music (PlayerLyricsViewFragment$v.smali:69-85):
			// pair getChildAdapterPosition() with adapter.getItemCount() (NOT state.getItemCount()!).
			// During notifyItemInserted() pre-layout, state.getItemCount() is still the old count
			// while adapterPos is already shifted +1, which otherwise failed `position == itemCount - 1`
			// and cached a 20dp bottom inset on the last item when dots spawned near the end of a song!
			position = adapterPos;
			RecyclerView.Adapter<?> adapter = parent.getAdapter();
			itemCount = adapter != null ? adapter.getItemCount() : state.getItemCount();
		} else {
			// Preserve offsets for disappearing views (e.g. intro dots at pos 0 during their
			// 1000ms removal) if item decorations are invalidated mid-animation.
			position = parent.getChildLayoutPosition(view);
			itemCount = state.getItemCount();
		}
		if (position == RecyclerView.NO_POSITION) {
			outRect.setEmpty();
			return;
		}
		int top = (position == 0) ? firstItemTopPx : 0;
		int bottom;
		if (itemCount > 0 && position == itemCount - 1) {
			bottom = lastItemBottomPx;
		} else {
			bottom = staticMode ? staticGapPx : syncedGapPx;
		}
		outRect.set(0, top, 0, bottom);
	}
}
