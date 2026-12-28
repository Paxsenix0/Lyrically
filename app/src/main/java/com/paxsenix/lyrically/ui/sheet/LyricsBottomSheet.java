package com.paxsenix.lyrically.ui.sheet;

import android.app.Dialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.snackbar.Snackbar;
import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.BottomSheetLyricsBinding;
import com.paxsenix.lyrically.ui.activity.LyricsEditorImportActivity;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public class LyricsBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "LyricsBottomSheet";

	private static final String ARG_TRACK_NAME = "trackName";
	private static final String ARG_AUTHOR_NAME = "authorName";
	private static final String ARG_RESULT_FILE_NAME = "resultFileName";
	private static final String ARG_TRACK_ID = "trackId";
	private static final String ARG_TYPE = "type";
	private static final String ARG_LYRICS = "lyrics";
	private static final String ARG_SOURCE_KEY = "sourceKey";
	private static final String ARG_LOADING = "loading";

	private static final String TYPE_SYLLABLE = "Syllable";
	private static final String TYPE_SYNCED = "Synced";
	private static final String TYPE_UNSYNCED = "Unsynced";

	private static final String ACTION_COPY = "Copy";
	private static final String ACTION_DOWNLOAD = "Download";
	private static final String ACTION_EMBED = "Embed";

	private static final String PREFS_NAME = "theme";
	private static final String KEY_SAVE_ACTION = "lyricsSaveAction";
	private static final String KEY_RENDER_TYPE = "lyricsRenderType";

	public static LyricsBottomSheet newInstance(String trackName, String authorName, String resultFileName, String trackId, String type, String lyrics, String ttmLyrics, String sourceKey) {
		LyricsBottomSheet sheet = new LyricsBottomSheet();
		Bundle args = new Bundle();
		args.putString(ARG_TRACK_NAME, trackName);
		args.putString(ARG_AUTHOR_NAME, authorName);
		args.putString(ARG_RESULT_FILE_NAME, resultFileName);
		args.putString(ARG_TRACK_ID, trackId);
		args.putString(ARG_TYPE, type);
		args.putString(ARG_LYRICS, lyrics);
		args.putString("ttmLyrics", ttmLyrics);
		args.putString(ARG_SOURCE_KEY, sourceKey);
		args.putBoolean(ARG_LOADING, false);
		sheet.setArguments(args);
		return sheet;
	}

	public static LyricsBottomSheet newLoadingInstance(String trackName, String authorName, String resultFileName, String trackId, String sourceKey) {
		LyricsBottomSheet sheet = new LyricsBottomSheet();
		Bundle args = new Bundle();
		args.putString(ARG_TRACK_NAME, trackName);
		args.putString(ARG_AUTHOR_NAME, authorName);
		args.putString(ARG_RESULT_FILE_NAME, resultFileName);
		args.putString(ARG_TRACK_ID, trackId);
		args.putString(ARG_TYPE, "");
		args.putString(ARG_LYRICS, "");
		args.putString(ARG_SOURCE_KEY, sourceKey);
		args.putBoolean(ARG_LOADING, true);
		sheet.setArguments(args);
		return sheet;
	}

	@Nullable
	private BottomSheetLyricsBinding binding;

	private String trackName;
	private String authorName;
	private String resultFileName;
	private String trackId;

	private String originalType;
	private String originalLyrics;
	private String sourceKey;
	private String ttmlLyrics = "";

	private boolean showingTtml = false;
	private boolean pendingDismiss = false;
	private boolean dismissed = false;
	private String currentRenderType;
	private String currentAction = ACTION_COPY;
	private int currentOffsetMs = 0;
	private String renderedBaseLyrics = "";

	@Nullable
	private String matchedLocalAudioPath = null;
	private boolean localMatchResolved = false;
	private final AtomicInteger localMatchGeneration = new AtomicInteger(0);
	private final AtomicInteger processGeneration = new AtomicInteger(0);

	@Nullable
	private SharedPreferences prefs;

	private final ExecutorService parseExecutor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	private final androidx.activity.result.ActivityResultLauncher<String> legacyWriteLauncher =
			registerForActivityResult(
					new androidx.activity.result.contract.ActivityResultContracts.RequestPermission(),
					granted -> {
						if (Boolean.TRUE.equals(granted) && binding != null && isAdded()) {
							handleSaveAction();
						}
					});

	private int colorSurfaceContainer;
	private int colorSurfaceBright;
	private int colorSurfaceContainerHighest;
	private int colorSecondaryContainer;
	private int colorOnSecondaryContainer;
	private int colorPrimaryContainer;
	private int colorOnPrimaryContainer;
	private int colorOnSurfaceVariant;
	private int systemNavBarBottomInset = 0;

	@NonNull
	@Override
	public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
		BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
		dialog.setOnShowListener(d -> {
			BottomSheetDialog bsd = (BottomSheetDialog) d;
			FrameLayout sheet = bsd.findViewById(com.google.android.material.R.id.design_bottom_sheet);
			if (sheet != null) {
				BottomSheetBehavior<FrameLayout> behavior = BottomSheetBehavior.from(sheet);
				behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
					@Override
					public void onStateChanged(@NonNull View bottomSheet, int newState) {
						repositionFloatingEditButton();
					}

					@Override
					public void onSlide(@NonNull View bottomSheet, float slideOffset) {
						repositionFloatingEditButton();
					}
				});
			}
			repositionFloatingEditButton();
		});
		return dialog;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		LayoutInflater activityInflater = inflater.cloneInContext(requireActivity());
		binding = BottomSheetLyricsBinding.inflate(activityInflater, container, false);
		return binding.getRoot();
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		if (pendingDismiss) {
			dismissAllowingStateLoss();
			return;
		}
		Bundle args = requireArguments();
		trackName = args.getString(ARG_TRACK_NAME, "");
		authorName = args.getString(ARG_AUTHOR_NAME, "");
		resultFileName = args.getString(ARG_RESULT_FILE_NAME, "");
		trackId = args.getString(ARG_TRACK_ID, "");
		originalType = nonNull(args.getString(ARG_TYPE, ""));
		originalLyrics = nonNull(args.getString(ARG_LYRICS, ""));
		ttmlLyrics = nonNull(args.getString("ttmLyrics", ""));
		sourceKey = nonNull(args.getString(ARG_SOURCE_KEY, ""));
		boolean loading = args.getBoolean(ARG_LOADING, false);
		currentRenderType = originalType;
		currentOffsetMs = LyricsFormatUtils.extractOffsetMs(originalLyrics);

		Context context = requireContext();
		prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		currentAction = prefs.getString(KEY_SAVE_ACTION, ACTION_COPY);

		colorSurfaceContainer = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainer, -1);
		colorSurfaceBright = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceBright, colorSurfaceContainer);
		colorSurfaceContainerHighest = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSurfaceContainerHighest, colorSurfaceContainer);
		colorSecondaryContainer = MaterialColors.getColor(context, com.google.android.material.R.attr.colorSecondaryContainer, colorSurfaceContainerHighest);
		colorOnSecondaryContainer = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSecondaryContainer, -1);
		colorPrimaryContainer = MaterialColors.getColor(context, com.google.android.material.R.attr.colorPrimaryContainer, colorSecondaryContainer);
		colorOnPrimaryContainer = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnPrimaryContainer, -1);
		colorOnSurfaceVariant = MaterialColors.getColor(context, com.google.android.material.R.attr.colorOnSurfaceVariant, -1);

		applySurfaceBackgrounds();
		binding.lrcTv.setTextIsSelectable(true);
		removeScrollBar(binding.vscroll1);

		binding.copyTv.setOnClickListener(v -> handleSaveAction());
		binding.type.setOnClickListener(v -> showRenderTypeMenu());
		binding.formats.setOnClickListener(v -> showFormatsMenu());
		binding.saveAs.setOnClickListener(v -> showSaveAsMenu());

		binding.offsetButton.setOnClickListener(v -> toggleOffsetControls());
		binding.offsetMinus100.setOnClickListener(v -> adjustOffset(-100));
		binding.offsetPlus100.setOnClickListener(v -> adjustOffset(100));
		binding.offsetReset.setOnClickListener(v -> setOffsetMs(0));

		ExpressiveMotion.attachSpringPress(binding.editLyricsButton);
		binding.editLyricsButton.setOnClickListener(v -> openLyricsEditor());

		ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, insets) -> {
			Insets nav = insets.getInsets(WindowInsetsCompat.Type.navigationBars());
			systemNavBarBottomInset = nav.bottom;
			repositionFloatingEditButton();
			return insets;
		});
		binding.body.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> repositionFloatingEditButton());
		binding.editLyricsButton.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> repositionFloatingEditButton());

		updateSaveButtonLabel();
		updateOffsetUi();
		updateTrackInfo();
		updateEditButtonVisibility();

		resolveMatchingLocalAudioAsync();

		if (loading && (originalLyrics == null || originalLyrics.isEmpty())) {
			showLoading();
		} else {
			populate(originalType, originalLyrics);
		}
	}

	public boolean isActiveOrPending() {
		return !dismissed && !pendingDismiss && !isRemoving() && !isDetached();
	}

	public boolean isWaitingForLyrics() {
		Bundle args = getArguments();
		boolean argLoading = args != null && args.getBoolean(ARG_LOADING, false);
		boolean empty = (originalLyrics == null || originalLyrics.trim().isEmpty())
				&& (ttmlLyrics == null || ttmlLyrics.trim().isEmpty());
		return argLoading && empty;
	}

	public void dismissWhenReady() {
		pendingDismiss = true;
		if (isAdded()) {
			dismissAllowingStateLoss();
		}
	}

	public void onLyricsReady(String trackName, String authorName, String resultFileName, String trackId, String type, String lyrics, String ttmLyrics, String resolvedSourceKey) {
		pendingDismiss = false;
		boolean trackChanged = !nonNull(trackName).equals(this.trackName)
				|| !nonNull(authorName).equals(this.authorName)
				|| !nonNull(resultFileName).equals(this.resultFileName);
		this.trackName = nonNull(trackName);
		this.authorName = nonNull(authorName);
		this.resultFileName = nonNull(resultFileName);
		this.trackId = nonNull(trackId);
		this.ttmlLyrics = nonNull(ttmLyrics);
		if (resolvedSourceKey != null && !resolvedSourceKey.isEmpty()) {
			this.sourceKey = resolvedSourceKey;
		}
		String safeType = nonNull(type);
		String safeLyrics = nonNull(lyrics);
		currentOffsetMs = LyricsFormatUtils.extractOffsetMs(safeLyrics);
		Bundle args = getArguments();
		if (args != null) {
			args.putString(ARG_TRACK_NAME, this.trackName);
			args.putString(ARG_AUTHOR_NAME, this.authorName);
			args.putString(ARG_RESULT_FILE_NAME, this.resultFileName);
			args.putString(ARG_TRACK_ID, this.trackId);
			args.putString(ARG_TYPE, safeType);
			args.putString(ARG_LYRICS, safeLyrics);
			args.putString("ttmLyrics", this.ttmlLyrics);
			args.putString(ARG_SOURCE_KEY, this.sourceKey);
			args.putBoolean(ARG_LOADING, false);
		}
		if (!isAdded() || binding == null) {
			return;
		}
		if (trackChanged || !localMatchResolved) {
			resolveMatchingLocalAudioAsync();
		}
		populate(safeType, safeLyrics);
	}

	public void onLyricsReady(String trackName, String authorName, String resultFileName, String trackId, String type, String lyrics, String ttmLyrics) {
		onLyricsReady(trackName, authorName, resultFileName, trackId, type, lyrics, ttmLyrics, this.sourceKey);
	}

	private void populate(String type, String lyrics) {
		originalType = nonNull(type);
		originalLyrics = nonNull(lyrics);
		if (binding == null) return;

		final Context appCtx = getContext() != null ? getContext().getApplicationContext() : null;
		final int gen = processGeneration.incrementAndGet();
		if (appCtx != null && LyricsProcessor.isAnyFeatureEnabled(appCtx)
				&& (!originalLyrics.trim().isEmpty() || !nonNull(ttmlLyrics).trim().isEmpty())) {
			showLoading();
			final String srcType = originalType;
			final String srcLrc = originalLyrics;
			final String srcTtml = nonNull(ttmlLyrics);
			parseExecutor.execute(() -> {
				LyricsProcessor.ProcessedResult processed =
						LyricsProcessor.process(appCtx, srcType, srcLrc, srcTtml);
				mainHandler.post(() -> {
					if (binding == null || !isAdded() || gen != processGeneration.get()) return;
					originalType = processed.type;
					originalLyrics = processed.lrc;
					if (!processed.ttml.trim().isEmpty()) {
						ttmlLyrics = processed.ttml;
					}
					finishPopulate(originalType, originalLyrics);
				});
			});
			return;
		}

		if (appCtx != null && !AppPreferences.isRomanizationEnabled(appCtx) && !nonNull(ttmlLyrics).trim().isEmpty()) {
			ttmlLyrics = LyricsProcessor.stripTransliterations(ttmlLyrics);
		}

		finishPopulate(originalType, originalLyrics);
	}

	private void finishPopulate(String type, String lyrics) {
		if (binding == null) return;
		originalType = nonNull(type);
		originalLyrics = nonNull(lyrics);

		String pref = prefs != null ? prefs.getString(KEY_RENDER_TYPE, "") : "";
		applyRenderType(isRenderTypeCompatible(pref, originalType) ? pref : originalType);
		updateTypeChipState();
		updateOffsetUi();
		updateTrackInfo();
		updateEditButtonVisibility();
		showContent();
	}

	private void updateEditButtonVisibility() {
		if (binding == null) return;
		boolean show = !showingTtml
				&& (TYPE_SYNCED.equals(currentRenderType) || TYPE_UNSYNCED.equals(currentRenderType))
				&& localFilePathOrNull() != null;
		binding.editLyricsButton.setVisibility(show ? View.VISIBLE : View.GONE);
		float density = getResources().getDisplayMetrics().density;
		int padBottom = Math.round((show ? 76f : 18f) * density);
		binding.vscroll1.setPadding(
				binding.vscroll1.getPaddingLeft(),
				binding.vscroll1.getPaddingTop(),
				binding.vscroll1.getPaddingRight(),
				padBottom);
		if (show) {
			binding.body.post(this::repositionFloatingEditButton);
		} else {
			binding.editLyricsButton.setTranslationY(0f);
		}
	}

	private void repositionFloatingEditButton() {
		if (binding == null || binding.editLyricsButton.getVisibility() != View.VISIBLE) return;
		View body = binding.body;
		View btn = binding.editLyricsButton;
		if (body.getHeight() <= 0 || btn.getHeight() <= 0) return;

		Rect visibleRect = new Rect();
		if (!body.getGlobalVisibleRect(visibleRect)) {
			btn.setTranslationY(0f);
			return;
		}
		int[] bodyLoc = new int[2];
		body.getLocationOnScreen(bodyLoc);
		float density = getResources().getDisplayMetrics().density;
		int margin = Math.round(14f * density);
		int screenBottom = getResources().getDisplayMetrics().heightPixels;
		int safeVisibleBottomScreen = Math.min(visibleRect.bottom, screenBottom - systemNavBarBottomInset);
		int visibleBottomInBody = safeVisibleBottomScreen - bodyLoc[1];
		int naturalBottomInBody = btn.getBottom();
		int desiredBottom = Math.min(naturalBottomInBody, visibleBottomInBody - margin);
		int minBottom = btn.getHeight() + margin;
		desiredBottom = Math.max(minBottom, desiredBottom);
		btn.setTranslationY(desiredBottom - naturalBottomInBody);
	}

	private void openLyricsEditor() {
		if (binding == null || !isAdded()) return;
		String localPath = localFilePathOrNull();
		if (localPath == null) return;
		String lyricsForEditor = lrcTextForSave();
		Intent intent = LyricsEditorImportActivity.newIntent(
				requireContext(), lyricsForEditor, localPath, trackName, authorName);
		startActivity(intent);
		dismiss();
	}

	private void toggleOffsetControls() {
		if (binding == null) return;
		if (!isOffsetSupported()) {
			snackbar(getString(R.string.unsupported_message));
			return;
		}
		boolean show = binding.offsetControlsBar.getVisibility() != View.VISIBLE;
		binding.offsetControlsBar.setVisibility(show ? View.VISIBLE : View.GONE);
	}

	private void adjustOffset(int deltaMs) {
		setOffsetMs(currentOffsetMs + deltaMs);
	}

	private void setOffsetMs(int newOffsetMs) {
		currentOffsetMs = Math.max(-30000, Math.min(30000, newOffsetMs));
		updateOffsetUi();
		refreshRenderedTextWithOffset();
	}

	private boolean isOffsetSupported() {
		return !showingTtml && !TYPE_UNSYNCED.equals(currentRenderType);
	}

	private void updateOffsetUi() {
		if (binding == null) return;
		boolean supported = isOffsetSupported();
		binding.offsetButton.setEnabled(supported);
		binding.offsetButton.setAlpha(supported ? 1f : 0.4f);
		if (!supported) {
			binding.offsetControlsBar.setVisibility(View.GONE);
		}
		if (currentOffsetMs == 0) {
			binding.offsetButton.setText(R.string.offset_button_label);
			binding.offsetValueText.setText("+0 ms");
		} else {
			String formatted = String.format(Locale.US, "%+d ms", currentOffsetMs);
			binding.offsetButton.setText(formatted);
			binding.offsetValueText.setText(formatted);
		}
	}

	private void refreshRenderedTextWithOffset() {
		if (binding == null || showingTtml) return;
		if (TYPE_UNSYNCED.equals(currentRenderType)) {
			binding.lrcTv.setText(renderedBaseLyrics);
		} else {
			binding.lrcTv.setText(LyricsFormatUtils.applyOffsetTag(renderedBaseLyrics, currentOffsetMs));
		}
	}

	private void resolveMatchingLocalAudioAsync() {
		final int gen = localMatchGeneration.incrementAndGet();
		if (LocalUtils.isLocalAudioFilePath(resultFileName)) {
			matchedLocalAudioPath = resultFileName;
			localMatchResolved = true;
			updateSaveButtonLabel();
			updateTrackInfo();
			return;
		}

		matchedLocalAudioPath = null;
		localMatchResolved = false;
		updateTrackInfo();

		final Context appCtx = getContext() != null ? getContext().getApplicationContext() : null;
		final String tName = nonNull(trackName);
		final String aName = nonNull(authorName);
		if (appCtx == null || tName.isEmpty()) {
			localMatchResolved = true;
			fallbackIfEmbedUnavailable();
			updateTrackInfo();
			return;
		}

		parseExecutor.execute(() -> {
			ArrayList<HashMap<String, Object>> library = App.localMusicListMap;
			if (library == null && hasReadAudioPermission(appCtx)) {
				try {
					library = LocalUtils.getAllSongs(appCtx);
				} catch (Throwable ignored) {
					library = null;
				}
			}
			String matchedPath = null;
			if (library != null && !library.isEmpty()) {
				int idx = ProviderUtils.findConfidentLocalMatchIndex(library, tName, aName);
				if (idx >= 0 && idx < library.size()) {
					Object dataObj = library.get(idx).get("data");
					if (dataObj != null && LocalUtils.isLocalAudioFilePath(dataObj.toString())) {
						matchedPath = dataObj.toString();
					}
				}
			}
			final String finalMatched = matchedPath;
			mainHandler.post(() -> {
				if (binding == null || !isAdded() || gen != localMatchGeneration.get()) return;
				matchedLocalAudioPath = finalMatched;
				localMatchResolved = true;
				if (finalMatched == null) {
					fallbackIfEmbedUnavailable();
				} else {
					updateSaveButtonLabel();
				}
				updateTrackInfo();
			});
		});
	}

	private void updateTrackInfo() {
		if (binding == null || !isAdded()) return;
		float density = getResources().getDisplayMetrics().density;

		String tName = nonNull(trackName).trim();
		String aName = nonNull(authorName).trim();
		if (!tName.isEmpty() || !aName.isEmpty()) {
			String subtitle = (!tName.isEmpty() && !aName.isEmpty())
					? tName + " • " + aName
					: (!tName.isEmpty() ? tName : aName);
			binding.trackSubtitle.setText(subtitle);
			binding.trackSubtitle.setVisibility(View.VISIBLE);
		} else {
			binding.trackSubtitle.setVisibility(View.GONE);
		}

		String providerDisplay = !nonNull(sourceKey).isEmpty()
				? ProviderRouter.getDisplayName(sourceKey)
				: "";
		if (!providerDisplay.isEmpty()) {
			binding.providerBadge.setText(getString(R.string.lyrics_provider_badge, providerDisplay));
			binding.providerBadge.setVisibility(View.VISIBLE);
		} else {
			binding.providerBadge.setVisibility(View.GONE);
		}

		boolean openedDirectlyFromLocal = LocalUtils.isLocalAudioFilePath(resultFileName);
		String resolvedLocal = localFilePathOrNull();
		if (resolvedLocal != null) {
			String fileName = new File(resolvedLocal).getName();
			binding.localMatchBadge.setText(openedDirectlyFromLocal
					? getString(R.string.local_file_badge, fileName)
					: getString(R.string.matched_local_file_badge, fileName));
			GradientDrawable matchBg = new GradientDrawable();
			matchBg.setCornerRadius(999f * density);
			matchBg.setColor(colorPrimaryContainer);
			binding.localMatchBadge.setBackground(matchBg);
			binding.localMatchBadge.setTextColor(colorOnPrimaryContainer);
			binding.localMatchBadge.setVisibility(View.VISIBLE);
		} else if (localMatchResolved) {
			binding.localMatchBadge.setText(R.string.no_local_file_badge);
			GradientDrawable matchBg = new GradientDrawable();
			matchBg.setCornerRadius(999f * density);
			matchBg.setColor(colorSurfaceContainerHighest);
			binding.localMatchBadge.setBackground(matchBg);
			binding.localMatchBadge.setTextColor(colorOnSurfaceVariant);
			binding.localMatchBadge.setVisibility(View.VISIBLE);
		} else {
			binding.localMatchBadge.setVisibility(View.GONE);
		}
		updateEditButtonVisibility();
	}

	private void fallbackIfEmbedUnavailable() {
		if (ACTION_EMBED.equals(currentAction) && matchedLocalAudioPath == null) {
			currentAction = ACTION_DOWNLOAD;
		}
		updateSaveButtonLabel();
	}

	private static boolean hasReadAudioPermission(Context context) {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return context.checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO)
					== android.content.pm.PackageManager.PERMISSION_GRANTED;
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			return context.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
					== android.content.pm.PackageManager.PERMISSION_GRANTED;
		}
		return true;
	}

	private void updateTypeChipState() {
		if (binding == null) return;
		boolean enabled = !showingTtml;
		binding.type.setEnabled(enabled);
		binding.type.setAlpha(enabled ? 1f : 0.4f);
		updateOffsetUi();
		updateEditButtonVisibility();
	}

	private void applyRenderType(String type) {
		if (binding == null) return;
		String safeType = nonNull(type);
		currentRenderType = safeType;

		binding.type.setText(renderTypeDisplayLabel(TYPE_SYLLABLE.equals(safeType) ? originalType : safeType));
		updateOffsetUi();
		updateEditButtonVisibility();

		final String src = nonNull(originalLyrics);
		final String origType = nonNull(originalType);
		final boolean includeSpeakers = getContext() == null || AppPreferences.isIncludeSpeakerLabels(getContext());

		boolean needsConversion = (TYPE_SYNCED.equals(safeType) && TYPE_SYLLABLE.equals(origType))
				|| TYPE_UNSYNCED.equals(safeType)
				|| !includeSpeakers;
		if (!needsConversion) {
			renderedBaseLyrics = LyricsFormatUtils.stripOffsetTag(LyricsFormatUtils.stripGeneratedBanner(src));
			refreshRenderedTextWithOffset();
			return;
		}

		parseExecutor.execute(() -> {
			String rendered;
			if (TYPE_UNSYNCED.equals(safeType)) {
				rendered = toUnsynced(src, origType);
			} else if (TYPE_SYNCED.equals(safeType) && TYPE_SYLLABLE.equals(origType)) {
				rendered = toSynced(src);
			} else {
				rendered = LyricsFormatUtils.stripGeneratedBanner(src);
			}
			if (!TYPE_UNSYNCED.equals(safeType) && !includeSpeakers) {
				rendered = LyricsFormatUtils.stripSpeakerPrefixes(rendered);
			}
			final String finalBase = TYPE_UNSYNCED.equals(safeType)
					? rendered
					: LyricsFormatUtils.stripOffsetTag(rendered);
			mainHandler.post(() -> {
				if (binding != null && safeType.equals(currentRenderType) && !showingTtml) {
					renderedBaseLyrics = finalBase;
					refreshRenderedTextWithOffset();
				}
			});
		});
	}

	private String renderTypeDisplayLabel(String type) {
		if (TYPE_SYLLABLE.equals(type)) return getString(R.string.lyrics_syllable_label);
		if (TYPE_SYNCED.equals(type)) return getString(R.string.lyrics_synced_label);
		if (TYPE_UNSYNCED.equals(type)) return getString(R.string.lyrics_unsynced_label);
		return nonNull(type);
	}

	private static boolean isRenderTypeCompatible(String pref, String sourceType) {
		if (pref == null || pref.isEmpty() || sourceType == null) return false;
		if (pref.equals(TYPE_UNSYNCED)) return true;
		if (pref.equals(TYPE_SYNCED)) return sourceType.equals(TYPE_SYLLABLE) || sourceType.equals(TYPE_SYNCED);
		if (pref.equals(TYPE_SYLLABLE)) return sourceType.equals(TYPE_SYLLABLE);
		return false;
	}

	private void updateSaveButtonLabel() {
		if (binding == null) return;
		int res = ACTION_DOWNLOAD.equals(currentAction) ? R.string.download_text : ACTION_EMBED.equals(currentAction) ? R.string.embed_text : R.string.copy_text;
		binding.copyTv.setText(getString(res));
	}

	private void showLoading() {
		if (binding == null) return;
		binding.loadingContainer.setVisibility(View.VISIBLE);
		binding.contentContainer.setVisibility(View.GONE);
	}

	private void showContent() {
		if (binding == null) return;
		binding.loadingContainer.setVisibility(View.GONE);
		binding.contentContainer.setVisibility(View.VISIBLE);

		binding.contentContainer.setAlpha(0f);
		binding.contentContainer.setTranslationY(getResources().getDisplayMetrics().density * 16f);
		binding.contentContainer.animate()
				.alpha(1f)
				.translationY(0f)
				.setDuration(260)
				.setInterpolator(new android.view.animation.DecelerateInterpolator())
				.start();
	}

	@Override
	public void onDismiss(@NonNull android.content.DialogInterface dialog) {
		dismissed = true;
		super.onDismiss(dialog);
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		mainHandler.removeCallbacksAndMessages(null);
		binding = null;
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		parseExecutor.shutdownNow();
	}

	private void applySurfaceBackgrounds() {
		if (binding == null) return;
		float density = getResources().getDisplayMetrics().density;

		GradientDrawable bodyBg = new GradientDrawable();
		bodyBg.setCornerRadius(density * 24f);
		bodyBg.setColor(colorSurfaceContainer);
		binding.body.setBackground(bodyBg);

		GradientDrawable cardBg = new GradientDrawable();
		cardBg.setCornerRadius(density * 18f);
		cardBg.setColor(colorSurfaceBright);
		binding.trackInfoCard.setBackground(cardBg);

		GradientDrawable offsetBarBg = new GradientDrawable();
		offsetBarBg.setCornerRadius(density * 16f);
		offsetBarBg.setColor(colorSurfaceContainer);
		binding.offsetControlsBar.setBackground(offsetBarBg);

		GradientDrawable providerBg = new GradientDrawable();
		providerBg.setCornerRadius(density * 999f);
		providerBg.setColor(colorSecondaryContainer);
		binding.providerBadge.setBackground(providerBg);
		binding.providerBadge.setTextColor(colorOnSecondaryContainer);
	}

	private void handleSaveAction() {
		if (binding == null || !isAdded()) return;
		boolean needsFileWrite = currentAction.equals(ACTION_DOWNLOAD) || currentAction.equals(ACTION_EMBED);
		if (needsFileWrite) {
			if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
				if (!Environment.isExternalStorageManager()) {
					try {
						Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
						intent.setData(Uri.parse("package:" + requireContext().getApplicationContext().getPackageName()));
						startActivity(intent);
					} catch (ActivityNotFoundException e) {
						try {
							startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
						} catch (ActivityNotFoundException ignored) {
							snackbar(getString(R.string.storage_permission_unavailable));
						}
					}
					return;
				}
			} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
				if (requireContext().checkSelfPermission(
						android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
						!= android.content.pm.PackageManager.PERMISSION_GRANTED) {
					legacyWriteLauncher.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
					return;
				}
			}
		}

		Context appCtx = requireContext().getApplicationContext();
		switch (currentAction) {
			case ACTION_COPY: {
				String text = binding.lrcTv.getText().toString();
				ClipboardManager clipboard = (ClipboardManager) appCtx.getSystemService(Context.CLIPBOARD_SERVICE);
				if (clipboard != null) {
					clipboard.setPrimaryClip(ClipData.newPlainText("clipboard", text));
				}
				snackbar(getString(R.string.copied_message));
				break;
			}
			case ACTION_DOWNLOAD: {
				final boolean saveTtml = showingTtml;
				final boolean saveAsTxt = !saveTtml && TYPE_UNSYNCED.equals(currentRenderType);
				final String content = saveTtml ? nonNull(ttmlLyrics) : lrcTextForSave();
				final String tName = nonNull(trackName);
				final String aName = nonNull(authorName);
				final String localPath = localFilePathOrNull();
				final int offsetMs = currentOffsetMs;
				if (content.trim().isEmpty()) {
					snackbar(getString(R.string.lyrics_save_failed_message));
					return;
				}
				parseExecutor.execute(() -> {
					boolean ok;
					if (saveTtml) {
						ok = LocalUtils.writeTtmlToFile(appCtx, tName, aName, content, "Lyrically", localPath);
					} else if (saveAsTxt) {
						ok = LocalUtils.writeTxtToFile(appCtx, tName, aName, content, "Lyrically", localPath);
					} else {
						ok = LocalUtils.writeLrcToFile(appCtx, tName, aName, content, "Lyrically", localPath, offsetMs);
					}
					mainHandler.post(() -> {
						if (binding != null && isAdded()) {
							snackbar(getString(ok ? R.string.lyrics_saved_message : R.string.lyrics_save_failed_message));
						}
					});
				});
				break;
			}
			case ACTION_EMBED: {
				final String localPath = localFilePathOrNull();
				if (localPath == null) {
					snackbar(getString(R.string.no_local_file_to_embed));
					return;
				}
				final String textToEmbed = showingTtml ? nonNull(ttmlLyrics) : lrcTextForSave();
				if (textToEmbed.trim().isEmpty()) {
					snackbar(getString(R.string.lyrics_save_failed_message));
					return;
				}
				parseExecutor.execute(() -> {
					boolean ok = LocalUtils.embedLyricsInFile(appCtx, localPath, textToEmbed);
					mainHandler.post(() -> {
						if (binding != null && isAdded()) {
							snackbar(getString(ok ? R.string.lyrics_saved_message : R.string.lyrics_save_failed_message));
						}
					});
				});
				break;
			}
		}
	}

	private String lrcTextForSave() {
		if (binding == null) return nonNull(originalLyrics);
		String shown = binding.lrcTv.getText().toString();
		return shown.isEmpty() ? nonNull(originalLyrics) : shown;
	}

	private String localFilePathOrNull() {
		if (LocalUtils.isLocalAudioFilePath(matchedLocalAudioPath)) return matchedLocalAudioPath;
		return LocalUtils.isLocalAudioFilePath(resultFileName) ? resultFileName : null;
	}

	private static String nonNull(String value) {
		return value != null ? value : "";
	}

	private void snackbar(String message) {
		if (binding == null) return;
		Snackbar.make(binding.linear7, message, Snackbar.LENGTH_SHORT).show();
	}

	private Context popupMenuContext() {
		return new ContextThemeWrapper(requireContext(), R.style.ThemeOverlay_App_PopupMenu);
	}

	private void showRenderTypeMenu() {
		if (binding == null) return;
		if (showingTtml) {
			snackbar(getString(R.string.unsupported_message));
			return;
		}
		final int SYLLABLE = 1, SYNCED = 2, UNSYNCED = 3;
		PopupMenu menu = new PopupMenu(popupMenuContext(), binding.type, Gravity.START);
		menu.getMenu().add(1, SYLLABLE, 0, R.string.lyrics_syllable_label);
		menu.getMenu().add(1, SYNCED, 1, R.string.lyrics_synced_label);
		menu.getMenu().add(1, UNSYNCED, 2, R.string.lyrics_unsynced_label);
		menu.getMenu().setGroupCheckable(1, true, true);

		String safeOrig = nonNull(originalType);
		menu.getMenu().findItem(SYLLABLE).setEnabled(safeOrig.equals(TYPE_SYLLABLE));
		menu.getMenu().findItem(SYNCED).setEnabled(safeOrig.equals(TYPE_SYLLABLE) || safeOrig.equals(TYPE_SYNCED));
		int current = TYPE_SYNCED.equals(currentRenderType) ? SYNCED
				: TYPE_UNSYNCED.equals(currentRenderType) ? UNSYNCED : SYLLABLE;
		menu.getMenu().findItem(current).setChecked(true);

		menu.setOnMenuItemClickListener(item -> {
			String type = item.getItemId() == SYNCED ? TYPE_SYNCED
					: item.getItemId() == UNSYNCED ? TYPE_UNSYNCED : TYPE_SYLLABLE;
			applyRenderType(type);
			if (prefs != null) prefs.edit().putString(KEY_RENDER_TYPE, type).apply();
			return true;
		});
		menu.show();
	}

	private static String toSynced(String syllableLyrics) {
		return LyricsFormatUtils.toSynced(syllableLyrics);
	}

	private static String toUnsynced(String lyrics, String type) {
		return LyricsFormatUtils.toUnsynced(lyrics, type);
	}

	private void showFormatsMenu() {
		if (binding == null) return;
		final int LRC = 1, TTML = 2;
		PopupMenu menu = new PopupMenu(popupMenuContext(), binding.formats, Gravity.END);
		menu.getMenu().add(1, LRC, 0, R.string.format_lrc_text);
		menu.getMenu().add(1, TTML, 1, R.string.format_ttml_text);
		menu.getMenu().setGroupCheckable(1, true, true);

		boolean hasTtml = !nonNull(ttmlLyrics).trim().isEmpty() || !nonNull(originalLyrics).trim().isEmpty();
		menu.getMenu().findItem(TTML).setEnabled(hasTtml);
		menu.getMenu().findItem(showingTtml ? TTML : LRC).setChecked(true);

		menu.setOnMenuItemClickListener(item -> {
			if (item.getItemId() == LRC) {
				showingTtml = false;
				binding.formats.setText(R.string.format_lrc_text);
				restoreLrcView();
				updateTypeChipState();
			} else {
				showTtml();
			}
			return true;
		});
		menu.show();
	}

	private void showTtml() {
		if (binding == null) return;
		if (!nonNull(ttmlLyrics).trim().isEmpty()) {
			if (getContext() != null && !AppPreferences.isRomanizationEnabled(getContext())) {
				ttmlLyrics = LyricsProcessor.stripTransliterations(ttmlLyrics);
			}
			showingTtml = true;
			binding.formats.setText(R.string.format_ttml_text);
			binding.lrcTv.setText(ttmlLyrics);
			updateTypeChipState();
			return;
		}
		final String src = nonNull(originalLyrics);
		final String type = nonNull(originalType);
		if (!src.trim().isEmpty()) {
			parseExecutor.execute(() -> {
				String generated = LyricsSerializer.buildTtmlFromLrc(src, type);
				mainHandler.post(() -> {
					if (binding == null || !isAdded()) return;
					if (generated != null && !generated.trim().isEmpty()) {
						ttmlLyrics = generated;
						showingTtml = true;
						binding.formats.setText(R.string.format_ttml_text);
						binding.lrcTv.setText(ttmlLyrics);
						updateTypeChipState();
					} else {
						showingTtml = false;
						updateTypeChipState();
						snackbar(getString(R.string.unsupported_message));
					}
				});
			});
			return;
		}
		snackbar(getString(R.string.unsupported_message));
		showingTtml = false;
		updateTypeChipState();
	}

	private void restoreLrcView() {
		applyRenderType(currentRenderType);
	}

	private void showSaveAsMenu() {
		if (binding == null) return;
		final int COPY = 1, DOWNLOAD = 2, EMBED = 3;
		PopupMenu menu = new PopupMenu(popupMenuContext(), binding.saveAs, Gravity.END);
		menu.getMenu().add(1, COPY, 0, R.string.copy_text);
		menu.getMenu().add(1, DOWNLOAD, 1, R.string.download_text);
		menu.getMenu().add(1, EMBED, 2, R.string.embed_text);
		menu.getMenu().setGroupCheckable(1, true, true);

		boolean canEmbed = localFilePathOrNull() != null || !localMatchResolved;
		menu.getMenu().findItem(EMBED).setEnabled(canEmbed);
		int current = ACTION_DOWNLOAD.equals(currentAction) ? DOWNLOAD
				: (ACTION_EMBED.equals(currentAction) && canEmbed) ? EMBED : COPY;
		menu.getMenu().findItem(current).setChecked(true);

		binding.saveAs.setChecked(true);
		menu.setOnDismissListener(m -> {
			if (binding != null) binding.saveAs.setChecked(false);
		});
		menu.setOnMenuItemClickListener(item -> {
			String action = item.getItemId() == DOWNLOAD ? ACTION_DOWNLOAD
					: item.getItemId() == EMBED ? ACTION_EMBED : ACTION_COPY;
			if (ACTION_EMBED.equals(action) && localFilePathOrNull() == null) {
				snackbar(getString(R.string.no_local_file_to_embed));
				return true;
			}
			applySaveAction(action);
			return true;
		});
		menu.show();
	}

	private void applySaveAction(String action) {
		currentAction = action;
		if (prefs != null) prefs.edit().putString(KEY_SAVE_ACTION, action).apply();
		updateSaveButtonLabel();
	}

	private static void removeScrollBar(View view) {
		view.setVerticalScrollBarEnabled(false);
		view.setHorizontalScrollBarEnabled(false);
	}
}
