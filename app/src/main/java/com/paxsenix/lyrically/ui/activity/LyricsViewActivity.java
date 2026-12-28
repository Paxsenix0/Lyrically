package com.paxsenix.lyrically.ui.activity;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PorterDuff.Mode;
import android.graphics.PorterDuffXfermode;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSession;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.PathInterpolator;
import android.widget.LinearLayout;
import android.widget.PopupWindow;

import androidx.activity.EdgeToEdge;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.content.IntentCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.RecyclerView;

import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.data.cache.LyricsCache;
import com.paxsenix.lyrically.databinding.ActivityLyricsViewBinding;
import com.paxsenix.lyrically.lyrics.view.CustomTextView;
import com.paxsenix.lyrically.lyrics.view.LyricsBackgroundLayerView;
import com.paxsenix.lyrically.lyrics.view.LyricsItemAnimator;
import com.paxsenix.lyrically.lyrics.view.LyricsLayoutManager;
import com.paxsenix.lyrically.lyrics.view.LyricsLineSpacingDecoration;
import com.paxsenix.lyrically.lyrics.parser.LyricsTimeProcessor;
import com.paxsenix.lyrically.lyrics.model.SyncedLyricLine;
import com.paxsenix.lyrically.lyrics.view.SyncedLyricsAdapter;
import com.paxsenix.lyrically.lyrics.parser.SyncedLyricsParser;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.providers.FallbackLyricsFetcher;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.ui.sheet.LyricsOptionsBottomSheet;
import com.paxsenix.lyrically.ui.sheet.SwitchSourceBottomSheet;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.ui.viewmodel.LyricsViewerViewModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class LyricsViewActivity extends AppCompatActivity {

	public static final String EXTRA_TYPE = "type";
	public static final String EXTRA_LYRICS = "lyrics";
	public static final String EXTRA_JSON = "json";
	public static final String EXTRA_TITLE = "title";
	public static final String EXTRA_ARTIST = "artist";
	public static final String EXTRA_TOKEN = "token";
	public static final String EXTRA_FILE_PATH = "file_path";
	public static final String EXTRA_TRACK_ID = "track_id";
	public static final String EXTRA_PROVIDER = "provider";

	// Apple Music vibrant colors (A.smali:679-928):
	// player_vibrant_primary = #F0FFFFFF (94%), player_vibrant_35 = #59FFFFFF (35%),
	// player_vibrant_tertiary = #2EFFFFFF (18%).
	private static final int COLOR_SUNG = 0xF0FFFFFF;
	private static final int COLOR_DIM = 0x2EFFFFFF;
	private static final int COLOR_SUNG_BG = 0x59FFFFFF;

	// Apple Music timing constants:
	// - Default line lookahead = -500ms; shifts to -1300ms while instrumental dots are active
	//   so the 1000ms dots exit completes 300ms before the next line begins.
	// - Mid-song instrumental interlude threshold = 7000ms (0x1b58); intro threshold = 4000ms.
	private static final long DOT_MIN_GAP_MS = 7000L;
	private static final long DOT_INTRO_MIN_GAP_MS = 4000L;
	private static final long DEFAULT_LINE_LEAD_MS = 500L;
	private static final long DOTS_LINE_LEAD_MS = 1300L;
	private static final long EXTERNAL_SEEK_THRESHOLD_MS = 1500L;
	private static final long STATE_CORRECTION_THRESHOLD_MS = 220L;

	private ActivityLyricsViewBinding binding;
	private LyricsViewerViewModel viewerViewModel;
	private SyncedLyricsAdapter adapter;
	private LyricsLayoutManager layoutManager;
	private LyricsItemAnimator itemAnimator;
	private LyricsLineSpacingDecoration spacingDecoration;
	private List<SyncedLyricLine> lines;
	private LyricsTimeProcessor timeProcessor;

	private long nextActivationBoundaryMs = Long.MIN_VALUE;
	private TreeSet<Integer> lastActiveLines = new TreeSet<>();
	private SortedSet<Integer> lastReducedActive = new TreeSet<>();
	private long lastRealPosMs = Long.MIN_VALUE;
	private long lastActivationPosMs = Long.MIN_VALUE;
	private long pendingSeekTargetMs = Long.MIN_VALUE;
	private long pendingSeekUntilElapsedMs = 0L;
	private boolean dotsLookaheadActive = false;

	private MediaController controller;
	private boolean timed;
	// Apple Music scroll state machine (PlayerLyricsViewFragment L.smali, M.smali, K.smali):
	private boolean isFingerDown = false;
	private boolean userScrolledAway = false;
	private boolean forceAutoScroll = true;
	private boolean applyBgCompensation = true;
	private int recyclerScrollState = RecyclerView.SCROLL_STATE_IDLE;
	private int lastScrollPos = -1;
	private int lastFocusPos = -1;
	private long monotonicPositionMs = Long.MIN_VALUE;
	private long lastPlaybackUpdateTimeMs = Long.MIN_VALUE;
	private long lastPlaybackBasePosMs = Long.MIN_VALUE;
	private int lastPlaybackStateCode = PlaybackState.STATE_NONE;
	private boolean resyncOnNextPlaybackTick = false;
	private int currentTrackOffsetMs = 0;

	private String currentTitle = "";
	private String currentArtist = "";
	private String currentFilePath = "";
	private boolean showPronunciation = false;
	private boolean showTranslation = false;
	private PopupWindow translationsPopup;
	private final AtomicInteger secondaryEnrichGeneration = new AtomicInteger(0);

	private final AtomicInteger fetchGeneration = new AtomicInteger(0);
	private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
	private final Handler ticker = new Handler(Looper.getMainLooper());
	private boolean tickerRunning = false;

	private final Runnable tick = new Runnable() {
		@Override
		public void run() {
			if (!tickerRunning || isDestroyed() || isFinishing()) return;
			updateSync();
			if (isPlaying()) {
				ticker.postDelayed(this, 16);
			} else {
				tickerRunning = false;
				updateKeepScreenOn();
			}
		}
	};

	private final MediaController.Callback controllerCallback = new MediaController.Callback() {
		@Override
		public void onMetadataChanged(MediaMetadata metadata) {
			runOnUiThread(() -> {
				if (isDestroyed() || isFinishing()) return;
				updateArtwork(metadata);
				if (metadata != null) {
					String title = ProviderUtils.cleanMediaTitle(metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
					String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
					String safeArtist = artist != null ? artist : "";
					if (title != null && !title.isEmpty()) {
						if (!Objects.equals(title, currentTitle) || !Objects.equals(safeArtist, currentArtist)) {
							currentTitle = title;
							currentArtist = safeArtist;
							currentFilePath = "";
							binding.headerTitle.setText(currentTitle);
							binding.headerArtist.setText(currentArtist);
							loadLyrics(currentTitle, currentArtist, false);
						}
					}
				}
			});
		}

		@Override
		public void onPlaybackStateChanged(PlaybackState state) {
			runOnUiThread(() -> {
				if (isDestroyed() || isFinishing()) return;
				int newCode = state != null ? state.getState() : PlaybackState.STATE_NONE;
				if (state != null) {
					boolean stateTransition = newCode != lastPlaybackStateCode
							&& newCode == PlaybackState.STATE_PLAYING;
					boolean freshTimestamp = state.getLastPositionUpdateTime() != lastPlaybackUpdateTimeMs
							|| state.getPosition() != lastPlaybackBasePosMs;
					if (stateTransition || freshTimestamp) {
						resyncOnNextPlaybackTick = true;
					}
				}
				boolean playing = isPlaying();
				if (adapter != null) adapter.setPaused(!playing);
				updateKeepScreenOn();
				if (timed && playing) {
					startTicker();
				} else {
					stopTicker();
					updateSync();
				}
			});
		}

		@Override
		public void onSessionDestroyed() {
			runOnUiThread(() -> {
				controller = null;
				stopTicker();
				updateKeepScreenOn();
			});
		}
	};

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		super.onCreate(savedInstanceState);
		binding = ActivityLyricsViewBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		viewerViewModel = new ViewModelProvider(this).get(LyricsViewerViewModel.class);

		binding.headerTitle.setSelected(true);
		binding.headerArtist.setSelected(true);

		WindowInsetsControllerCompat bars = new WindowInsetsControllerCompat(getWindow(), binding.getRoot());
		bars.setAppearanceLightStatusBars(false);
		bars.setAppearanceLightNavigationBars(false);

		MediaSession.Token token = IntentCompat.getParcelableExtra(getIntent(), EXTRA_TOKEN, MediaSession.Token.class);
		if (token != null) {
			try {
				controller = new MediaController(this, token);
			} catch (Exception ignored) {
			}
		}

		currentFilePath = getIntent().getStringExtra(EXTRA_FILE_PATH);
		if (currentFilePath == null) currentFilePath = "";

		if (controller != null) {
			MediaMetadata metadata = controller.getMetadata();
			if (metadata != null) {
				currentTitle = ProviderUtils.cleanMediaTitle(metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
				currentArtist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
			}
		}

		if (currentTitle == null || currentTitle.isEmpty()) {
			currentTitle = ProviderUtils.cleanMediaTitle(getIntent().getStringExtra(EXTRA_TITLE));
			currentArtist = getIntent().getStringExtra(EXTRA_ARTIST);
		}
		if (currentTitle == null) currentTitle = "";
		if (currentArtist == null) currentArtist = "";

		binding.headerTitle.setText(currentTitle);
		binding.headerArtist.setText(currentArtist);

		layoutManager = new LyricsLayoutManager(this);
		itemAnimator = new LyricsItemAnimator();
		spacingDecoration = new LyricsLineSpacingDecoration(getResources());
		applyLyricsCustomization(false);
		itemAnimator.setListener(new LyricsItemAnimator.Listener() {
			@Override
			public void onAddStarting(@NonNull RecyclerView.ViewHolder holder) {
				if (holder.itemView.getId() == R.id.lyrics_instrumental_root) {
					applyBgCompensation = false;
				}
				if (adapter != null) adapter.onItemAddStarting(holder);
			}

			@Override
			public void onRemoveStarting(@NonNull RecyclerView.ViewHolder holder) {
				if (holder.itemView.getId() == R.id.lyrics_instrumental_root) {
					binding.lyricsRecycler.stopScroll();
					layoutManager.setScrollEnabled(false);
				}
				if (adapter != null) adapter.onItemRemoveStarting(holder);
			}

			@Override
			public void onRemoveFinished(@NonNull RecyclerView.ViewHolder holder) {
				if (holder.itemView.getId() == R.id.lyrics_instrumental_root) {
					layoutManager.setScrollEnabled(true);
				}
				if (adapter != null) adapter.onItemRemoveFinished(holder);
			}
		});
		Paint paint = new Paint(7);
		paint.setXfermode(new PorterDuffXfermode(Mode.ADD));
		binding.fadingEdgeLayout.setCanvasLayerPaint(paint);
		binding.lyricsRecycler.setLayoutManager(layoutManager);
		binding.lyricsRecycler.setItemAnimator(itemAnimator);
		binding.lyricsRecycler.addItemDecoration(spacingDecoration);
		binding.lyricsRecycler.setVerticalScrollBarEnabled(false);

		binding.lyricsRecycler.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or_, ob) -> {
			int h = b - t;
			if (h > 0 && h != (ob - ot)) {
				int textPadTop = getResources().getDimensionPixelSize(R.dimen.lyrics_text_padding_top);
				int minAnchor = getResources().getDimensionPixelSize(R.dimen.lyrics_active_line_top_offset);
				spacingDecoration.configureViewport(h, textPadTop, minAnchor, !timed);
				binding.lyricsRecycler.invalidateItemDecorations();
				if (timed && adapter != null && !userScrolledAway && lastScrollPos >= 0) {
					final int targetPos = lastScrollPos;
					binding.lyricsRecycler.post(() -> {
						if (!isDestroyed() && !isFinishing() && adapter != null
								&& !userScrolledAway && targetPos == lastScrollPos) {
							applyBgCompensation = false;
							centerLine(targetPos, -1, null);
						}
					});
				}
			}
		});

		// Apple Music M.smali: track active finger touch so auto-scroll never fights touch.
		binding.lyricsRecycler.addOnItemTouchListener(new RecyclerView.SimpleOnItemTouchListener() {
			@Override
			public boolean onInterceptTouchEvent(@NonNull RecyclerView rv, @NonNull MotionEvent e) {
				int action = e.getActionMasked();
				if (action == MotionEvent.ACTION_DOWN) {
					isFingerDown = true;
				} else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
					isFingerDown = false;
				}
				return false;
			}
		});

		// Apple Music L.smali: viewport-based user-scroll detection (no snap-back timer!).
		binding.lyricsRecycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
			@Override
			public void onScrollStateChanged(@NonNull RecyclerView rv, int newState) {
				recyclerScrollState = newState;
				if (newState == RecyclerView.SCROLL_STATE_DRAGGING) {
					binding.lyricsRecycler.setVerticalScrollBarEnabled(true);
					forceAutoScroll = false;
					if (adapter != null) {
						adapter.setBlurSuppressedForScroll(true);
					}
				} else {
					isFingerDown = false;
					if (newState == RecyclerView.SCROLL_STATE_IDLE) {
						boolean outOfView = timed
								&& !isPositionVisible(lastScrollPos)
								&& !isPositionVisible(lastFocusPos)
								&& !isDotsVisible();
						userScrolledAway = outOfView;
						if (adapter != null) {
							adapter.setUserScrolledAway(outOfView);
							adapter.setBlurSuppressedForScroll(outOfView);
						}
					}
				}
			}
		});

		if (controller != null) updateArtwork(controller.getMetadata());

		ViewCompat.setOnApplyWindowInsetsListener(binding.lyricsViewRoot, (v, insets) -> {
			Insets sysBars = insets.getInsets(
					WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			binding.lyricsContent.setPadding(sysBars.left, sysBars.top, sysBars.right, sysBars.bottom);
			return insets;
		});

		binding.retryButton.setOnClickListener(v -> loadLyrics(currentTitle, currentArtist, true));
		binding.listLeftIcon.setOnClickListener(this::showMoreMenu);
		showPronunciation = viewerViewModel.showPronunciationOverride != null
				? viewerViewModel.showPronunciationOverride
				: AppPreferences.isRomanizationEnabled(this);
		showTranslation = viewerViewModel.showTranslationOverride != null
				? viewerViewModel.showTranslationOverride
				: AppPreferences.isTranslationEnabled(this);
		binding.translationsButton.setOnClickListener(this::showTranslateMenu);
		updateTranslateButtonState();

		getSupportFragmentManager().setFragmentResultListener(
				SwitchSourceBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> loadLyrics(currentTitle, currentArtist, true)
		);
		getSupportFragmentManager().setFragmentResultListener(
				LyricsOptionsBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> {
					String action = bundle.getString(LyricsOptionsBottomSheet.EXTRA_ACTION, "");
					if (LyricsOptionsBottomSheet.ACTION_REFRESH.equals(action)) {
						loadLyrics(currentTitle, currentArtist, true);
					} else if (LyricsOptionsBottomSheet.ACTION_LOAD_LOCAL.equals(action)) {
						loadLocalLyricsOnly();
					} else if (LyricsOptionsBottomSheet.ACTION_PROVIDERS.equals(action)) {
						new SwitchSourceBottomSheet().show(getSupportFragmentManager(), SwitchSourceBottomSheet.TAG);
					} else if (LyricsOptionsBottomSheet.ACTION_CUSTOMIZATION_CHANGED.equals(action)) {
						boolean rebind = bundle.getBoolean(LyricsOptionsBottomSheet.EXTRA_REBIND_LAYOUT, false);
						applyLyricsCustomization(rebind);
					} else if (LyricsOptionsBottomSheet.ACTION_OFFSET_CHANGED.equals(action)) {
						int prevOffset = currentTrackOffsetMs;
						currentTrackOffsetMs = AppPreferences.getTrackLyricsOffsetMs(this, currentTitle, currentArtist);
						if (currentTrackOffsetMs != prevOffset && timed && adapter != null) {
							nextActivationBoundaryMs = Long.MIN_VALUE;
							lastRealPosMs = Long.MIN_VALUE;
							lastActivationPosMs = Long.MIN_VALUE;
							forceAutoScroll = true;
							applyBgCompensation = false;
							if (currentTrackOffsetMs < prevOffset) {
								adapter.allowNextBackwardActivation();
							}
							if (adapter.hasDynamicDots()) {
								itemAnimator.skipNextCustomRemoveDelay();
							}
							updateSync();
						}
					}
				}
		);

		// Restore across screen rotation without re-fetching
		if (viewerViewModel.matches(currentTitle, currentArtist)) {
			showLyricsContent(viewerViewModel.type, viewerViewModel.lyrics,
					viewerViewModel.ttmlLyrics, viewerViewModel.appleJson, viewerViewModel.sourceLabel);
			return;
		}

		String intentLyrics = getIntent().getStringExtra(EXTRA_LYRICS);
		String intentJson = getIntent().getStringExtra(EXTRA_JSON);
		String intentProvider = getIntent().getStringExtra(EXTRA_PROVIDER);
		if ((intentProvider == null || intentProvider.trim().isEmpty())
				&& (intentJson == null || intentJson.trim().isEmpty())
				&& LocalUtils.isLocalAudioFilePath(currentFilePath)) {
			intentProvider = "local";
		}
		if ((intentJson != null && !intentJson.trim().isEmpty())
				|| (intentLyrics != null && !intentLyrics.trim().isEmpty())) {
			viewerViewModel.setPayload(currentTitle, currentArtist,
					getIntent().getStringExtra(EXTRA_TYPE), intentLyrics, "", intentJson, intentProvider);
			showLyricsContent(getIntent().getStringExtra(EXTRA_TYPE), intentLyrics, "", intentJson, intentProvider);
		} else {
			loadLyrics(currentTitle, currentArtist, false);
		}
	}

	private void showMoreMenu(View anchor) {
		if (getSupportFragmentManager().findFragmentByTag(LyricsOptionsBottomSheet.TAG) != null) {
			return;
		}
		boolean hasLocal = LocalUtils.isLocalAudioFilePath(currentFilePath);
		LyricsOptionsBottomSheet.newInstance(hasLocal, currentTitle, currentArtist, timed)
				.show(getSupportFragmentManager(), LyricsOptionsBottomSheet.TAG);
	}

	private void applyLyricsCustomization(boolean rebindLayout) {
		long baseDur = AppPreferences.getLyricsAnimDurationMs(this);
		float[] curve = AppPreferences.getLyricsAnimCurve(this);
		PathInterpolator interpolator = new PathInterpolator(curve[0], curve[1], curve[2], curve[3]);
		if (itemAnimator != null) {
			itemAnimator.setMoveDuration(baseDur);
			itemAnimator.setMoveInterpolator(interpolator);
			itemAnimator.setStaggerBaseMs(AppPreferences.getLyricsWaveStaggerMs(this));
		}
		if (spacingDecoration != null) {
			spacingDecoration.setSyncedGapDp(AppPreferences.getLyricsLineSpacingDp(this));
			spacingDecoration.setAnchorFraction(AppPreferences.getLyricsAnchorPercent(this) / 100f);
			int recyclerH = binding.lyricsRecycler.getHeight();
			if (recyclerH <= 0) recyclerH = binding.lyricsStage.getHeight();
			if (recyclerH > 0) {
				int textPadTop = getResources().getDimensionPixelSize(R.dimen.lyrics_text_padding_top);
				int minAnchor = getResources().getDimensionPixelSize(R.dimen.lyrics_active_line_top_offset);
				spacingDecoration.configureViewport(recyclerH, textPadTop, minAnchor, !timed);
			}
			binding.lyricsRecycler.invalidateItemDecorations();
		}
		if (binding != null && binding.lyricsBackground != null) {
			binding.lyricsBackground.setCustomSaturation(AppPreferences.getLyricsBgSaturation(this));
			binding.lyricsBackground.c(!AppPreferences.isLyricsBgAnimated(this));
		}
		updateKeepScreenOn();
		if (adapter != null) {
			adapter.setMoveDurationMs(baseDur);
			Typeface customTf = AppPreferences.loadLyricsCustomTypeface(this);
			float baseTextSize = AppPreferences.getLyricsTextSizeSp(this);
			boolean isLandscape = getResources().getConfiguration().orientation
					== android.content.res.Configuration.ORIENTATION_LANDSCAPE;
			float effectiveTextSize = isLandscape ? Math.max(22f, baseTextSize * 0.86f) : baseTextSize;
			adapter.applyCustomization(
					customTf,
					AppPreferences.getLyricsFontWeight(this),
					effectiveTextSize,
					AppPreferences.getLyricsLetterSpacing(this),
					AppPreferences.getLyricsInactiveScale(this),
					AppPreferences.getLyricsLiftDp(this),
					AppPreferences.getLyricsLiftStiffness(this),
					AppPreferences.getLyricsPopScale(this),
					AppPreferences.getLyricsSweepFeatherDp(this),
					AppPreferences.getLyricsInactiveOpacity(this),
					AppPreferences.getLyricsGlowIntensity(this),
					AppPreferences.getLyricsGlowThresholdMs(this),
					AppPreferences.isLyricsShowCredits(this),
					AppPreferences.isLyricsBlurEnabled(this),
					AppPreferences.getLyricsBlurStrength(this),
					interpolator,
					rebindLayout
			);
			if (rebindLayout && timed && !userScrolledAway && lastScrollPos >= 0) {
				final int targetPos = lastScrollPos;
				binding.lyricsRecycler.post(() -> {
					if (!isDestroyed() && !isFinishing() && adapter != null
							&& !userScrolledAway && targetPos == lastScrollPos) {
						applyBgCompensation = false;
						centerLine(targetPos, -1, null);
					}
				});
			}
		}
	}

	private void showTranslateMenu(View anchor) {
		dismissTranslationsPopup();
		LayoutInflater inflater = LayoutInflater.from(this);
		LinearLayout container = (LinearLayout) inflater.inflate(
				R.layout.popup_menu_lyrics_translations, null, false);

		// Row 1: Show / Hide Pronunciation (with Apple Music bottom divider)
		CustomTextView pronItem = (CustomTextView) inflater.inflate(
				R.layout.menu_item_lyrics_translations, container, false);
		pronItem.setText(showPronunciation
				? R.string.lyrics_hide_pronunciation
				: R.string.lyrics_show_pronunciation);
		pronItem.setBackgroundResource(R.drawable.bg_menu_item_lyrics_translations);
		Drawable pronIcon = AppCompatResources.getDrawable(this,
				showPronunciation ? R.drawable.ic_hide_pronunciation : R.drawable.ic_pronunciation);
		if (pronIcon != null) {
			pronIcon = pronIcon.mutate();
			pronIcon.setBounds(0, 0, pronIcon.getIntrinsicWidth(), pronIcon.getIntrinsicHeight());
			pronItem.setCompoundDrawablesRelative(null, null, pronIcon, null);
		}
		pronItem.setOnClickListener(v -> {
			dismissTranslationsPopup();
			showPronunciation = !showPronunciation;
			viewerViewModel.showPronunciationOverride = showPronunciation;
			updateTranslateButtonState();
			applySecondaryOptionsAndEnrich();
		});
		container.addView(pronItem);

		// Row 2: Show / Hide Translation
		CustomTextView transItem = (CustomTextView) inflater.inflate(
				R.layout.menu_item_lyrics_translations, container, false);
		transItem.setText(showTranslation
				? R.string.lyrics_hide_translation
				: R.string.lyrics_show_translation);
		Drawable transIcon = AppCompatResources.getDrawable(this,
				showTranslation ? R.drawable.ic_hide_translation : R.drawable.ic_translation);
		if (transIcon != null) {
			transIcon = transIcon.mutate();
			transIcon.setBounds(0, 0, transIcon.getIntrinsicWidth(), transIcon.getIntrinsicHeight());
			transItem.setCompoundDrawablesRelative(null, null, transIcon, null);
		}
		transItem.setOnClickListener(v -> {
			dismissTranslationsPopup();
			showTranslation = !showTranslation;
			viewerViewModel.showTranslationOverride = showTranslation;
			updateTranslateButtonState();
			applySecondaryOptionsAndEnrich();
		});
		container.addView(transItem);

		PopupWindow popup = new PopupWindow(
				container,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				ViewGroup.LayoutParams.WRAP_CONTENT,
				true);
		popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
		popup.setOutsideTouchable(true);
		popup.setElevation(getResources().getDimension(R.dimen.lyrics_translations_popup_menu_elevation));
		popup.setOnDismissListener(() -> {
			if (translationsPopup == popup) translationsPopup = null;
		});
		translationsPopup = popup;

		container.measure(
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
				View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
		int popupW = container.getMeasuredWidth();
		int popupH = container.getMeasuredHeight();
		int[] loc = new int[2];
		anchor.getLocationOnScreen(loc);
		int screenW = getResources().getDisplayMetrics().widthPixels;
		int screenH = getResources().getDisplayMetrics().heightPixels;
		int gap = Math.round(getResources().getDisplayMetrics().density * 8f);
		boolean isLandscape = getResources().getConfiguration().orientation
				== android.content.res.Configuration.ORIENTATION_LANDSCAPE;
		int x;
		if (isLandscape) {
			x = loc[0] + (anchor.getWidth() - popupW) / 2;
		} else {
			int xOff = getResources().getDimensionPixelOffset(R.dimen.player_seekbar_padding_horizontal);
			boolean rtl = getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
			x = rtl ? (loc[0] + anchor.getWidth() - popupW - xOff) : (loc[0] + xOff);
		}
		x = Math.max(gap, Math.min(x, Math.max(gap, screenW - popupW - gap)));
		int y = loc[1] - popupH - gap;
		if (y < gap) {
			y = Math.min(loc[1] + anchor.getHeight() + gap, Math.max(gap, screenH - popupH - gap));
		}
		popup.showAtLocation(anchor, Gravity.NO_GRAVITY, x, y);
	}

	private void dismissTranslationsPopup() {
		if (translationsPopup != null && translationsPopup.isShowing()) {
			translationsPopup.dismiss();
		}
		translationsPopup = null;
	}

	private void updateTranslateButtonState() {
		if (binding == null) return;
		boolean anyActive = showPronunciation || showTranslation;
		binding.translationsButton.setSelected(anyActive);
	}

	private void applySecondaryOptionsAndEnrich() {
		if (adapter != null) {
			adapter.setSecondaryDisplayOptions(showPronunciation, showTranslation);
		}
		if (lines == null || lines.isEmpty()) return;
		if (!showPronunciation && !showTranslation) return;

		boolean needRom = showPronunciation && !hasAnyRomanization(lines);
		boolean needTrans = showTranslation && !hasAnyTranslation(lines);
		if (!needRom && !needTrans) return;

		final List<SyncedLyricLine> targetLines = new ArrayList<>();
		final List<String> plainTexts = new ArrayList<>();
		for (SyncedLyricLine l : lines) {
			if (l == null || l.isCredits || l.isDots) continue;
			String txt = l.text != null ? l.text.trim() : "";
			if (txt.isEmpty()) continue;
			targetLines.add(l);
			plainTexts.add(txt);
		}
		if (targetLines.isEmpty()) return;

		final int enrichGen = secondaryEnrichGeneration.incrementAndGet();
		final int fetchGen = fetchGeneration.get();
		final Context appCtx = getApplicationContext();
		final boolean doRom = needRom;
		final boolean doTrans = needTrans;

		ioExecutor.execute(() -> {
			LyricsProcessor.ViewerRomanization romResult = doRom
					? LyricsProcessor.romanizeSyncedLinesForViewer(appCtx, targetLines) : null;
			List<String> transList = doTrans ? LyricsProcessor.translateLinesForViewer(appCtx, plainTexts) : null;
			runOnUiThread(() -> {
				if (isDestroyed() || isFinishing()
						|| enrichGen != secondaryEnrichGeneration.get()
						|| fetchGen != fetchGeneration.get()
						|| lines == null || adapter == null) {
					return;
				}
				boolean changed = false;
				if (romResult != null) {
					int n = Math.min(targetLines.size(), romResult.plainLines.size());
					for (int i = 0; i < n; i++) {
						SyncedLyricLine l = targetLines.get(i);
						String r = romResult.plainLines.get(i) != null ? romResult.plainLines.get(i).trim() : "";
						String orig = l.text != null ? l.text.trim() : "";
						if (!r.isEmpty() && !r.equalsIgnoreCase(orig)) {
							l.romanization = r;
							if (i < romResult.leadPronWords.size()) {
								List<SyncedLyricLine.Word> pWords = romResult.leadPronWords.get(i);
								if (pWords != null && !pWords.isEmpty()) {
									l.pronunciationWords = pWords;
								}
							}
							changed = true;
						}
						if (i < romResult.bgPronWords.size()) {
							List<SyncedLyricLine.Word> bgPWords = romResult.bgPronWords.get(i);
							if (bgPWords != null && !bgPWords.isEmpty()) {
								StringBuilder bgOrigSb = new StringBuilder();
								if (l.backgroundWords != null) {
									for (SyncedLyricLine.Word bw : l.backgroundWords) {
										if (bw != null && bw.text != null) bgOrigSb.append(bw.text);
									}
								}
								String bgOrig = bgOrigSb.toString().trim();
								StringBuilder bgJoined = new StringBuilder();
								for (SyncedLyricLine.Word w : bgPWords) {
									if (w != null && w.text != null) bgJoined.append(w.text);
								}
								String bgRomStr = bgJoined.toString().trim();
								if (!bgRomStr.isEmpty() && !bgRomStr.equalsIgnoreCase(bgOrig)) {
									l.bgPronunciationWords = bgPWords;
									changed = true;
								}
							}
						}
					}
				}
				if (transList != null) {
					int n = Math.min(targetLines.size(), transList.size());
					for (int i = 0; i < n; i++) {
						SyncedLyricLine l = targetLines.get(i);
						String t = transList.get(i) != null ? transList.get(i).trim() : "";
						String orig = l.text != null ? l.text.trim() : "";
						if (!t.isEmpty() && !t.equalsIgnoreCase(orig)) {
							l.translation = t;
							changed = true;
						}
					}
				}
				if (changed) {
					adapter.notifySecondaryLinesUpdated();
				}
			});
		});
	}

	private static boolean hasAnyRomanization(List<SyncedLyricLine> list) {
		for (SyncedLyricLine l : list) {
			if (l == null) continue;
			if (l.pronunciationWords != null && !l.pronunciationWords.isEmpty()) return true;
			if (l.romanization != null && !l.romanization.trim().isEmpty()) return true;
		}
		return false;
	}

	private static boolean hasAnyTranslation(List<SyncedLyricLine> list) {
		for (SyncedLyricLine l : list) {
			if (l != null && l.translation != null && !l.translation.trim().isEmpty()) return true;
		}
		return false;
	}

	private void loadLocalLyricsOnly() {
		if (!LocalUtils.isLocalAudioFilePath(currentFilePath)) return;
		final int gen = resetForLoad();
		final Context appCtx = getApplicationContext();
		final String path = currentFilePath;
		ioExecutor.execute(() -> {
			String local = LocalUtils.readSidecarOrEmbeddedLyrics(appCtx, path);
			runOnUiThread(() -> {
				if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
				if (!local.trim().isEmpty()) {
					viewerViewModel.setPayload(currentTitle, currentArtist, "", local, "", "", "local");
					showLyricsContent("", local, "", "", "local");
				} else {
					showError(getString(R.string.no_lyrics_found_label));
				}
			});
		});
	}

	private int resetForLoad() {
		int gen = fetchGeneration.incrementAndGet();
		HttpClient.cancelByTag("lyrics_view");
		stopTicker();
		lines = null;
		timed = false;
		lastScrollPos = -1;
		lastFocusPos = -1;
		isFingerDown = false;
		userScrolledAway = false;
		forceAutoScroll = true;
		applyBgCompensation = true;
		dotsLookaheadActive = false;
		monotonicPositionMs = Long.MIN_VALUE;
		lastPlaybackUpdateTimeMs = Long.MIN_VALUE;
		lastPlaybackBasePosMs = Long.MIN_VALUE;
		lastPlaybackStateCode = PlaybackState.STATE_NONE;
		resyncOnNextPlaybackTick = false;
		currentTrackOffsetMs = AppPreferences.getTrackLyricsOffsetMs(this, currentTitle, currentArtist);
		nextActivationBoundaryMs = Long.MIN_VALUE;
		lastRealPosMs = Long.MIN_VALUE;
		lastActivationPosMs = Long.MIN_VALUE;
		pendingSeekTargetMs = Long.MIN_VALUE;
		pendingSeekUntilElapsedMs = 0L;
		lastActiveLines = new TreeSet<>();
		lastReducedActive = new TreeSet<>();
		layoutManager.setScrollEnabled(true);
		itemAnimator.setFocusedPosition(-1);
		itemAnimator.setMoveDuration(AppPreferences.getLyricsAnimDurationMs(this));
		if (adapter != null) {
			adapter.setActiveLines(new TreeSet<>());
		}
		dismissTranslationsPopup();
		binding.lyricsRecycler.setAdapter(null);
		binding.loadingContainer.setVisibility(View.VISIBLE);
		binding.errorContainer.setVisibility(View.GONE);
		binding.lyricsRecycler.setVisibility(View.GONE);
		binding.translationsButton.setVisibility(View.GONE);
		return gen;
	}

	private void loadLyrics(String title, String artist, boolean forceOnline) {
		final int gen = resetForLoad();
		final String safeTitle = title != null ? title : "";
		final String safeArtist = artist != null ? artist : "";
		final String filePath = currentFilePath;
		final Context appCtx = getApplicationContext();

		if (safeTitle.trim().isEmpty()) {
			showError(getString(R.string.no_results_text));
			return;
		}

		if (!forceOnline) {
			boolean preferLocal = AppPreferences.isPreferLocalLyricsInViewer(appCtx);
			ioExecutor.execute(() -> {
				if (gen != fetchGeneration.get()) return;

				// 1) Optional local/embedded lyrics first if enabled and local file exists
				if (preferLocal && LocalUtils.isLocalAudioFilePath(filePath)) {
					String local = LocalUtils.readSidecarOrEmbeddedLyrics(appCtx, filePath);
					if (!local.trim().isEmpty()) {
						runOnUiThread(() -> {
							if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
							viewerViewModel.setPayload(safeTitle, safeArtist, "", local, "", "", "local");
							showLyricsContent("", local, "", "", "local");
						});
						return;
					}
				}

				// 2) Disk lyrics cache hit (avoids redundant online fetches unless Apple skip_cache is active)
				boolean skipCacheForApple = AppPreferences.isAppleSkipCache(appCtx)
						&& "am".equals(AppPreferences.getPrimarySource(appCtx));
				LyricsCache.Entry cached = skipCacheForApple ? null : LyricsCache.get(appCtx, safeTitle, safeArtist);
				if (cached != null && cached.hasContent()) {
					String cachedSource = (cached.providerKey != null && !cached.providerKey.trim().isEmpty())
							? cached.providerKey : "cache";
					runOnUiThread(() -> {
						if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
						viewerViewModel.setPayload(safeTitle, safeArtist, cached.type, cached.lyrics,
								cached.ttmlLyrics, cached.appleJson, cachedSource);
						showLyricsContent(cached.type, cached.lyrics, cached.ttmlLyrics, cached.appleJson, cachedSource);
					});
					return;
				}

				// 3) Online fallback chain
				runOnUiThread(() -> {
					if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
					fetchOnlineWithFallback(gen, safeTitle, safeArtist, filePath);
				});
			});
		} else {
			fetchOnlineWithFallback(gen, safeTitle, safeArtist, filePath);
		}
	}

	private void fetchOnlineWithFallback(int gen, String title, String artist, String filePath) {
		String encodedQuery = ProviderUtils.urlEncode((title + " " + artist).trim());
		FallbackLyricsFetcher.fetch(this, encodedQuery, "lyrics_view", title, artist,
				new FallbackLyricsFetcher.Callback() {
					@Override
					public void onTrackResolved(String providerKey, String trackName, String authorName, String trackId) {
						if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
						if (trackName != null && !trackName.isEmpty()) binding.headerTitle.setText(trackName);
						if (authorName != null && !authorName.isEmpty()) binding.headerArtist.setText(authorName);
					}

					@Override
					public void onSuccess(String providerKey, String type, String lyrics, String ttmlLyrics, String appleJson) {
						if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
						final Context appCtx = getApplicationContext();
						ioExecutor.execute(() -> LyricsCache.put(appCtx, title, artist,
								new LyricsCache.Entry(providerKey, type, lyrics, ttmlLyrics, appleJson, System.currentTimeMillis())));
						viewerViewModel.setPayload(title, artist, type, lyrics, ttmlLyrics, appleJson, providerKey);
						showLyricsContent(type, lyrics, ttmlLyrics, appleJson, providerKey);
					}

					@Override
					public void onAllFailed(String lastError, boolean noLyricsOnly) {
						if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
						// Last-resort local fallback if user had local lyrics on file
						if (LocalUtils.isLocalAudioFilePath(filePath)) {
							final Context appCtx = getApplicationContext();
							ioExecutor.execute(() -> {
								String local = LocalUtils.readSidecarOrEmbeddedLyrics(appCtx, filePath);
								runOnUiThread(() -> {
									if (gen != fetchGeneration.get() || isDestroyed() || isFinishing()) return;
									if (!local.trim().isEmpty()) {
										viewerViewModel.setPayload(title, artist, "", local, "", "", "local");
										showLyricsContent("", local, "", "", "local");
									} else {
										showError(noLyricsOnly ? getString(R.string.no_lyrics_found_label) : lastError);
									}
								});
							});
						} else {
							showError(noLyricsOnly ? getString(R.string.no_lyrics_found_label) : lastError);
						}
					}
				});
	}

	private void showLyricsContent(String type, String lyrics, String ttmlLyrics,
								   String appleJson, @Nullable String sourceKey) {
		binding.loadingContainer.setVisibility(View.GONE);
		binding.errorContainer.setVisibility(View.GONE);
		binding.lyricsRecycler.setVisibility(View.VISIBLE);
		binding.translationsButton.setVisibility(View.VISIBLE);
		updateTranslateButtonState();
		displayLyrics(type, lyrics, ttmlLyrics, appleJson, sourceKey);
	}

	private void showError(String message) {
		runOnUiThread(() -> {
			if (isDestroyed() || isFinishing()) return;
			dismissTranslationsPopup();
			binding.loadingContainer.setVisibility(View.GONE);
			binding.lyricsRecycler.setVisibility(View.GONE);
			binding.translationsButton.setVisibility(View.GONE);
			binding.errorContainer.setVisibility(View.VISIBLE);
			binding.errorMessage.setText(message != null && !message.isEmpty()
					? message : getString(R.string.no_lyrics_found_label));
		});
	}

	private String formatProviderAttribution(@Nullable String sourceKey, boolean hasAppleJson) {
		String key = sourceKey != null ? sourceKey.trim() : "";
		if ("local".equalsIgnoreCase(key)) {
			return getString(R.string.lyrics_provided_local);
		}
		if (!key.isEmpty() && !"cache".equalsIgnoreCase(key)) {
			String displayName = ProviderRouter.getDisplayName(key);
			if (displayName != null && !displayName.trim().isEmpty()) {
				return getString(R.string.lyrics_provided_by, displayName.trim());
			}
		}
		if (hasAppleJson) {
			return getString(R.string.lyrics_provided_by, ProviderRouter.getDisplayName("am"));
		}
		return "";
	}

	private void displayLyrics(String type, String lyrics, String ttmlLyrics,
							   String appleJson, @Nullable String sourceKey) {
		boolean hasAppleJson = appleJson != null && !appleJson.trim().isEmpty();
		boolean hasTtml = ttmlLyrics != null && !ttmlLyrics.trim().isEmpty();

		if (hasAppleJson) {
			lines = SyncedLyricsParser.parseAppleJson(appleJson);
			if (hasTtml && (!hasAnyRomanization(lines) || !hasAnyTranslation(lines))) {
				mergeNativeTtmlSecondaryLines(lines, SyncedLyricsParser.parseTtml(ttmlLyrics));
			}
		} else if (hasTtml) {
			lines = SyncedLyricsParser.parseTtml(ttmlLyrics);
		} else {
			lines = SyncedLyricsParser.parseAuto(lyrics);
		}
		if (lines == null) {
			lines = new ArrayList<>();
		}
		timed = SyncedLyricsParser.hasAnyTimedLine(lines);

		String writers = hasAppleJson ? SyncedLyricsParser.parseAppleSongwriters(appleJson) : "";
		String providerAttribution = formatProviderAttribution(sourceKey, hasAppleJson);
		if (!writers.isEmpty() || !providerAttribution.isEmpty()) {
			lines = new ArrayList<>(lines);
			lines.add(SyncedLyricLine.credits(
					writers.isEmpty() ? "" : getString(R.string.lyrics_written_by_prefix),
					writers,
					providerAttribution));
		}

		adapter = new SyncedLyricsAdapter(lines, COLOR_SUNG, COLOR_DIM, COLOR_SUNG_BG, (line, position) -> {
			if (controller != null && line.isTimed()) {
				// Apple Music K.a(): tapping a line immediately resumes auto-scroll,
				// suppresses bg-vocal offset if non-adjacent, and seeks right to the tapped line.
				SortedSet<Integer> curActive = adapter != null ? adapter.activeLinesSnapshot() : new TreeSet<>();
				if (curActive.isEmpty() || position < curActive.first() || position > curActive.last() + 1) {
					applyBgCompensation = false;
				}
				forceAutoScroll = true;
				userScrolledAway = false;
				dotsLookaheadActive = false;
				if (adapter != null) {
					if (adapter.hasDynamicDots()) {
						itemAnimator.skipNextCustomRemoveDelay();
					}
					adapter.setUserScrolledAway(false);
					adapter.setBlurSuppressedForScroll(false);
					adapter.allowNextBackwardActivation();
				}
				long lyricTarget = line.startMs;
				long playerSeekTarget = Math.max(0L, lyricTarget - currentTrackOffsetMs);
				long effectiveTarget = Math.max(0L, playerSeekTarget + currentTrackOffsetMs);
				pendingSeekTargetMs = playerSeekTarget;
				pendingSeekUntilElapsedMs = SystemClock.elapsedRealtime() + 450L;
				monotonicPositionMs = playerSeekTarget;
				resyncOnNextPlaybackTick = false;
				lastRealPosMs = effectiveTarget;
				lastActivationPosMs = effectiveTarget + DEFAULT_LINE_LEAD_MS;
				nextActivationBoundaryMs = Long.MIN_VALUE;
				controller.getTransportControls().seekTo(playerSeekTarget);
				layoutManager.requestLineMoveAnimations();
				runActivationPass(effectiveTarget, effectiveTarget + DEFAULT_LINE_LEAD_MS, true);
				if (adapter != null) {
					adapter.bindProgress(binding.lyricsRecycler, effectiveTarget);
				}
			}
		});
		adapter.setSecondaryDisplayOptions(showPronunciation, showTranslation);
		adapter.setPaused(!isPlaying());
		if (!timed) adapter.setStaticMode(true);
		applyLyricsCustomization(false);
		int recyclerH = binding.lyricsRecycler.getHeight();
		if (recyclerH <= 0) {
			recyclerH = binding.lyricsStage.getHeight();
		}
		if (recyclerH > 0) {
			int textPadTop = getResources().getDimensionPixelSize(R.dimen.lyrics_text_padding_top);
			int minAnchor = getResources().getDimensionPixelSize(R.dimen.lyrics_active_line_top_offset);
			spacingDecoration.configureViewport(recyclerH, textPadTop, minAnchor, !timed);
		}
		binding.lyricsRecycler.setAdapter(adapter);
		binding.lyricsRecycler.invalidateItemDecorations();
		itemAnimator.setFocusedPosition(-1);
		layoutManager.scrollToPositionWithOffset(0, 0);
		applySecondaryOptionsAndEnrich();

		timeProcessor = new LyricsTimeProcessor(lines);
		currentTrackOffsetMs = AppPreferences.getTrackLyricsOffsetMs(this, currentTitle, currentArtist);
		nextActivationBoundaryMs = Long.MIN_VALUE;
		monotonicPositionMs = Long.MIN_VALUE;
		lastPlaybackUpdateTimeMs = Long.MIN_VALUE;
		lastPlaybackBasePosMs = Long.MIN_VALUE;
		lastPlaybackStateCode = PlaybackState.STATE_NONE;
		resyncOnNextPlaybackTick = false;
		lastRealPosMs = Long.MIN_VALUE;
		lastActivationPosMs = Long.MIN_VALUE;
		pendingSeekTargetMs = Long.MIN_VALUE;
		pendingSeekUntilElapsedMs = 0L;
		lastScrollPos = -1;
		lastFocusPos = -1;
		lastActiveLines = new TreeSet<>();
		lastReducedActive = new TreeSet<>();
		forceAutoScroll = true;
		userScrolledAway = false;
		applyBgCompensation = true;
		dotsLookaheadActive = false;
		long baseDur = AppPreferences.getLyricsAnimDurationMs(this);
		itemAnimator.setMoveDuration(baseDur);
		adapter.setMoveDurationMs(baseDur);

		updateKeepScreenOn();
		if (layoutManager != null) layoutManager.setScrollEnabled(true);
		if (timed && controller != null) {
			updateSync();
			if (isPlaying()) {
				startTicker();
			}
		}
	}

	private void startTicker() {
		ticker.removeCallbacks(tick);
		tickerRunning = true;
		ticker.post(tick);
	}

	private void stopTicker() {
		tickerRunning = false;
		ticker.removeCallbacks(tick);
	}

	private boolean isPlaying() {
		if (controller == null) return false;
		PlaybackState ps = controller.getPlaybackState();
		return ps != null && ps.getState() == PlaybackState.STATE_PLAYING;
	}

	private void updateKeepScreenOn() {
		if (timed && isPlaying() && AppPreferences.isLyricsKeepScreenOn(this)) {
			getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		} else {
			getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		}
	}

	@Override
	public boolean dispatchTouchEvent(MotionEvent ev) {
		if (ev != null) {
			int action = ev.getActionMasked();
			if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
				isFingerDown = false;
			}
		}
		return super.dispatchTouchEvent(ev);
	}

	@Override
	protected void onResume() {
		super.onResume();
		binding.lyricsBackground.c(!AppPreferences.isLyricsBgAnimated(this));
		if (controller != null) {
			controller.registerCallback(controllerCallback);
			MediaMetadata metadata = controller.getMetadata();
			if (metadata != null) {
				updateArtwork(metadata);
				String title = ProviderUtils.cleanMediaTitle(metadata.getString(MediaMetadata.METADATA_KEY_TITLE));
				String artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST);
				if (title != null && !title.isEmpty()) {
					String safeArtist = artist != null ? artist : "";
					if (!Objects.equals(title, currentTitle) || !Objects.equals(safeArtist, currentArtist)) {
						currentTitle = title;
						currentArtist = safeArtist;
						currentFilePath = "";
						binding.headerTitle.setText(currentTitle);
						binding.headerArtist.setText(currentArtist);
						loadLyrics(currentTitle, currentArtist, false);
					}
				}
			}
		}
		updateKeepScreenOn();
		if (layoutManager != null) layoutManager.setScrollEnabled(true);
		if (timed && controller != null) {
			forceAutoScroll = true;
			resyncOnNextPlaybackTick = true;
			if (adapter != null) adapter.setPaused(!isPlaying());
			updateSync();
			if (isPlaying()) startTicker();
		}
	}

	@Override
	protected void onPause() {
		super.onPause();
		stopTicker();
		getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
		binding.lyricsBackground.c(true);
		if (controller != null) controller.unregisterCallback(controllerCallback);
	}

	@Override
	protected void onDestroy() {
		dismissTranslationsPopup();
		fetchGeneration.incrementAndGet();
		HttpClient.cancelByTag("lyrics_view");
		stopTicker();
		if (binding != null) {
			binding.lyricsRecycler.setAdapter(null);
		}
		ioExecutor.shutdownNow();
		super.onDestroy();
	}

	private static void mergeNativeTtmlSecondaryLines(List<SyncedLyricLine> target,
													  List<SyncedLyricLine> fromTtml) {
		if (target == null || fromTtml == null || target.isEmpty() || fromTtml.isEmpty()) return;
		java.util.Map<String, SyncedLyricLine> byKey = new java.util.LinkedHashMap<>();
		for (SyncedLyricLine src : fromTtml) {
			if (src != null && src.key != null && !src.key.isEmpty()) {
				byKey.put(src.key, src);
			}
		}
		for (int i = 0; i < target.size(); i++) {
			SyncedLyricLine dst = target.get(i);
			if (dst == null || dst.isCredits || dst.isDots) continue;
			SyncedLyricLine src = (dst.key != null && !dst.key.isEmpty()) ? byKey.get(dst.key) : null;
			if (src == null && i < fromTtml.size()) src = fromTtml.get(i);
			if (src == null) continue;
			if ((dst.pronunciationWords == null || dst.pronunciationWords.isEmpty())
					&& src.pronunciationWords != null && !src.pronunciationWords.isEmpty()) {
				dst.pronunciationWords = src.pronunciationWords;
				dst.pronunciationRtlText = src.pronunciationRtlText;
			}
			if ((dst.bgPronunciationWords == null || dst.bgPronunciationWords.isEmpty())
					&& src.bgPronunciationWords != null && !src.bgPronunciationWords.isEmpty()) {
				dst.bgPronunciationWords = src.bgPronunciationWords;
				dst.bgPronunciationRtlText = src.bgPronunciationRtlText;
			}
			if ((dst.romanization == null || dst.romanization.isEmpty())
					&& src.romanization != null && !src.romanization.isEmpty()) {
				dst.romanization = src.romanization;
				dst.pronunciationRtlText = src.pronunciationRtlText;
			}
			if ((dst.translation == null || dst.translation.isEmpty())
					&& src.translation != null && !src.translation.isEmpty()) {
				dst.translation = src.translation;
				dst.translationRtlText = src.translationRtlText;
			}
			if ((dst.bgTranslation == null || dst.bgTranslation.isEmpty())
					&& src.bgTranslation != null && !src.bgTranslation.isEmpty()) {
				dst.bgTranslation = src.bgTranslation;
				dst.bgTranslationRtlText = src.bgTranslationRtlText;
			}
		}
	}

	private void updateArtwork(MediaMetadata metadata) {
		Bitmap art = null;
		if (metadata != null) {
			art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
			if (art == null) art = metadata.getBitmap(MediaMetadata.METADATA_KEY_ART);
			if (art == null) art = metadata.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
		}
		binding.lyricsBackground.setArtwork(art != null ? art : LyricsBackgroundLayerView.a0);
		if (binding.headerArt != null) {
			if (art != null) {
				binding.headerArt.setImageBitmap(art);
			} else {
				binding.headerArt.setImageResource(R.drawable.placeholder_small);
			}
		}
	}

	private void updateSync() {
		if (adapter == null || lines == null || lines.isEmpty()) return;
		PlaybackState ps = controller != null ? controller.getPlaybackState() : null;
		boolean stateSnapshotChanged = false;
		if (ps != null) {
			long updTime = ps.getLastPositionUpdateTime();
			long basePos = ps.getPosition();
			int code = ps.getState();
			if (updTime != lastPlaybackUpdateTimeMs
					|| basePos != lastPlaybackBasePosMs
					|| code != lastPlaybackStateCode) {
				stateSnapshotChanged = lastPlaybackUpdateTimeMs != Long.MIN_VALUE;
				lastPlaybackUpdateTimeMs = updTime;
				lastPlaybackBasePosMs = basePos;
				lastPlaybackStateCode = code;
			}
		}

		long rawPos = estimatePosition(ps);

		// While a tap-to-seek is settling on the remote MediaController, ignore stale pre-seek
		// playback positions for up to 450ms so lyrics never bounce back to the old line.
		if (pendingSeekTargetMs != Long.MIN_VALUE) {
			if (Math.abs(rawPos - pendingSeekTargetMs) <= 1000L
					|| SystemClock.elapsedRealtime() >= pendingSeekUntilElapsedMs) {
				pendingSeekTargetMs = Long.MIN_VALUE;
				pendingSeekUntilElapsedMs = 0L;
			} else {
				return;
			}
		}

		if (monotonicPositionMs == Long.MIN_VALUE) {
			monotonicPositionMs = rawPos;
		} else if (Math.abs(rawPos - monotonicPositionMs) > EXTERNAL_SEEK_THRESHOLD_MS) {
			// External seek (media notification / player scrub): allow jump and resume auto-scroll.
			monotonicPositionMs = rawPos;
			forceAutoScroll = true;
			applyBgCompensation = false;
			if (adapter.hasDynamicDots()) {
				itemAnimator.skipNextCustomRemoveDelay();
			}
			adapter.allowNextBackwardActivation();
		} else if ((stateSnapshotChanged || resyncOnNextPlaybackTick) && rawPos < monotonicPositionMs) {
			// A fresh PlaybackState arrived from the media player correcting extrapolated drift
			// (e.g., buffering delay or audio pipeline start latency). Ignore tiny heartbeat jitter
			// <= 220ms, but immediately resync when the player pulls the clock back further.
			long driftBehind = monotonicPositionMs - rawPos;
			if (driftBehind > STATE_CORRECTION_THRESHOLD_MS) {
				monotonicPositionMs = rawPos;
				nextActivationBoundaryMs = Long.MIN_VALUE;
				lastActivationPosMs = Long.MIN_VALUE;
				if (driftBehind > 450L) {
					applyBgCompensation = false;
					if (adapter.hasDynamicDots()) {
						itemAnimator.skipNextCustomRemoveDelay();
					}
					adapter.allowNextBackwardActivation();
				}
			}
		} else if (rawPos > monotonicPositionMs) {
			monotonicPositionMs = rawPos;
		}
		resyncOnNextPlaybackTick = false;
		long pos = Math.max(0L, monotonicPositionMs + currentTrackOffsetMs);

		// Apple Music (A$l + PlayerLyricsViewFragment.smali:12745):
		// Fixed -500ms lookahead for normal lines, shifting to -1300ms while instrumental dots are
		// active so the 1000ms dots removal completes 300ms before the next line begins.
		// Track real playback position separately so lead changes NEVER trigger a fake backward seek!
		boolean seekedBackward = lastRealPosMs != Long.MIN_VALUE && pos < lastRealPosMs;
		lastRealPosMs = pos;

		long effectiveLeadMs = dotsLookaheadActive ? DOTS_LINE_LEAD_MS : DEFAULT_LINE_LEAD_MS;
		long activationPos = pos + effectiveLeadMs;
		if (!seekedBackward && lastActivationPosMs != Long.MIN_VALUE && activationPos < lastActivationPosMs) {
			activationPos = lastActivationPosMs;
		}

		boolean forced = nextActivationBoundaryMs == Long.MIN_VALUE;
		boolean crossedBoundary = activationPos >= nextActivationBoundaryMs;
		if (forced || seekedBackward || crossedBoundary) {
			lastActivationPosMs = activationPos;
			runActivationPass(pos, activationPos, seekedBackward);
		}

		adapter.bindProgress(binding.lyricsRecycler, pos);
	}

	private void runActivationPass(long realPos, long activationPos, boolean seekedBackward) {
		LyricsTimeProcessor.Result result = timeProcessor.process(activationPos);
		TreeSet<Integer> active = result.activeLines;
		boolean playing = isPlaying();

		// Dynamic move duration & synchronized lookahead for word-synced tracks (Apple $f:205-430)
		if (!active.isEmpty() && adapter.hasAnyWordTimedLine() && !dotsLookaheadActive) {
			updateDynamicMoveDuration(active.last());
		}

		SyncedLyricLine dynamicDots = null;
		int dynamicDotsBefore = RecyclerView.NO_POSITION;
		if (active.isEmpty() && !itemAnimator.isRemovingCustomItem()) {
			SyncedLyricLine previous = null;
			long maxPrevEndMs = Long.MIN_VALUE;
			for (int i = 0; i < lines.size(); i++) {
				SyncedLyricLine line = lines.get(i);
				if (line == null || line.isCredits || line.startMs < 0) continue;
				// Compare against activationPos (same timeline as timeProcessor.process(activationPos))
				// so short lines right before an interlude never cause dots to spawn before the wrong line!
				if (line.startMs >= activationPos) {
					long remainingToNext = line.startMs - realPos;
					long totalGap = previous != null
							? (line.startMs - maxPrevEndMs)
							: line.startMs;
					long minGap = previous != null ? DOT_MIN_GAP_MS : DOT_INTRO_MIN_GAP_MS;
					boolean keepExisting = adapter.hasDynamicDots()
							&& adapter.dynamicDotsAdapterPosition() == i;
					if (keepExisting) {
						dynamicDots = adapter.getDynamicDotsLine();
						dynamicDotsBefore = i;
					} else if (totalGap >= minGap && remainingToNext >= 2500L) {
						long dotStart = previous != null
								? Math.min(realPos, maxPrevEndMs)
								: (realPos < 1500L ? 0L : realPos);
						// Apple Music (A.smali:22502): align instrumental dots to the UPCOMING line.
						dynamicDots = SyncedLyricLine.dots(dotStart, line.startMs, line);
						dynamicDotsBefore = i;
					}
					break;
				}
				previous = line;
				long end = line.effectiveEndMs();
				if (maxPrevEndMs == Long.MIN_VALUE || end > maxPrevEndMs) {
					maxPrevEndMs = end;
				}
			}
		} else if (!playing && adapter.hasDynamicDots() && !forceAutoScroll && !seekedBackward) {
			// Apple Music A.P:5946 (PAUSE_REQUESTED): keep dots intact while paused,
			// unless the user explicitly tapped a line, seeked, or adjusted timing offset.
			return;
		}

		boolean hadDots = adapter.hasDynamicDots();
		if (hadDots && dynamicDots != null
				&& dynamicDotsBefore != adapter.dynamicDotsAdapterPosition()) {
			// Moving dots to a different gap (e.g. seek): dismiss old dots immediately so two
			// dots ViewHolders can never coexist or corrupt RecyclerView positions.
			itemAnimator.skipNextCustomRemoveDelay();
		}
		boolean animateDotsInsert = binding.lyricsRecycler.isLaidOut()
				&& binding.lyricsRecycler.getChildCount() > 0;
		adapter.setDynamicDots(dynamicDots, dynamicDotsBefore, animateDotsInsert);
		boolean hasDotsNow = adapter.hasDynamicDots();
		// Update dotsLookaheadActive immediately (never wait for onRemoveFinished, which may not
		// fire if dots were scrolled off-screen, and previously left -1300ms lookahead active
		// during the 1000ms exit causing premature next-line activation and duplicate dots!).
		dotsLookaheadActive = hasDotsNow;
		nextActivationBoundaryMs = result.nextBoundaryMs;

		SortedSet<Integer> prevReduced = new TreeSet<>(lastReducedActive);
		lastActiveLines = active;
		adapter.setActiveLines(active);
		SortedSet<Integer> reducedActive = adapter.activeLinesSnapshot();
		lastReducedActive = new TreeSet<>(reducedActive);

		if (hasDotsNow) {
			int dotsPos = adapter.dynamicDotsAdapterPosition();
			if (!hadDots || dotsPos != lastScrollPos || forceAutoScroll) {
				scrollToActiveLines(dotsPos, dotsPos, prevReduced);
			}
			return;
		}

		if (reducedActive.isEmpty()) {
			lastScrollPos = -1;
			lastFocusPos = -1;
			itemAnimator.setFocusedPosition(-1);
			return;
		}

		// Exact Apple Music focus/scroll selection (V0.P / A.P:6220-6650):
		// - If reducedActive is a subset of prevReduced AND the first active line is already
		//   anchored at lastScrollPos (e.g. second duet line ended while first continues),
		//   do NOT trigger a redundant scroll. If the earlier line ended and a later line is
		//   now first, scroll it cleanly up to the top anchor!
		int firstAdapterPos = adapter.adapterPositionForRealIndex(reducedActive.first());
		if (prevReduced.containsAll(reducedActive) && firstAdapterPos == lastScrollPos && !forceAutoScroll) {
			return;
		}

		boolean contiguous = (reducedActive.last() - reducedActive.first()) == (reducedActive.size() - 1);
		boolean overlapsPrev = false;
		for (Integer id : reducedActive) {
			if (prevReduced.contains(id)) {
				overlapsPrev = true;
				break;
			}
		}
		int scrollReal;
		int focusReal;
		if (overlapsPrev && !prevReduced.isEmpty()
				&& reducedActive.last() > prevReduced.last() && !contiguous) {
			// Non-contiguous jump
			scrollReal = reducedActive.last();
			focusReal = reducedActive.last();
		} else {
			// Normal advance or contiguous overlap: anchor first active at top, set focus to last
			// active so all active lines glide together (0ms delay) and lines below cascade!
			scrollReal = reducedActive.first();
			focusReal = reducedActive.last();
		}

		int scrollPos = adapter.adapterPositionForRealIndex(scrollReal);
		int focusPos = adapter.adapterPositionForRealIndex(focusReal);
		if (!forceAutoScroll && !seekedBackward && !hadDots
				&& lastScrollPos >= 0 && scrollPos >= 0 && scrollPos < lastScrollPos) {
			scrollPos = lastScrollPos;
		}
		if (scrollPos >= 0) {
			scrollToActiveLines(scrollPos, focusPos >= 0 ? focusPos : scrollPos, prevReduced);
		}
	}

	private void updateDynamicMoveDuration(int lastActiveRealIndex) {
		if (lines == null || lastActiveRealIndex < 0 || lastActiveRealIndex >= lines.size()) return;
		SyncedLyricLine cur = lines.get(lastActiveRealIndex);
		if (cur == null || cur.isCredits || cur.isDots) return;
		SyncedLyricLine next = null;
		for (int i = lastActiveRealIndex + 1; i < lines.size(); i++) {
			SyncedLyricLine cand = lines.get(i);
			if (cand != null && !cand.isCredits && !cand.isDots && cand.startMs >= 0) {
				next = cand;
				break;
			}
		}
		long baseDur = AppPreferences.getLyricsAnimDurationMs(this);
		float minDur = baseDur * (480f / 750f);
		long gap = next != null ? (next.startMs - cur.effectiveEndMs()) : 750L;
		long clamped = Math.max(200L, Math.min(750L, gap));
		float t = (clamped - 200f) / 550f;
		long dur = Math.round(minDur + t * (baseDur - minDur));
		if (dur != itemAnimator.getMoveDuration()) {
			itemAnimator.setMoveDuration(dur);
			if (adapter != null) adapter.setMoveDurationMs(dur);
		}
	}

	/**
	 * Exact Apple Music {@code K.b(scrollPos, focusPos)} gate + scroll execution:
	 * pauses auto-scroll cleanly while user browses off-screen (no snap-back timer!), resumes
	 * automatically when playback reaches a visible line, on tap, or on external seek.
	 */
	private void scrollToActiveLines(int scrollPos, int focusPos,
									 @Nullable SortedSet<Integer> prevReduced) {
		if (scrollPos < 0) return;
		boolean canAutoScroll = forceAutoScroll
				|| (recyclerScrollState == RecyclerView.SCROLL_STATE_IDLE
				&& !isFingerDown
				&& (!userScrolledAway || isPositionVisible(scrollPos)));
		int prevScroll = lastScrollPos;
		lastScrollPos = scrollPos;
		lastFocusPos = focusPos;

		if (!canAutoScroll) {
			return;
		}

		boolean wasForced = forceAutoScroll;
		forceAutoScroll = wasForced && !isPositionVisible(scrollPos);
		userScrolledAway = false;
		if (adapter != null) {
			adapter.setUserScrolledAway(false);
			adapter.setBlurSuppressedForScroll(false);
		}

		itemAnimator.setFocusedPosition(focusPos);
		// If the top anchor line has not changed (e.g. overlapping line i+1 activated while
		// line i remains anchored at top) and no forced recenter was requested, avoid calling
		// scrollToPositionWithOffset() so RecyclerView never triggers spurious item animations.
		if (scrollPos == prevScroll && !wasForced && isPositionVisible(scrollPos)) {
			return;
		}
		centerLine(scrollPos, prevScroll, prevReduced);
	}

	private boolean isPositionVisible(int adapterPos) {
		if (adapterPos < 0 || layoutManager == null) return false;
		int first = layoutManager.findFirstVisibleItemPosition();
		int last = layoutManager.findLastVisibleItemPosition();
		return first != RecyclerView.NO_POSITION && adapterPos >= first && adapterPos <= last;
	}

	private boolean isDotsVisible() {
		if (adapter == null || !adapter.hasDynamicDots()) return false;
		return isPositionVisible(adapter.dynamicDotsAdapterPosition());
	}

	private long estimatePosition(@Nullable PlaybackState ps) {
		if (ps == null) return 0L;
		long pos = ps.getPosition();
		if (pos < 0L) pos = 0L;
		if (ps.getState() == PlaybackState.STATE_PLAYING) {
			long lastUpdate = ps.getLastPositionUpdateTime();
			float speed = ps.getPlaybackSpeed();
			if (lastUpdate > 0L && speed > 0f) {
				long elapsed = Math.max(0L, SystemClock.elapsedRealtime() - lastUpdate);
				pos += Math.round(elapsed * speed);
			}
		}
		return Math.max(0L, pos);
	}

	private void centerLine(int index, int prevScrollPos,
							@Nullable SortedSet<Integer> prevReduced) {
		if (index < 0) return;
		int recyclerHeight = binding.lyricsRecycler.getHeight();
		if (recyclerHeight <= 0) {
			recyclerHeight = binding.lyricsStage.getHeight();
		}
		if (recyclerHeight <= 0) {
			layoutManager.scrollToPositionWithOffset(index, 0);
			return;
		}

		int textPadTop = getResources().getDimensionPixelSize(R.dimen.lyrics_text_padding_top);
		int minAnchor = getResources().getDimensionPixelSize(R.dimen.lyrics_active_line_top_offset);
		float anchorFrac = AppPreferences.getLyricsAnchorPercent(this) / 100f;
		int baseOffset = Math.max(minAnchor, Math.round(recyclerHeight * anchorFrac) - textPadTop);
		// Item 0 already carries baseOffset as its top ItemDecoration margin (LyricsLineSpacingDecoration),
		// so offset=0 lands Item 0 at the exact same pixel Y as Items 1..N with offset=baseOffset.
		int offset = (index == 0) ? 0 : baseOffset;

		// Apple Music K.smali:449-504 (L0 + M0 guard): compensate for the immediately
		// preceding line's collapsing background vocals for BOTH normal lines (including after
		// overlapping lines) AND instrumental dots. LinearLayoutManager anchors on prevView while
		// prevView.bottom > 0, so prevView shrinking by bgHeight pulls `index` up by bgHeight.
		if (!applyBgCompensation) {
			applyBgCompensation = true;
		} else if (adapter != null && index != prevScrollPos && index > 0) {
			int prevReal = adapter.realIndexForAdapterPosition(index - 1);
			if (prevReal >= 0 && !adapter.isLineActive(prevReal)) {
				View prevView = layoutManager.findViewByPosition(index - 1);
				if (prevView != null && prevView.getBottom() > 0) {
					View bgView = prevView.findViewById(R.id.bg_line_flexbox);
					int bgHeight = (bgView != null && bgView.getVisibility() == View.VISIBLE)
							? bgView.getHeight() : 0;
					if (bgHeight <= 0 && prevReduced != null && prevReduced.contains(prevReal)) {
						bgHeight = adapter.backgroundVocalHeight(prevReal);
					}
					if (bgHeight > 0) {
						offset += bgHeight;
					}
				}
			}
		}

		binding.lyricsRecycler.setVerticalScrollBarEnabled(false);
		layoutManager.scrollToPositionWithOffset(index, offset);
	}
}
