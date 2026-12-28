package com.paxsenix.lyrically.lyrics.view;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.TimeAnimator;
import android.animation.ValueAnimator;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.ArrayMap;
import android.util.Log;
import android.util.SparseArray;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.ImageView;
import android.widget.LinearLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.dynamicanimation.animation.DynamicAnimation;
import androidx.dynamicanimation.animation.SpringAnimation;
import androidx.dynamicanimation.animation.SpringForce;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.flexbox.FlexDirection;
import com.google.android.flexbox.FlexWrap;
import com.google.android.flexbox.FlexboxLayout;
import com.google.android.flexbox.JustifyContent;
import com.paxsenix.lyrically.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import com.paxsenix.lyrically.lyrics.model.LyricsAgent;
import com.paxsenix.lyrically.lyrics.model.SyncedLyricLine;

/**
 * App-side port of Apple Music's lyrics adapter.
 *
 * <p>The source adapter is {@code ob.k}; it cannot be copied verbatim because it is wired to
 * Apple-only DataBinding, native TTML wrappers, fragment controllers, and store configuration.
 * This class preserves its runtime model against the app's JSON-first {@link SyncedLyricLine}
 * data: active/previous line sets, foreground/background word maps, non-breaking spans, split
 * character rush animation, flex-row DST_IN masks, instrumental dot progression, and holder cleanup.
 */
public class SyncedLyricsAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

	public interface OnLineClickListener {
		void onLineClick(SyncedLyricLine line, int position);
	}

	private static final Object PAYLOAD_ACTIVE = new Object();
	private static final Object PAYLOAD_TOGGLE_TRANSLATION = new Object();
	private static final Object PAYLOAD_TOGGLE_PRONUNCIATION = new Object();
	private static final int TYPE_CREDITS = 1;
	private static final int TYPE_DOTS = 2;
	private static final int TYPE_LINE = 3;

	private static final PathInterpolator EASE = new PathInterpolator(0.25f, 0.1f, 0.25f, 1f);
	private static final PathInterpolator MASK_SETTLE = new PathInterpolator(0.25f, 0f, 1f, 0.2f);
	private static final PathInterpolator APPLE_LINE = new PathInterpolator(0.4f, 0.1f, 0f, 1f);
	private static final PathInterpolator APPLE_RETURN = new PathInterpolator(0.39f, 0.575f, 0.565f, 1f);
	private static final PathInterpolator DOT_SEGMENT = new PathInterpolator(0f, 0.25f, 1f, 0.58f);
	private static final PathInterpolator DOT_EXIT = new PathInterpolator(0.25f, 0f, 1f, 0.2f);
	// Apple's instrumental-dot breathing pulse uses tb.a, a 97-point lookup-table easing
	// (smali_classes2/tb/a.smali). It is a smooth symmetric in-out curve, NOT the linear ramp
	// a triangle [1, 1.2, 1] scale would otherwise read as. Ported verbatim so the dot
	// container breathes like Apple Music instead of pulsing mechanically.
	private static final Interpolator DOT_PULSE = new LookupTableInterpolator(new float[]{
			0f, 5.0E-4f, 0.002f, 0.004f, 0.007f, 0.01f, 0.0138f, 0.02f, 0.026f, 0.032f,
			0.039f, 0.048f, 0.058f, 0.071f, 0.086f, 0.102f, 0.119f, 0.135f, 0.153f, 0.172f,
			0.194f, 0.215f, 0.234f, 0.257f, 0.279f, 0.299f, 0.32f, 0.34f, 0.358f, 0.373f,
			0.389f, 0.404f, 0.418f, 0.43f, 0.44f, 0.45f, 0.458f, 0.466f, 0.473f, 0.479f,
			0.483f, 0.4875f, 0.491f, 0.494f, 0.496f, 0.498f, 0.499f, 0.4995f, 0.5f, 0.5005f,
			0.502f, 0.504f, 0.507f, 0.51f, 0.5138f, 0.52f, 0.526f, 0.532f, 0.539f, 0.548f,
			0.558f, 0.571f, 0.586f, 0.602f, 0.619f, 0.635f, 0.653f, 0.672f, 0.694f, 0.715f,
			0.734f, 0.757f, 0.779f, 0.799f, 0.82f, 0.84f, 0.858f, 0.873f, 0.889f, 0.904f,
			0.918f, 0.93f, 0.94f, 0.95f, 0.958f, 0.966f, 0.973f, 0.979f, 0.983f, 0.9875f,
			0.991f, 0.994f, 0.996f, 0.998f, 0.999f, 0.9995f, 1.0f});

	private static final float ACTIVE_SCALE = 1f;
	private static final float INACTIVE_SCALE = 0.98f;
	private static final float BG_INACTIVE_SCALE = 0.9f;
	private static final float SPLIT_CHAR_MAX_SCALE = 1.14f;
	private static final float DOT_PULSE_SCALE = 1.2f;

	private static final long LINE_SCALE_IN_MS = 500L;
	private static final long LINE_SCALE_OUT_MS = 350L;
	private static final long BG_REVEAL_MS = 750L;
	private static final long BG_ALPHA_SCALE_MS = 500L;
	private static final long DOT_TAIL_MS = 750L;
	// Matches LyricsViewActivity.DOTS_LINE_LEAD_MS (1300ms): dots exit begins 1300ms before
	// next line with a 750ms grow+tail followed by 250ms shrink+fade, so each of the 3 dots
	// fills for the exact same duration base = (gap - 1300 + 750) / 3.
	private static final long DOT_HEADROOM_MS = 1300L;
	private static final long DOT_EXIT_GROW_MS = 750L;
	private static final long DOT_EXIT_FADE_MS = 250L;

	// Apple's instrumental-dot dim/off color a0 = 0x7f0602bf (player_vibrant_tertiary =
	// white_alpha_18). The dots brighten from this 18% white toward the sung color, then fade back.
	private static final int DOT_DIM_COLOR = 0x2EFFFFFF;

	private static final Set<Character.UnicodeBlock> PROTECTED_WORD_BLOCKS = unicodeSet(
			Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
			Character.UnicodeBlock.HIRAGANA,
			Character.UnicodeBlock.KATAKANA,
			Character.UnicodeBlock.THAI,
			Character.UnicodeBlock.ARABIC,
			Character.UnicodeBlock.ARABIC_SUPPLEMENT,
			Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
			Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
			Character.UnicodeBlock.DEVANAGARI,
			Character.UnicodeBlock.HANGUL_SYLLABLES,
			Character.UnicodeBlock.HANGUL_JAMO,
			Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO);

	private static final Set<Character.UnicodeBlock> RTL_PROTECTED_BLOCKS = unicodeSet(
			Character.UnicodeBlock.ARABIC,
			Character.UnicodeBlock.ARABIC_SUPPLEMENT,
			Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_A,
			Character.UnicodeBlock.ARABIC_PRESENTATION_FORMS_B,
			Character.UnicodeBlock.DEVANAGARI);

	private static final Set<Character.UnicodeBlock> CJK_BLOCKS = unicodeSet(
			Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
			Character.UnicodeBlock.HIRAGANA,
			Character.UnicodeBlock.KATAKANA);

	private static final Set<Character.UnicodeBlock> A0_BLOCKS = unicodeSet(
			Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS,
			Character.UnicodeBlock.HIRAGANA,
			Character.UnicodeBlock.KATAKANA,
			Character.UnicodeBlock.THAI);

	private final List<SyncedLyricLine> lines;
	private final OnLineClickListener clickListener;
	private final int sungColor;
	private int dimColor;
	/**
	 * Bright color for background-vocal ("backgroundText") words. Apple's {@code ob.k} builds the
	 * background mask stops from a different resource ({@code 0x7f0602bb}) than the lead stops
	 * ({@code 0x7f0602bc}), so background vocals settle to a dimmer shade than the lead line. When
	 * the caller does not supply one we fall back to {@link #sungColor} (old behavior).
	 */
	private final int bgSungColorValue;
	private final TreeSet<Integer> activeLineIds = new TreeSet<>();
	private final TreeSet<Integer> previousActiveLineIds = new TreeSet<>();
	private final SparseArray<SortedSet<Integer>> leadHighlightedWordIds = new SparseArray<>();
	private final SparseArray<SortedSet<Integer>> bgHighlightedWordIds = new SparseArray<>();
	private final Set<Integer> backgroundVocalLineIds = new LinkedHashSet<>();
	private final Map<String, Integer> fallbackAgentTurnCodes = new LinkedHashMap<>();
	private final SparseArray<AgentLineProperties> agentLinePropertiesByLineId = new SparseArray<>();

	private boolean staticMode;
	private boolean showPronunciation;
	private boolean showTranslation;
	private boolean userScrolledAway;
	private boolean blurSuppressedForScroll;
	@Nullable
	private RecyclerView attachedRecyclerView;
	private boolean paused;
	private boolean forceNextScrollDirection;
	private boolean hasAnyWordTimed;
	private long lastPlaybackPositionMs = Long.MIN_VALUE;
	private long moveDurationMs = LyricsItemAnimator.BASE_MOVE_DURATION_MS;
	private int personAgentCount;
	private boolean hasAppleAgentTurnMap;
	private int karaokeParentWidth = -1;
	private int karaokeBaseEffectiveWidth = -1;
	// Per-adapter-position background-vocal flexbox height. Mirrors Apple's
	// PlayerLyricsViewFragment.J0 SparseIntArray, populated as each bg flexbox is
	// measured during bindWords(). The activity adds J0.get(firstId - 1) to the
	// scroll-target offset so a line with bg vocals above the new focus doesn't
	// push the new focus below the configured anchor (Apple f.d() lines 23-26).
	public static final class StyleConfig {
		@Nullable
		public android.graphics.Typeface customTypeface;
		@Nullable
		public android.graphics.Typeface resolvedLeadTypeface;
		public String fontWeight = "bold";
		public float textSizeSp = 34f;
		public float letterSpacing = 0.00f;
		public float inactiveScale = 0.98f;
		public float liftDp = 2.0f;
		public float liftStiffness = 25f;
		public float popScale = 1.14f;
		public float sweepFeatherDp = 30f;
		public float glowIntensity = 1.0f;
		public long glowThresholdMs = 1000L;
		public boolean showCredits = true;
		public boolean blurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S;
		public float blurStrength = 1.0f;
		@NonNull
		public PathInterpolator lineInterpolator = APPLE_LINE;
	}

	private final StyleConfig styleConfig = new StyleConfig();
	private final SparseArray<Integer> bgVocalHeights = new SparseArray<>();
	@Nullable
	private SyncedLyricLine dynamicDotsLine;
	private int dynamicDotsBeforeRealIndex = RecyclerView.NO_POSITION;
	private boolean pendingDynamicDotsEntry = false;
	private int activeDotLineIndex = RecyclerView.NO_POSITION;
	private long dotActiveDurationMs = -1L;
	private long dotElapsedMs;
	@Nullable
	private DotsHolder attachedDotsHolder;
	@Nullable
	private AnimatorSet dotAnimatorSet;
	@Nullable
	private ValueAnimator dotTailAnimator;
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	public SyncedLyricsAdapter(List<SyncedLyricLine> lines, int sungColor, int dimColor,
							   OnLineClickListener clickListener) {
		this(lines, sungColor, dimColor, sungColor, clickListener);
	}

	public SyncedLyricsAdapter(List<SyncedLyricLine> lines, int sungColor, int dimColor,
							   int bgSungColor, OnLineClickListener clickListener) {
		this.lines = lines;
		this.sungColor = sungColor;
		this.dimColor = dimColor;
		this.bgSungColorValue = bgSungColor;
		this.clickListener = clickListener;
		indexLineMetadata();
	}

	public void setStaticMode(boolean staticMode) {
		if (this.staticMode == staticMode) return;
		this.staticMode = staticMode;
		leadHighlightedWordIds.clear();
		bgHighlightedWordIds.clear();
		notifyDataSetChanged();
	}

	public void setSecondaryDisplayOptions(boolean showPronunciation, boolean showTranslation) {
		boolean pronChanged = this.showPronunciation != showPronunciation;
		boolean transChanged = this.showTranslation != showTranslation;
		if (!pronChanged && !transChanged) return;
		this.showPronunciation = showPronunciation;
		this.showTranslation = showTranslation;
		if (pronChanged) {
			notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TOGGLE_PRONUNCIATION);
		} else {
			notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TOGGLE_TRANSLATION);
		}
	}

	public void notifySecondaryLinesUpdated() {
		notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TOGGLE_PRONUNCIATION);
	}

	public boolean hasAnyWordTimedLine() {
		return hasAnyWordTimed;
	}

	public void setMoveDurationMs(long moveDurationMs) {
		this.moveDurationMs = Math.max(200L, moveDurationMs);
	}

	public void applyCustomization(@Nullable android.graphics.Typeface customTypeface,
								   @Nullable String fontWeight,
								   float textSizeSp, float letterSpacing, float inactiveScale,
								   float liftDp, float liftStiffness, float popScale,
								   float sweepFeatherDp, int inactiveOpacityPercent,
								   float glowIntensity, long glowThresholdMs,
								   boolean showCredits,
								   boolean blurEnabled, float blurStrength,
								   @Nullable PathInterpolator lineInterpolator,
								   boolean rebindLayout) {
		styleConfig.customTypeface = customTypeface;
		String w = (fontWeight != null) ? fontWeight : "bold";
		styleConfig.fontWeight = w;
		styleConfig.resolvedLeadTypeface = resolveLeadTypeface(customTypeface, w);
		styleConfig.textSizeSp = Math.max(24f, Math.min(44f, textSizeSp));
		styleConfig.letterSpacing = Math.max(-0.05f, Math.min(0.10f, letterSpacing));
		styleConfig.inactiveScale = Math.max(0.85f, Math.min(1.00f, inactiveScale));
		styleConfig.liftDp = Math.max(0f, Math.min(8f, liftDp));
		styleConfig.liftStiffness = Math.max(10f, Math.min(120f, liftStiffness));
		styleConfig.popScale = Math.max(1.00f, Math.min(1.30f, popScale));
		styleConfig.sweepFeatherDp = Math.max(4f, Math.min(60f, sweepFeatherDp));
		int alpha = Math.max(20, Math.min(153, Math.round(inactiveOpacityPercent * 2.55f)));
		this.dimColor = Color.argb(alpha, 255, 255, 255);
		styleConfig.glowIntensity = Math.max(0f, Math.min(2f, glowIntensity));
		styleConfig.glowThresholdMs = Math.max(300L, Math.min(2500L, glowThresholdMs));
		styleConfig.showCredits = showCredits;
		styleConfig.blurEnabled = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurEnabled;
		styleConfig.blurStrength = Math.max(0.5f, Math.min(2.5f, blurStrength));
		styleConfig.lineInterpolator = lineInterpolator != null ? lineInterpolator : APPLE_LINE;
		if (rebindLayout && getItemCount() > 0) {
			notifyItemRangeChanged(0, getItemCount(), PAYLOAD_TOGGLE_PRONUNCIATION);
		}
		refreshVisibleBlur(true);
	}

	private static android.graphics.Typeface resolveLeadTypeface(
			@Nullable android.graphics.Typeface custom, String weight) {
		if (custom != null) {
			if ("regular".equals(weight)) {
				return android.graphics.Typeface.create(custom, android.graphics.Typeface.NORMAL);
			}
			if ("medium".equals(weight) && Build.VERSION.SDK_INT >= 28) {
				return android.graphics.Typeface.create(custom, 500, false);
			}
			return android.graphics.Typeface.create(custom, android.graphics.Typeface.BOLD);
		}
		if ("regular".equals(weight)) {
			return android.graphics.Typeface.SANS_SERIF;
		}
		if ("medium".equals(weight)) {
			return android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);
		}
		return android.graphics.Typeface.create(android.graphics.Typeface.SANS_SERIF, android.graphics.Typeface.BOLD);
	}

	/**
	 * Apple Music {@code V0.R(outOfView)}: for line-synced (non-word) tracks, brighten
	 * inactive lines from 18% to 45% while the user browses away from the active line.
	 */
	public void setUserScrolledAway(boolean scrolledAway) {
		if (this.userScrolledAway == scrolledAway) return;
		this.userScrolledAway = scrolledAway;
		if (!hasAnyWordTimed && !staticMode) {
			notifyItemRangeChanged(0, getItemCount(), PAYLOAD_ACTIVE);
		}
		refreshVisibleBlur(true);
	}

	/** Temporarily clears inactive-line blur while the user drags/browses the lyrics list. */
	public void setBlurSuppressedForScroll(boolean suppressed) {
		if (this.blurSuppressedForScroll == suppressed) return;
		this.blurSuppressedForScroll = suppressed;
		refreshVisibleBlur(true);
	}

	private float computeTargetBlurDp(int realIndex) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S
				|| !styleConfig.blurEnabled
				|| staticMode
				|| userScrolledAway
				|| blurSuppressedForScroll
				|| activeLineIds.isEmpty()
				|| realIndex < 0) {
			return 0f;
		}
		if (activeLineIds.contains(realIndex)) {
			return 0f;
		}
		int first = activeLineIds.first();
		int last = activeLineIds.last();
		int dist = realIndex < first ? (first - realIndex)
				: (realIndex > last ? (realIndex - last) : 0);
		if (dist <= 0) return 0f;
		float baseDp;
		if (dist == 1) baseDp = 1.6f;
		else if (dist == 2) baseDp = 2.8f;
		else if (dist == 3) baseDp = 4.0f;
		else baseDp = 5.0f;
		return baseDp * styleConfig.blurStrength;
	}

	private void refreshVisibleBlur(boolean animated) {
		if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || attachedRecyclerView == null) return;
		RecyclerView rv = attachedRecyclerView;
		for (int i = 0; i < rv.getChildCount(); i++) {
			RecyclerView.ViewHolder vh = rv.getChildViewHolder(rv.getChildAt(i));
			if (vh instanceof LineHolder) {
				LineHolder lh = (LineHolder) vh;
				float targetPx = computeTargetBlurDp(lh.adapterPosition)
						* lh.itemView.getResources().getDisplayMetrics().density;
				lh.updateBlur(targetPx, animated);
			}
		}
	}

	/** Apple Music {@code A.J() / A.K() / A.L()}: pause/resume instrumental dot animators. */
	public void setPaused(boolean paused) {
		if (this.paused == paused) return;
		this.paused = paused;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
			if (paused) {
				if (dotAnimatorSet != null && dotAnimatorSet.isRunning()) dotAnimatorSet.pause();
			} else {
				if (dotAnimatorSet != null && dotAnimatorSet.isPaused()) dotAnimatorSet.resume();
			}
		}
	}

	/** Hooked from {@link LyricsItemAnimator.Listener#onAddStarting} (Apple {@code $u.p -> A.G}). */
	public void onItemAddStarting(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof DotsHolder) {
			pendingDynamicDotsEntry = false;
			((DotsHolder) holder).playStaggeredEntryFade();
		}
	}

	/** Hooked from {@link LyricsItemAnimator.Listener#onRemoveStarting} (Apple {@code $u.s -> A.N}). */
	public void onItemRemoveStarting(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof DotsHolder) {
			((DotsHolder) holder).hideDots();
		}
	}

	/** Hooked from {@link LyricsItemAnimator.Listener#onRemoveFinished} (Apple {@code $u.r -> A.M}). */
	public void onItemRemoveFinished(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof DotsHolder) {
			((DotsHolder) holder).finishRemoveCleanup();
		}
	}

	/**
	 * Mirrors the important parts of {@code ob.k.R}: keep previous and current highlight sets,
	 * suppress stale backwards jumps unless explicitly reset, and payload-update every changed row.
	 */
	public void setActiveLines(Set<Integer> inLineIds) {
		TreeSet<Integer> next = new TreeSet<>();
		if (inLineIds != null) {
			for (Integer id : inLineIds) {
				if (id != null && id >= 0 && id < lines.size()) next.add(id);
			}
		}

		boolean explicitReset = forceNextScrollDirection;
		if (!forceNextScrollDirection && !activeLineIds.isEmpty() && next.size() >= 1) {
			Integer firstPrevious = activeLineIds.first();
			for (Integer candidate : new ArrayList<>(next)) {
				if (candidate >= 0 && candidate < firstPrevious) {
					next.remove(candidate);
					continue;
				}
				break;
			}
		}
		forceNextScrollDirection = false;

		if (!backgroundVocalLineIds.isEmpty() && next.size() >= 2) {
			Integer overlappingBackground = null;
			for (Integer candidate : next) {
				if (backgroundVocalLineIds.contains(candidate)) {
					overlappingBackground = candidate;
					break;
				}
			}
			if (overlappingBackground != null) {
				Integer last = next.last();
				Integer penultimate = next.lower(last);
				if (penultimate != null) {
					boolean consecutive = last - penultimate == 1;
					SortedSet<Integer> penultimateHighlights = leadHighlightedWordIds.get(penultimate);
					boolean penultimateHasNoHighlights = penultimateHighlights == null
							|| penultimateHighlights.isEmpty();
					next.clear();
					if (consecutive && (penultimateHasNoHighlights
							|| !backgroundVocalLineIds.contains(penultimate)
							|| !backgroundVocalLineIds.contains(last))) {
						next.add(penultimate);
					}
					next.add(last);
				}
			}
		}

		// Exact Apple Music rule (A.smali:5485-5509 -> i1.E(activeLineIds, next)):
		// If the new active set is a non-empty subset of the currently active lines (e.g. line i
		// overlapped into line i+1, and now line i's raw end time passed while line i+1 is still
		// singing), keep all currently active lines lit until line i+1 ends or a newer line enters!
		if (!explicitReset && !next.isEmpty() && activeLineIds.containsAll(next)) {
			return;
		}

		if (sameSet(activeLineIds, next)) return;

		previousActiveLineIds.clear();
		previousActiveLineIds.addAll(activeLineIds);
		if (!hasDynamicDots()) {
			configureActiveDotTimeline(next);
		}
		activeLineIds.clear();
		activeLineIds.addAll(next);

		TreeSet<Integer> changed = new TreeSet<>(previousActiveLineIds);
		changed.addAll(activeLineIds);
		// Apple Music (A.smali:6480): only payload-notify lines whose active state
		// actually changed (symmetric difference), so lines remaining active don't get
		// hit with a redundant notifyItemChanged mid-move.
		for (Integer stayActive : activeLineIds) {
			if (previousActiveLineIds.contains(stayActive)) {
				changed.remove(stayActive);
			}
		}
		for (Integer index : changed) {
			if (index != null && index >= 0 && index < lines.size()) {
				notifyItemChanged(adapterPositionForRealIndex(index), PAYLOAD_ACTIVE);
			}
		}
		refreshVisibleBlur(true);
	}

	public SortedSet<Integer> activeLinesSnapshot() {
		return new TreeSet<>(activeLineIds);
	}

	public boolean isLineActive(int realIndex) {
		return activeLineIds.contains(realIndex);
	}

	public boolean hasDynamicDots() {
		return dynamicDotsLine != null && dynamicDotsBeforeRealIndex != RecyclerView.NO_POSITION;
	}

	public int dynamicDotsAdapterPosition() {
		return hasDynamicDots() ? dynamicDotsBeforeRealIndex : RecyclerView.NO_POSITION;
	}

	@Nullable
	public SyncedLyricLine getDynamicDotsLine() {
		return dynamicDotsLine;
	}

	public int adapterPositionForRealIndex(int realIndex) {
		if (realIndex == RecyclerView.NO_POSITION) return RecyclerView.NO_POSITION;
		int pos = realIndex;
		if (hasDynamicDots() && realIndex >= dynamicDotsBeforeRealIndex) pos++;
		return pos;
	}

	public int realIndexForAdapterPosition(int adapterPosition) {
		if (isDynamicDotsAdapterPosition(adapterPosition)) {
			return RecyclerView.NO_POSITION;
		}
		if (hasDynamicDots() && adapterPosition > dynamicDotsBeforeRealIndex) return adapterPosition - 1;
		return adapterPosition;
	}

	private boolean isDynamicDotsAdapterPosition(int adapterPosition) {
		return hasDynamicDots() && adapterPosition == dynamicDotsBeforeRealIndex;
	}

	/**
	 * Returns the measured background-vocal flexbox height for the given adapter
	 * position, or 0 if not yet measured. Mirrors Apple's
	 * {@code PlayerLyricsViewFragment.J0.get(...)} used by {@code f.d(firstId, lastId)}
	 * to bias the scroll offset by the previous line's bg-vocal height.
	 */
	public int backgroundVocalHeight(int position) {
		Integer value = bgVocalHeights.get(position);
		return value != null ? value : 0;
	}

	public void allowNextBackwardActivation() {
		forceNextScrollDirection = true;
	}

	public void setDynamicDots(@Nullable SyncedLyricLine dotsLine, int beforeRealIndex) {
		setDynamicDots(dotsLine, beforeRealIndex, true);
	}

	public void setDynamicDots(@Nullable SyncedLyricLine dotsLine, int beforeRealIndex, boolean animateInsert) {
		boolean hadDots = hasDynamicDots();
		int oldAdapterPos = dynamicDotsAdapterPosition();
		int safeBefore = beforeRealIndex >= 0 && beforeRealIndex <= lines.size()
				? beforeRealIndex : RecyclerView.NO_POSITION;
		boolean wantsDots = dotsLine != null && safeBefore != RecyclerView.NO_POSITION;
		if (!hadDots && !wantsDots) return;

		if (hadDots && !wantsDots) {
			// Apple Music (A.P:5966-5990): remove immediately and let LyricsItemAnimator
			// hold the dots ViewHolder for 1000ms while DotsHolder.hideDots() plays
			// its 750ms grow+tail -> 250ms shrink+fade exit and delays pending moves by 1000ms!
			dynamicDotsLine = null;
			dynamicDotsBeforeRealIndex = RecyclerView.NO_POSITION;
			pendingDynamicDotsEntry = false;
			notifyItemRemoved(oldAdapterPos);
			return;
		}

		if (!hadDots) {
			dynamicDotsLine = dotsLine;
			dynamicDotsBeforeRealIndex = safeBefore;
			pendingDynamicDotsEntry = animateInsert;
			primeDynamicDotTimeline();
			notifyItemInserted(dynamicDotsAdapterPosition());
			return;
		}

		if (dynamicDotsBeforeRealIndex == safeBefore) {
			boolean sameWindow = dynamicDotsLine != null
					&& dotsLine != null
					&& dynamicDotsLine.endMs == dotsLine.endMs;
			if (!sameWindow) {
				dynamicDotsLine = dotsLine;
				primeDynamicDotTimeline();
				notifyItemChanged(dynamicDotsAdapterPosition(), PAYLOAD_ACTIVE);
			}
			return;
		}

		dynamicDotsLine = null;
		dynamicDotsBeforeRealIndex = RecyclerView.NO_POSITION;
		pendingDynamicDotsEntry = false;
		clearDotTimeline(true);
		notifyItemRemoved(oldAdapterPos);
		dynamicDotsLine = dotsLine;
		dynamicDotsBeforeRealIndex = safeBefore;
		pendingDynamicDotsEntry = animateInsert;
		primeDynamicDotTimeline();
		notifyItemInserted(dynamicDotsAdapterPosition());
	}

	public void bindProgress(RecyclerView recyclerView, long positionMs) {
		if (recyclerView == null) return;
		long previousPositionMs = lastPlaybackPositionMs;
		if (previousPositionMs != Long.MIN_VALUE && positionMs < previousPositionMs) {
			leadHighlightedWordIds.clear();
			bgHighlightedWordIds.clear();
			previousPositionMs = Long.MIN_VALUE;
		}
		syncHighlightedWordState(previousPositionMs, positionMs);
		lastPlaybackPositionMs = positionMs;
		updateDotTimeline(positionMs);
		TreeSet<Integer> visibleTargets = new TreeSet<>(activeLineIds);
		visibleTargets.addAll(previousActiveLineIds);
		for (int index : visibleTargets) {
			int adapterPos = adapterPositionForRealIndex(index);
			RecyclerView.ViewHolder holder = recyclerView.findViewHolderForAdapterPosition(adapterPos);
			if (holder instanceof LineHolder) {
				((LineHolder) holder).updatePlayback(positionMs,
						highlightedWordsFor(index, false), highlightedWordsFor(index, true));
			} else if (holder instanceof DotsHolder) {
				((DotsHolder) holder).updatePlayback(positionMs);
			}
		}
		if (hasDynamicDots()) {
			RecyclerView.ViewHolder holder = recyclerView.findViewHolderForAdapterPosition(dynamicDotsAdapterPosition());
			if (holder instanceof DotsHolder) {
				((DotsHolder) holder).updatePlayback(positionMs);
			}
		}
	}

	private void syncHighlightedWordState(long positionMs) {
		syncHighlightedWordState(Long.MIN_VALUE, positionMs);
	}

	private void syncHighlightedWordState(long previousPositionMs, long positionMs) {
		if (staticMode) return;
		for (Integer index : activeLineIds) {
			if (index == null || index < 0 || index >= lines.size()) continue;
			SyncedLyricLine line = lines.get(index);
			if (line == null || line.isCredits || line.isDots) continue;
			if (line.hasWordTiming()) {
				appendHighlightedWordState(index, line.words, previousPositionMs, positionMs, false);
			}
			if (hasWordTiming(line.backgroundWords)) {
				appendHighlightedWordState(index, line.backgroundWords, previousPositionMs, positionMs, true);
			}
		}
	}

	private void appendHighlightedWordState(int lineIndex, List<SyncedLyricLine.Word> words,
											long previousPositionMs, long positionMs, boolean background) {
		SparseArray<SortedSet<Integer>> source = background ? bgHighlightedWordIds : leadHighlightedWordIds;
		SortedSet<Integer> set = source.get(lineIndex);
		boolean seedLine = set == null || set.isEmpty() || previousPositionMs == Long.MIN_VALUE;
		if (set == null) {
			set = new TreeSet<>();
			source.put(lineIndex, set);
		}
		addStartedWordIds(set, words, seedLine ? Long.MIN_VALUE : previousPositionMs, positionMs);
	}

	private SortedSet<Integer> highlightedWordsFor(int position, boolean background) {
		SparseArray<SortedSet<Integer>> source = background ? bgHighlightedWordIds : leadHighlightedWordIds;
		SortedSet<Integer> set = source.get(position);
		return set != null ? new TreeSet<>(set) : new TreeSet<>();
	}

	private static void addStartedWordIds(SortedSet<Integer> out, List<SyncedLyricLine.Word> words,
										  long previousPositionMs, long positionMs) {
		if (out == null || words == null || words.isEmpty()) return;
		int wordId = 0;
		for (int i = 0; i < words.size(); i++) {
			SyncedLyricLine.Word word = words.get(i);
			if (word == null || TextUtils.isEmpty(word.text)) continue;
			if (!word.timed || word.startMs < 0) {
				wordId++;
				continue;
			}
			boolean crossed = positionMs >= word.startMs
					&& (previousPositionMs == Long.MIN_VALUE || word.startMs > previousPositionMs);
			if (crossed) {
				out.add(wordId);
			}
			wordId++;
		}
	}

	@Override
	public int getItemViewType(int position) {
		if (isDynamicDotsAdapterPosition(position)) return TYPE_DOTS;
		int realIndex = realIndexForAdapterPosition(position);
		if (!isValidLinePosition(realIndex)) return TYPE_LINE;
		SyncedLyricLine line = lines.get(realIndex);
		if (line.isCredits) return TYPE_CREDITS;
		if (line.isDots) return TYPE_DOTS;
		return TYPE_LINE;
	}

	@NonNull
	@Override
	public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
		LayoutInflater inflater = LayoutInflater.from(parent.getContext());
		if (viewType == TYPE_CREDITS) {
			return new CreditsHolder(inflater.inflate(R.layout.lyrics_line_writers_credits, parent, false), styleConfig);
		}
		if (viewType == TYPE_DOTS) {
			return new DotsHolder(inflater.inflate(R.layout.lyrics_line_instrumental, parent, false));
		}
		View itemView = inflater.inflate(R.layout.lyrics_line_karaoke, parent, false);
		initializeKaraokeBaseEffectiveWidth(parent, itemView);
		return new LineHolder(itemView, bgSungColorValue, bgVocalHeights, styleConfig);
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
		if (lastPlaybackPositionMs != Long.MIN_VALUE) {
			syncHighlightedWordState(lastPlaybackPositionMs);
		}
		if (isDynamicDotsAdapterPosition(position)) {
			if (holder instanceof DotsHolder && dynamicDotsLine != null) {
				((DotsHolder) holder).bind(dynamicDotsLine, position, sungColor, true, lastPlaybackPositionMs);
				holder.itemView.setOnClickListener(null);
				holder.itemView.setClickable(false);
			}
			return;
		}
		int realIndex = realIndexForAdapterPosition(position);
		if (!isValidLinePosition(realIndex)) {
			clearHolderClick(holder);
			return;
		}
		SyncedLyricLine line = lines.get(realIndex);
		boolean active = activeLineIds.contains(realIndex);
		boolean wasActive = previousActiveLineIds.contains(realIndex);
		int effectiveDim = (!hasAnyWordTimed && userScrolledAway) ? 0x73FFFFFF : dimColor;

		if (holder instanceof LineHolder) {
			((LineHolder) holder).bind(line, realIndex, sungColor, effectiveDim, staticMode, active, wasActive,
					agentTurnCode(line, realIndex), usesDuetWidth(line, realIndex),
					showPronunciation, showTranslation,
					highlightedWordsFor(realIndex, false), highlightedWordsFor(realIndex, true),
					lastPlaybackPositionMs, karaokeBaseEffectiveWidth, moveDurationMs);
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
				float blurPx = computeTargetBlurDp(realIndex)
						* holder.itemView.getResources().getDisplayMetrics().density;
				((LineHolder) holder).updateBlur(blurPx, false);
			}
			bindClickable(holder);
		} else if (holder instanceof DotsHolder) {
			((DotsHolder) holder).bind(line, position, sungColor, active, lastPlaybackPositionMs);
			bindClickable(holder);
		} else if (holder instanceof CreditsHolder) {
			((CreditsHolder) holder).bind(line);
			holder.itemView.setOnClickListener(null);
			holder.itemView.setClickable(false);
		}
	}

	@Override
	public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position,
								 @NonNull List<Object> payloads) {
		if (lastPlaybackPositionMs != Long.MIN_VALUE) {
			syncHighlightedWordState(lastPlaybackPositionMs);
		}
		if (payloads.isEmpty()) {
			onBindViewHolder(holder, position);
			return;
		}
		if (isDynamicDotsAdapterPosition(position)) {
			if (holder instanceof DotsHolder && dynamicDotsLine != null) {
				((DotsHolder) holder).setActive(true, dynamicDotsLine, position, lastPlaybackPositionMs);
			}
			return;
		}
		int realIndex = realIndexForAdapterPosition(position);
		if (!isValidLinePosition(realIndex)) {
			clearHolderClick(holder);
			return;
		}
		SyncedLyricLine line = lines.get(realIndex);
		boolean active = activeLineIds.contains(realIndex);
		boolean wasActive = previousActiveLineIds.contains(realIndex);
		if (holder instanceof LineHolder && !line.isDots && !line.isCredits) {
			if (payloads.contains(PAYLOAD_TOGGLE_PRONUNCIATION)) {
				onBindViewHolder(holder, position);
				return;
			}
			if (payloads.contains(PAYLOAD_TOGGLE_TRANSLATION)) {
				((LineHolder) holder).toggleTranslationInPlace(line, showTranslation);
				return;
			}
			int effectiveDim = (!hasAnyWordTimed && userScrolledAway) ? 0x73FFFFFF : dimColor;
			((LineHolder) holder).updateMoveAndDim(moveDurationMs, effectiveDim);
			((LineHolder) holder).setHighlightedWordState(highlightedWordsFor(realIndex, false),
					highlightedWordsFor(realIndex, true));
			((LineHolder) holder).setActive(active, wasActive, lastPlaybackPositionMs);
		} else if (holder instanceof DotsHolder && line.isDots) {
			((DotsHolder) holder).setActive(active, line, position, lastPlaybackPositionMs);
		} else if (holder instanceof CreditsHolder && payloads.contains(PAYLOAD_TOGGLE_PRONUNCIATION)) {
			((CreditsHolder) holder).bind(line);
		}
	}

	@Override
	public void onViewRecycled(@NonNull RecyclerView.ViewHolder holder) {
		if (holder instanceof LineHolder) {
			((LineHolder) holder).recycle();
		} else if (holder instanceof DotsHolder) {
			((DotsHolder) holder).recycle();
		}
		super.onViewRecycled(holder);
	}

	@Override
	public void onAttachedToRecyclerView(@NonNull RecyclerView recyclerView) {
		super.onAttachedToRecyclerView(recyclerView);
		attachedRecyclerView = recyclerView;
	}

	@Override
	public void onDetachedFromRecyclerView(@NonNull RecyclerView recyclerView) {
		if (attachedRecyclerView == recyclerView) {
			attachedRecyclerView = null;
		}
		for (int i = 0; i < recyclerView.getChildCount(); i++) {
			RecyclerView.ViewHolder holder = recyclerView.getChildViewHolder(recyclerView.getChildAt(i));
			if (holder instanceof LineHolder) ((LineHolder) holder).recycle();
			if (holder instanceof DotsHolder) ((DotsHolder) holder).recycle();
		}
		clearDotTimeline(true);
		mainHandler.removeCallbacksAndMessages(null);
		super.onDetachedFromRecyclerView(recyclerView);
	}

	@Override
	public int getItemCount() {
		return lines.size() + (hasDynamicDots() ? 1 : 0);
	}

	private void bindClickable(@NonNull RecyclerView.ViewHolder holder) {
		holder.itemView.setOnClickListener(v -> {
			if (clickListener == null) return;
			int adapterPos = holder.getBindingAdapterPosition();
			if (isDynamicDotsAdapterPosition(adapterPos)) return;
			int realIndex = realIndexForAdapterPosition(adapterPos);
			if (!isValidLinePosition(realIndex)) return;
			SyncedLyricLine line = lines.get(realIndex);
			if (line == null || line.isCredits) return;
			clickListener.onLineClick(line, realIndex);
		});
		holder.itemView.setClickable(true);
	}

	private boolean isValidLinePosition(int position) {
		return position != RecyclerView.NO_POSITION && position >= 0 && position < lines.size();
	}

	private void clearHolderClick(@NonNull RecyclerView.ViewHolder holder) {
		holder.itemView.setOnClickListener(null);
		holder.itemView.setClickable(false);
	}

	private void configureActiveDotTimeline(SortedSet<Integer> nextActiveLines) {
		int nextDotIndex = findActiveDotLineIndex(nextActiveLines);
		if (nextDotIndex == activeDotLineIndex) return;

		activeDotLineIndex = nextDotIndex;
		if (!isValidLinePosition(nextDotIndex)) {
			activeDotLineIndex = RecyclerView.NO_POSITION;
			return;
		}

		SyncedLyricLine line = lines.get(nextDotIndex);
		if (line == null || !line.isDots) {
			activeDotLineIndex = RecyclerView.NO_POSITION;
			return;
		}

		dotActiveDurationMs = dotActiveDuration(line);
		dotElapsedMs = lastPlaybackPositionMs != Long.MIN_VALUE
				? elapsedDotMs(line, lastPlaybackPositionMs, dotActiveDurationMs) : 0L;
	}

	private int findActiveDotLineIndex(SortedSet<Integer> activeLines) {
		if (activeLines == null || activeLines.isEmpty()) return RecyclerView.NO_POSITION;
		for (Integer index : activeLines) {
			if (index != null && isValidLinePosition(index)) {
				SyncedLyricLine line = lines.get(index);
				if (line != null && line.isDots) return index;
			}
		}
		return RecyclerView.NO_POSITION;
	}

	private void updateDotTimeline(long positionMs) {
		SyncedLyricLine line = activeDotLine();
		if (line == null) return;
		long duration = dotActiveDuration(line);
		long elapsed = elapsedDotMs(line, positionMs, duration);
		dotActiveDurationMs = duration;
		dotElapsedMs = elapsed;
	}

	@Nullable
	private SyncedLyricLine activeDotLine() {
		if (hasDynamicDots() && activeDotLineIndex == dynamicDotsAdapterPosition()) {
			return dynamicDotsLine;
		}
		if (!isValidLinePosition(activeDotLineIndex)) return null;
		SyncedLyricLine line = lines.get(activeDotLineIndex);
		return line != null && line.isDots ? line : null;
	}

	private void primeDynamicDotTimeline() {
		if (dynamicDotsLine == null) return;
		int adapterPos = dynamicDotsAdapterPosition();
		if (adapterPos == RecyclerView.NO_POSITION) return;
		activeDotLineIndex = adapterPos;
		dotActiveDurationMs = dotActiveDuration(dynamicDotsLine);
		dotElapsedMs = lastPlaybackPositionMs != Long.MIN_VALUE
				? elapsedDotMs(dynamicDotsLine, lastPlaybackPositionMs, dotActiveDurationMs) : 0L;
	}

	private long dotActiveDuration(SyncedLyricLine line) {
		if (line == null) return 1L;
		long gap = Math.max(1L, line.endMs - line.startMs);
		return Math.max(1L, gap - DOT_HEADROOM_MS);
	}

	private long elapsedDotMs(SyncedLyricLine line, long positionMs, long durationMs) {
		if (line == null) return 0L;
		return clamp(positionMs - line.startMs, 0L, Math.max(1L, durationMs));
	}

	private void cancelDotViewAnimators() {
		if (dotAnimatorSet != null) {
			dotAnimatorSet.cancel();
		}
		dotAnimatorSet = null;
		if (dotTailAnimator != null) {
			dotTailAnimator.cancel();
		}
		dotTailAnimator = null;
	}

	private void clearDotTimeline(boolean clearElapsedClock) {
		cancelDotViewAnimators();
		if (clearElapsedClock) {
			activeDotLineIndex = RecyclerView.NO_POSITION;
			dotActiveDurationMs = -1L;
			dotElapsedMs = 0L;
		}
		attachedDotsHolder = null;
	}

	private void indexLineMetadata() {
		backgroundVocalLineIds.clear();
		fallbackAgentTurnCodes.clear();
		agentLinePropertiesByLineId.clear();
		personAgentCount = 0;
		hasAppleAgentTurnMap = false;
		Set<String> personAgents = new LinkedHashSet<>();
		Set<String> otherAgents = new LinkedHashSet<>();
		boolean hasWordTimedLyrics = false;
		int nextFallbackTurn = 1;
		for (int i = 0; i < lines.size(); i++) {
			SyncedLyricLine line = lines.get(i);
			if (line == null) continue;
			if (line.backgroundWords != null && !line.backgroundWords.isEmpty()) {
				backgroundVocalLineIds.add(i);
			}
			if (line.isCredits || line.isDots) continue;
			if (line.hasWordTiming() || hasWordTiming(line.backgroundWords)) {
				hasWordTimedLyrics = true;
			}
			String agent = normalizedAgent(line.agent);
			if (agent.isEmpty()) continue;
			if (!fallbackAgentTurnCodes.containsKey(agent)) {
				fallbackAgentTurnCodes.put(agent, nextFallbackTurn);
				nextFallbackTurn = nextFallbackTurn == 1 ? 6 : 1;
			}
			if (line.agentType == LyricsAgent.AgentType.Person) {
				personAgents.add(agent);
			} else if (line.agentType == LyricsAgent.AgentType.Other) {
				otherAgents.add(agent);
			}
		}
		personAgentCount = personAgents.size();
		hasAnyWordTimed = hasWordTimedLyrics;
		if (!hasWordTimedLyrics || personAgents.size() + otherAgents.size() <= 1) return;

		SparseArray<AgentLineProperties> nextProperties = new SparseArray<>();
		boolean sawCodeSix = false;
		for (int i = 0; i < lines.size(); i++) {
			SyncedLyricLine line = lines.get(i);
			if (line == null || line.isCredits || line.isDots) continue;
			int lineId = lineIdFor(line, i);
			AgentLineProperties properties;
			if (nextProperties.indexOfKey(lineId) >= 0) {
				AgentLineProperties existing = nextProperties.get(lineId);
				properties = new AgentLineProperties(line.agent, existing.agentType, existing.turnCode);
			} else {
				properties = inferAppleAgentProperties(nextProperties, line.agent, line.agentType, lineId);
			}
			if (properties.turnCode == 6) sawCodeSix = true;
			nextProperties.put(lineId, properties);
		}
		if (!sawCodeSix) return;

		for (int i = 0; i < nextProperties.size(); i++) {
			agentLinePropertiesByLineId.put(nextProperties.keyAt(i), nextProperties.valueAt(i));
		}
		hasAppleAgentTurnMap = true;
	}

	private int agentTurnCode(SyncedLyricLine line, int position) {
		if (line == null) return 1;
		if (hasAppleAgentTurnMap) {
			AgentLineProperties properties = agentLinePropertiesByLineId.get(lineIdFor(line, position));
			return properties != null ? properties.turnCode : 1;
		}
		if (line.oppositeTurn) return 6;
		String agent = normalizedAgent(line.agent);
		Integer code = fallbackAgentTurnCodes.get(agent);
		return code != null ? code : 1;
	}

	private boolean usesDuetWidth(SyncedLyricLine line, int position) {
		if (line == null) return false;
		if (hasAppleAgentTurnMap) {
			AgentLineProperties properties = agentLinePropertiesByLineId.get(lineIdFor(line, position));
			if (properties == null) return false;
			return properties.agentType != LyricsAgent.AgentType.Person || personAgentCount > 1;
		}
		if (line.oppositeTurn) return true;
		String agent = normalizedAgent(line.agent);
		return !agent.isEmpty() && fallbackAgentTurnCodes.size() > 1;
	}

	private AgentLineProperties inferAppleAgentProperties(SparseArray<AgentLineProperties> previousByLineId,
														 String agent,
														 LyricsAgent.AgentType agentType,
														 int lineId) {
		LyricsAgent.AgentType type = agentType != null ? agentType : LyricsAgent.AgentType.None;
		if (TextUtils.isEmpty(agent)) return new AgentLineProperties(agent, LyricsAgent.AgentType.None, 1);
		if (lineId > 0) {
			if (type == LyricsAgent.AgentType.Group) {
				return new AgentLineProperties(agent, type, 1);
			}
			String normalized = normalizedAgent(agent);
			for (int i = previousByLineId.size() - 1; i >= 0; i--) {
				int previousLineId = previousByLineId.keyAt(i);
				if (previousLineId >= lineId) continue;
				AgentLineProperties previous = previousByLineId.valueAt(i);
				if (previous == null || previous.turnCode == 1) continue;
				int nextTurnCode = previous.turnCode == 5 ? 6 : 5;
				if (normalized.equals(normalizedAgent(previous.agentId))) {
					nextTurnCode = previous.turnCode;
				}
				return new AgentLineProperties(agent, type, nextTurnCode);
			}
		}
		if (type == LyricsAgent.AgentType.Person) {
			return new AgentLineProperties(agent, type, 5);
		}
		if (type == LyricsAgent.AgentType.Other) {
			return new AgentLineProperties(agent, type, 6);
		}
		return new AgentLineProperties(agent, type, 1);
	}

	private static int lineIdFor(SyncedLyricLine line, int adapterPosition) {
		return line != null && line.lineId >= 0 ? line.lineId : adapterPosition;
	}

	private void initializeKaraokeBaseEffectiveWidth(ViewGroup parent, View itemView) {
		int parentWidth = parent != null ? parent.getWidth() : 0;
		if (parentWidth <= 0 || (parentWidth == karaokeParentWidth && karaokeBaseEffectiveWidth > 0)) {
			return;
		}
		// Compute the OUTER width available to karaoke_line_flexbox / bg_line_flexbox.
		// Do NOT subtract the flexbox's own paddingStart/paddingEnd because View.MeasureSpec
		// width already includes the view's own padding! Subtracting it shrunk eager measure()
		// by 24dp (~72px), causing flex-row wrap mismatches vs ConstraintLayout's real pass!
		View flexbox = itemView != null ? itemView.findViewById(R.id.karaoke_line_flexbox) : null;
		int usedWidth = 0;
		View current = flexbox;
		while (current != null) {
			if (current != flexbox) {
				usedWidth += current.getPaddingStart() + current.getPaddingEnd();
			}
			ViewGroup.LayoutParams layoutParams = current.getLayoutParams();
			if (layoutParams instanceof ViewGroup.MarginLayoutParams) {
				ViewGroup.MarginLayoutParams margins = (ViewGroup.MarginLayoutParams) layoutParams;
				usedWidth += margins.getMarginStart() + margins.getMarginEnd();
			}
			ViewParent parentView = current.getParent();
			current = parentView instanceof View ? (View) parentView : null;
		}
		karaokeParentWidth = parentWidth;
		karaokeBaseEffectiveWidth = Math.max(1, parentWidth - usedWidth);
	}

	private static String normalizedAgent(String agent) {
		return agent == null ? "" : agent.trim().toLowerCase(Locale.US);
	}

	static final class LineHolder extends RecyclerView.ViewHolder {
		// TEMP DIAGNOSTIC. Flip false to remove logging. Logs only on state changes
		// (currentWord change, per-row stored change rounded to 3dp, per-row branch
		// change), so noise is bounded.
		private static final boolean DEBUG_SWEEP = false;
		private static final String SWEEP_TAG = "AppleSweep";
		private int dbgLastCurrentWordId = Integer.MIN_VALUE;
		private long dbgLastCurrentWordChangeMs = Long.MIN_VALUE;
		private int dbgLastBgCurrentWordId = Integer.MIN_VALUE;
		private long dbgLastBgCurrentWordChangeMs = Long.MIN_VALUE;
		private final SparseArray<String> dbgLastBranchPerSlot = new SparseArray<>();
		private final SparseArray<Integer> dbgLastStoredPerSlot = new SparseArray<>();
		private final LayoutInflater inflater;
		private final TouchInterceptingConstraintLayout root;
		private final FullWidthAlphaGradientFlexboxLayout leadFlexbox;
		private final FullWidthAlphaGradientFlexboxLayout bgFlexbox;
		private final ArrayMap<Integer, WordProps> leadWordMap = new ArrayMap<>();
		private final ArrayMap<Integer, WordProps> bgWordMap = new ArrayMap<>();
		private final ArrayMap<Integer, WordProps> leadPronWordMap = new ArrayMap<>();
		private final ArrayMap<Integer, WordProps> bgPronWordMap = new ArrayMap<>();
		private final List<WordBinding> leadBindings = new ArrayList<>();
		private final List<WordBinding> bgBindings = new ArrayList<>();
		private final List<WordBinding> leadPronBindings = new ArrayList<>();
		private final List<WordBinding> bgPronBindings = new ArrayList<>();
		private final Set<Integer> poppedGroups = new HashSet<>();
		private final List<ValueAnimator> maskColorAnimators = new ArrayList<>();
		private final TreeSet<Integer> leadHighlightedIds = new TreeSet<>();
		private final TreeSet<Integer> bgHighlightedIds = new TreeSet<>();

		private SyncedLyricLine boundLine;
		private int adapterPosition = RecyclerView.NO_POSITION;
		private int lineId = -1;
		private int sungColor;
		private int dimColor;
		private final int bgSungColorValue;
		private final SparseArray<Integer> bgVocalHeights;
		private final StyleConfig styleConfig;
		private int bgSungColor;
		private int[] brightStops;
		private int[] dimStops;
		private int[] bgBrightStops;
		private int[] bgDimStops;
		private boolean active;
		private boolean staticMode;
		private boolean mainWordTimed;
		private boolean bgWordTimed;
		private int leadLineSolidState = -1;
		private int bgLineSolidState = -1;
		private boolean mainRtl;
		private boolean bgRtl;
		private boolean leadPronRtl;
		private boolean bgPronRtl;
		private boolean showPronunciation;
		private boolean showTranslation;
		private boolean hasLeadTranslation;
		private boolean hasBgTranslation;
		private boolean hasLeadLinePronunciation;
		private int leadPronSplitHeight;
		private int bgPronSplitHeight;
		private int currentJustify = JustifyContent.FLEX_START;
		private int currentBgJustify = JustifyContent.FLEX_START;
		private long bgRevealDurationMs = BG_REVEAL_MS;
		private boolean hasBackground;
		private boolean wasActiveOnBind;
		private long lineStartMs;
		private long lineEndMs;
		private long lastPositionMs = Long.MIN_VALUE;
		// Monotonic visual clock for row masks. It prevents tiny media-session backward
		// corrections from rolling the sweep edge back at word boundaries.
		private long sweepClockMs = Long.MIN_VALUE;
		// Suppresses the OnLayoutChangeListener while bindWords() runs its synthetic
		// flexbox.layout() call. Without this gate the listener fires mid-rebind on
		// masks whose colors are still the default opaque-black, which composites as
		// a fully bright (white) line.
		private boolean suppressLayoutListener;
		private int lastLeadHighlightedWordId = -1;
		private int lastBgHighlightedWordId = -1;
		private int nextGroupId;
		private int backgroundMeasuredHeight;
			private int baseEffectiveWidth = -1;
			private AnimatorSet lineAnimator;
			private AnimatorSet backgroundAnimator;
			private ValueAnimator backgroundHeightAnimator;
			@Nullable
			private ValueAnimator deactivateFinishSweepAnimator;
			@Nullable
			private ValueAnimator blurAnimator;
			private float currentBlurPx = 0f;
			private float targetBlurPx = 0f;

		LineHolder(@NonNull View itemView, int bgSungColorValue,
				   SparseArray<Integer> bgVocalHeights, StyleConfig styleConfig) {
			super(itemView);
			this.bgSungColorValue = bgSungColorValue;
			this.bgVocalHeights = bgVocalHeights;
			this.styleConfig = styleConfig;
			inflater = LayoutInflater.from(itemView.getContext());
			root = (TouchInterceptingConstraintLayout) itemView;
			leadFlexbox = itemView.findViewById(R.id.karaoke_line_flexbox);
			bgFlexbox = itemView.findViewById(R.id.bg_line_flexbox);
			setupFlexbox(leadFlexbox);
			setupFlexbox(bgFlexbox);
			// Rebuild masks AND re-render whenever flexbox bounds change.
			//
			// The bug this addresses: bindWords() runs measure() and flexbox.w()
			// (rebuild masks from getFlexLines()) once during onBindViewHolder. On a
			// recycled or dynamically-laid-out holder, RecyclerView later runs a real
			// layout pass that produces DIFFERENT flex lines (different number of rows
			// or different word -> row assignments). The masks I built earlier no longer
			// describe the actual rows the user sees, so when applySweep computes
			// "currentRowKey" for a word and force-sungs earlier rows, those "rows"
			// are pixel regions that visually contain different text than my mask
			// model says they do. Visible as a solid-block teleport across multiple
			// words.
			//
			// Fix: on every real bounds change, rebuild masks from current flex lines,
			// refresh each binding's rowKey, then re-render the sweep against live
			// geometry. Suppressed during bindWords() because the synthetic layout()
			// call fires this listener before the bind has finished writing mask
			// state, which would render an empty/black mask = visually fully bright.
			View.OnLayoutChangeListener relayoutListener = (v, l, t, r, b, ol, ot, or_, ob) -> {
				if (boundLine == null) return;
				if (suppressLayoutListener) return;
				if (l == ol && t == ot && r == or_ && b == ob) return;
				boolean isBgView = (v == bgFlexbox);
				FullWidthAlphaGradientFlexboxLayout flexbox = isBgView ? bgFlexbox : leadFlexbox;
				boolean widthChanged = (r - l) != (or_ - ol);
				boolean becameNonZeroHeight = (b - t) > 0 && (ob - ot) <= 0;
				// Rebuild masks when width changes, OR when bgFlexbox transitions from height 0
				// to positive height and its flex topology diverged from bindWords() measure.
				if ((r - l) > 0 && (widthChanged || (isBgView && becameNonZeroHeight
						&& flexbox.isMaskTopologyStale(r - l)))) {
					rebuildMasks(flexbox);
				}
				if (active && lastPositionMs != Long.MIN_VALUE) {
					updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
				} else if (active || wasActiveOnBind) {
					restoreMasksFromHighlightedState();
				} else {
					// Crucial: hideBackgroundAnimated() animates bgFlexbox height every 16ms while
					// !active! Never wipe leadFlexbox (or any in-flight deactivation finish sweep /
					// 350ms fade-to-dim animation) with a hard snap to dim!
					boolean deactivating = deactivateFinishSweepAnimator != null
							|| !maskColorAnimators.isEmpty();
					if (!deactivating) {
						applySolidMasks(flexbox, isBgView ? bgDimStops : dimStops,
								isBgView ? bgRtl : mainRtl);
					}
				}
			};
			leadFlexbox.addOnLayoutChangeListener(relayoutListener);
			bgFlexbox.addOnLayoutChangeListener(relayoutListener);
		}

		void bind(SyncedLyricLine line, int adapterPosition, int sungColor, int dimColor,
					  boolean staticMode, boolean active, boolean wasActive, int agentTurnCode,
					  boolean duetLine, boolean showPronunciation, boolean showTranslation,
					  SortedSet<Integer> leadHighlighted, SortedSet<Integer> bgHighlighted,
					  long playbackPositionMs, int baseEffectiveWidth, long moveDurationMs) {
			cancelTransientAnimations();
			resetWordTransforms(leadWordMap.values(), false);
			resetWordTransforms(bgWordMap.values(), false);
			int previousLineId = this.lineId;
			this.boundLine = line;
			this.adapterPosition = adapterPosition;
			this.lineId = line.lineId >= 0 ? line.lineId : adapterPosition;
			this.sungColor = sungColor;
			this.dimColor = dimColor;
			this.bgRevealDurationMs = Math.max(200L, moveDurationMs);
			// Background vocals settle to Apple's dimmer background shade (ob.k uses 0x7f0602bb for
			// the bg mask stops vs 0x7f0602bc for the lead). Falls back to the lead color when the
			// adapter was constructed without a distinct background color.
			this.bgSungColor = bgSungColorValue;
			this.staticMode = staticMode;
			this.active = false;
			this.lineStartMs = line.startMs;
			this.lineEndMs = safeEnd(line.startMs, line.endMs);
			this.mainWordTimed = line.hasWordTiming();
			this.bgWordTimed = hasWordTiming(line.backgroundWords);
			this.mainRtl = line.rtlText || isAppleRtlText(line.text);
			this.bgRtl = line.backgroundRtlText || isAppleRtlFromWords(line.backgroundWords);
			this.leadPronRtl = line.pronunciationRtlText || isAppleRtlText(line.romanization);
			this.bgPronRtl = line.bgPronunciationRtlText || isAppleRtlFromWords(line.bgPronunciationWords);
			this.showPronunciation = showPronunciation;
			this.showTranslation = showTranslation;
			this.wasActiveOnBind = wasActive;
			this.brightStops = repeated(sungColor);
			this.dimStops = repeated(dimColor);
			this.bgBrightStops = repeated(bgSungColor);
			this.bgDimStops = repeated(dimColor);
			this.lastPositionMs = active && playbackPositionMs != Long.MIN_VALUE
						? playbackPositionMs : Long.MIN_VALUE;
			// Only reset the sweep clock when the holder is being rebound to a
			// DIFFERENT line. If the recycler rebinds the same line (active-line
			// payload, scroll-into-view, etc.), keep the existing clock so its
			// MediaController-jitter absorption survives the rebind. Resetting on
			// every bind made within-line backward jumps visible because the
			// freshly-seeded sweepClockMs accepted whatever (possibly low) position
			// arrived first after rebind, dropping us back to an earlier word.
			if (previousLineId != this.lineId) {
				this.sweepClockMs = Long.MIN_VALUE;
				// New line in this recycled holder, forget the previous tenant's solid state so the
				// line-lyrics path sets its first frame instantly (no spurious fade from stale state).
				this.leadLineSolidState = -1;
				this.bgLineSolidState = -1;
			}
			this.baseEffectiveWidth = baseEffectiveWidth;
			setHighlightedWordState(leadHighlighted, bgHighlighted);
			this.nextGroupId = 0;
			this.backgroundMeasuredHeight = 0;
			this.poppedGroups.clear();

			int justify = resolveJustify(agentTurnCode);
			int bgJustify = backgroundJustify(line, justify);
			this.currentJustify = justify;
			this.currentBgJustify = bgJustify;
			float widthPercent = duetLine ? resourceFloat(
					R.dimen.lyrics_karaoke_duet_line_width_percent, 0.85f) : 1f;
			if (DEBUG_SWEEP) {
				Log.d(SWEEP_TAG, String.format(
						"DUET pos=%d lineId=%d agent='%s' opp=%s turnCode=%d duet=%s "
						+ "justify=%d bgJustify=%d widthPct=%.3f mainRtl=%s bgRtl=%s",
						adapterPosition, this.lineId,
						line.agent, String.valueOf(line.oppositeTurn),
						agentTurnCode, String.valueOf(duetLine),
						justify, bgJustify, widthPercent,
						String.valueOf(this.mainRtl), String.valueOf(this.bgRtl)));
			}
			leadFlexbox.setFlexDirection(mainRtl ? FlexDirection.ROW_REVERSE : FlexDirection.ROW);
			bgFlexbox.setFlexDirection(bgRtl ? FlexDirection.ROW_REVERSE : FlexDirection.ROW);
			leadFlexbox.setJustifyContent(justify);
			bgFlexbox.setJustifyContent(bgJustify);
			applyFlexConstraints(leadFlexbox, widthPercent, justify, mainRtl);
			applyFlexConstraints(bgFlexbox, widthPercent, bgJustify, bgRtl);
			if (DEBUG_SWEEP) {
				ViewGroup.LayoutParams lp = leadFlexbox.getLayoutParams();
				if (lp instanceof ConstraintLayout.LayoutParams) {
					ConstraintLayout.LayoutParams clp = (ConstraintLayout.LayoutParams) lp;
					Log.d(SWEEP_TAG, String.format(
							"DUET-PARAMS pos=%d leadBias=%.2f leadPctW=%.3f leadW=%d leadConstraintW=%d "
							+ "lpWidth=%d defaultW=%d",
							adapterPosition, clp.horizontalBias, clp.matchConstraintPercentWidth,
							leadFlexbox.getWidth(), leadFlexbox.getMeasuredWidth(),
							clp.width, clp.matchConstraintDefaultWidth));
				}
			}
			leadFlexbox.setScaleX(wasActive || active || staticMode ? ACTIVE_SCALE : styleConfig.inactiveScale);
			leadFlexbox.setScaleY(wasActive || active || staticMode ? ACTIVE_SCALE : styleConfig.inactiveScale);

			bindWords(line, false);
			bindWords(line, true);
			hasBackground = !bgBindings.isEmpty();
			applyFlexPivot(leadFlexbox, mainRtl);
			if (hasBackground) {
				applyFlexPivot(bgFlexbox, bgRtl);
			} else if (pendingBgPivotListener != null) {
				bgFlexbox.removeOnLayoutChangeListener(pendingBgPivotListener);
				pendingBgPivotListener = null;
			}
			if (staticMode && hasBackground) {
				showBackgroundNow();
			} else {
				hideBackgroundNow();
			}

			if (active || wasActive || staticMode) {
				setActive(active, wasActive, playbackPositionMs);
			} else {
				applyInitialMasks();
			}
			postRefreshMasksAfterRealLayout(this.lineId);
		}

		void updateMoveAndDim(long moveDurationMs, int nextDimColor) {
			this.bgRevealDurationMs = Math.max(200L, moveDurationMs);
			if (this.dimColor != nextDimColor) {
				this.dimColor = nextDimColor;
				this.dimStops = repeated(nextDimColor);
				this.bgDimStops = repeated(nextDimColor);
				if (!active && !staticMode) {
					applyDimMasks();
				}
			}
		}

		void setHighlightedWordState(SortedSet<Integer> leadHighlighted,
									 SortedSet<Integer> bgHighlighted) {
			leadHighlightedIds.clear();
			bgHighlightedIds.clear();
			if (leadHighlighted != null) leadHighlightedIds.addAll(leadHighlighted);
			if (bgHighlighted != null) bgHighlightedIds.addAll(bgHighlighted);
			if (!active) {
				lastLeadHighlightedWordId = -1;
				lastBgHighlightedWordId = -1;
			} else {
				if (lastLeadHighlightedWordId >= 0 && !leadHighlightedIds.contains(lastLeadHighlightedWordId)) {
					lastLeadHighlightedWordId = -1;
				}
				if (lastBgHighlightedWordId >= 0 && !bgHighlightedIds.contains(lastBgHighlightedWordId)) {
					lastBgHighlightedWordId = -1;
				}
			}
		}

			void setActive(boolean nextActive, boolean wasActive, long playbackPositionMs) {
				if (this.active == nextActive && !wasActive && !staticMode) return;
				boolean wasAlreadyActive = this.active;
				this.active = nextActive;
				if (nextActive || staticMode) {
					cancelMaskColorAnimations();
				}
				if (staticMode) {
					cancelMaskSweepAnimations(leadWordMap.values());
					cancelMaskSweepAnimations(bgWordMap.values());
					applyBrightMasks();
					if (hasBackground) showBackgroundNow();
					animateLeadScale(ACTIVE_SCALE, 0L, LINE_SCALE_IN_MS);
					return;
				}
				if (nextActive) {
					cancelDeactivateFinishSweep();
					if (!wasAlreadyActive) {
						showBackgroundAnimated();
						animateLeadScale(ACTIVE_SCALE, 150L, LINE_SCALE_IN_MS);
					}
					if (playbackPositionMs != Long.MIN_VALUE) {
						lastPositionMs = playbackPositionMs;
						updatePlayback(playbackPositionMs, leadHighlightedIds, bgHighlightedIds);
					} else if (lastPositionMs != Long.MIN_VALUE) {
						updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
					} else {
						restoreMasksFromHighlightedState();
					}
				} else {
					long deactivateClock = sweepClockMs != Long.MIN_VALUE ? sweepClockMs : lastPositionMs;
					lastLeadHighlightedWordId = -1;
					lastBgHighlightedWordId = -1;
					sweepClockMs = Long.MIN_VALUE;
					leadHighlightedIds.clear();
					bgHighlightedIds.clear();
					cancelMaskSweepAnimations(leadWordMap.values());
					cancelMaskSweepAnimations(bgWordMap.values());
					cancelDeactivateFinishSweep();
					resetWordTransforms(leadWordMap.values(), true);
					resetWordTransforms(bgWordMap.values(), true);
					poppedGroups.clear();
					cancelMaskColorAnimations();
					// Apple Music (A.smali:20235, 20453-20467): because line deactivation fires
					// 500ms early (lookahead), gracefully sweep the remaining unswept tail of the
					// current line (and active bg vocal if present) to 100% over the 250ms pre-dim
					// window, then fade to dim over 350ms!
					long bgEndMs = lineEndMs;
					for (WordProps wp : bgWordMap.values()) {
						if (wp != null && wp.endMs > bgEndMs) bgEndMs = wp.endMs;
					}
					boolean finishLeadSweep = mainWordTimed
							&& deactivateClock != Long.MIN_VALUE
							&& deactivateClock >= lineStartMs
							&& deactivateClock < lineEndMs
							&& (lineEndMs - deactivateClock) <= 1500L
							&& leadFlexbox.isLaidOut()
							&& leadFlexbox.getWidth() > 0;
					boolean finishBgSweep = hasBackground && bgWordTimed
							&& bgFlexbox.getVisibility() == View.VISIBLE
							&& bgFlexbox.isLaidOut()
							&& bgFlexbox.getWidth() > 0
							&& deactivateClock != Long.MIN_VALUE
							&& deactivateClock < bgEndMs
							&& (bgEndMs - deactivateClock) <= 1500L;
					if (finishLeadSweep || finishBgSweep) {
						long finishTarget = Math.max(
								finishLeadSweep ? lineEndMs : deactivateClock,
								finishBgSweep ? bgEndMs : deactivateClock) + 150L;
						startDeactivateFinishSweep(deactivateClock, finishTarget,
								finishLeadSweep, finishBgSweep);
						if (!finishLeadSweep) {
							animateMasksToSolid(leadFlexbox, dimStops, mainRtl, 250L, LINE_SCALE_OUT_MS);
						}
						if (!finishBgSweep) {
							animateMasksToSolid(bgFlexbox, bgDimStops, bgRtl, 250L, LINE_SCALE_OUT_MS);
						}
					} else {
						animateMasksToSolid(leadFlexbox, dimStops, mainRtl, 250L, LINE_SCALE_OUT_MS);
						animateMasksToSolid(bgFlexbox, bgDimStops, bgRtl, 250L, LINE_SCALE_OUT_MS);
					}
					hideBackgroundAnimated();
					animateLeadScale(styleConfig.inactiveScale, 50L, LINE_SCALE_OUT_MS);
				}
			}

		private void startDeactivateFinishSweep(long fromMs, long toMs,
												boolean sweepLead, boolean sweepBg) {
			cancelDeactivateFinishSweep();
			final long startMs = fromMs;
			final long endMs = Math.max(fromMs + 1L, toMs);
			final int expectedLineId = this.lineId;
			ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
			anim.setDuration(250L);
			anim.setInterpolator(new LinearInterpolator());
			anim.addUpdateListener(animation -> {
				if (active || boundLine == null || lineId != expectedLineId) return;
				float frac = animation.getAnimatedFraction();
				long t = startMs + Math.round((endMs - startMs) * frac);
				if (sweepLead && leadFlexbox.isLaidOut() && leadFlexbox.getWidth() > 0) {
					applyAppleWordTimedSweep(leadFlexbox, leadWordMap, mainRtl, t, false, leadFlexbox.getWidth());
				}
				if (sweepBg && bgFlexbox.getVisibility() == View.VISIBLE
						&& bgFlexbox.isLaidOut() && bgFlexbox.getWidth() > 0) {
					applyAppleWordTimedSweep(bgFlexbox, bgWordMap, bgRtl, t, true, bgFlexbox.getWidth());
				}
			});
			anim.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (deactivateFinishSweepAnimator == animation) {
						deactivateFinishSweepAnimator = null;
					}
					if (!active && boundLine != null && lineId == expectedLineId) {
						if (sweepLead) {
							animateMasksToSolid(leadFlexbox, dimStops, mainRtl, 0L, LINE_SCALE_OUT_MS);
						}
						if (sweepBg) {
							animateMasksToSolid(bgFlexbox, bgDimStops, bgRtl, 0L, LINE_SCALE_OUT_MS);
						}
					}
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					if (deactivateFinishSweepAnimator == animation) {
						deactivateFinishSweepAnimator = null;
					}
				}
			});
			deactivateFinishSweepAnimator = anim;
			anim.start();
		}

		private void cancelDeactivateFinishSweep() {
			if (deactivateFinishSweepAnimator != null) {
				deactivateFinishSweepAnimator.cancel();
				deactivateFinishSweepAnimator = null;
			}
		}

		void updatePlayback(long positionMs, SortedSet<Integer> leadHighlighted,
							SortedSet<Integer> bgHighlighted) {
			lastPositionMs = positionMs;
			int previousLead = lastLeadHighlightedWordId;
			int previousBg = lastBgHighlightedWordId;
			leadHighlightedIds.clear();
			bgHighlightedIds.clear();
			if (leadHighlighted != null) leadHighlightedIds.addAll(leadHighlighted);
			if (bgHighlighted != null) bgHighlightedIds.addAll(bgHighlighted);
			if (staticMode) {
				applyBrightMasks();
				return;
			}
			if (!active) return;
			// Advance the visual sweep clock. It follows playback forward but ignores tiny
			// MediaController backward corrections that otherwise flicker at word boundaries.
			if (sweepClockMs == Long.MIN_VALUE || positionMs < sweepClockMs - 250L) {
				sweepClockMs = positionMs;            // first frame or a real backward seek
			} else if (positionMs > sweepClockMs) {
				sweepClockMs = positionMs;            // normal forward progress
			}                                        // small backward micro-corrections: hold
			long sweepMs = sweepClockMs;
			rebuildMasksIfNeeded(leadFlexbox);
			rebuildMasksIfNeeded(bgFlexbox);
			int currentLead = currentWordIdFor(leadWordMap, sweepMs);
			int currentBg = currentWordIdFor(bgWordMap, sweepMs);
			if (mainWordTimed) {
				restoreHighlightedWordLifts(leadWordMap, leadHighlightedIds, currentLead);
				dispatchWordHighlight(currentLead, previousLead, sweepMs, false);
				applySweep(leadFlexbox, leadBindings, leadWordMap, true, mainRtl, sweepMs, false);
			} else {
				applySweep(leadFlexbox, leadBindings, leadWordMap, false, mainRtl, sweepMs, false);
			}
			if (hasBackground && bgFlexbox.getVisibility() == View.VISIBLE) {
				if (bgWordTimed) {
					restoreHighlightedWordLifts(bgWordMap, bgHighlightedIds, currentBg);
					dispatchWordHighlight(currentBg, previousBg, sweepMs, true);
					applySweep(bgFlexbox, bgBindings, bgWordMap, true, bgRtl, sweepMs, true);
				} else {
					applySweep(bgFlexbox, bgBindings, bgWordMap, false, bgRtl, sweepMs, true);
				}
			}
			lastLeadHighlightedWordId = currentLead;
			lastBgHighlightedWordId = currentBg;
		}

		private int currentWordIdFor(ArrayMap<Integer, WordProps> wordMap, long positionMs) {
			if (wordMap == null || wordMap.isEmpty()) return -1;
			for (int i = 0; i < wordMap.size(); i++) {
				WordProps props = wordMap.valueAt(i);
				if (positionMs >= props.startMs && positionMs < props.endMs) {
					return props.wordId;
				}
			}
			return -1;
		}

		private void restoreHighlightedWordLifts(ArrayMap<Integer, WordProps> wordMap,
												 SortedSet<Integer> highlighted,
												 int currentWordId) {
			if (!active || highlighted == null || highlighted.isEmpty()) return;
			for (Integer wordId : highlighted) {
				if (wordId == null || wordId == currentWordId) continue;
				WordProps props = wordMap.get(wordId);
				if (props != null && !props.lifted) {
					setWordLift(props, true, true);
				}
			}
		}

		private void dispatchWordHighlight(int currentWordId, int previousWordId,
										   long positionMs, boolean background) {
			ArrayMap<Integer, WordProps> wordMap = background ? bgWordMap : leadWordMap;
			if (currentWordId < 0 || wordMap.isEmpty()) {
				WordProps previous = previousWordId >= 0 ? wordMap.get(previousWordId) : null;
				if (previous != null && positionMs < previous.startMs) {
					cancelMaskSweepAnimations(wordMap.values());
				}
				return;
			}
			WordProps props = wordMap.get(currentWordId);
			if (props == null) {
				WordProps previous = previousWordId >= 0 ? wordMap.get(previousWordId) : null;
				if (previous != null && positionMs < previous.startMs) {
					cancelMaskSweepAnimations(wordMap.values());
				}
				return;
			}
			if (previousWordId >= 0 && currentWordId < previousWordId) {
				cancelMaskSweepAnimations(wordMap.values());
				resetWordTransforms(wordMap.values(), false);
			}
			if (currentWordId != previousWordId) {
				highlightWord(props, background);
			}
		}

		private void highlightWord(WordProps props, boolean background) {
			if (props == null || props.bindings.isEmpty()) return;
			SortedSet<Integer> highlighted = background ? bgHighlightedIds : leadHighlightedIds;
			if (!background || bgFlexbox.getVisibility() == View.VISIBLE) {
				boolean splitRushHandledLift = props.splitCharacters && startSplitRushIfNeeded(props);
				if (!splitRushHandledLift) {
					animateWordLift(props);
				}
			}
			highlighted.add(props.wordId);
		}

		private void restoreMasksFromHighlightedState() {
			rebuildMasksIfNeeded(leadFlexbox);
			rebuildMasksIfNeeded(bgFlexbox);
			if (staticMode) {
				applyBrightMasks();
				return;
			}
			if (active || wasActiveOnBind) {
				restoreLayerFromHighlightedState(false);
				if (hasBackground && bgFlexbox.getVisibility() == View.VISIBLE) {
					restoreLayerFromHighlightedState(true);
				}
			} else {
				applyDimMasks();
			}
		}

		private void restoreLayerFromHighlightedState(boolean background) {
			FullWidthAlphaGradientFlexboxLayout flexbox = background ? bgFlexbox : leadFlexbox;
			ArrayMap<Integer, WordProps> wordMap = background ? bgWordMap : leadWordMap;
			SortedSet<Integer> highlighted = background ? bgHighlightedIds : leadHighlightedIds;
			boolean rtl = background ? bgRtl : mainRtl;
			rebuildMasksIfNeeded(flexbox);
			if (wordMap.isEmpty() || highlighted.isEmpty()) {
				applySolidMasks(flexbox, background ? bgDimStops : dimStops, rtl);
				return;
			}

			int lastWordId = highlighted.last();
			int lastIndex = wordMap.indexOfKey(lastWordId);
			if (lastIndex < 0) {
				applySolidMasks(flexbox, background ? bgDimStops : dimStops, rtl);
				return;
			}

			for (int i = 0; i < wordMap.size(); i++) {
				WordProps props = wordMap.valueAt(i);
				boolean lifted = active && i <= lastIndex;
				setWordLift(props, lifted, lifted);
			}

			WordProps props = wordMap.valueAt(lastIndex);
			WordBinding edgeBinding = edgeBindingForWord(props, rtl);
			if (edgeBinding == null || edgeBinding.rowKey == null) {
				applySolidMasks(flexbox, background ? bgDimStops : dimStops, rtl);
				return;
			}

			FullWidthAlphaGradientFlexboxLayout.Mask[] masks =
					flexbox.getMasks(FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP);
			int currentSlot = -1;
			for (int i = 0; i < masks.length; i++) {
				if (masks[i].firstChildIndex == edgeBinding.rowKey) {
					currentSlot = i;
					break;
				}
			}
			if (currentSlot < 0) {
				applySolidMasks(flexbox, background ? bgDimStops : dimStops, rtl);
				return;
			}

			for (int i = 0; i < masks.length; i++) {
				FullWidthAlphaGradientFlexboxLayout.Mask mask = masks[i];
				if (isTranslationMask(flexbox, mask, background)) {
					setSolidMask(mask, background, false, rtl);
				} else if (i < currentSlot) {
					setSolidMask(mask, background, true, rtl);
				} else if (i > currentSlot) {
					setSolidMask(mask, background, false, rtl);
				} else if (active && lastPositionMs == Long.MIN_VALUE
						&& lastAnimatedWordId(background) < 0) {
					restoreCurrentWordStartMask(mask, flexbox, props, background, rtl);
				} else {
					restoreCurrentWordMask(mask, flexbox, wordMap, props, background, rtl);
				}
			}
			if (flexbox.hasBottomMasks()) {
				FullWidthAlphaGradientFlexboxLayout.Mask[] bottomMasks =
						flexbox.getMasks(FullWidthAlphaGradientFlexboxLayout.MaskBand.BOTTOM);
				for (int i = 0; i < bottomMasks.length; i++) {
					FullWidthAlphaGradientFlexboxLayout.Mask bMask = bottomMasks[i];
					if (i < currentSlot) {
						setSolidMask(bMask, background, true, rtl);
					} else if (i > currentSlot) {
						setSolidMask(bMask, background, false, rtl);
					} else {
						restoreCurrentWordMask(bMask, flexbox, wordMap, props, background, rtl);
					}
				}
			}
			pinTranslationMask(flexbox, background);
			flexbox.invalidate();
		}

		private void restoreCurrentWordMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
											FullWidthAlphaGradientFlexboxLayout flexbox,
											ArrayMap<Integer, WordProps> wordMap,
											WordProps props, boolean background, boolean rtl) {
			int width = Math.max(flexbox.getWidth(), flexbox.getMeasuredWidth());
			if (width <= 0) return;
			WordSpan span = wordSpan(mask, flexbox, props);
			if (!span.valid) {
				setSolidMask(mask, background, false, rtl);
				return;
			}
			float featherPx = configuredFeatherPx();
			float feather = featherPx / width;
			float compensation = appleSweepCompensation(mask, flexbox, wordMap, props, span) / width;
			float logicalEdge = rtl ? span.left / width : span.right / width;
			float visualEdge = rtl ? logicalEdge - compensation
					: logicalEdge + compensation;
			setEdgeMask(mask, background, rtl, visualEdge, feather, logicalEdge);
		}

		private void restoreCurrentWordStartMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
												 FullWidthAlphaGradientFlexboxLayout flexbox,
												 WordProps props, boolean background, boolean rtl) {
			int width = Math.max(flexbox.getWidth(), flexbox.getMeasuredWidth());
			if (width <= 0) return;
			WordSpan span = wordSpan(mask, flexbox, props);
			if (!span.valid) {
				setSolidMask(mask, background, false, rtl);
				return;
			}
			float feather = configuredFeatherPx() / width;
			float edge = rtl ? span.right / width : span.left / width;
			setEdgeMask(mask, background, rtl, edge, feather);
		}

		private int lastAnimatedWordId(boolean background) {
			return background ? lastBgHighlightedWordId : lastLeadHighlightedWordId;
		}

		private void animateWordSweep(WordProps props, long positionMs, boolean background) {
			FullWidthAlphaGradientFlexboxLayout flexbox = background ? bgFlexbox : leadFlexbox;
			ArrayMap<Integer, WordProps> wordMap = background ? bgWordMap : leadWordMap;
			boolean rtl = background ? bgRtl : mainRtl;
			if (props == null || props.bindings.isEmpty()) return;
			if (background && flexbox.getVisibility() != View.VISIBLE) return;
			WordBinding edgeBinding = lastBindingForWord(props);
			if (edgeBinding == null || edgeBinding.rowKey == null) return;

			rebuildMasksIfNeeded(flexbox);
			int currentSlot = maskSlotForRowKey(flexbox, edgeBinding.rowKey);
			if (currentSlot < 0) return;

			endPreviousSweepAnimators(wordMap, props);
			cancelWordSweepAnimator(props);

			FullWidthAlphaGradientFlexboxLayout.Mask[] allMasks = flexbox.getAllMasks();
			for (int i = 0; i < allMasks.length; i++) {
				if (i < currentSlot) {
					setSolidMask(allMasks[i], background, true, rtl);
				} else if (i > currentSlot) {
					setSolidMask(allMasks[i], background, false, rtl);
				}
			}

			FullWidthAlphaGradientFlexboxLayout.Mask mask = allMasks[currentSlot];
			initializeMaskIfNeeded(mask, background, rtl);
			WordSpan span = wordSpan(mask, flexbox, props);
			int width = Math.max(flexbox.getWidth(), flexbox.getMeasuredWidth());
			if (!span.valid || width <= 0) {
				flexbox.invalidate();
				return;
			}

			float featherPx = configuredFeatherPx();
			float feather = featherPx / width;
			float wordStart = rtl ? span.right / width : span.left / width;
			float wordEnd = rtl ? span.left / width : span.right / width;
			float wordWidth = Math.abs(wordEnd - wordStart);
			if (wordWidth <= 0f) {
				flexbox.invalidate();
				return;
			}

			long duration = Math.max(1L, props.durationMs);
			float currentEdge = mask.sweepFraction();
			final float initialEdge = rtl ? Math.min(currentEdge, wordStart)
					: Math.max(currentEdge, wordStart);
			float alreadySwept = rtl ? wordStart - initialEdge : initialEdge - wordStart;
			final float remainingDistance = wordWidth - alreadySwept
					+ appleSweepCompensation(mask, flexbox, wordMap, props, span) / width;
			if (remainingDistance <= 0f) {
				flexbox.invalidate();
				return;
			}
			final float targetEdge = rtl ? initialEdge - remainingDistance
					: initialEdge + remainingDistance;
			int[] colors = currentMaskColors(background, rtl);
			applyAnimatedEdgeMask(mask, background, rtl, initialEdge, feather, colors);

			List<Animator> animators = new ArrayList<>();
			ValueAnimator sweep = ValueAnimator.ofFloat(0f, 1f);
			sweep.setDuration(duration);
			sweep.setInterpolator(new LinearInterpolator());
			sweep.addUpdateListener(animation -> {
				float progress = animation.getAnimatedFraction();
				float edge = initialEdge + (targetEdge - initialEdge) * progress;
				applyAnimatedEdgeMask(mask, background, rtl, edge, feather, colors);
				flexbox.invalidate();
			});
			animators.add(sweep);
			props.sweepValueAnimator = sweep;

			if (containsUnicodeBlock(props.trimmedText, A0_BLOCKS)
					&& bindingEndsMask(edgeBinding, mask, flexbox)) {
				float tailEnd = rtl ? -feather : 1f + feather;
				ValueAnimator tail = ValueAnimator.ofFloat(targetEdge, tailEnd);
				tail.setStartDelay(duration);
				tail.setDuration(500L);
				tail.setInterpolator(new LinearInterpolator());
				tail.addUpdateListener(animation -> {
					float edge = (float) animation.getAnimatedValue();
					applyAnimatedEdgeMask(mask, background, rtl, edge, feather, colors);
					flexbox.invalidate();
				});
				animators.add(tail);
				props.sweepTailAnimator = tail;
			}


			AnimatorSet set = new AnimatorSet();
			set.playTogether(animators);
			set.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (props.sweepAnimator == animation) {
						props.sweepAnimator = null;
						props.sweepValueAnimator = null;
						props.sweepTailAnimator = null;
					}
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					if (props.sweepAnimator == animation) {
						props.sweepAnimator = null;
						props.sweepValueAnimator = null;
						props.sweepTailAnimator = null;
					}
				}
			});
			props.sweepAnimator = set;
			set.start();
			flexbox.invalidate();
		}

		private void applyAnimatedEdgeMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
										   boolean background, boolean rtl, float edge, float feather,
										   int[] colors) {
			applyAnimatedEdgeMask(mask, background, rtl, edge, feather, colors, edge);
		}

		private void applyAnimatedEdgeMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
									   boolean background, boolean rtl, float visualEdge, float feather,
									   int[] colors, float logicalEdge) {
			float edge = logicalEdge;
			float[] positions;
			if (edge == 0f) {
				positions = hardDimPositions(rtl);
			} else if (edge == 1f) {
				positions = hardBrightPositions(rtl);
			} else {
				positions = positionsForEdge(edge, feather, rtl);
			}
			mask.setGradient(colors, positions, edge);
		}

		private void initializeMaskIfNeeded(FullWidthAlphaGradientFlexboxLayout.Mask mask,
											boolean background, boolean rtl) {
			int[] colors = mask.colors();
			if (colors == null || colors.length != 2 || colors[0] != 0xFF000000
					|| colors[1] != 0xFF000000 || mask.positions() != null) {
				return;
			}
			setSolidMask(mask, background, false, rtl);
		}

		private int maskSlotForRowKey(FullWidthAlphaGradientFlexboxLayout flexbox,
									  @Nullable Integer rowKey) {
			if (rowKey == null) return -1;
			FullWidthAlphaGradientFlexboxLayout.Mask[] masks = flexbox.getAllMasks();
			for (int i = 0; i < masks.length; i++) {
				if (masks[i].firstChildIndex == rowKey) return i;
			}
			return -1;
		}

		private void endPreviousSweepAnimators(ArrayMap<Integer, WordProps> wordMap,
											   WordProps current) {
			int index = wordMap.indexOfKey(current.wordId);
			if (index < 0) return;
			for (int i = index - 1; i >= 0; i--) {
				WordProps props = wordMap.valueAt(i);
				AnimatorSet animator = props.sweepAnimator;
				if (animator == null) break;
				if (props.sweepTailAnimator != null) {
					if (props.sweepValueAnimator != null && props.sweepValueAnimator.isStarted()) {
						props.sweepValueAnimator.end();
					}
					continue;
				}
				if (animator.isStarted()) {
					animator.end();
				} else {
					animator.cancel();
				}
				props.sweepAnimator = null;
			}
		}

		private void cancelMaskSweepAnimations(Collection<WordProps> props) {
			for (WordProps prop : props) cancelWordSweepAnimator(prop);
		}

		private boolean hasRunningMaskSweepAnimation(Collection<WordProps> props) {
			for (WordProps prop : props) {
				if (prop != null && prop.sweepAnimator != null && prop.sweepAnimator.isStarted()) {
					return true;
				}
			}
			return false;
		}

		private void cancelWordSweepAnimator(WordProps props) {
			if (props == null || props.sweepAnimator == null) return;
			props.sweepAnimator.cancel();
			props.sweepAnimator = null;
			props.sweepValueAnimator = null;
			props.sweepTailAnimator = null;
		}

		void recycle() {
			cancelTransientAnimations();
			if (pendingLeadPivotListener != null) {
				leadFlexbox.removeOnLayoutChangeListener(pendingLeadPivotListener);
				pendingLeadPivotListener = null;
			}
			if (pendingBgPivotListener != null) {
				bgFlexbox.removeOnLayoutChangeListener(pendingBgPivotListener);
				pendingBgPivotListener = null;
			}
			clearBlurNow();
			resetWordTransforms(leadWordMap.values(), false);
			resetWordTransforms(bgWordMap.values(), false);
			leadWordMap.clear();
			bgWordMap.clear();
			leadPronWordMap.clear();
			bgPronWordMap.clear();
			leadBindings.clear();
			bgBindings.clear();
			leadPronBindings.clear();
			bgPronBindings.clear();
			hasLeadTranslation = false;
			hasBgTranslation = false;
			hasLeadLinePronunciation = false;
			leadPronSplitHeight = 0;
			bgPronSplitHeight = 0;
			poppedGroups.clear();
			leadHighlightedIds.clear();
			bgHighlightedIds.clear();
			lastLeadHighlightedWordId = -1;
			lastBgHighlightedWordId = -1;
			leadFlexbox.removeAllViews();
			bgFlexbox.removeAllViews();
			leadFlexbox.v(false);
			bgFlexbox.v(false);
			boundLine = null;
			active = false;
			lastPositionMs = Long.MIN_VALUE;
			sweepClockMs = Long.MIN_VALUE;
		}

		private void bindWords(SyncedLyricLine line, boolean background) {
			FullWidthAlphaGradientFlexboxLayout flexbox = background ? bgFlexbox : leadFlexbox;
			ArrayMap<Integer, WordProps> wordMap = background ? bgWordMap : leadWordMap;
			List<WordBinding> bindings = background ? bgBindings : leadBindings;
			ArrayMap<Integer, WordProps> pronWordMap = background ? bgPronWordMap : leadPronWordMap;
			List<WordBinding> pronBindings = background ? bgPronBindings : leadPronBindings;
			wordMap.clear();
			bindings.clear();
			pronWordMap.clear();
			pronBindings.clear();
			if (background) {
				bgPronSplitHeight = 0;
				hasBgTranslation = false;
			} else {
				leadPronSplitHeight = 0;
				hasLeadTranslation = false;
				hasLeadLinePronunciation = false;
			}
			flexbox.removeAllViews();
			flexbox.v(false);

			List<Token> tokens = new ArrayList<>();
			if (background) {
				buildWordTokens(line.backgroundWords, line.startMs, line.endMs, true, tokens);
			} else if (staticMode || !mainWordTimed) {
				buildTextTokens(line.text, line.startMs, line.endMs, false, tokens);
			} else {
				buildWordTokens(line.words, line.startMs, line.endMs, false, tokens);
			}
			if (!background && tokens.isEmpty() && !TextUtils.isEmpty(line.text)) {
				tokens.add(new Token(0, line.text, line.startMs, safeEnd(line.startMs, line.endMs), false, false));
			}

			// Apple Music 7.0.3: pair per-word pronunciation spans directly below each original word
			// inside lyrics_pronunciation_vertical_group when word-timed pronunciation is available
			// and shares the same text direction as the original words.
			List<SyncedLyricLine.Word> sourcePronWords = showPronunciation
					? (background ? line.bgPronunciationWords : line.pronunciationWords)
					: null;
			boolean sameDirection = background ? (bgRtl == bgPronRtl) : (mainRtl == leadPronRtl);
			Map<Integer, SyncedLyricLine.Word> pairedPronByWordId = new LinkedHashMap<>();
			boolean usePerWordPronunciation = showPronunciation
					&& sameDirection
					&& sourcePronWords != null && !sourcePronWords.isEmpty()
					&& !tokens.isEmpty();
			if (usePerWordPronunciation) {
				pairPronunciationWords(tokens, sourcePronWords, pairedPronByWordId);
				if (pairedPronByWordId.isEmpty()) {
					usePerWordPronunciation = false;
				}
			}

			// Apple Music (A.c0:15417-15435): CJK/Japanese/Thai words NEVER merge into a
			// multi-part non_breaking_span run — each token wraps independently so flex-line
			// breaks and row-end checks stay exact per word/kanji!
			List<Token> run = new ArrayList<>();
			for (Token token : tokens) {
				boolean isCjkOrThai = containsUnicodeBlock(token.text, A0_BLOCKS);
				if (isCjkOrThai && !run.isEmpty()) {
					addRun(flexbox, wordMap, bindings, pronWordMap, pronBindings,
							run, pairedPronByWordId, usePerWordPronunciation, background);
					run.clear();
				}
				run.add(token);
				if (!token.part || isCjkOrThai) {
					addRun(flexbox, wordMap, bindings, pronWordMap, pronBindings,
							run, pairedPronByWordId, usePerWordPronunciation, background);
					run.clear();
				}
			}
			if (!run.isEmpty()) {
				addRun(flexbox, wordMap, bindings, pronWordMap, pronBindings,
						run, pairedPronByWordId, usePerWordPronunciation, background);
			}

			if (!usePerWordPronunciation || pronBindings.isEmpty()) {
				if (!background && showPronunciation && !TextUtils.isEmpty(line.romanization)) {
					// Universal fallback when only line-level romanization is available (or mixed RTL/LTR):
					// wrap a pronunciation line inside leadFlexbox directly beneath the lyric words.
					appendWrappedLinePronunciation(flexbox, line.romanization.trim(), leadPronRtl);
					hasLeadLinePronunciation = true;
				}
			}

			String trText = showTranslation
					? (background ? line.bgTranslation : line.translation)
					: "";
			if (!TextUtils.isEmpty(trText) && (!background || !tokens.isEmpty())) {
				boolean trRtl = background ? line.bgTranslationRtlText : line.translationRtlText;
				appendTranslationView(flexbox, trText.trim(), trRtl, background);
				if (background) hasBgTranslation = true;
				else hasLeadTranslation = true;
			}

			if (background) {
				hasBackground = !bgBindings.isEmpty();
			}

			int widthSpec = View.MeasureSpec.makeMeasureSpec(Math.max(1, effectiveFlexWidth(flexbox)),
					View.MeasureSpec.EXACTLY);
			int heightSpec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
			flexbox.measure(widthSpec, heightSpec);
			// Apple Music (A.smali:23943-23956): read measured height directly from the
			// actual laid-out R.id.song_lyrics_word inside flexbox (exact CJK/Japanese metrics!).
			if (usePerWordPronunciation && !pronBindings.isEmpty()) {
				View firstWordView = flexbox.findViewById(R.id.song_lyrics_word);
				int topH = firstWordView != null ? firstWordView.getMeasuredHeight() : 0;
				if (topH <= 0 && !bindings.isEmpty()) {
					topH = bindings.get(0).view.getMeasuredHeight();
				}
				if (background) bgPronSplitHeight = topH;
				else leadPronSplitHeight = topH;
			}
			rebuildMasks(flexbox);
			if (background) {
				backgroundMeasuredHeight = hasBackground ? flexbox.getMeasuredHeight() : 0;
				if (adapterPosition != RecyclerView.NO_POSITION) {
					bgVocalHeights.put(adapterPosition, backgroundMeasuredHeight);
				}
			}
		}

		private void pairPronunciationWords(List<Token> tokens,
											List<SyncedLyricLine.Word> pronWords,
											Map<Integer, SyncedLyricLine.Word> out) {
			if (tokens == null || pronWords == null || tokens.isEmpty() || pronWords.isEmpty()) return;
			// 1. Primary pass: Apple Music matches by word begin timestamp (A.c0:15245).
			boolean[] usedPron = new boolean[pronWords.size()];
			for (Token tok : tokens) {
				if (tok.startMs < 0) continue;
				int bestIdx = -1;
				long bestDiff = 85L;
				for (int j = 0; j < pronWords.size(); j++) {
					if (usedPron[j]) continue;
					SyncedLyricLine.Word pw = pronWords.get(j);
					if (pw == null || pw.startMs < 0) continue;
					long diff = Math.abs(pw.startMs - tok.startMs);
					if (diff <= bestDiff) {
						bestDiff = diff;
						bestIdx = j;
					}
				}
				if (bestIdx >= 0) {
					usedPron[bestIdx] = true;
					out.put(tok.wordId, pronWords.get(bestIdx));
				}
			}
			// 2. Fallback when exact word counts match without timestamps
			if (out.isEmpty() && tokens.size() == pronWords.size()) {
				for (int i = 0; i < tokens.size(); i++) {
					SyncedLyricLine.Word pw = pronWords.get(i);
					if (pw != null) out.put(tokens.get(i).wordId, pw);
				}
			}
		}

		private void appendWrappedLinePronunciation(FullWidthAlphaGradientFlexboxLayout flexbox,
													String text, boolean pronRtl) {
			CustomTextView pron = (CustomTextView) inflater.inflate(
					R.layout.lyrics_word_pronunciation, flexbox, false);
			if (styleConfig.resolvedLeadTypeface != null) {
				pron.setTypeface(styleConfig.resolvedLeadTypeface);
			}
			pron.setTextColor(Color.WHITE);
			pron.setSingleLine(false);
			pron.setText(text);
			boolean alignEnd = (currentJustify == JustifyContent.FLEX_END) ^ pronRtl;
			pron.setTextAlignment(alignEnd ? View.TEXT_ALIGNMENT_VIEW_END : View.TEXT_ALIGNMENT_VIEW_START);
			FlexboxLayout.LayoutParams lp = new FlexboxLayout.LayoutParams(
					FlexboxLayout.LayoutParams.WRAP_CONTENT,
					FlexboxLayout.LayoutParams.WRAP_CONTENT);
			lp.setWrapBefore(true);
			lp.topMargin = Math.round(itemView.getResources().getDisplayMetrics().density * 4f);
			flexbox.addView(pron, lp);
		}

		private void appendTranslationView(FullWidthAlphaGradientFlexboxLayout flexbox,
										   String text, boolean trRtl, boolean background) {
			int layoutRes = background
					? R.layout.lyrics_bg_translation_line_karaoke
					: R.layout.lyrics_translation_line_karaoke;
			CustomTextView tv = (CustomTextView) inflater.inflate(layoutRes, flexbox, false);
			if (styleConfig.resolvedLeadTypeface != null) {
				tv.setTypeface(styleConfig.resolvedLeadTypeface);
			}
			tv.setTextColor(Color.WHITE);
			tv.setText(text);
			int justify = background ? currentBgJustify : currentJustify;
			boolean alignEnd = (justify == JustifyContent.FLEX_END) ^ trRtl;
			tv.setTextAlignment(alignEnd ? View.TEXT_ALIGNMENT_VIEW_END : View.TEXT_ALIGNMENT_VIEW_START);
			ViewGroup.LayoutParams raw = tv.getLayoutParams();
			if (raw instanceof FlexboxLayout.LayoutParams) {
				((FlexboxLayout.LayoutParams) raw).setWrapBefore(true);
				flexbox.addView(tv, raw);
			} else {
				FlexboxLayout.LayoutParams lp = new FlexboxLayout.LayoutParams(
						FlexboxLayout.LayoutParams.WRAP_CONTENT,
						FlexboxLayout.LayoutParams.WRAP_CONTENT);
				lp.setWrapBefore(true);
				flexbox.addView(tv, lp);
			}
		}

		/** Mirrors Apple Music A.m() in-place translation toggle without rebuilding words. */
		void toggleTranslationInPlace(SyncedLyricLine line, boolean showTranslation) {
			this.showTranslation = showTranslation;
			if (line == null) return;
			updateTranslationChildInPlace(leadFlexbox, showTranslation ? line.translation : "",
					line.translationRtlText, false);
			if (hasBackground) {
				updateTranslationChildInPlace(bgFlexbox, showTranslation ? line.bgTranslation : "",
						line.bgTranslationRtlText, true);
				int widthSpec = View.MeasureSpec.makeMeasureSpec(
						Math.max(1, effectiveFlexWidth(bgFlexbox)), View.MeasureSpec.EXACTLY);
				bgFlexbox.measure(widthSpec,
						View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
				backgroundMeasuredHeight = bgFlexbox.getMeasuredHeight();
				if (adapterPosition != RecyclerView.NO_POSITION) {
					bgVocalHeights.put(adapterPosition, backgroundMeasuredHeight);
				}
			}
			if (staticMode) {
				applyBrightMasks();
			} else if (active && lastPositionMs != Long.MIN_VALUE) {
				updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
			} else if (active || wasActiveOnBind) {
				restoreMasksFromHighlightedState();
			} else {
				applyDimMasks();
			}
		}

		private void updateTranslationChildInPlace(FullWidthAlphaGradientFlexboxLayout flexbox,
												   @Nullable String text, boolean trRtl,
												   boolean background) {
			int viewId = background ? R.id.lyrics_bg_translation_line : R.id.lyrics_translation_line;
			View existing = flexbox.findViewById(viewId);
			String safe = text != null ? text.trim() : "";
			if (safe.isEmpty()) {
				if (existing != null) flexbox.removeView(existing);
				if (background) hasBgTranslation = false;
				else hasLeadTranslation = false;
			} else if (existing instanceof CustomTextView) {
				((CustomTextView) existing).setText(safe);
				if (background) hasBgTranslation = true;
				else hasLeadTranslation = true;
			} else {
				appendTranslationView(flexbox, safe, trRtl, background);
				if (background) hasBgTranslation = true;
				else hasLeadTranslation = true;
			}
			int widthSpec = View.MeasureSpec.makeMeasureSpec(
					Math.max(1, effectiveFlexWidth(flexbox)), View.MeasureSpec.EXACTLY);
			flexbox.measure(widthSpec,
					View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
			rebuildMasks(flexbox);
		}

		private void addRun(FullWidthAlphaGradientFlexboxLayout flexbox,
							ArrayMap<Integer, WordProps> wordMap,
							List<WordBinding> bindings,
							ArrayMap<Integer, WordProps> pronWordMap,
							List<WordBinding> pronBindings,
							List<Token> run,
							Map<Integer, SyncedLyricLine.Word> pairedPronByWordId,
							boolean usePerWordPronunciation,
							boolean background) {
			if (run.isEmpty()) return;
			boolean multiPartRun = run.size() > 1;
			ViewGroup parentForRun = flexbox;
			View flexChild = null;
			int groupId = multiPartRun ? nextGroupId++ : -1;
			long runStart = Long.MAX_VALUE;
			long runEnd = Long.MIN_VALUE;
			String runText = joinRunText(run);
			int runCharLength = runText.trim().length();
			for (Token token : run) {
				runStart = Math.min(runStart, token.startMs);
				runEnd = Math.max(runEnd, token.endMs);
			}
			long runDuration = runEnd > runStart ? runEnd - runStart : 1L;
			boolean useRunContainer = multiPartRun && fitsNonBreakingSpan(runText, flexbox, background)
					&& runCharLength > 1;
			if (useRunContainer) {
				LinearLayout container = (LinearLayout) inflater.inflate(
						R.layout.lyrics_karaoke_non_breaking_span, flexbox, false);
				container.setLayoutDirection(isAppleRtlText(runText)
						? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
				flexbox.addView(container, flexItemLayoutParams());
				parentForRun = container;
				flexChild = container;
			}
			for (int tokenIndex = 0; tokenIndex < run.size(); tokenIndex++) {
				Token token = run.get(tokenIndex);
				WordProps props = createWordProps(token, background, groupId);
				if (multiPartRun) {
					props.totalDurationMs = runDuration;
					props.charLength = runCharLength;
					props.isGroupFinal = (tokenIndex == run.size() - 1);
				}
				wordMap.put(token.wordId, props);
				boolean splitCharacters = shouldSplitForRush(props, styleConfig.glowThresholdMs);
				props.splitCharacters = splitCharacters;

				SyncedLyricLine.Word pairedPron = usePerWordPronunciation
						? pairedPronByWordId.get(token.wordId) : null;
				LinearLayout verticalGroup = null;
				if (usePerWordPronunciation) {
					verticalGroup = (LinearLayout) inflater.inflate(
							R.layout.lyrics_pronunciation_vertical_group, parentForRun, false);
					if (useRunContainer || parentForRun != flexbox) {
						parentForRun.addView(verticalGroup, linearMatchHeightWrapWidth());
					} else {
						flexbox.addView(verticalGroup, flexMatchHeightWrapWidth());
					}
				}
				View effectiveFlexChild = flexChild != null ? flexChild : verticalGroup;

				if (splitCharacters) {
					ViewGroup splitParent = verticalGroup != null ? verticalGroup : parentForRun;
					boolean useSplitContainer = (verticalGroup != null)
							|| (!multiPartRun && !useRunContainer
							&& fitsNonBreakingSpan(token.text, flexbox, background)
							&& props.charLength > 1);
					if (useSplitContainer) {
						LinearLayout container = (LinearLayout) inflater.inflate(
								R.layout.lyrics_karaoke_non_breaking_span, splitParent, false);
						container.setLayoutDirection(isAppleRtlText(token.text)
								? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
						if (splitParent == flexbox) {
							flexbox.addView(container, flexItemLayoutParams());
							effectiveFlexChild = container;
						} else {
							splitParent.addView(container, linearWrapContent());
						}
						addSplitBindings(props, container, flexbox, effectiveFlexChild, bindings, background);
					} else {
						addSplitBindings(props, splitParent, flexbox,
								splitParent == flexbox ? null : effectiveFlexChild, bindings, background);
					}
				} else {
					CustomTextView word = createWordView(background);
					word.setText(token.text);
					View bindingFlexChild;
					if (verticalGroup != null) {
						verticalGroup.addView(word, linearWrapContent());
						bindingFlexChild = effectiveFlexChild;
					} else if (useRunContainer || parentForRun != flexbox) {
						parentForRun.addView(word, linearWrapContent());
						if (flexChild == null) flexChild = parentForRun;
						bindingFlexChild = flexChild;
					} else {
						flexbox.addView(word, flexItemLayoutParams());
						bindingFlexChild = word;
					}
					WordBinding binding = new WordBinding(props, word, flexbox, bindingFlexChild);
					props.bindings.add(binding);
					bindings.add(binding);
				}

				if (verticalGroup != null) {
					CustomTextView pronView = createPronunciationWordView(background);
					String pText = pairedPron != null && pairedPron.text != null ? pairedPron.text : "";
					if (pText.trim().isEmpty()) {
						pronView.setText("");
						pronView.setVisibility(View.INVISIBLE);
						verticalGroup.addView(pronView, new LinearLayout.LayoutParams(
								ViewGroup.LayoutParams.WRAP_CONTENT, 0));
					} else {
						pronView.setText(pText);
						verticalGroup.addView(pronView, linearMatchHeightWrapWidth());
						long pStart = pairedPron.startMs >= 0 ? pairedPron.startMs : token.startMs;
						long pEnd = pairedPron.endMs > pStart ? pairedPron.endMs : token.endMs;
						Token pronToken = new Token(token.wordId, pText, pStart, pEnd, pairedPron.part, background);
						WordProps pronProps = createWordProps(pronToken, background, groupId);
						pronProps.isGroupFinal = props.isGroupFinal;
						pronWordMap.put(token.wordId, pronProps);
						WordBinding pBinding = new WordBinding(pronProps, pronView, flexbox, effectiveFlexChild);
						pronProps.bindings.add(pBinding);
						pronBindings.add(pBinding);
					}
				}
			}
		}

		private CustomTextView createPronunciationWordView(boolean background) {
			int layout = background
					? R.layout.lyrics_word_pronunciation_bg
					: R.layout.lyrics_word_pronunciation;
			CustomTextView view = (CustomTextView) inflater.inflate(layout,
					background ? bgFlexbox : leadFlexbox, false);
			if (styleConfig.resolvedLeadTypeface != null) {
				view.setTypeface(styleConfig.resolvedLeadTypeface);
			}
			view.setTextColor(Color.WHITE);
			view.setSmoothScalingPaintFlags(true);
			return view;
		}

		private void addSplitBindings(WordProps props, ViewGroup parent, FullWidthAlphaGradientFlexboxLayout flexbox,
									  View flexChild, List<WordBinding> bindings, boolean background) {
			List<String> segments = splitLikeApple(props.text);
			for (String segment : segments) {
				CustomTextView charView = createWordView(background);
				charView.setText(segment);
				boolean directFlexChild = parent == flexbox;
				parent.addView(charView, directFlexChild ? flexItemLayoutParams() : linearWrapContent());
				WordBinding binding = new WordBinding(props, charView, flexbox,
						flexChild != null ? flexChild : charView);
				props.bindings.add(binding);
				bindings.add(binding);
			}
		}

		private int innerFlexWidth(FullWidthAlphaGradientFlexboxLayout flexbox) {
			int outer = effectiveFlexWidth(flexbox);
			return Math.max(1, outer - flexbox.getPaddingStart() - flexbox.getPaddingEnd());
		}

		private boolean fitsNonBreakingSpan(String text, FullWidthAlphaGradientFlexboxLayout flexbox,
											boolean background) {
			if (TextUtils.isEmpty(text)) return false;
			CustomTextView probe = createWordView(background);
			return probe.getPaint().measureText(text) <= innerFlexWidth(flexbox);
		}

		private WordProps createWordProps(Token token, boolean background, int groupId) {
			WordProps props = new WordProps();
			props.lineId = lineId;
			props.wordId = token.wordId;
			props.text = token.text;
			props.trimmedText = token.text == null ? "" : token.text.trim();
			props.startMs = token.startMs;
			props.endMs = token.endMs;
			props.durationMs = Math.max(1L, token.endMs - token.startMs);
			props.totalDurationMs = props.durationMs;
			props.charLength = props.trimmedText.length();
			props.background = background;
			props.groupId = groupId;
			return props;
		}

		private CustomTextView createWordView(boolean background) {
			int layout = background ? R.layout.lyrics_word_karaoke_bg : R.layout.lyrics_word_karaoke;
			CustomTextView view = (CustomTextView) inflater.inflate(layout,
					background ? bgFlexbox : leadFlexbox, false);
			if (styleConfig.resolvedLeadTypeface != null) {
				view.setTypeface(styleConfig.resolvedLeadTypeface);
			}
			float sizeSp = background
					? 22f * (styleConfig.textSizeSp / 34f)
					: styleConfig.textSizeSp;
			view.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp);
			view.setLetterSpacing(styleConfig.letterSpacing);
			// Must stay opaque white (#FFFFFFFF): FullWidthAlphaGradientFlexboxLayout applies a
			// DST_IN alpha mask whose alpha IS the final opacity (matching Apple Music 7.0.3).
			// Setting translucent textColor here previously multiplied alpha twice on bg vocals!
			view.setTextColor(Color.WHITE);
			view.setSmoothScalingPaintFlags(true);
			view.setScaleX(1f);
			view.setScaleY(1f);
			view.setTranslationX(0f);
			view.setTranslationY(0f);
			view.setAlpha(1f);
			return view;
		}

		private void attachRowKeys(ArrayMap<Integer, WordProps> wordMap,
								   FullWidthAlphaGradientFlexboxLayout flexbox) {
			attachRowKeys(wordMap, flexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP);
		}

		private void attachRowKeys(ArrayMap<Integer, WordProps> wordMap,
								   FullWidthAlphaGradientFlexboxLayout flexbox,
								   FullWidthAlphaGradientFlexboxLayout.MaskBand band) {
			for (WordProps props : wordMap.values()) {
				for (WordBinding binding : props.bindings) {
					int childIndex = flexbox.indexOfChild(binding.flexChild);
					binding.rowKey = flexbox.y(childIndex, band);
				}
			}
		}

		private void updateWordAnimations(ArrayMap<Integer, WordProps> wordMap, long positionMs,
										  boolean background) {
			for (WordProps props : wordMap.values()) {
				boolean timed = background ? bgWordTimed : mainWordTimed;
				if (!timed) continue;
				boolean shouldLift = positionMs >= props.startMs && positionMs < props.endMs + 180L;
				if (background) shouldLift = false;
				if (props.lifted == shouldLift) continue;
				props.lifted = shouldLift;
				if (shouldLift) {
					boolean splitRushHandledLift = props.splitCharacters && startSplitRushIfNeeded(props);
					if (!splitRushHandledLift) {
						animateWordLift(props);
					}
				} else {
					settleWord(props, true);
				}
			}
		}

		private void animateWordLift(WordProps props) {
			setWordLift(props, true, true);
		}

			private float configuredLiftPx() {
				return -styleConfig.liftDp * itemView.getResources().getDisplayMetrics().density;
			}

			private float configuredFeatherPx() {
				return styleConfig.sweepFeatherDp * itemView.getResources().getDisplayMetrics().density;
			}

			private void setWordLift(WordProps props, boolean lifted, boolean animated) {
				float target = lifted ? configuredLiftPx() : 0f;
				for (WordBinding binding : props.bindings) {
					binding.view.animate().cancel();
					applyBindingLift(binding, target, animated);
				}
				props.lifted = lifted;
			}

			private void applyBindingLift(WordBinding binding, float target, boolean animated) {
				if (binding.liftAnimation != null) {
					binding.liftAnimation.cancel();
					binding.liftAnimation = null;
				}
				if (animated) {
					SpringForce spring = new SpringForce(target)
							.setDampingRatio(0.93f)
							.setStiffness(styleConfig.liftStiffness);
					SpringAnimation animation = new SpringAnimation(binding.view,
							DynamicAnimation.TRANSLATION_Y);
					animation.setSpring(spring);
					animation.setStartValue(binding.view.getTranslationY());
					animation.addEndListener((anim, canceled, value, velocity) -> {
						if (binding.liftAnimation == anim) {
							binding.liftAnimation = null;
						}
					});
					binding.liftAnimation = animation;
					animation.start();
				} else {
					binding.view.setTranslationY(target);
				}
			}

		@Nullable
		private WordBinding edgeBindingForWord(WordProps props, boolean rtl) {
			if (props == null || props.bindings.isEmpty()) return null;
			return lastBindingForWord(props);
		}

		@Nullable
		private WordBinding lastBindingForWord(WordProps props) {
			if (props == null || props.bindings.isEmpty()) return null;
			return props.bindings.get(props.bindings.size() - 1);
		}

		private void setSolidMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
								  boolean background, boolean bright, boolean rtl) {
			int[] colors;
			float edge;
			if (bright) {
				colors = background ? bgBrightStops : brightStops;
				edge = rtl ? 0f : 1f;
			} else {
				colors = background ? bgDimStops : dimStops;
				edge = rtl ? 1f : 0f;
			}
			mask.setGradient(colors, null, edge);
		}

		private void setEdgeMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
								 boolean background, boolean rtl, float edge, float feather) {
			int[] colors = currentMaskColors(background, rtl);
			applyAnimatedEdgeMask(mask, background, rtl, edge, feather, colors, edge);
		}

		private void setEdgeMask(FullWidthAlphaGradientFlexboxLayout.Mask mask,
								 boolean background, boolean rtl, float visualEdge,
								 float feather, float logicalEdge) {
			int[] colors = currentMaskColors(background, rtl);
			applyAnimatedEdgeMask(mask, background, rtl, visualEdge, feather, colors, visualEdge);
		}

		private int[] currentMaskColors(boolean background, boolean rtl) {
			if (background) {
				return rtl
						? new int[]{dimColor, dimColor, bgSungColor, bgSungColor}
						: new int[]{bgSungColor, bgSungColor, dimColor, dimColor};
			}
			return rtl
					? new int[]{dimColor, dimColor, sungColor, sungColor}
					: new int[]{sungColor, sungColor, dimColor, dimColor};
		}

		private float[] positionsForEdge(float edge, float feather, boolean rtl) {
			if (rtl) {
				return new float[]{
						0f,
						clamp(edge, 0f, 1f),
						clamp(edge + feather, 0f, 1f),
						1f
				};
			}
			return new float[]{
					0f,
					clamp(edge - feather, 0f, 1f),
					clamp(edge, 0f, 1f),
					1f
			};
		}

		private float[] hardDimPositions(boolean rtl) {
			return rtl ? new float[]{0f, 1f, 1f, 1f}
					: new float[]{0f, 0f, 0f, 1f};
		}

		private float[] hardBrightPositions(boolean rtl) {
			return rtl ? new float[]{0f, 0f, 0f, 1f}
					: new float[]{0f, 1f, 1f, 1f};
		}

		private boolean startSplitRushIfNeeded(WordProps props) {
			if (!props.splitCharacters) return false;
			if (props.groupId >= 0 && poppedGroups.contains(props.groupId)) return true;

			List<WordBinding> rushBindings = splitRushBindings(props);
			if (rushBindings.isEmpty()) return false;
			if (props.groupId >= 0) poppedGroups.add(props.groupId);
			props.cancelPopAnimator();

			long duration = Math.min(Math.max(props.totalDurationMs, 250L), 3000L);
			float thresholdSec = Math.max(0.3f, styleConfig.glowThresholdMs / 1000f);
			float normalized = clamp((props.totalDurationMs / 1000f) - thresholdSec, 0f, 1f);
			float peakScale = 1f + (styleConfig.popScale - 1f) * normalized;
			long delayStep = Math.round(Math.min(0.4f * props.totalDurationMs
					/ Math.max(1, rushBindings.size()), 400f));
			long settleOffset = Math.round(props.totalDurationMs / (rushBindings.size() / 2f));
			float[] expansionOffsets = new float[rushBindings.size()];
			TimeAnimator compensation = new TimeAnimator();
			compensation.setTimeListener((animation, totalTime, deltaTime) ->
					applySplitGroupCompensation(rushBindings, expansionOffsets, mainRtl));

			List<Animator> animators = new ArrayList<>();
			for (int i = 0; i < rushBindings.size(); i++) {
				WordBinding rushBinding = rushBindings.get(i);
				CustomTextView view = rushBinding.view;
				int index = i;
				view.setPivotX(view.getWidth() / 2f);
				view.setPivotY(splitRushPivotY(view));

				ValueAnimator grow = ValueAnimator.ofFloat(0f, 1f);
				grow.setStartDelay(i * delayStep);
				grow.setDuration(duration);
				grow.setInterpolator(EASE);
				grow.addListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationStart(Animator animation) {
						liftSplitRushBinding(rushBinding);
					}
				});
				grow.addUpdateListener(animation -> applySplitCharacterExpansion(view, peakScale,
						128, animation.getAnimatedFraction(), expansionOffsets, index));
				animators.add(grow);

				ValueAnimator settle = ValueAnimator.ofFloat(0f, 1f);
				settle.setStartDelay((i * delayStep) + settleOffset);
				settle.setDuration(duration);
				settle.setInterpolator(EASE);
				final float[] startScale = {Float.NaN};
				final int[] startAlpha = {-1};
				settle.addListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationStart(Animator animation) {
						grow.cancel();
					}

					@Override
					public void onAnimationEnd(Animator animation) {
						if (Build.VERSION.SDK_INT >= 28) {
							view.resetPivot();
						}
					}
				});
				settle.addUpdateListener(animation -> {
					if (Float.isNaN(startScale[0])) {
						startScale[0] = view.getScaleX();
					}
					if (startAlpha[0] < 0) {
						startAlpha[0] = Color.alpha(view.getShadowColor());
					}
					applySplitCharacterExpansion(view, startScale[0], startAlpha[0],
							1f - animation.getAnimatedFraction(), expansionOffsets, index);
				});
				animators.add(settle);
			}
			AnimatorSet set = new AnimatorSet();
			set.playTogether(animators);
			set.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationStart(Animator animation) {
					compensation.start();
				}

				@Override
				public void onAnimationEnd(Animator animation) {
					props.popAnimator = null;
					compensation.cancel();
					Arrays.fill(expansionOffsets, 0f);
					applySplitGroupCompensation(rushBindings, expansionOffsets, mainRtl);
					for (WordBinding binding : rushBindings) {
						resetSplitCharacter(binding.view);
						if (Build.VERSION.SDK_INT >= 28) {
							binding.view.resetPivot();
						}
					}
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					props.popAnimator = null;
					compensation.cancel();
					Arrays.fill(expansionOffsets, 0f);
					applySplitGroupCompensation(rushBindings, expansionOffsets, mainRtl);
				}
			});
			props.popAnimator = set;
			set.start();
			return true;
		}

		private void liftSplitRushBinding(WordBinding binding) {
			if (binding == null) return;
			float target = configuredLiftPx();
			binding.view.animate().cancel();
			applyBindingLift(binding, target, true);
			binding.props.lifted = true;
		}

		private float splitRushPivotY(CustomTextView view) {
			int height = view.getHeight() > 0 ? view.getHeight() : view.getMeasuredHeight();
			int lastBaselineToBottom;
			if (Build.VERSION.SDK_INT >= 28) {
				lastBaselineToBottom = view.getLastBaselineToBottomHeight();
			} else {
				lastBaselineToBottom = Math.max(0, height - view.getBaseline());
			}
			return Math.max(0f, height - lastBaselineToBottom);
		}

		private List<WordBinding> splitRushBindings(WordProps props) {
			if (props.groupId < 0) return props.bindings;
			List<WordBinding> group = new ArrayList<>();
			for (WordProps candidate : leadWordMap.values()) {
				if (candidate.groupId == props.groupId && candidate.splitCharacters) {
					group.addAll(candidate.bindings);
				}
			}
			return group.isEmpty() ? props.bindings : group;
		}

		private void applySplitCharacterExpansion(CustomTextView view, float targetScale,
												 int targetShadowAlpha, float amount,
												 float[] expansionOffsets, int index) {
			float clamped = clamp(amount, 0f, 1f);
			float scale = 1f + (targetScale - 1f) * clamped;
			view.setScaleX(scale);
			view.setScaleY(scale);
			float glowIntensity = styleConfig.glowIntensity;
			if (glowIntensity <= 0.01f) {
				view.getPaint().clearShadowLayer();
			} else {
				float radius = itemView.getResources()
						.getDimension(R.dimen.lyrics_karaoke_emphasis_shadow_radius) * glowIntensity;
				int alpha = Math.min(255, Math.round(targetShadowAlpha * glowIntensity * clamped));
				view.setShadowLayer(Math.max(0.5f, radius), 0f, 0f,
						Color.argb(alpha, 255, 255, 255));
			}
			Rect bounds = new Rect();
			CharSequence text = view.getText();
			String value = text != null ? text.toString() : "";
			view.getPaint().getTextBounds(value, 0, value.length(), bounds);
			expansionOffsets[index] = ((scale - 1f) * bounds.width()) / 2f;
		}

		private void applySplitGroupCompensation(List<WordBinding> bindings, float[] expansionOffsets,
												 boolean rtl) {
			if (bindings.size() != expansionOffsets.length || bindings.isEmpty()) return;
			float center = bindings.size() % 2 == 0
					? (bindings.size() / 2) - 0.5f
					: bindings.size() / 2;
			int ceil = Math.ceil(center) == center ? ((int) center) + 1 : (int) Math.ceil(center);
			int floor = Math.floor(center) == center ? ((int) center) - 1 : (int) Math.floor(center);
			for (int i = Math.min(floor, bindings.size() - 1); i >= 0; i--) {
				float translation = expansionOffsets[i];
				int next = i + 1;
				if (next < bindings.size() && next <= center) {
					translation += expansionOffsets[next];
				}
				if (next < bindings.size() && next < center) {
					translation += Math.abs(bindings.get(next).view.getTranslationX());
				}
				bindings.get(i).view.setTranslationX((rtl ? translation : -translation) * 0.5f);
			}
			for (int i = Math.max(ceil, 0); i < bindings.size(); i++) {
				float translation = expansionOffsets[i];
				int previous = i - 1;
				if (previous >= 0 && previous >= center) {
					translation += expansionOffsets[previous];
				}
				if (previous >= 0 && previous > center) {
					translation += Math.abs(bindings.get(previous).view.getTranslationX());
				}
				bindings.get(i).view.setTranslationX((rtl ? -translation : translation) * 0.5f);
			}
		}

		private void resetSplitCharacter(CustomTextView view) {
			view.setScaleX(1f);
			view.setScaleY(1f);
			view.setTranslationX(0f);
			view.getPaint().clearShadowLayer();
		}

		private void applySweep(FullWidthAlphaGradientFlexboxLayout flexbox, List<WordBinding> bindings,
								ArrayMap<Integer, WordProps> wordMap, boolean wordTimed, boolean rtl,
								long positionMs, boolean background) {
			if (flexbox.getChildCount() == 0) return;

			// Guard: only render once the flexbox has been laid out with a valid width.
			// Do NOT gate on isLayoutRequested() because animating bgFlexbox height sets
			// isLayoutRequested() on every frame, which previously froze the bg vocal sweep!
			if (!flexbox.isLaidOut() || flexbox.getWidth() <= 0) {
				return;
			}
			// Always use exact flexbox.getWidth() to match FullWidthAlphaGradientFlexboxLayout.dispatchDraw(),
			// and rebuild masks automatically whenever the laid-out width or flex-line topology diverges
			// from the eager bindWords() measure (eliminates recycled-holder row-mask mismatches!).
			int width = flexbox.getWidth();
			if (flexbox.isMaskTopologyStale(width)) {
				rebuildMasks(flexbox);
			}

			if (wordTimed) {
				applyAppleWordTimedSweep(flexbox, wordMap, rtl, positionMs, background, width);
				return;
			}

			// Line-synced (non-syllable) lyrics have no per-word timing, there is nothing to sweep
			// WITHIN a line. Apple renders these as a whole-line solid highlight that FADES between
			// unsung and sung over ~350ms (ob.k.h0 color fade), not a hard snap. Drive the fade only
			// on an actual lit <-> dim transition; re-applying a hard solid every 16ms tick would both
			// snap (no fade) and stomp any in-flight fade animation.
			int litState = fraction(lineStartMs, lineEndMs, positionMs) > 0f ? 1 : 0;
			int prevState = background ? bgLineSolidState : leadLineSolidState;
			if (litState == prevState) return;          // no transition and leave the fade alone
			if (background) bgLineSolidState = litState; else leadLineSolidState = litState;
			int[] target = litState == 1
					? (background ? bgBrightStops : brightStops)
					: (background ? bgDimStops : dimStops);
			if (prevState == -1) {
				// First render of this line then set the state instantly, nothing to fade from.
				applySolidMasks(flexbox, target, rtl);
			} else {
				// lit <-> dim change while bound: fade the mask colors (Apple's 350ms sung <-> unsung).
				animateMasksToSolid(flexbox, target, rtl, 0L, LINE_SCALE_OUT_MS);
			}
		}

		/**
		 * Apple-equivalent word-timed sweep, frame-driven version of {@code ob.k.V()} +
		 * {@code ob.h} update listener.
		 *
		 * <p>For every row mask we re-derive the same {@code mask.i} ("stored edge") that Apple's
		 * per-word {@code ValueAnimator}s would have produced if they had been driven by playback
		 * time so far. Algorithm per row mask:
		 *
		 * <ol>
		 *   <li>Pick the "current" word: the latest WordProps with {@code startMs <= positionMs}.</li>
		 *   <li>Earlier rows (mask row before current word's row): hard sung
		 *       (Apple writes {@code mask.b(sung, null, rtl ? -1f : 2f)} in V() lines 740-756).</li>
		 *   <li>Later rows: hard dim (Apple leaves them at the prior bind state which is dim).</li>
		 *   <li>Current row: walk words chronologically and run Apple's recursion:
		 *       <pre>
		 *       stored = rtl ? 1 : 0
		 *       for each word W on this row:
		 *           n33         = (rtl ? span.right : span.left) / width
		 *           wordWidth   = (span.right - span.left) / width
		 *           n34         = rtl ? min(stored, n33) : max(stored, n33)
		 *           alreadySwept= rtl ? n33 - n34 : n34 - n33
		 *           remaining   = wordWidth - alreadySwept + c0(W) / width
		 *           if remaining {@literal <}= 0: continue (Apple skips animator)
		 *           if t {@literal >=} W.endMs:   stored = n34 +/- remaining   (animator finished)
		 *           elif t {@literal >=} W.startMs:
		 *               animFrac = (t - W.startMs) / W.duration
		 *               stored   = n34 +/- animFrac * remaining               (in-progress)
		 *               break
		 *       </pre>
		 *   </li>
		 *   <li>Render the row mask using Apple's {@code k0(stored, feather, rtl)} positions.</li>
		 * </ol>
		 *
		 * <p>The recursion is the same one Apple's animators evaluate sequentially, so when a word
		 * boundary is crossed the next word's animator inherits the prior overshoot (n34 = max
		 * across stored and wordStart). No completion snap, no first-frame gap.
		 */
		private void applyAppleWordTimedSweep(FullWidthAlphaGradientFlexboxLayout flexbox,
											  ArrayMap<Integer, WordProps> wordMap,
											  boolean rtl, long positionMs, boolean background,
											  int width) {
			applyBandWordTimedSweep(flexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP,
					wordMap, rtl, positionMs, background, width);
			// Apple Music 7.0.3: simultaneously sweep the BOTTOM mask band for per-word pronunciation!
			ArrayMap<Integer, WordProps> pronWordMap = background ? bgPronWordMap : leadPronWordMap;
			if (flexbox.hasBottomMasks() && !pronWordMap.isEmpty()) {
				boolean pronRtl = background ? bgPronRtl : leadPronRtl;
				applyBandWordTimedSweep(flexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.BOTTOM,
						pronWordMap, pronRtl, positionMs, background, width);
			}
			pinTranslationMask(flexbox, background);
			flexbox.invalidate();
		}

		private void applyBandWordTimedSweep(FullWidthAlphaGradientFlexboxLayout flexbox,
											 FullWidthAlphaGradientFlexboxLayout.MaskBand band,
											 ArrayMap<Integer, WordProps> wordMap,
											 boolean rtl, long positionMs, boolean background,
											 int width) {
			int[] sungArr = background ? bgBrightStops : brightStops;
			int[] dimArr = background ? bgDimStops : dimStops;
			int[] edgeColors = currentMaskColors(background, rtl);
			float feather = configuredFeatherPx() / width;

			WordProps currentWord = null;
			for (WordProps p : wordMap.values()) {
				if (p == null || p.bindings.isEmpty()) continue;
				if (positionMs >= p.startMs) currentWord = p;
			}

			FullWidthAlphaGradientFlexboxLayout.Mask[] all = flexbox.getMasks(band);
			if (all.length == 0 && flexbox.getChildCount() > 0) {
				rebuildMasks(flexbox);
				all = flexbox.getMasks(band);
			}
			if (all.length == 0) return;

			if (currentWord == null) {
				for (FullWidthAlphaGradientFlexboxLayout.Mask m : all) {
					if (m == null) continue;
					m.setGradient(dimArr, null, rtl ? 1f : 0f);
				}
				return;
			}

			Integer firstRowKey = currentWord.bindings.get(0).rowKey;
			Integer lastRowKey = currentWord.bindings.get(currentWord.bindings.size() - 1).rowKey;
			if (firstRowKey == null || lastRowKey == null) {
				attachRowKeys(wordMap, flexbox, band);
				firstRowKey = currentWord.bindings.get(0).rowKey;
				lastRowKey = currentWord.bindings.get(currentWord.bindings.size() - 1).rowKey;
			}
			int firstSlot = maskSlotInArray(all, firstRowKey);
			int lastSlot = maskSlotInArray(all, lastRowKey);
			if ((firstSlot < 0 || lastSlot < 0) && all.length > 0) {
				rebuildMasks(flexbox);
				all = flexbox.getMasks(band);
				firstRowKey = currentWord.bindings.get(0).rowKey;
				lastRowKey = currentWord.bindings.get(currentWord.bindings.size() - 1).rowKey;
				firstSlot = maskSlotInArray(all, firstRowKey);
				lastSlot = maskSlotInArray(all, lastRowKey);
			}
			int minActiveSlot = (firstSlot >= 0 && lastSlot >= 0)
					? Math.min(firstSlot, lastSlot) : Math.max(firstSlot, lastSlot);
			int maxActiveSlot = (firstSlot >= 0 && lastSlot >= 0)
					? Math.max(firstSlot, lastSlot) : Math.max(firstSlot, lastSlot);

			for (int i = 0; i < all.length; i++) {
				FullWidthAlphaGradientFlexboxLayout.Mask mask = all[i];
				if (mask == null) continue;
				if (isTranslationMask(flexbox, mask, background)) {
					mask.setGradient(dimArr, null, rtl ? 1f : 0f);
					continue;
				}
				if (isWrappedLinePronunciationMask(flexbox, mask, background)) {
					// Fallback line-level romanization lights smoothly with the active lead line
					mask.setGradient(positionMs >= lineStartMs ? sungArr : dimArr, null, rtl ? 0f : 1f);
					continue;
				}
				if (maxActiveSlot < 0 || i > maxActiveSlot) {
					mask.setGradient(dimArr, null, rtl ? 1f : 0f);
					continue;
				}
				if (i < minActiveSlot) {
					mask.setGradient(sungArr, null, rtl ? -1f : 2f);
					continue;
				}

				float stored = rtl ? 1f : 0f;
				for (WordProps w : wordMap.values()) {
					if (w == null || w.bindings.isEmpty()) continue;
					WordSpan span = wordSpan(mask, flexbox, w);
					if (!span.valid) continue;
					float spanWidth = span.right - span.left;
					if (spanWidth <= 0f) continue;
					float n33 = (rtl ? span.right : span.left) / width;
					float wordWidthFrac = spanWidth / width;
					float n34 = rtl ? Math.min(stored, n33) : Math.max(stored, n33);
					float alreadySwept = rtl ? (n33 - n34) : (n34 - n33);
					float c0Frac = appleSweepCompensation(mask, flexbox, wordMap, w, span) / width;
					float remaining = wordWidthFrac - alreadySwept + c0Frac;
					if (remaining > 0f) {
						if (positionMs >= w.endMs) {
							float candidate = rtl ? n34 - remaining : n34 + remaining;
							// Apple Music (A.e0:18564-18861): 500ms rush gradient at end of
							// CJK flex lines on TOP band only (p6=false on BOTTOM) and only for the
							// true last word of that flex row (A.r0).
							if (band == FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP
									&& containsUnicodeBlock(w.trimmedText, CJK_BLOCKS)
									&& bindingEndsMask(lastBindingForWord(w), mask, flexbox)) {
								float rushFrac = clamp((positionMs - w.endMs) / 500f, 0f, 1f);
								float tailTarget = rtl ? -feather : 1f + feather;
								candidate = candidate + (tailTarget - candidate) * rushFrac;
							}
							stored = rtl ? Math.min(stored, candidate) : Math.max(stored, candidate);
						} else if (positionMs >= w.startMs) {
							long durMs = Math.max(1L, w.endMs - w.startMs);
							float animFrac = (float) (positionMs - w.startMs) / (float) durMs;
							// If a single split word wraps across multiple flex rows, map animFrac
							// proportionally across its segments on each row instead of sweeping both
							// rows simultaneously from 0..1.
							if (minActiveSlot != maxActiveSlot && w == currentWord) {
								float rowStartFrac = rowSegmentStartFrac(w, mask, flexbox);
								float rowSpanFrac = rowSegmentSpanFrac(w, mask, flexbox);
								if (rowSpanFrac > 0f) {
									animFrac = clamp((animFrac - rowStartFrac) / rowSpanFrac, 0f, 1f);
								}
							}
							float candidate = rtl ? n34 - animFrac * remaining : n34 + animFrac * remaining;
							stored = rtl ? Math.min(stored, candidate) : Math.max(stored, candidate);
							// Do NOT break early if an earlier word overlaps currentWord (w != currentWord)
							if (w == currentWord) break;
						} else {
							break;
						}
					}
					if (w == currentWord) break;
				}

				float p1, p2;
				if (rtl) {
					p1 = clamp(stored, 0f, 1f);
					p2 = clamp(stored + feather, 0f, 1f);
				} else {
					p1 = clamp(stored - feather, 0f, 1f);
					p2 = clamp(stored, 0f, 1f);
				}
				if (p2 <= p1) p2 = Math.min(1f, p1 + 0.001f);
				mask.setGradient(edgeColors, new float[]{0f, p1, p2, 1f}, stored);
			}
		}

		private int maskSlotInArray(FullWidthAlphaGradientFlexboxLayout.Mask[] all, @Nullable Integer rowKey) {
			if (rowKey == null || all == null) return -1;
			for (int i = 0; i < all.length; i++) {
				if (all[i] != null && all[i].firstChildIndex == rowKey) return i;
			}
			return -1;
		}

		private float rowSegmentStartFrac(WordProps w, FullWidthAlphaGradientFlexboxLayout.Mask mask,
										  FullWidthAlphaGradientFlexboxLayout flexbox) {
			float total = 0f;
			float before = 0f;
			boolean sawMask = false;
			for (WordBinding b : w.bindings) {
				if (b.flexbox != flexbox) continue;
				float bw = actualWordWidth(b);
				int ci = flexbox.indexOfChild(b.flexChild);
				if (ci >= mask.firstChildIndex && ci <= mask.lastChildIndex) {
					sawMask = true;
				} else if (!sawMask) {
					before += bw;
				}
				total += bw;
			}
			return total > 0f ? before / total : 0f;
		}

		private float rowSegmentSpanFrac(WordProps w, FullWidthAlphaGradientFlexboxLayout.Mask mask,
										 FullWidthAlphaGradientFlexboxLayout flexbox) {
			float total = 0f;
			float inMask = 0f;
			for (WordBinding b : w.bindings) {
				if (b.flexbox != flexbox) continue;
				float bw = actualWordWidth(b);
				int ci = flexbox.indexOfChild(b.flexChild);
				if (ci >= mask.firstChildIndex && ci <= mask.lastChildIndex) {
					inMask += bw;
				}
				total += bw;
			}
			return total > 0f ? inMask / total : 1f;
		}

		private void dbgLogBranch(int slot, boolean background, String branch, float stored) {
			int key = background ? slot + 1000 : slot;
			String prev = dbgLastBranchPerSlot.get(key);
			int storedKey = Math.round(stored * 1000f);
			Integer prevStored = dbgLastStoredPerSlot.get(key);
			boolean change = prev == null || !branch.equals(prev)
					|| prevStored == null || Math.abs(prevStored - storedKey) > 5;
			if (!change) return;
			dbgLastBranchPerSlot.put(key, branch);
			dbgLastStoredPerSlot.put(key, storedKey);
			Log.d(SWEEP_TAG, "  " + (background ? "BG" : "LEAD") + " row[" + slot + "] " + branch);
		}

		private static String roundedString(float v) {
			return String.format("%.3f", v);
		}

		private RowBounds rowBounds(FullWidthAlphaGradientFlexboxLayout.Mask mask,
									FullWidthAlphaGradientFlexboxLayout flexbox,
									List<WordBinding> bindings,
									ArrayMap<Integer, WordProps> wordMap,
									boolean wordTimed,
									boolean rtl,
									long positionMs) {
			RowBounds row = new RowBounds();
			row.left = Float.MAX_VALUE;
			row.right = -1f;
			row.edge = rtl ? Float.MAX_VALUE : -1f;
			Set<WordProps> seen = new HashSet<>();

			// Apple bakes a row-end feather overshoot INTO the last word's animator:
			// `t3.z = wordWidth + c0` where c0 = 1.0 * feather for a row-end word.
			// Compute that target once, identify which WordProps own the row's last
			// child, and feed the extra distance into their per-word progress below.
			// This keeps the edge continuous across the word boundary (no completion
			// snap) and matches `ob.k.V()` lines 660-707 in spirit.
			int lastChildIndex = mask.lastChildIndex;
			Set<WordProps> rowEndProps = new HashSet<>();
			long rowEndLatestMs = Long.MIN_VALUE;
			for (WordBinding binding : bindings) {
				if (binding.flexbox != flexbox) continue;
				if (flexbox.indexOfChild(binding.flexChild) != lastChildIndex) continue;
				rowEndProps.add(binding.props);
				if (binding.props.endMs > rowEndLatestMs) {
					rowEndLatestMs = binding.props.endMs;
				}
			}
			float featherPx = configuredFeatherPx();

			for (WordBinding binding : bindings) {
				if (binding.flexbox != flexbox || !seen.add(binding.props)) continue;
				WordSpan span = wordSpan(mask, flexbox, binding.props);
				if (!span.valid) continue;
				float width = span.right - span.left;
				if (width <= 0f) continue;
				row.left = Math.min(row.left, span.left);
				row.right = Math.max(row.right, span.right);
				if (wordTimed) {
					// Pure layout-space progress per word. Earlier this added a feather-sized
					// "compensation" to EVERY word, which pushed mid-row edges 70px past the
					// word into the gap. Because the row edge is a max() across words, that
					// overshoot froze the sweep at each word seam until the next word caught up,
					// and snapped back when a word completed -> visible jitter. Mid-row words
					// stay continuous (right_N == left_{N+1}); only the row-LAST word gets
					// Apple's row-end feather overshoot baked into its progress, so the edge
					// glides off the row content as that word ends.
					boolean isRowEndWord = rowEndProps.contains(binding.props)
							&& binding.props.endMs == rowEndLatestMs;
					float effectiveWidth = isRowEndWord ? width + featherPx : width;
					// Contribute the moment the word starts (progress == 0), not only after
					// the next frame's progress > 0. Apple's ValueAnimator fires its first
					// update listener at animatedFraction = 0 when V() is called, setting
					// the new row's mask to a gradient at edge = wordStart immediately. The
					// earlier `progress > 0f` skip left the new row in `uniform dim` for one
					// frame at the row boundary, so the row+1 mask jumped straight to a
					// gradient at `word.left + small` on the next frame. Visible as a jump
					// when the sweep crosses to the next flex row inside the same flexbox.
					if (positionMs >= binding.props.startMs) {
						float progress = positionMs >= binding.props.endMs
								? 1f
								: fraction(binding.props.startMs, binding.props.endMs, positionMs);
						float sung = progress * effectiveWidth;
						float edge = rtl ? span.right - sung : span.left + sung;
						row.edge = rtl ? Math.min(row.edge, edge) : Math.max(row.edge, edge);
					}
				}
			}

			row.valid = row.left != Float.MAX_VALUE && row.right > row.left;
			return row;
		}

		private WordSpan wordSpan(FullWidthAlphaGradientFlexboxLayout.Mask mask,
								  FullWidthAlphaGradientFlexboxLayout flexbox,
								  WordProps props) {
			WordSpan span = new WordSpan();
			span.left = Float.MAX_VALUE;
			span.right = -1f;
			for (WordBinding binding : props.bindings) {
				if (binding.flexbox != flexbox) continue;
				int childIndex = flexbox.indexOfChild(binding.flexChild);
				if (childIndex < mask.firstChildIndex || childIndex > mask.lastChildIndex) continue;
				float width = actualWordWidth(binding);
				if (width <= 0f) continue;
				float left = wordLeft(binding);
				span.left = Math.min(span.left, left);
				span.right = Math.max(span.right, left + width);
				span.valid = true;
			}
			return span;
		}

		private float appleSweepCompensation(FullWidthAlphaGradientFlexboxLayout.Mask mask,
											 FullWidthAlphaGradientFlexboxLayout flexbox,
											 ArrayMap<Integer, WordProps> wordMap,
											 WordProps props,
											 WordSpan span) {
			// Exact Apple Music A.d0() (A.smali:1626-1954):
			// CJK returns 0f ONLY when the word is NOT narrower than its pronunciation vertical
			// group (e.g. a narrow kanji above wider romaji still gets normal overshoot!).
			WordBinding compensationBinding = lastBindingForWord(props);
			boolean isNarrowerThanGroup = isNarrowerThanVerticalGroup(compensationBinding, span);
			if (containsUnicodeBlock(props.trimmedText, CJK_BLOCKS) && !isNarrowerThanGroup) {
				return 0f;
			}
			float width = Math.max(flexbox.getWidth(), flexbox.getMeasuredWidth());
			if (width <= 0f) return 0f;
			float feather = configuredFeatherPx();
			boolean b2 = bindingEndsMask(compensationBinding, mask, flexbox);
			boolean b3 = compensationBinding != null
					&& compensationBinding.flexbox == flexbox
					&& compensationBinding.view.getParent() == flexbox;
			boolean b4 = props.charLength <= 2;
			boolean b5 = props.groupId >= 0 && !props.isGroupFinal;
			boolean b = props.trimmedText.length() <= 2;
			if (!b3 || !b5 || !b2) {
				if (b5) {
					return feather * (b ? 0.25f : 0.12f);
				}
				if (b2) {
					return feather;
				}
				if (!b4) {
					return feather * 0.25f;
				}
				return feather * 0.5f;
			}
			return feather;
		}

		/** Mirrors Apple Music A.e0:18258-18354: true if word is narrower than its vertical group. */
		private boolean isNarrowerThanVerticalGroup(@Nullable WordBinding binding,
													@Nullable WordSpan span) {
			if (binding == null || span == null || !span.valid) return false;
			float wordW = span.right - span.left;
			ViewParent p = binding.view.getParent();
			while (p instanceof View && p != binding.flexbox) {
				View v = (View) p;
				if (v.getId() == R.id.lyrics_pronunciation_vertical_container) {
					int groupW = Math.max(v.getWidth(), v.getMeasuredWidth());
					return groupW > 0 && wordW < groupW - 1f;
				}
				p = v.getParent();
			}
			return false;
		}

		/**
		 * Mirrors Apple Music A.r0() (A.smali:2671-2885): checks BOTH that flexChild is
		 * the last child on this flex row AND that the word view itself is the trailing child
		 * inside any horizontal non-breaking span (while checking all children of vertical
		 * pronunciation groups so both top kanji and bottom romaji match).
		 */
		private boolean bindingEndsMask(@Nullable WordBinding binding,
										FullWidthAlphaGradientFlexboxLayout.Mask mask,
										FullWidthAlphaGradientFlexboxLayout flexbox) {
			if (binding == null || binding.flexbox != flexbox) return false;
			if (flexbox.indexOfChild(binding.flexChild) != mask.lastChildIndex) return false;
			if (binding.flexChild == binding.view) return true;
			if (binding.flexChild instanceof ViewGroup) {
				return isTrailingInGroup((ViewGroup) binding.flexChild, binding.view);
			}
			return true;
		}

		private boolean isTrailingInGroup(@NonNull ViewGroup group, @NonNull View target) {
			int count = group.getChildCount();
			if (count == 0) return false;
			boolean isVertical = (group instanceof LinearLayout)
					&& ((LinearLayout) group).getOrientation() == LinearLayout.VERTICAL;
			if (isVertical) {
				for (int i = 0; i < count; i++) {
					View child = group.getChildAt(i);
					if (child == target) return true;
					if (child instanceof ViewGroup && isTrailingInGroup((ViewGroup) child, target)) {
						return true;
					}
				}
				return false;
			}
			View last = group.getChildAt(count - 1);
			if (last == target) return true;
			return (last instanceof ViewGroup) && isTrailingInGroup((ViewGroup) last, target);
		}

		private boolean isFirstInGroup(ArrayMap<Integer, WordProps> wordMap, WordProps props) {
			if (props.groupId < 0) return true;
			for (WordProps candidate : wordMap.values()) {
				if (candidate.groupId == props.groupId) {
					return candidate == props;
				}
			}
			return true;
		}

		private void advanceCompletedRows(FullWidthAlphaGradientFlexboxLayout flexbox,
										  ArrayMap<Integer, WordProps> wordMap,
										  boolean background,
										  boolean rtl,
										  long positionMs) {
			int[] full = background ? bgBrightStops : brightStops;
			int[] dim = background ? bgDimStops : dimStops;
			for (FullWidthAlphaGradientFlexboxLayout.Mask mask : flexbox.getAllMasks()) {
				boolean anyFuture = false;
				boolean anyPast = false;
				for (WordProps props : wordMap.values()) {
					for (WordBinding binding : props.bindings) {
						if (binding.flexbox != flexbox) continue;
						int childIndex = flexbox.indexOfChild(binding.flexChild);
						if (childIndex < mask.firstChildIndex || childIndex > mask.lastChildIndex) continue;
						if (positionMs < props.startMs) anyFuture = true;
						if (positionMs >= props.endMs) anyPast = true;
					}
				}
				if (!anyPast && anyFuture) {
					mask.setGradient(dim, null, rtl ? 1f : 0f);
				} else if (anyPast && !anyFuture) {
					mask.setGradient(full, null, rtl ? 0f : 1f);
				}
			}
		}

		private void applyInitialMasks() {
			if (staticMode) {
				applyBrightMasks();
			} else if (active && lastPositionMs != Long.MIN_VALUE) {
				updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
			} else if (active || wasActiveOnBind) {
				restoreMasksFromHighlightedState();
			} else {
				applyDimMasks();
			}
		}

		private void applyBrightMasks() {
			applySolidMasks(leadFlexbox, brightStops, mainRtl);
			if (bgFlexbox.getVisibility() == View.VISIBLE) {
				applySolidMasks(bgFlexbox, bgBrightStops, bgRtl);
			}
		}

		private void applyDimMasks() {
			applySolidMasks(leadFlexbox, dimStops, mainRtl);
			if (bgFlexbox.getVisibility() == View.VISIBLE) {
				applySolidMasks(bgFlexbox, bgDimStops, bgRtl);
			}
		}

		private void applySolidMasks(FullWidthAlphaGradientFlexboxLayout flexbox, int[] colors,
									 boolean rtl) {
			boolean background = (flexbox == bgFlexbox);
			int[] dim = background ? bgDimStops : dimStops;
			rebuildMasksIfNeeded(flexbox);
			for (FullWidthAlphaGradientFlexboxLayout.Mask mask : flexbox.getAllMasks()) {
				if (isTranslationMask(flexbox, mask, background)) {
					mask.setGradient(dim, null, rtl ? 1f : 0f);
				} else {
					mask.setGradient(colors, null, rtl ? 1f : 0f);
				}
			}
			flexbox.invalidate();
		}

		private void rebuildMasksIfNeeded(FullWidthAlphaGradientFlexboxLayout flexbox) {
			if (flexbox.maskCount() == 0 && flexbox.getChildCount() > 0) rebuildMasks(flexbox);
		}

		private void rebuildMasks(FullWidthAlphaGradientFlexboxLayout flexbox) {
			boolean background = (flexbox == bgFlexbox);
			if (background && !hasBackground) {
				flexbox.v(false);
				return;
			}
			// Crucial for bg_line_flexbox: ALWAYS re-measure with UNSPECIFIED height before building
			// masks when background is collapsed or mid-expand so getFlexLines() has full real crossSize
			// (never clamped to 0 or partial height, which previously left bg text unmasked solid white!).
			if (background && flexbox.getChildCount() > 0) {
				ViewGroup.LayoutParams lp = flexbox.getLayoutParams();
				boolean needsFullMeasure = (lp == null || lp.height != ViewGroup.LayoutParams.WRAP_CONTENT)
						|| flexbox.getHeight() < backgroundMeasuredHeight
						|| flexbox.getFlexLines().isEmpty();
				if (needsFullMeasure) {
					int w = flexbox.getWidth() > 0 ? flexbox.getWidth() : effectiveFlexWidth(flexbox);
					flexbox.measure(
							View.MeasureSpec.makeMeasureSpec(Math.max(1, w), View.MeasureSpec.EXACTLY),
							View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
					if (flexbox.getMeasuredHeight() > 0) {
						backgroundMeasuredHeight = flexbox.getMeasuredHeight();
						if (adapterPosition != RecyclerView.NO_POSITION) {
							bgVocalHeights.put(adapterPosition, backgroundMeasuredHeight);
						}
					}
				}
			}
			int splitHeight = background ? bgPronSplitHeight : leadPronSplitHeight;
			boolean hasTr = background ? hasBgTranslation : hasLeadTranslation;
			boolean hasWrappedPron = !background && hasLeadLinePronunciation;
			int childCount = flexbox.getChildCount();
			FullWidthAlphaGradientFlexboxLayout.SplitPredicate predicate = flexLine -> {
				int lastIdx = (flexLine.getFirstIndex() + flexLine.getItemCount()) - 1;
				if (hasTr && lastIdx >= childCount - 1) return false;
				if (hasWrappedPron && lastIdx >= childCount - (hasTr ? 2 : 1)) return false;
				return true;
			};
			flexbox.w(splitHeight > 0 ? splitHeight : null, predicate);
			// Immediately seed freshly built masks with dim stops and reset solid state so a rebuilt
			// mask can NEVER sit in an uninitialized opaque state (which renders solid white!).
			int[] initDim = background ? bgDimStops : dimStops;
			boolean rtl = background ? bgRtl : mainRtl;
			if (initDim != null) {
				for (FullWidthAlphaGradientFlexboxLayout.Mask m : flexbox.getAllMasks()) {
					if (m != null) m.setGradient(initDim, null, rtl ? 1f : 0f);
				}
			}
			if (background) {
				bgLineSolidState = -1;
				attachRowKeys(bgWordMap, bgFlexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP);
				attachRowKeys(bgPronWordMap, bgFlexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.BOTTOM);
			} else {
				leadLineSolidState = -1;
				attachRowKeys(leadWordMap, leadFlexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP);
				attachRowKeys(leadPronWordMap, leadFlexbox, FullWidthAlphaGradientFlexboxLayout.MaskBand.BOTTOM);
			}
			pinTranslationMask(flexbox, background);
		}

		private boolean isTranslationMask(FullWidthAlphaGradientFlexboxLayout flexbox,
										  FullWidthAlphaGradientFlexboxLayout.Mask mask,
										  boolean background) {
			boolean hasTr = background ? hasBgTranslation : hasLeadTranslation;
			if (!hasTr || mask == null || mask.band != FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP) {
				return false;
			}
			int lastChild = flexbox.getChildCount() - 1;
			return lastChild >= 0 && mask.lastChildIndex >= lastChild;
		}

		private boolean isWrappedLinePronunciationMask(FullWidthAlphaGradientFlexboxLayout flexbox,
													   FullWidthAlphaGradientFlexboxLayout.Mask mask,
													   boolean background) {
			if (background || !hasLeadLinePronunciation || mask == null
					|| mask.band != FullWidthAlphaGradientFlexboxLayout.MaskBand.TOP) {
				return false;
			}
			int pronIdx = flexbox.getChildCount() - (hasLeadTranslation ? 2 : 1);
			return pronIdx >= 0 && mask.firstChildIndex <= pronIdx && mask.lastChildIndex >= pronIdx;
		}

		/** Apple Music (A.l:25938-26167, player/f): translation mask stays pinned at 18% white. */
		private void pinTranslationMask(FullWidthAlphaGradientFlexboxLayout flexbox, boolean background) {
			boolean hasTr = background ? hasBgTranslation : hasLeadTranslation;
			if (!hasTr) return;
			FullWidthAlphaGradientFlexboxLayout.Mask last = flexbox.getLastTopMask();
			if (last != null) {
				int[] dim = background ? bgDimStops : dimStops;
				if (dim != null) {
					boolean rtl = background ? bgRtl : mainRtl;
					last.setGradient(dim, null, rtl ? 1f : 0f);
				}
			}
		}

		private void postRefreshMasksAfterRealLayout(int expectedLineId) {
			leadFlexbox.post(() -> {
				if (boundLine == null || lineId != expectedLineId) return;
				if (!active && (deactivateFinishSweepAnimator != null || !maskColorAnimators.isEmpty())) {
					return;
				}
				// Same-bounds RecyclerView layouts don't trigger OnLayoutChange, but FlexboxLayout
				// may still compute different flex lines after ConstraintLayout's real pass than
				// it did during bindWords()' eager measure(). Refresh row masks and binding rowKeys
				// one frame later so sweep math reads the same row topology that is actually drawn.
				rebuildMasks(leadFlexbox);
				rebuildMasks(bgFlexbox);
				if (active && lastPositionMs != Long.MIN_VALUE) {
					updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
				} else {
					applyInitialMasks();
				}
			});
		}

		private void showBackgroundNow() {
			if (!hasBackground) {
				hideBackgroundNow();
				return;
			}
			cancelBackgroundAnimations();
			ViewGroup.LayoutParams lp = bgFlexbox.getLayoutParams();
			if (lp != null) {
				lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
				bgFlexbox.setLayoutParams(lp);
			}
			bgFlexbox.setVisibility(View.VISIBLE);
			bgFlexbox.setAlpha(1f);
			bgFlexbox.setScaleX(1f);
			bgFlexbox.setScaleY(1f);
		}

			private void hideBackgroundNow() {
				cancelBackgroundAnimations();
				// Apple Music (A.smali:24293, 25885-25946): keep bgFlexbox VISIBLE with
				// height=0 when the line has background vocals so ConstraintLayout still lays out
				// its width and child word coordinates BEFORE expand! Only GONE when !hasBackground.
				bgFlexbox.setVisibility(hasBackground ? View.VISIBLE : View.GONE);
				bgFlexbox.setAlpha(0f);
				bgFlexbox.setScaleX(BG_INACTIVE_SCALE);
				bgFlexbox.setScaleY(BG_INACTIVE_SCALE);
				setBackgroundHeight(0);
			}

			private void showBackgroundAnimated() {
				if (!hasBackground) {
					hideBackgroundNow();
					return;
				}
				cancelBackgroundAnimations();
				applyFlexPivot(bgFlexbox, bgRtl);
				bgFlexbox.setVisibility(View.VISIBLE);
				if (backgroundMeasuredHeight <= 0) {
					int widthSpec = View.MeasureSpec.makeMeasureSpec(
							Math.max(1, effectiveFlexWidth(bgFlexbox)),
							View.MeasureSpec.EXACTLY);
					bgFlexbox.measure(widthSpec,
							View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
					backgroundMeasuredHeight = bgFlexbox.getMeasuredHeight();
					if (adapterPosition != RecyclerView.NO_POSITION) {
						bgVocalHeights.put(adapterPosition, backgroundMeasuredHeight);
					}
				}
				rebuildMasksIfNeeded(bgFlexbox);
				long firstBgStart = Long.MAX_VALUE;
				for (WordProps wp : bgWordMap.values()) {
					if (wp != null && wp.startMs >= 0 && wp.startMs < firstBgStart) {
						firstBgStart = wp.startMs;
					}
				}
				long refPos = lastPositionMs != Long.MIN_VALUE ? lastPositionMs : lineStartMs;
				long timeUntilBgStart = (firstBgStart != Long.MAX_VALUE && refPos >= 0)
						? (firstBgStart - refPos) : Long.MAX_VALUE;
				boolean immediateBg = timeUntilBgStart <= 400L;
				long expandDur = immediateBg ? 280L : bgRevealDurationMs;
				long alphaDur = immediateBg ? 220L : BG_ALPHA_SCALE_MS;
				long maxStagger = Math.round(expandDur * 0.85f);
				// Never delay bgFlexbox alpha past the start of its first background word (minus fade-in),
				// otherwise the BG vocal sweeps while still invisible at alpha=0 and appears already solid!
				long appearDelay = immediateBg ? 0L : (timeUntilBgStart != Long.MAX_VALUE
						? clamp(timeUntilBgStart - alphaDur, 0L, maxStagger)
						: maxStagger);

				int start = Math.max(0, bgFlexbox.getHeight());
				int end = Math.max(1, backgroundMeasuredHeight);
				if (start < end) {
					backgroundHeightAnimator = ValueAnimator.ofInt(start, end);
					backgroundHeightAnimator.setDuration(expandDur);
					backgroundHeightAnimator.setInterpolator(styleConfig.lineInterpolator);
					backgroundHeightAnimator.addUpdateListener(
							a -> setBackgroundHeight((int) a.getAnimatedValue()));
					backgroundHeightAnimator.addListener(new AnimatorListenerAdapter() {
						@Override
						public void onAnimationEnd(Animator animation) {
							backgroundHeightAnimator = null;
							if (active) {
								setBackgroundHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
								bgFlexbox.post(() -> {
									int laidOutH = bgFlexbox.getHeight();
									if (active && laidOutH > 0) {
										backgroundMeasuredHeight = laidOutH;
										if (adapterPosition != RecyclerView.NO_POSITION) {
											bgVocalHeights.put(adapterPosition, laidOutH);
										}
									}
								});
								if (bgFlexbox.getWidth() > 0 && bgFlexbox.isMaskTopologyStale(bgFlexbox.getWidth())) {
									rebuildMasks(bgFlexbox);
								}
								if (lastPositionMs != Long.MIN_VALUE) {
									updatePlayback(lastPositionMs, leadHighlightedIds, bgHighlightedIds);
								}
							}
						}

						@Override
						public void onAnimationCancel(Animator animation) {
							backgroundHeightAnimator = null;
						}
					});
					backgroundHeightAnimator.start();
				}
				bgFlexbox.setAlpha(0f);
				ObjectAnimator appear = ObjectAnimator.ofPropertyValuesHolder(
						bgFlexbox,
						PropertyValuesHolder.ofFloat(View.SCALE_X, BG_INACTIVE_SCALE, 1f),
						PropertyValuesHolder.ofFloat(View.SCALE_Y, BG_INACTIVE_SCALE, 1f),
						PropertyValuesHolder.ofFloat(View.ALPHA, 0f, 1f));
				appear.setStartDelay(appearDelay);
				appear.setDuration(alphaDur);
				appear.setInterpolator(styleConfig.lineInterpolator);
				backgroundAnimator = new AnimatorSet();
				backgroundAnimator.play(appear);
				backgroundAnimator.start();
			}

			private void hideBackgroundAnimated() {
				if (!hasBackground || bgFlexbox.getVisibility() != View.VISIBLE) {
					hideBackgroundNow();
					return;
				}
				cancelBackgroundAnimations();
				applyFlexPivot(bgFlexbox, bgRtl);
				List<Animator> animators = new ArrayList<>();
				int startHeight = bgFlexbox.getHeight();
				if (startHeight <= 0) startHeight = backgroundMeasuredHeight;
				if (startHeight > 0) {
					setBackgroundHeight(startHeight);
					ValueAnimator height = ValueAnimator.ofInt(startHeight, 0);
					height.setStartDelay(50L);
					height.setDuration(bgRevealDurationMs);
					height.setInterpolator(styleConfig.lineInterpolator);
					height.addUpdateListener(a -> setBackgroundHeight((int) a.getAnimatedValue()));
					animators.add(height);
				}
				ObjectAnimator shrink = ObjectAnimator.ofPropertyValuesHolder(
						bgFlexbox,
						PropertyValuesHolder.ofFloat(View.SCALE_X,
								bgFlexbox.getScaleX(), BG_INACTIVE_SCALE),
						PropertyValuesHolder.ofFloat(View.SCALE_Y,
								bgFlexbox.getScaleY(), BG_INACTIVE_SCALE));
				shrink.setDuration(BG_ALPHA_SCALE_MS);
				shrink.setInterpolator(styleConfig.lineInterpolator);
				ObjectAnimator fade = ObjectAnimator.ofFloat(
						bgFlexbox, View.ALPHA, bgFlexbox.getAlpha(), 0f);
				fade.setDuration(250L);
				fade.setInterpolator(APPLE_RETURN);
				animators.add(shrink);
				animators.add(fade);
				backgroundAnimator = new AnimatorSet();
				backgroundAnimator.playTogether(animators);
				backgroundAnimator.addListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationEnd(Animator animation) {
						if (!active) hideBackgroundNow();
					}
				});
				backgroundAnimator.start();
			}

			private void animateLeadScale(float target, long delay, long duration) {
				if (lineAnimator != null) lineAnimator.cancel();
				applyFlexPivot(leadFlexbox, mainRtl);
				ObjectAnimator scale = ObjectAnimator.ofPropertyValuesHolder(
						leadFlexbox,
						PropertyValuesHolder.ofFloat(View.SCALE_X, leadFlexbox.getScaleX(), target),
						PropertyValuesHolder.ofFloat(View.SCALE_Y, leadFlexbox.getScaleY(), target));
				scale.setStartDelay(delay);
				scale.setDuration(duration);
				scale.setInterpolator(styleConfig.lineInterpolator);
				lineAnimator = new AnimatorSet();
				lineAnimator.play(scale);
				lineAnimator.start();
			}

			private void setBackgroundHeight(int height) {
				ViewGroup.LayoutParams lp = bgFlexbox.getLayoutParams();
				if (lp == null || lp.height == height) return;
				lp.height = height;
				bgFlexbox.setLayoutParams(lp);
			}

			private void updateBlur(float nextTargetPx, boolean animated) {
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
				float clamped = Math.max(0f, nextTargetPx);
				if (Math.abs(clamped - targetBlurPx) < 0.25f && (blurAnimator == null || !blurAnimator.isRunning())) {
					if (Math.abs(clamped - currentBlurPx) < 0.25f) return;
				}
				targetBlurPx = clamped;
				if (blurAnimator != null) {
					blurAnimator.cancel();
					blurAnimator = null;
				}
				if (!animated || Math.abs(clamped - currentBlurPx) < 0.35f) {
					applyBlurPx(clamped);
					return;
				}
				ValueAnimator anim = ValueAnimator.ofFloat(currentBlurPx, clamped);
				anim.setDuration(clamped < currentBlurPx ? 240L : 360L);
				anim.setInterpolator(EASE);
				anim.addUpdateListener(a -> applyBlurPx((float) a.getAnimatedValue()));
				anim.addListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationEnd(Animator animation) {
						if (blurAnimator == animation) blurAnimator = null;
					}

					@Override
					public void onAnimationCancel(Animator animation) {
						if (blurAnimator == animation) blurAnimator = null;
					}
				});
				blurAnimator = anim;
				anim.start();
			}

			private void applyBlurPx(float radiusPx) {
				currentBlurPx = Math.max(0f, radiusPx);
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
				if (currentBlurPx < 0.35f) {
					itemView.setRenderEffect(null);
				} else {
					itemView.setRenderEffect(RenderEffect.createBlurEffect(
							currentBlurPx, currentBlurPx, Shader.TileMode.DECAL));
				}
			}

			private void clearBlurNow() {
				if (blurAnimator != null) {
					blurAnimator.cancel();
					blurAnimator = null;
				}
				targetBlurPx = 0f;
				currentBlurPx = 0f;
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
					itemView.setRenderEffect(null);
				}
			}

			private void cancelTransientAnimations() {
				if (lineAnimator != null) lineAnimator.cancel();
				lineAnimator = null;
				cancelDeactivateFinishSweep();
				cancelBackgroundAnimations();
				cancelMaskColorAnimations();
				cancelMaskSweepAnimations(leadWordMap.values());
				cancelMaskSweepAnimations(bgWordMap.values());
				leadFlexbox.animate().cancel();
				bgFlexbox.animate().cancel();
			}

			private void cancelBackgroundAnimations() {
				if (backgroundAnimator != null) backgroundAnimator.cancel();
				backgroundAnimator = null;
				if (backgroundHeightAnimator != null) backgroundHeightAnimator.cancel();
				backgroundHeightAnimator = null;
			}

			private void resetWordTransforms(Collection<WordProps> props, boolean animated) {
				for (WordProps prop : props) settleWord(prop, animated);
			}

			private void settleWord(WordProps props, boolean animated) {
				props.cancelPopAnimator();
				for (WordBinding binding : props.bindings) {
					binding.view.animate().cancel();
					if (binding.liftAnimation != null) {
						binding.liftAnimation.cancel();
						binding.liftAnimation = null;
					}
					if (animated) {
						binding.view.animate()
								.translationX(0f)
								.translationY(0f)
								.scaleX(1f)
								.scaleY(1f)
								.setDuration(260L)
								.setInterpolator(MASK_SETTLE)
								.withEndAction(() -> {
									binding.view.getPaint().clearShadowLayer();
									if (Build.VERSION.SDK_INT >= 28) {
										binding.view.resetPivot();
									}
								})
								.start();
					} else {
						binding.view.setTranslationX(0f);
						binding.view.setTranslationY(0f);
						binding.view.setScaleX(1f);
						binding.view.setScaleY(1f);
						binding.view.getPaint().clearShadowLayer();
						if (Build.VERSION.SDK_INT >= 28) {
							binding.view.resetPivot();
						}
					}
				}
				props.lifted = false;
			}

			private void animateMasksToSolid(FullWidthAlphaGradientFlexboxLayout flexbox,
											 int[] targetColors, boolean rtl,
											 long startDelay, long duration) {
				boolean background = (flexbox == bgFlexbox);
				rebuildMasksIfNeeded(flexbox);
				for (FullWidthAlphaGradientFlexboxLayout.Mask mask : flexbox.getAllMasks()) {
					if (isTranslationMask(flexbox, mask, background)) {
						mask.setGradient(background ? bgDimStops : dimStops, null, rtl ? 1f : 0f);
						continue;
					}
					int[] startColors = mask.colors();
					if (startColors == null || startColors.length < 2) {
						mask.setGradient(targetColors, null, rtl ? 1f : 0f);
						continue;
					}
					int[] start = Arrays.copyOf(startColors, startColors.length);
					float[] positions = mask.positions() != null
							? Arrays.copyOf(mask.positions(), mask.positions().length) : null;
					boolean changed = false;
					for (int i = 0; i < start.length; i++) {
						int target = targetColors[Math.min(i, targetColors.length - 1)];
						if (start[i] != target) {
							changed = true;
							break;
						}
					}
					if (!changed) {
						mask.setGradient(targetColors, null, rtl ? 1f : 0f);
						continue;
					}
					ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
					animator.setStartDelay(startDelay);
					animator.setDuration(duration);
					animator.setInterpolator(APPLE_RETURN);
					animator.addUpdateListener(animation -> {
						float progress = animation.getAnimatedFraction();
						int[] colors = new int[start.length];
						for (int i = 0; i < start.length; i++) {
							int target = targetColors[Math.min(i, targetColors.length - 1)];
							colors[i] = blend(start[i], target, progress);
						}
						mask.setGradient(colors, positions, mask.sweepFraction());
						flexbox.invalidate();
					});
					animator.addListener(new AnimatorListenerAdapter() {
						@Override
						public void onAnimationEnd(Animator animation) {
							mask.setGradient(targetColors, null, rtl ? 1f : 0f);
							flexbox.invalidate();
							maskColorAnimators.remove(animator);
						}

						@Override
						public void onAnimationCancel(Animator animation) {
							maskColorAnimators.remove(animator);
						}
					});
					maskColorAnimators.add(animator);
					animator.start();
				}
			}

			private void cancelMaskColorAnimations() {
				if (maskColorAnimators.isEmpty()) return;
				List<ValueAnimator> running = new ArrayList<>(maskColorAnimators);
				maskColorAnimators.clear();
				for (ValueAnimator animator : running) {
					animator.cancel();
				}
			}

                private float resourceFloat(int resId, float fallback) {
                  TypedValue outValue = new TypedValue();
                  try {
                    itemView.getResources().getValue(resId, outValue, true);
                    if (outValue.type == TypedValue.TYPE_FLOAT) {
                      return outValue.getFloat();
                    }
                    if (outValue.type == TypedValue.TYPE_DIMENSION) {
                      return itemView.getResources().getDimension(resId);
                    }
                  } catch (Exception ignored) {
                  }
                  return fallback;
                }

                private void applyFlexConstraints(
                    FullWidthAlphaGradientFlexboxLayout flexbox,
                    float widthPercent, int justify, boolean rtl) {
                  ViewGroup.LayoutParams rawParams = flexbox.getLayoutParams();
                  if (!(rawParams instanceof ConstraintLayout.LayoutParams))
                    return;
                  ConstraintLayout.LayoutParams params =
                      (ConstraintLayout.LayoutParams)rawParams;
                  params.matchConstraintPercentWidth =
                      clamp(widthPercent, 0.01f, 1f);
                  float startBias = rtl ? 1f : 0f;
                  float endBias = rtl ? 0f : 1f;
                  params.horizontalBias = justify == JustifyContent.FLEX_START
                                              ? startBias
                                              : endBias;
                  flexbox.setLayoutParams(params);
                }

                private View.OnLayoutChangeListener pendingLeadPivotListener;
                private View.OnLayoutChangeListener pendingBgPivotListener;

                private void applyFlexPivot(FullWidthAlphaGradientFlexboxLayout flexbox,
                                            boolean rtl) {
                  boolean isBg = (flexbox == bgFlexbox);
                  View.OnLayoutChangeListener oldListener = isBg ? pendingBgPivotListener : pendingLeadPivotListener;
                  if (oldListener != null) {
                    flexbox.removeOnLayoutChangeListener(oldListener);
                    if (isBg) pendingBgPivotListener = null;
                    else pendingLeadPivotListener = null;
                  }
                  int width = flexbox.getWidth() > 0
                                  ? flexbox.getWidth()
                                  : flexbox.getMeasuredWidth();
                  int height = (isBg && backgroundMeasuredHeight > 0)
                                   ? backgroundMeasuredHeight
                                   : (flexbox.getHeight() > 0
                                          ? flexbox.getHeight()
                                          : flexbox.getMeasuredHeight());
                  if (width <= 0 || height <= 0) {
                    View.OnLayoutChangeListener listener =
                        new View.OnLayoutChangeListener() {
                          @Override
                          public void onLayoutChange(
                              View view, int left, int top, int right,
                              int bottom, int oldLeft, int oldTop, int oldRight,
                              int oldBottom) {
                            view.removeOnLayoutChangeListener(this);
                            if (isBg && pendingBgPivotListener == this) {
                              pendingBgPivotListener = null;
                            } else if (!isBg && pendingLeadPivotListener == this) {
                              pendingLeadPivotListener = null;
                            }
                            applyFlexPivot(flexbox, rtl);
                          }
                        };
                    if (isBg) pendingBgPivotListener = listener;
                    else pendingLeadPivotListener = listener;
                    flexbox.addOnLayoutChangeListener(listener);
                    return;
                  }
                  flexbox.setPivotY(height);
                  int justify = flexbox.getJustifyContent();
                  if (justify == JustifyContent.FLEX_START) {
                    flexbox.setPivotX(rtl ? width : 0f);
                  } else if (justify == JustifyContent.FLEX_END) {
                    flexbox.setPivotX(rtl ? 0f : width);
                  } else {
                    flexbox.setPivotX(rtl ? width : 0f);
                  }
                }

			private int effectiveFlexWidth(
					FullWidthAlphaGradientFlexboxLayout flexbox) {
				if (baseEffectiveWidth > 0) {
					float widthPercent = 1f;
					ViewGroup.LayoutParams rawParams = flexbox.getLayoutParams();
					if (rawParams instanceof ConstraintLayout.LayoutParams) {
						float candidate = ((ConstraintLayout.LayoutParams) rawParams)
								.matchConstraintPercentWidth;
						if (candidate > 0f && candidate <= 1f) widthPercent = candidate;
					}
					return Math.max(1, Math.round(baseEffectiveWidth * widthPercent));
				}
				int width = root.getWidth();
                  if (width <= 0 && root.getParent() instanceof View) {
                    width = ((View)root.getParent()).getWidth();
                  }
                  if (width <= 0) {
                    width =
                        itemView.getResources().getDisplayMetrics().widthPixels;
                  }
                  int available =
                      width - root.getPaddingStart() - root.getPaddingEnd();
                  ViewGroup.LayoutParams rootLp = root.getLayoutParams();
                  if (rootLp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams rm = (ViewGroup.MarginLayoutParams) rootLp;
                    available -= (rm.getMarginStart() + rm.getMarginEnd());
                  }
                  float widthPercent = 1f;
                  ViewGroup.LayoutParams rawParams = flexbox.getLayoutParams();
                  if (rawParams instanceof ConstraintLayout.LayoutParams) {
                    float candidate = ((ConstraintLayout.LayoutParams)rawParams)
                                          .matchConstraintPercentWidth;
                    if (candidate > 0f && candidate <= 1f)
                      widthPercent = candidate;
                  }
                  return Math.max(1, Math.round(available * widthPercent));
                }

                private float wordLeft(WordBinding binding) {
                  // Layout-space left edge (pre-transform). Summing getLeft() up to the flexbox is
                  // scale/pivot independent, so it stays consistent with the layout-space width the
                  // sweep math uses. getLocationOnScreen() returns post-scale coords and made the
                  // sweep edge jitter while the active line scaled in.
                  return relativeLeft(binding.view, binding.flexbox);
                }

                private float relativeLeft(View child, ViewGroup ancestor) {
			float left = 0f;
			View view = child;
			while (view != null && view != ancestor) {
				left += view.getLeft();
				ViewParent parent = view.getParent();
				view = parent instanceof View ? (View) parent : null;
			}
			return left;
		}

		private float actualWordWidth(WordBinding binding) {
			int w = binding.view.getWidth();
			if (w > 0) return w;
			int mw = binding.view.getMeasuredWidth();
			if (mw > 0) return mw;
			CharSequence t = binding.view.getText();
			return t != null ? binding.view.getPaint().measureText(t.toString()) : 0f;
		}

		private FlexboxLayout.LayoutParams flexItemLayoutParams() {
			return new FlexboxLayout.LayoutParams(
					FlexboxLayout.LayoutParams.WRAP_CONTENT,
					FlexboxLayout.LayoutParams.WRAP_CONTENT);
		}

		private FlexboxLayout.LayoutParams flexMatchHeightWrapWidth() {
			return new FlexboxLayout.LayoutParams(
					FlexboxLayout.LayoutParams.WRAP_CONTENT,
					FlexboxLayout.LayoutParams.MATCH_PARENT);
		}

		private LinearLayout.LayoutParams linearWrapContent() {
			return new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.WRAP_CONTENT,
					ViewGroup.LayoutParams.WRAP_CONTENT);
		}

		private LinearLayout.LayoutParams linearMatchHeightWrapWidth() {
			return new LinearLayout.LayoutParams(
					ViewGroup.LayoutParams.WRAP_CONTENT,
					ViewGroup.LayoutParams.MATCH_PARENT);
		}
	}

	final class DotsHolder extends RecyclerView.ViewHolder {
		private final ConstraintLayout root;
		private final ImageView[] dots;
		private int brightColor = Color.WHITE;
		private int adapterPosition = RecyclerView.NO_POSITION;
		private long startMs;
		private long endMs;
		private boolean active;
		private boolean reverse;
		private boolean pivotUpdatePending;
		private boolean entryAnimating;
		private boolean hidingDots;

		DotsHolder(@NonNull View itemView) {
			super(itemView);
			root = (ConstraintLayout) itemView;
			dots = new ImageView[]{
					itemView.findViewById(R.id.dot1),
					itemView.findViewById(R.id.dot2),
					itemView.findViewById(R.id.dot3)
			};
		}

		void bind(SyncedLyricLine line, int adapterPosition, int brightColor, boolean active,
				  long playbackPositionMs) {
			boolean sameLine = isBoundTo(adapterPosition);
			this.brightColor = brightColor;
			this.adapterPosition = adapterPosition;
			this.startMs = line.startMs;
			this.endMs = line.endMs;
			this.reverse = isReverseDots(line, adapterPosition);
			applyChainBias();
			applyRootPivot();
			if (active) {
				this.active = true;
				this.hidingDots = false;
				attachedDotsHolder = this;
				ensureActiveDotTimeline(line, playbackPositionMs);
				if (pendingDynamicDotsEntry) {
					// Keep dots hidden at alpha=0 while LyricsItemAnimator finishes opening space;
					// onItemAddStarting -> playStaggeredEntryFade() fades them in smoothly (no 750ms flash!).
					showDotsAwaitingAdd();
				} else {
					showDots(!sameLine);
				}
			} else {
				// If this holder was already showing the SAME dots line and is now being
				// rebound inactive, play the animated exit (grow -> shrink + fade), matching
				// Apple's instrumental-dot dismissal in ob.k (lines 1279-1295). Only snap to
				// the reset state when this is a fresh/recycled holder that was never showing
				// these dots, so we don't pop a scale-out on a row that was never visible.
				// Without this, a full rebind (vs PAYLOAD_ACTIVE) on deactivation made the
				// dots vanish instantly with no scale near the end of the instrumental.
				boolean wasShowingThisLine = this.active && sameLine;
				this.active = false;
				if (attachedDotsHolder == this) attachedDotsHolder = null;
				if (wasShowingThisLine) {
					hideDots();
				} else {
					resetInactiveDots();
				}
			}
		}

		void setActive(boolean active, SyncedLyricLine line, int adapterPosition, long playbackPositionMs) {
			boolean wasActive = this.active;
			this.adapterPosition = adapterPosition;
			this.startMs = line.startMs;
			this.endMs = line.endMs;
			this.reverse = isReverseDots(line, adapterPosition);
			applyChainBias();
			applyRootPivot();
			if (this.active == active) {
				if (active) {
					attachedDotsHolder = this;
					ensureActiveDotTimeline(line, playbackPositionMs);
					renderDotProgress(false, true);
				}
				return;
			}
			this.active = active;
			if (active) {
				attachedDotsHolder = this;
				ensureActiveDotTimeline(line, playbackPositionMs);
				showDots(!wasActive && dotElapsedMs <= 0L);
			} else {
				if (attachedDotsHolder == this) attachedDotsHolder = null;
				hideDots();
			}
		}

		void updatePlayback(long positionMs) {
			if (!active || endMs <= startMs) return;
			updateDotTimeline(positionMs);
			renderDotProgress(false, true);
		}

		void playStaggeredEntryFade() {
			if (!active) return;
			entryAnimating = true;
			renderDotProgress(false, false);
			List<ImageView> ordered = orderedDots();
			for (int i = 0; i < ordered.size(); i++) {
				ImageView dot = ordered.get(i);
				dot.animate().cancel();
				dot.setAlpha(0f);
				dot.animate()
						.alpha(1f)
						.setDuration(750L)
						.setStartDelay(i * 50L)
						.setInterpolator(new AccelerateInterpolator())
						.withEndAction(i == ordered.size() - 1 ? () -> {
							entryAnimating = false;
							renderDotProgress(false, true);
						} : null)
						.start();
			}
		}

		private void showDotsAwaitingAdd() {
			cancelAnimators();
			applyRootPivot();
			root.setVisibility(View.VISIBLE);
			root.setAlpha(1f);
			root.setScaleX(1f);
			root.setScaleY(1f);
			entryAnimating = true;
			for (ImageView dot : dots) {
				dot.animate().cancel();
				dot.setAlpha(0f);
			}
			renderDotProgress(false, false);
			List<Animator> animators = new ArrayList<>();
			addPulseAnimator(animators);
			if (!animators.isEmpty()) {
				dotAnimatorSet = new AnimatorSet();
				dotAnimatorSet.playTogether(animators);
				dotAnimatorSet.addListener(new AnimatorListenerAdapter() {
					@Override
					public void onAnimationEnd(Animator animation) {
						if (dotAnimatorSet == animation) dotAnimatorSet = null;
					}

					@Override
					public void onAnimationCancel(Animator animation) {
						if (dotAnimatorSet == animation) dotAnimatorSet = null;
					}
				});
				dotAnimatorSet.start();
				if (paused && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
					dotAnimatorSet.pause();
				}
			}
			// Safety fallback if RecyclerView skips animateAdd (e.g. initial bind without item animation)
			final int boundPos = adapterPosition;
			root.postDelayed(() -> {
				if (active && entryAnimating && pendingDynamicDotsEntry && isBoundTo(boundPos)) {
					pendingDynamicDotsEntry = false;
					playStaggeredEntryFade();
				}
			}, 900L);
		}

		void finishRemoveCleanup() {
			active = false;
			entryAnimating = false;
			hidingDots = false;
			if (attachedDotsHolder == this) attachedDotsHolder = null;
			clearDotTimeline(true);
			root.setScaleX(1f);
			root.setScaleY(1f);
			root.setAlpha(1f);
			for (ImageView dot : dots) {
				dot.animate().cancel();
				dot.setImageTintList(ColorStateList.valueOf(DOT_DIM_COLOR));
				dot.setAlpha(1f);
			}
		}

		void recycle() {
			cancelAnimators();
			if (attachedDotsHolder == this) attachedDotsHolder = null;
			pivotUpdatePending = false;
			active = false;
			adapterPosition = RecyclerView.NO_POSITION;
		}

		boolean isBoundTo(int position) {
			return adapterPosition == position && position != RecyclerView.NO_POSITION;
		}

		/**
		 * Exact Apple Music {@code A.smali:22449-22603} alignment logic:
		 * <ul>
		 *   <li>{@code songIsRtl} is determined from the song's first lyric line ({@code lines[0]}).</li>
		 *   <li>{@code isPrimary} checks whether the upcoming line at {@code adapterPosition} has
		 *       turn code 1 or 5 (left side in LTR, right side in RTL) vs 6 (opposite singer).</li>
		 *   <li>Right-aligned ({@code horizontalBias = 1.0f}) iff {@code songIsRtl == isPrimary}.</li>
		 * </ul>
		 */
		private boolean isReverseDots(SyncedLyricLine line, int pos) {
			boolean songIsRtl = false;
			for (int i = 0; i < lines.size(); i++) {
				SyncedLyricLine first = lines.get(i);
				if (first != null && !first.isCredits && !first.isDots) {
					songIsRtl = first.rtlText;
					break;
				}
			}
			int upcomingReal = isDynamicDotsAdapterPosition(pos)
					? dynamicDotsBeforeRealIndex
					: realIndexForAdapterPosition(pos);
			if (isValidLinePosition(upcomingReal)) {
				SyncedLyricLine upcoming = lines.get(upcomingReal);
				if (upcoming != null && !upcoming.isCredits && !upcoming.isDots) {
					int turn = agentTurnCode(upcoming, upcomingReal);
					boolean isPrimary = (turn != 6);
					return songIsRtl == isPrimary;
				}
			}
			boolean isPrimary = line == null || !line.oppositeTurn;
			return songIsRtl == isPrimary;
		}

		private void ensureActiveDotTimeline(SyncedLyricLine line, long playbackPositionMs) {
			activeDotLineIndex = adapterPosition;
			dotActiveDurationMs = dotActiveDuration(line);
			if (playbackPositionMs != Long.MIN_VALUE) {
				dotElapsedMs = elapsedDotMs(line, playbackPositionMs, dotActiveDurationMs);
			}
		}

		private void resetInactiveDots() {
			cancelAnimators();
			entryAnimating = false;
			root.setVisibility(View.VISIBLE);
			root.setAlpha(1f);
			root.setScaleX(1f);
			root.setScaleY(1f);
			for (ImageView dot : dots) {
				dot.setImageTintList(ColorStateList.valueOf(DOT_DIM_COLOR));
				dot.setAlpha(0f);
				dot.setScaleX(1f);
				dot.setScaleY(1f);
			}
		}

		private void showDots(boolean animateEntry) {
			cancelAnimators();
			applyRootPivot();
			root.setVisibility(View.VISIBLE);
			root.setAlpha(1f);
			root.setScaleX(1f);
			root.setScaleY(1f);
			List<Animator> animators = new ArrayList<>();
			entryAnimating = animateEntry;
			if (animateEntry) {
				List<ImageView> ordered = orderedDots();
				for (int i = 0; i < ordered.size(); i++) {
					ImageView dot = ordered.get(i);
					dot.setAlpha(0f);
					ObjectAnimator alpha = ObjectAnimator.ofFloat(dot, View.ALPHA, 0f, 1f);
					alpha.setDuration(750L);
					alpha.setStartDelay(i * 50L);
					alpha.setInterpolator(new AccelerateInterpolator());
					if (i == ordered.size() - 1) {
						alpha.addListener(new AnimatorListenerAdapter() {
							@Override
							public void onAnimationEnd(Animator animation) {
								entryAnimating = false;
								renderDotProgress(false, true);
							}

							@Override
							public void onAnimationCancel(Animator animation) {
								entryAnimating = false;
							}
						});
					}
					animators.add(alpha);
				}
				renderDotProgress(false, false);
			} else {
				for (ImageView dot : dots) dot.setAlpha(1f);
				renderDotProgress(false, true);
			}
			addPulseAnimator(animators);
			if (animators.isEmpty()) return;
			dotAnimatorSet = new AnimatorSet();
			dotAnimatorSet.playTogether(animators);
			dotAnimatorSet.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (dotAnimatorSet == animation) dotAnimatorSet = null;
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					if (dotAnimatorSet == animation) dotAnimatorSet = null;
				}
			});
			dotAnimatorSet.start();
			if (paused && Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
				dotAnimatorSet.pause();
			}
		}

		private void hideDots() {
			if (hidingDots) return;
			hidingDots = true;
			active = false;
			entryAnimating = false;
			if (attachedDotsHolder == this) attachedDotsHolder = null;
			cancelAnimators();
			applyRootPivot();
			ValueAnimator tail = createTailAnimator();
			ObjectAnimator grow = ObjectAnimator.ofPropertyValuesHolder(root,
					PropertyValuesHolder.ofFloat(View.SCALE_X, root.getScaleX(), DOT_PULSE_SCALE),
					PropertyValuesHolder.ofFloat(View.SCALE_Y, root.getScaleY(), DOT_PULSE_SCALE));
			grow.setDuration(DOT_EXIT_GROW_MS);
			grow.setInterpolator(EASE);
			ObjectAnimator fade = ObjectAnimator.ofPropertyValuesHolder(root,
					PropertyValuesHolder.ofFloat(View.SCALE_X, DOT_PULSE_SCALE, 0.5f),
					PropertyValuesHolder.ofFloat(View.SCALE_Y, DOT_PULSE_SCALE, 0.5f),
					PropertyValuesHolder.ofFloat(View.ALPHA, root.getAlpha(), 0f));
			fade.setDuration(DOT_EXIT_FADE_MS);
			fade.setInterpolator(DOT_EXIT);
			dotAnimatorSet = new AnimatorSet();
			AnimatorSet.Builder growBuilder = dotAnimatorSet.play(grow);
			if (tail != null) {
				growBuilder.with(tail);
			}
			dotAnimatorSet.play(fade).after(grow);
			dotAnimatorSet.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (!active) {
						// Keep root invisible until finishRemoveCleanup() resets it after detach
						// (avoids a 1-frame bright flash right before the dots row disappears!).
						root.setAlpha(0f);
						for (ImageView dot : dots) dot.setAlpha(0f);
					}
					if (dotAnimatorSet == animation) dotAnimatorSet = null;
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					if (dotAnimatorSet == animation) dotAnimatorSet = null;
				}
			});
			dotAnimatorSet.start();
		}

		private void addPulseAnimator(List<Animator> animators) {
			applyRootPivot();
			long duration = dotActiveDurationMs > 0L ? dotActiveDurationMs : dotActiveDurationForBoundLine();
			long remaining = Math.max(0L, duration - dotElapsedMs);
			int cycles = (int) (remaining / 4000L);
			if (cycles <= 0) return;
			long pulseDuration = Math.max(1L, Math.round(remaining / (float) cycles));
			ObjectAnimator pulseAnimator = ObjectAnimator.ofPropertyValuesHolder(root,
					PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, DOT_PULSE_SCALE, 1f),
					PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, DOT_PULSE_SCALE, 1f));
			pulseAnimator.setDuration(pulseDuration);
			pulseAnimator.setRepeatCount(cycles - 1);
			pulseAnimator.setRepeatMode(ValueAnimator.RESTART);
			pulseAnimator.setInterpolator(DOT_PULSE);
			animators.add(pulseAnimator);
		}

		private void renderDotProgress(boolean includeTail, boolean forceAlpha) {
			long duration = dotActiveDurationMs > 0L ? dotActiveDurationMs : dotActiveDurationForBoundLine();
			long maxElapsed = includeTail ? duration + DOT_TAIL_MS : duration;
			long elapsed = clamp(dotElapsedMs, 0L, maxElapsed);
			applyProgress(elapsed, duration, includeTail, forceAlpha);
		}

		private long dotActiveDurationForBoundLine() {
			long gap = Math.max(1L, endMs - startMs);
			return Math.max(1L, gap - DOT_HEADROOM_MS);
		}

		private void applyProgress(long elapsed, long activeDuration, boolean includeTail, boolean forceAlpha) {
			int base = Math.max(1, Math.round((activeDuration + DOT_TAIL_MS) / 3f));
			for (int logical = 0; logical < dots.length; logical++) {
				int index = reverse ? dots.length - 1 - logical : logical;
				ImageView dot = dots[index];
				float amount = dotAmount(logical, elapsed, activeDuration, base, includeTail);
				dot.setImageTintList(ColorStateList.valueOf(blend(DOT_DIM_COLOR, brightColor,
						clamp(amount, 0f, 1f))));
				if (forceAlpha && !entryAnimating) dot.setAlpha(1f);
			}
		}

		private float dotAmount(int logical, long elapsed, long activeDuration, int base,
								boolean includeTail) {
			long segmentStart = logical == 0 ? 0L : (logical == 1 ? base : base * 2L);
			long segmentDuration = logical == 2
					? Math.max(1L, activeDuration - (base * 2L))
					: base;
			float segmentMax = segmentDuration / (float) base;
			float amount;
			if (elapsed < segmentStart) {
				amount = 0f;
			} else if (elapsed < segmentStart + segmentDuration) {
				float t = (elapsed - segmentStart) / (float) segmentDuration;
				amount = DOT_SEGMENT.getInterpolation(t) * segmentMax;
			} else {
				amount = segmentMax;
			}
			if (includeTail && logical == dots.length - 1 && elapsed > activeDuration) {
				float tail = clamp((elapsed - activeDuration) / (float) DOT_TAIL_MS, 0f, 1f);
				amount = segmentMax + (1f - segmentMax) * tail;
			}
			return amount;
		}

		@Nullable
		private ValueAnimator createTailAnimator() {
			long duration = dotActiveDurationMs > 0L ? dotActiveDurationMs : dotActiveDurationForBoundLine();
			int base = Math.max(1, Math.round((duration + DOT_TAIL_MS) / 3f));
			float start = clamp(dotAmount(dots.length - 1, clamp(dotElapsedMs, 0L, duration),
					duration, base, false), 0f, 1f);
			if (start >= 0.999f) return null;
			ImageView target = dots[reverse ? 0 : dots.length - 1];
			target.setAlpha(1f);
			dotTailAnimator = ValueAnimator.ofFloat(start, 1f);
			dotTailAnimator.setDuration(DOT_TAIL_MS);
			dotTailAnimator.setInterpolator(new LinearInterpolator());
			dotTailAnimator.addUpdateListener(animation -> {
				float amount = (float) animation.getAnimatedValue();
				target.setImageTintList(ColorStateList.valueOf(blend(DOT_DIM_COLOR, brightColor, amount)));
			});
			dotTailAnimator.addListener(new AnimatorListenerAdapter() {
				@Override
				public void onAnimationEnd(Animator animation) {
					if (dotTailAnimator == animation) dotTailAnimator = null;
				}

				@Override
				public void onAnimationCancel(Animator animation) {
					if (dotTailAnimator == animation) dotTailAnimator = null;
				}
			});
			return dotTailAnimator;
		}

		private List<ImageView> orderedDots() {
			List<ImageView> out = new ArrayList<>(dots.length);
			if (reverse) {
				for (int i = dots.length - 1; i >= 0; i--) out.add(dots[i]);
			} else {
				for (ImageView dot : dots) out.add(dot);
			}
			return out;
		}

		private void applyChainBias() {
			float bias = reverse ? 1f : 0f;
			applyDotBias(dots[0], bias);
			applyDotBias(dots[2], bias);
		}

		private void applyDotBias(ImageView dot, float bias) {
			ViewGroup.LayoutParams rawParams = dot.getLayoutParams();
			if (!(rawParams instanceof ConstraintLayout.LayoutParams)) return;
			ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) rawParams;
			params.horizontalBias = bias;
			dot.setLayoutParams(params);
		}

		private void applyRootPivot() {
			int width = root.getWidth();
			int height = root.getHeight();
			if (width <= 0 || height <= 0) {
				if (pivotUpdatePending) return;
				pivotUpdatePending = true;
				root.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
					@Override
					public void onLayoutChange(View v, int left, int top, int right, int bottom,
											   int oldLeft, int oldTop, int oldRight, int oldBottom) {
						v.removeOnLayoutChangeListener(this);
						pivotUpdatePending = false;
						applyRootPivot();
					}
				});
				return;
			}
			pivotUpdatePending = false;

			ViewGroup.LayoutParams rawParams = root.getLayoutParams();
			ViewGroup.MarginLayoutParams margins = rawParams instanceof ViewGroup.MarginLayoutParams
					? (ViewGroup.MarginLayoutParams) rawParams : null;
			int leftMargin = margins != null ? margins.leftMargin : 0;
			int rightMargin = margins != null ? margins.rightMargin : 0;
			int topMargin = margins != null ? margins.topMargin : 0;
			int bottomMargin = margins != null ? margins.bottomMargin : 0;

			float pivotX = reverse
					? width - rightMargin - root.getPaddingRight()
					: leftMargin + root.getPaddingLeft();
			float contentHeight = height - topMargin - bottomMargin
					- root.getPaddingTop() - root.getPaddingBottom();
			float pivotY = (contentHeight / 2f) + root.getPaddingTop() + topMargin;
			root.setPivotX(pivotX);
			root.setPivotY(pivotY);
		}

		private void cancelAnimators() {
			cancelDotViewAnimators();
			root.animate().cancel();
			for (ImageView dot : dots) dot.animate().cancel();
		}
	}

	static final class CreditsHolder extends RecyclerView.ViewHolder {
		private final CustomTextView textView;
		private final CustomTextView providerView;
		private final StyleConfig styleConfig;

		CreditsHolder(@NonNull View itemView, StyleConfig styleConfig) {
			super(itemView);
			this.styleConfig = styleConfig;
			textView = itemView.findViewById(R.id.writers_credits_line);
			providerView = itemView.findViewById(R.id.lyrics_provider_credit);
		}

		void bind(SyncedLyricLine line) {
			if (!styleConfig.showCredits) {
				itemView.setVisibility(View.GONE);
				ViewGroup.LayoutParams rootLp = itemView.getLayoutParams();
				if (rootLp != null && rootLp.height != 0) {
					rootLp.height = 0;
					itemView.setLayoutParams(rootLp);
				}
				return;
			}
			itemView.setVisibility(View.VISIBLE);
			ViewGroup.LayoutParams rootLp = itemView.getLayoutParams();
			if (rootLp != null && rootLp.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
				rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
				itemView.setLayoutParams(rootLp);
			}
			android.graphics.Typeface tf = styleConfig.customTypeface != null
					? styleConfig.customTypeface
					: android.graphics.Typeface.SANS_SERIF;
			textView.setTypeface(tf);
			if (providerView != null) {
				providerView.setTypeface(tf);
			}
			String writers = line != null && line.text != null ? line.text.trim() : "";
			String prefix = line != null && line.creditsPrefix != null ? line.creditsPrefix.trim() : "";
			String provider = line != null && line.providerAttribution != null ? line.providerAttribution.trim() : "";

			boolean hasWriters = !writers.isEmpty();
			if (hasWriters) {
				textView.setVisibility(View.VISIBLE);
				if (!prefix.isEmpty()) {
					android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder();
					sb.append(prefix);
					sb.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
							0, prefix.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
					sb.append(' ').append(writers);
					textView.setText(sb);
				} else {
					textView.setText(writers);
				}
			} else {
				textView.setVisibility(View.GONE);
				textView.setText("");
			}

			if (providerView != null) {
				if (!provider.isEmpty()) {
					providerView.setVisibility(View.VISIBLE);
					providerView.setText(provider);
					ViewGroup.LayoutParams rawLp = providerView.getLayoutParams();
					if (rawLp instanceof ViewGroup.MarginLayoutParams) {
						ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
						int topMargin = hasWriters
								? Math.round(8f * itemView.getResources().getDisplayMetrics().density)
								: 0;
						if (mlp.topMargin != topMargin) {
							mlp.topMargin = topMargin;
							providerView.setLayoutParams(mlp);
						}
					}
				} else {
					providerView.setVisibility(View.GONE);
					providerView.setText("");
				}
			}
		}
	}

	private static void setupFlexbox(FullWidthAlphaGradientFlexboxLayout flexbox) {
		flexbox.setFlexWrap(FlexWrap.WRAP);
		flexbox.setClipChildren(false);
		flexbox.setClipToPadding(false);
	}

	private static int resolveJustify(int agentTurnCode) {
		if (agentTurnCode == 6) return JustifyContent.FLEX_END;
		return JustifyContent.FLEX_START;
	}

	private static int backgroundJustify(SyncedLyricLine line, int leadJustify) {
		if (line != null && line.backgroundRtlText != line.rtlText) {
			return leadJustify == JustifyContent.FLEX_START
					? JustifyContent.FLEX_END : JustifyContent.FLEX_START;
		}
		return leadJustify;
	}

	private static void buildWordTokens(List<SyncedLyricLine.Word> words, long lineStart,
										long lineEnd, boolean background, List<Token> out) {
		if (words == null) return;
		int wordId = 0;
		for (SyncedLyricLine.Word word : words) {
			if (word == null || TextUtils.isEmpty(word.text)) continue;
			long start = word.startMs >= 0 ? word.startMs : lineStart;
			long end = word.endMs > start ? word.endMs : safeEnd(start, lineEnd);
			out.add(new Token(wordId++, word.text, start, end, word.part, background));
		}
	}

	private static void buildTextTokens(String text, long lineStart, long lineEnd,
										boolean background, List<Token> out) {
		if (TextUtils.isEmpty(text)) return;
		int length = text.length();
		int i = 0;
		int wordId = 0;
		long end = safeEnd(lineStart, lineEnd);
		while (i < length) {
			while (i < length && Character.isWhitespace(text.charAt(i))) i++;
			if (i >= length) break;
			int start = i;
			while (i < length && !Character.isWhitespace(text.charAt(i))) i++;
			while (i < length && Character.isWhitespace(text.charAt(i))) i++;
			out.add(new Token(wordId++, text.substring(start, i), lineStart, end, false, background));
		}
	}

	private static boolean shouldSplitForRush(WordProps props, long glowThresholdMs) {
		if (props == null || props.background) return false;
		// Apple gates the split-character "rush" on the cumulative word group, not the single
		// syllable: ob.k uses e3 (= PlayerLyricsViewModel.e.e, the summed duration of every
		// part of the word) and length (= e.f, the summed trimmed length). For multi-part runs
		// totalDurationMs/charLength already hold those cumulative values; for single words they
		// equal the per-token values, so this matches both cases.
		if (props.totalDurationMs < glowThresholdMs) return false;
		if (props.charLength <= 1 || props.charLength > 7) return false;
		if (containsUnicodeBlock(props.trimmedText, PROTECTED_WORD_BLOCKS)) return false;
		return !containsUnicodeBlock(props.trimmedText, RTL_PROTECTED_BLOCKS);
	}

	private static List<String> splitLikeApple(String value) {
		List<String> out = new ArrayList<>();
		if (value == null || value.isEmpty()) return out;
		StringBuilder builder = new StringBuilder();
		boolean hasLetterOrDigit = false;
		for (int offset = 0; offset < value.length(); ) {
			int cp = value.codePointAt(offset);
			String segment = new String(Character.toChars(cp));
			offset += Character.charCount(cp);
			if (Character.isLetterOrDigit(cp)) {
				if (hasLetterOrDigit) {
					out.add(builder.toString());
					builder.setLength(0);
				}
				builder.append(segment);
				hasLetterOrDigit = true;
			} else {
				builder.append(segment);
			}
		}
		if (builder.length() > 0) out.add(builder.toString());
		return out;
	}

	private static boolean hasWordTiming(List<SyncedLyricLine.Word> words) {
		if (words == null || words.isEmpty()) return false;
		for (SyncedLyricLine.Word word : words) {
			if (word != null && word.timed && word.startMs >= 0 && word.endMs > word.startMs) {
				return true;
			}
		}
		return false;
	}

	private static boolean isAppleRtlFromWords(List<SyncedLyricLine.Word> words) {
		if (words == null || words.isEmpty()) return false;
		StringBuilder builder = new StringBuilder();
		for (SyncedLyricLine.Word word : words) {
			if (word != null && word.text != null) builder.append(word.text);
		}
		return isAppleRtlText(builder.toString());
	}

	private static boolean isAppleRtlText(String text) {
		if (TextUtils.isEmpty(text)) return false;
		for (int offset = 0; offset < text.length(); ) {
			int codePoint = text.codePointAt(offset);
			if (Character.isLetter(codePoint)) {
				char firstChar = text.charAt(offset);
				return firstChar >= 1424 && firstChar <= 1791;
			}
			offset += Character.charCount(codePoint);
		}
		return false;
	}

	private static boolean containsUnicodeBlock(String value, Set<Character.UnicodeBlock> blocks) {
		if (value == null || value.isEmpty()) return false;
		for (int offset = 0; offset < value.length(); ) {
			int cp = value.codePointAt(offset);
			offset += Character.charCount(cp);
			Character.UnicodeBlock block = Character.UnicodeBlock.of(cp);
			if (blocks.contains(block)) return true;
		}
		return false;
	}

	private static String joinRunText(List<Token> run) {
		StringBuilder builder = new StringBuilder();
		for (Token token : run) builder.append(token.text);
		return builder.toString();
	}

	private static long safeEnd(long start, long end) {
		if (start >= 0 && end > start) return end;
		return start >= 0 ? start + 400 : end;
	}

	private static float fraction(long start, long end, long positionMs) {
		if (positionMs <= start) return 0f;
		if (end <= start || positionMs >= end) return 1f;
		return (positionMs - start) / (float) (end - start);
	}

	private static int[] repeated(int color) {
		return new int[]{color, color, color, color};
	}

	private static boolean sameSet(Set<Integer> a, Set<Integer> b) {
		return a.size() == b.size() && a.containsAll(b);
	}

	private static float clamp(float value, float min, float max) {
		return value < min ? min : (value > max ? max : value);
	}

	private static long clamp(long value, long min, long max) {
		return value < min ? min : (value > max ? max : value);
	}

	private static int blend(int from, int to, float progress) {
		float p = clamp(progress, 0f, 1f);
		int a = Math.round(Color.alpha(from) + (Color.alpha(to) - Color.alpha(from)) * p);
		int r = Math.round(Color.red(from) + (Color.red(to) - Color.red(from)) * p);
		int g = Math.round(Color.green(from) + (Color.green(to) - Color.green(from)) * p);
		int b = Math.round(Color.blue(from) + (Color.blue(to) - Color.blue(from)) * p);
		return Color.argb(a, r, g, b);
	}

	private static Set<Character.UnicodeBlock> unicodeSet(Character.UnicodeBlock... blocks) {
		Set<Character.UnicodeBlock> out = new HashSet<>();
		if (blocks != null) {
			for (Character.UnicodeBlock block : blocks) {
				if (block != null) out.add(block);
			}
		}
		return out;
	}

	private static final class Token {
		final int wordId;
		final String text;
		final long startMs;
		final long endMs;
		final boolean part;
		final boolean background;

		Token(int wordId, String text, long startMs, long endMs, boolean part, boolean background) {
			this.wordId = wordId;
			this.text = text;
			this.startMs = startMs;
			this.endMs = endMs;
			this.part = part;
			this.background = background;
		}
	}

	private static final class AgentLineProperties {
		final String agentId;
		final LyricsAgent.AgentType agentType;
		final int turnCode;

		AgentLineProperties(String agentId, LyricsAgent.AgentType agentType, int turnCode) {
			this.agentId = agentId != null ? agentId : "";
			this.agentType = agentType != null ? agentType : LyricsAgent.AgentType.None;
			this.turnCode = turnCode;
		}
	}

	private static final class WordProps {
		int lineId;
		int wordId;
		String text;
		String trimmedText;
		long startMs;
		long endMs;
		long durationMs;
		long totalDurationMs;
		int charLength;
		boolean background;
		boolean splitCharacters;
		boolean lifted;
			int groupId = -1;
			// Apple PlayerLyricsViewModel.e.l: true on the GROUP-FINAL/TRIGGER word, false on
			// earlier members. Used by c0 line 2449 (b5 = e.k != null && !e.l) so the
			// group-final falls through to the row-end / short / normal branches instead of
			// the smaller grouped-continuation feather. Set by addRun() after the run is
			// fully constructed.
			boolean isGroupFinal;
			final List<WordBinding> bindings = new ArrayList<>();
			@Nullable
			AnimatorSet popAnimator;
			@Nullable
			AnimatorSet sweepAnimator;
			@Nullable
			ValueAnimator sweepValueAnimator;
			@Nullable
			ValueAnimator sweepTailAnimator;

			void cancelPopAnimator() {
				if (popAnimator != null) {
					popAnimator.cancel();
					popAnimator = null;
				}
			}
		}

	private static final class WordBinding {
		final WordProps props;
		final CustomTextView view;
		final FullWidthAlphaGradientFlexboxLayout flexbox;
		final View flexChild;
		@Nullable
		Integer rowKey;
		@Nullable
		SpringAnimation liftAnimation;

		WordBinding(WordProps props, CustomTextView view,
					FullWidthAlphaGradientFlexboxLayout flexbox, View flexChild) {
			this.props = props;
			this.view = view;
			this.flexbox = flexbox;
			this.flexChild = flexChild;
		}
	}

	private static final class RowBounds {
		boolean valid;
		float left;
		float right;
		float edge;
	}

	private static final class WordSpan {
		boolean valid;
		float left;
		float right;
	}

	// Mirror of Apple's f3.d (the base class of tb.a): a precomputed easing curve sampled
	// at evenly spaced inputs. getInterpolation linearly interpolates between the two nearest
	// table samples. Used for the instrumental-dot breathing pulse so it matches Apple's tb.a.
	private static final class LookupTableInterpolator implements Interpolator {
		private final float[] values;
		private final float stepSize;

		LookupTableInterpolator(float[] values) {
			this.values = values;
			this.stepSize = 1f / (values.length - 1);
		}

		@Override
		public float getInterpolation(float input) {
			if (input <= 0f) return 0f;
			if (input >= 1f) return 1f;
			int position = Math.min((int) (input * (values.length - 1)), values.length - 2);
			float start = position * stepSize;
			float t = (input - start) / stepSize;
			return values[position] + t * (values[position + 1] - values[position]);
		}
	}
}
