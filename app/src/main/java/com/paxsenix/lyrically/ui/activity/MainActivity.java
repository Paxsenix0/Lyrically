package com.paxsenix.lyrically.ui.activity;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.activity.OnBackPressedDispatcher;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.ConcatAdapter;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.SimpleItemAnimator;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.MainBinding;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.providers.FallbackLyricsFetcher;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.MusicLinkResolver;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;
import com.paxsenix.lyrically.service.BatchDownloadService;
import com.paxsenix.lyrically.service.BatchDownloader;
import com.paxsenix.lyrically.ui.adapter.CountHeaderAdapter;
import com.paxsenix.lyrically.ui.adapter.HeaderAdapter;
import com.paxsenix.lyrically.ui.sheet.LocalLyricsEditorBottomSheet;
import com.paxsenix.lyrically.ui.adapter.LocalSongAdapter;
import com.paxsenix.lyrically.ui.sheet.LyricsBottomSheet;
import com.paxsenix.lyrically.ui.adapter.SearchResultsAdapter;
import com.paxsenix.lyrically.ui.sheet.SortBottomSheet;
import com.paxsenix.lyrically.ui.sheet.SwitchSourceBottomSheet;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.SorterUtils;
import com.paxsenix.lyrically.util.ThemeManager;
import com.paxsenix.lyrically.ui.viewmodel.MainViewModel;

import com.google.android.material.appbar.AppBarLayout;
import com.google.android.material.snackbar.Snackbar;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.zhanghai.android.fastscroll.FastScroller;
import me.zhanghai.android.fastscroll.FastScrollerBuilder;
import me.zhanghai.android.fastscroll.PopupTextProvider;

public class MainActivity extends AppCompatActivity {

	private LocalSongAdapter localSongAdapter;
	private HeaderAdapter headerAdapter;
	private ConcatAdapter concatAdapter;
	private boolean appBarCollapsed = false;
	private int selectedCount = 0;
	private int appliedDynamicColorVersion;
	private FastScroller scroller;
	private String activeLyricsProviderKey = "";

	private final OnBackPressedCallback onBackPressedCallback = new OnBackPressedCallback(false) {
		@Override
		public void handleOnBackPressed() {
			if (localSongAdapter != null && localSongAdapter.isSelectionMode()) {
				localSongAdapter.clearSelection();
			} else if (binding != null && binding.listview1.getVisibility() == View.VISIBLE) {
				binding.edittext1.setText("");
				binding.listview1.setVisibility(View.GONE);
				binding.edittext1.clearFocus();
				updateBackCallbackEnabled();
			}
		}
	};

	OnBackPressedDispatcher onBackPressedDispatcher = getOnBackPressedDispatcher();

	private void loadMusic() {
		String sortType = theme.contains("sortType") ? theme.getString("sortType", "title") : null;
		boolean ascending = !(theme.contains("sortT") && theme.getString("sortT", "").equals("descending"));
		viewModel.loadMusic(sortType, ascending);
	}

	private SearchResultListener searchResultListener = new SearchResultListener() {
		@Override
		public void onSearchSuccess(ArrayList<HashMap<String, Object>> listmapData, boolean isDirectly, boolean isBatch) {
			if (isDestroyed() || isFinishing()) return;
			listmap = listmapData != null ? listmapData : new ArrayList<>();
			SearchResultsAdapter resultsAdapter = new SearchResultsAdapter(listmap, searchResultsListener, theme.contains("hideExplicitSongs"));
			if (resultsAdapter.getFilteredCount() == 0) {
				binding.listview1.setVisibility(View.GONE);
				showEmptyState(getString(R.string.no_results_text));
				return;
			}
			hideState();
			CountHeaderAdapter countHeader = new CountHeaderAdapter();
			countHeader.setText(searchResultsCountString(resultsAdapter.getFilteredCount()));
			binding.listview1.setAdapter(new ConcatAdapter(countHeader, resultsAdapter));
			binding.listview1.setVisibility(View.VISIBLE);
			updateBackCallbackEnabled();
		}

		@Override
		public void onSearchError(String error, boolean isBatch) {
			if (isDestroyed() || isFinishing()) return;
			String safeError = (error != null && !error.isEmpty()) ? error : getString(R.string.no_results_text);
			hideState();
			dismissLyricsSheet();
			Snackbar.make(binding.Coordinator, safeError, Snackbar.LENGTH_SHORT).show();
		}

		@Override
		public void onDirectLyricsFound(String tName, String aName, String rFileName, String typeData, String lyricsData, boolean isBatch) {
			if (isDestroyed() || isFinishing()) return;
			trackName = tName;
			authorName = aName;
			if (rFileName != null && !rFileName.isEmpty()) resultFileName = rFileName;
			deliverLyrics(typeData, lyricsData, "", null, AppPreferences.getPrimarySource(MainActivity.this));
		}

		@Override
		public void onTrackDetailsExtracted(String tName, String aName, String rFileName, String tId) {
			trackName = tName;
			authorName = aName;
			if (rFileName != null && !rFileName.isEmpty()) resultFileName = rFileName;
			trackId = tId;
		}
	};

	private LyricsResultListener lyricsResultListener = new LyricsResultListener() {
		@Override
		public void onLyricsSuccess(String typeData, String lyricsData, String ttmLyricsData, String appleJson, boolean isBatch) {
			if (isDestroyed() || isFinishing()) return;
			String resolvedProvider = !activeLyricsProviderKey.isEmpty()
					? activeLyricsProviderKey
					: AppPreferences.getPrimarySource(MainActivity.this);
			deliverLyrics(typeData, lyricsData, ttmLyricsData, appleJson, resolvedProvider);
		}

		@Override
		public void onLyricsError(String error, boolean isBatch) {
			if (isDestroyed() || isFinishing()) return;
			String safeError = error != null && !error.isEmpty() ? error : getString(R.string.no_lyrics_found_label);
			hideState();
			dismissLyricsSheet();
			Snackbar.make(binding.Coordinator, safeError, Snackbar.LENGTH_SHORT).show();
		}

		@Override
		public void onTrackDetailsExtracted(String tName, String aName, String rFileName, String tId) {
			trackName = tName;
			authorName = aName;
			if (rFileName != null && !rFileName.isEmpty()) resultFileName = rFileName;
			trackId = tId;
		}
	};

	private String trackId = "";
	private String input = "";
	private String base_url = "";
	private String resultFileName = "";
	private String trackName = "";
	private String authorName = "";
	private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	private ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> localMusic = new ArrayList<>();
	private ArrayList<HashMap<String, Object>> itemsList = new ArrayList<>();

	private SharedPreferences source;
	private SharedPreferences theme;
	private MainBinding binding;
	private MainViewModel viewModel;
	private BatchDownloader batchDownloader;

	private MediaSessionManager mediaSessionManager;
	private MediaController nowPlayingController;
	private String nowPlayingQuery;
	private String nowPlayingTitle;
	private String nowPlayingArtist;
	private boolean nowPlayingNeedsPermission;

	private final MediaController.Callback nowPlayingCallback = new MediaController.Callback() {
		@Override
		public void onMetadataChanged(MediaMetadata metadata) {
			updateNowPlayingText();
		}

		@Override
		public void onSessionDestroyed() {
			refreshNowPlaying();
		}
	};
	private final MediaSessionManager.OnActiveSessionsChangedListener sessionsChangedListener = controllers -> refreshNowPlaying();
	
	private LyricsBottomSheet currentLyricsSheet;
	private int lyricsRequestGeneration = 0;

	private final SearchResultsAdapter.Listener searchResultsListener = result -> {
		hideKeyboard(binding.edittext1);
		binding.edittext1.clearFocus();
		resultFileName = "";
		trackName = extractResultField(result, "songName", "title", "name", "trackName");
		authorName = extractResultField(result, "artistName", "artist", "author");
		trackId = extractResultField(result, "id", "trackId");
		String src = AppPreferences.getPrimarySource(this);
		activeLyricsProviderKey = src;
		final int reqGen = ++lyricsRequestGeneration;
		HttpClient.cancelByTag("search");
		HttpClient.cancelByTag("directly");
		openLoadingLyricsSheet(src);
		ProviderRouter.getProvider(src).getLyrics(result, "search", ProviderUtils.BASE_URL, new LyricsResultListener() {
			@Override
			public void onLyricsSuccess(String typeData, String lyricsData, String ttmLyricsData, String appleJson, boolean isBatch) {
				if (reqGen != lyricsRequestGeneration) return;
				lyricsResultListener.onLyricsSuccess(typeData, lyricsData, ttmLyricsData, appleJson, isBatch);
			}

			@Override
			public void onLyricsError(String error, boolean isBatch) {
				if (reqGen != lyricsRequestGeneration) return;
				lyricsResultListener.onLyricsError(error, isBatch);
			}

			@Override
			public void onTrackDetailsExtracted(String tName, String aName, String rFileName, String tId) {
				if (reqGen != lyricsRequestGeneration) return;
				lyricsResultListener.onTrackDetailsExtracted(tName, aName, rFileName, tId);
			}
		});
	};

	private static String extractResultField(HashMap<String, Object> map, String... keys) {
		if (map == null) return "";
		for (String key : keys) {
			Object val = map.get(key);
			if (val != null) {
				String s = val.toString().trim();
				if (!s.isEmpty()) return s;
			}
		}
		return "";
	}

	private final LocalSongAdapter.Listener songListListener = new LocalSongAdapter.Listener() {
		@Override
		public void onSongClicked(HashMap<String, Object> song) {
			try {
				final String localPath = song.get("data") != null ? String.valueOf(song.get("data")) : "";
				final String tName = song.get("title") != null ? String.valueOf(song.get("title")) : "";
				final String aName = song.get("author") != null ? String.valueOf(song.get("author")) : "";
				resultFileName = localPath;
				trackName = tName;
				authorName = aName;
				trackId = "";
				final int reqGen = ++lyricsRequestGeneration;
				HttpClient.cancelByTag("search");
				HttpClient.cancelByTag("directly");
				activeLyricsProviderKey = AppPreferences.getPrimarySource(MainActivity.this);
				openLoadingLyricsSheet(activeLyricsProviderKey);
				String encoded = ProviderUtils.urlEncode((tName + " " + aName).trim());
				FallbackLyricsFetcher.fetch(MainActivity.this, encoded, "directly", tName, aName,
						new FallbackLyricsFetcher.Callback() {
							@Override
							public void onTrackResolved(String providerKey, String resolvedTitle, String resolvedAuthor, String resolvedId) {
								if (reqGen != lyricsRequestGeneration) return;
								if (resolvedTitle != null && !resolvedTitle.isEmpty()) trackName = resolvedTitle;
								if (resolvedAuthor != null && !resolvedAuthor.isEmpty()) authorName = resolvedAuthor;
								trackId = resolvedId != null ? resolvedId : "";
								if (providerKey != null && !providerKey.isEmpty()) activeLyricsProviderKey = providerKey;
							}

							@Override
							public void onSuccess(String providerKey, String type, String lyrics, String ttmlLyrics, String appleJson) {
								if (reqGen != lyricsRequestGeneration || isDestroyed() || isFinishing()) return;
								String resolved = (providerKey != null && !providerKey.isEmpty())
										? providerKey
										: AppPreferences.getPrimarySource(MainActivity.this);
								deliverLyrics(type, lyrics, ttmlLyrics, appleJson, resolved);
							}

							@Override
							public void onAllFailed(String lastError, boolean noLyricsOnly) {
								if (reqGen != lyricsRequestGeneration || isDestroyed() || isFinishing()) return;
								hideState();
								dismissLyricsSheet();
								String msg = noLyricsOnly
										? getString(R.string.no_lyrics_found_label)
										: (lastError != null && !lastError.isEmpty() ? lastError : getString(R.string.no_lyrics_found_label));
								Snackbar.make(binding.Coordinator, msg, Snackbar.LENGTH_SHORT).show();
							}
						});
			} catch (Exception e) {
				dismissLyricsSheet();
				Snackbar.make(binding.Coordinator, e.getMessage() != null ? e.getMessage() : getString(R.string.no_lyrics_found_label), Snackbar.LENGTH_SHORT).show();
			}
		}

		@Override
		public void onSelectionChanged(int count) {
			selectedCount = count;
			refreshHeaderCount();
			updateToolbarState();
			updateBackCallbackEnabled();
		}

		@Override
		public void onSongMoreAction(HashMap<String, Object> song) {
			String localPath = song.get("data") != null ? String.valueOf(song.get("data")) : "";
			String tName = song.get("title") != null ? String.valueOf(song.get("title")) : "";
			String aName = song.get("author") != null ? String.valueOf(song.get("author")) : "";
			if (!localPath.isEmpty() && !getSupportFragmentManager().isStateSaved()) {
				LocalLyricsEditorBottomSheet.newInstance(tName, aName, localPath)
						.show(getSupportFragmentManager(), LocalLyricsEditorBottomSheet.TAG);
			}
		}
	};


	@Override
	protected void onCreate(Bundle _savedInstanceState) {
		EdgeToEdge.enable(this);
		appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();
		super.onCreate(_savedInstanceState);
		binding = MainBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());
		initialize(_savedInstanceState);
		initializeLogic();
		handleIncomingShareIntent(getIntent());
	}

	@Override
	protected void onNewIntent(Intent intent) {
		super.onNewIntent(intent);
		setIntent(intent);
		handleIncomingShareIntent(intent);
	}

	private void handleIncomingShareIntent(Intent intent) {
		if (intent == null) return;
		if (!Intent.ACTION_SEND.equals(intent.getAction())) return;
		String sharedText = intent.getStringExtra(Intent.EXTRA_TEXT);
		String sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT);
		intent.removeExtra(Intent.EXTRA_TEXT);
		intent.removeExtra(Intent.EXTRA_SUBJECT);

		String raw = (sharedText != null && !sharedText.trim().isEmpty())
				? sharedText.trim()
				: (sharedSubject != null ? sharedSubject.trim() : "");
		if (raw.isEmpty()) return;

		String extractedUrl = MusicLinkResolver.extractFirstUrl(raw);
		if (extractedUrl != null) {
			binding.edittext1.setText(extractedUrl);
			resolveAndFetchFromLink(extractedUrl);
		} else {
			binding.edittext1.setText(raw);
			_searchClicked();
		}
	}

	private void initialize(Bundle _savedInstanceState) {
		source = getSharedPreferences("source", Activity.MODE_PRIVATE);
		theme = getSharedPreferences("theme", Activity.MODE_PRIVATE);

		setupFloatingToolbar();

		ExpressiveMotion.attachSpringPress(binding.nowPlayingCard);
		binding.nowPlayingCard.setOnClickListener(v -> onNowPlayingClicked());
		binding.nowPlayingLyricsButton.setOnClickListener(v -> openNowPlayingLyricsViewer());
		mediaSessionManager = (MediaSessionManager) getSystemService(Context.MEDIA_SESSION_SERVICE);

		binding.titleRow.setOnClickListener(v -> scrollToTop());
		binding.topScrollTapZone.setOnClickListener(v -> {
			v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
			scrollToTop();
		});

		binding.clearSearchButton.setOnClickListener(v -> {
			binding.edittext1.setText("");
			binding.listview1.setVisibility(View.GONE);
			hideKeyboard(binding.edittext1);
			binding.edittext1.clearFocus();
			updateBackCallbackEnabled();
		});

		binding.edittext1.addTextChangedListener(new TextWatcher() {
			@Override
			public void onTextChanged(CharSequence _param1, int _param2, int _param3, int _param4) {
				final String _charSeq = _param1.toString();
				binding.clearSearchButton.setVisibility(_charSeq.isEmpty() ? View.GONE : View.VISIBLE);
				if (_charSeq.isEmpty()) {
					binding.listview1.setVisibility(View.GONE);
					updateBackCallbackEnabled();
					if (localMusic == null || localMusic.isEmpty()) {
						showEmptyState(getString(R.string.no_songs_text));
					} else {
						hideState();
					}
				}
				_searchInListmap(_charSeq, itemsList, "title");
			}

			@Override
			public void beforeTextChanged(CharSequence _param1, int _param2, int _param3, int _param4) {
			}

			@Override
			public void afterTextChanged(Editable _param1) {
			}
		});

		binding.edittext1.setOnEditorActionListener((v, actionId, event) -> {
			if (actionId == EditorInfo.IME_ACTION_SEARCH) {
				_searchClicked();
				hideKeyboard(v);
				v.clearFocus();
				return true;
			}
			return false;
		});
	}

	private void setupFloatingToolbar() {
		binding.toolbarSourceButton.setOnClickListener(v ->
				new SwitchSourceBottomSheet().show(getSupportFragmentManager(), SwitchSourceBottomSheet.TAG));

		binding.toolbarSelectAllButton.setOnClickListener(v -> {
			if (localSongAdapter != null && localSongAdapter.getCount() > 0) {
				localSongAdapter.selectAll();
			} else {
				Snackbar.make(binding.Coordinator, R.string.no_songs_text, Snackbar.LENGTH_SHORT).show();
			}
		});

		binding.toolbarBatchButton.setOnClickListener(v -> {
			if (localMusic != null && !localMusic.isEmpty()) {
				batchDownloader.promptAndStart(localMusic);
			} else {
				Snackbar.make(binding.Coordinator, R.string.no_songs_text, Snackbar.LENGTH_SHORT).show();
			}
		});

		binding.toolbarSettingsButton.setOnClickListener(v ->
				startActivity(new Intent(this, SettingsActivity.class)));

		binding.toolbarAboutButton.setOnClickListener(v ->
				startActivity(new Intent(this, AboutActivity.class)));

		binding.toolbarClearSelectionButton.setOnClickListener(v -> {
			if (localSongAdapter != null) localSongAdapter.clearSelection();
		});

		binding.toolbarToggleSelectAllButton.setOnClickListener(v -> {
			if (localSongAdapter != null) localSongAdapter.toggleSelectAll();
		});

		binding.toolbarDownloadSelectedButton.setOnClickListener(v -> {
			if (localSongAdapter != null && localSongAdapter.isSelectionMode()) {
				ArrayList<HashMap<String, Object>> picked = localSongAdapter.getSelectedSongs();
				localSongAdapter.clearSelection();
				if (!picked.isEmpty()) batchDownloader.promptAndStart(picked);
			}
		});
	}

	private void hideKeyboard(View view) {
		InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
		if (imm != null) {
			imm.hideSoftInputFromWindow(view.getWindowToken(), 0);
		}
	}

	private String songCountString(int count) {
		if (count <= 0) return getString(R.string.no_songs_text);
		return getResources().getQuantityString(R.plurals.songs_count_plurals, count, count);
	}

	private String searchResultsCountString(int count) {
		if (count <= 0) return getString(R.string.no_results_text);
		return getResources().getQuantityString(R.plurals.results_count_plurals, count, count);
	}

	private void refreshHeaderCount() {
		if (headerAdapter == null) return;
		boolean selecting = localSongAdapter != null && localSongAdapter.isSelectionMode();
		if (selecting) {
			headerAdapter.setCountText(getString(R.string.selected_count_text, selectedCount));
		} else {
			headerAdapter.setCountText(songCountString(localSongAdapter != null ? localSongAdapter.getCount() : 0));
		}
	}

	private void updateToolbarState() {
		boolean selecting = localSongAdapter != null && localSongAdapter.isSelectionMode();
		if (selecting) {
			ExpressiveMotion.swapToolbarContent(binding.toolbarNormalActions, binding.toolbarSelectionActions);
			binding.toolbarDownloadSelectedButton.setText(getString(R.string.download_text) + " (" + selectedCount + ")");
			boolean allSelected = localSongAdapter.isAllSelected();
			binding.toolbarToggleSelectAllButton.setContentDescription(
					getString(allSelected ? R.string.deselect_all_text : R.string.select_all_text));
		} else {
			ExpressiveMotion.swapToolbarContent(binding.toolbarSelectionActions, binding.toolbarNormalActions);
		}
	}

	private void updateBackCallbackEnabled() {
		boolean selecting = localSongAdapter != null && localSongAdapter.isSelectionMode();
		boolean showingOnlineSearch = binding != null && binding.listview1.getVisibility() == View.VISIBLE;
		onBackPressedCallback.setEnabled(selecting || showingOnlineSearch);
	}

	private void scrollToTop() {
		if (binding == null) return;
		RecyclerView target = binding.listview1.getVisibility() == View.VISIBLE
				? binding.listview1
				: binding.recyclerview1;
		target.smoothScrollToPosition(0);
		binding.AppBar.setExpanded(true, true);
	}

	private void applySort() {
		String sortType = theme.getString(SortBottomSheet.KEY_SORT_TYPE, SortBottomSheet.DEFAULT_SORT_TYPE);
		boolean ascending = SortBottomSheet.isAscending(theme.getString(SortBottomSheet.KEY_SORT_DIR, ""));
		SorterUtils.sortData(localMusic, sortType, ascending);
		if (localSongAdapter != null) {
			String activeFilter = (binding != null && binding.listview1.getVisibility() != View.VISIBLE
					&& binding.edittext1.getText() != null)
					? binding.edittext1.getText().toString().trim()
					: "";
			if (!activeFilter.isEmpty()) {
				_searchInListmap(activeFilter, itemsList, "title");
			} else {
				localSongAdapter.updateData(localMusic);
			}
		}
		if (headerAdapter != null) headerAdapter.setAscending(ascending);
		refreshHeaderCount();
	}

	private void initializeLogic() {
		onBackPressedDispatcher.addCallback(this, onBackPressedCallback);
		viewModel = new ViewModelProvider(this).get(MainViewModel.class);

		headerAdapter = new HeaderAdapter(new HeaderAdapter.Listener() {
			@Override
			public void onSortClicked() {
				if (!getSupportFragmentManager().isStateSaved()) {
					new SortBottomSheet().show(getSupportFragmentManager(), SortBottomSheet.TAG);
				}
			}

			@Override
			public void onOrderToggled(boolean ascending) {
				theme.edit().putString(SortBottomSheet.KEY_SORT_DIR, ascending ? SortBottomSheet.DIR_ASCENDING : SortBottomSheet.DIR_DESCENDING).apply();
				applySort();
			}
		});
		headerAdapter.setAscending(SortBottomSheet.isAscending(theme.getString(SortBottomSheet.KEY_SORT_DIR, "")));

		viewModel.getSongs().observe(this, songs -> {
			localMusic = songs;
			if (localSongAdapter == null) {
				localSongAdapter = new LocalSongAdapter(songs, songListListener);
				concatAdapter = new ConcatAdapter(headerAdapter, localSongAdapter);
				binding.recyclerview1.setAdapter(concatAdapter);
				setupFastScroller();
			} else {
				String activeFilter = (binding.listview1.getVisibility() != View.VISIBLE
						&& binding.edittext1.getText() != null)
						? binding.edittext1.getText().toString().trim()
						: "";
				if (!activeFilter.isEmpty()) {
					_searchInListmap(activeFilter, itemsList, "title");
				} else {
					localSongAdapter.updateData(songs);
				}
			}
			refreshHeaderCount();
			binding.swipeRefresh.setRefreshing(false);
			if (scroller != null) scroller.setForceHidden(false);
			
			if (binding.listview1.getVisibility() != View.VISIBLE) {
				if (songs == null || songs.isEmpty()) {
					showEmptyState(getString(R.string.no_songs_text));
				} else {
					hideState();
				}
			}
		});

		viewModel.getLoading().observe(this, loading -> {
			if (Boolean.TRUE.equals(loading) && (localMusic == null || localMusic.isEmpty()) && binding.listview1.getVisibility() != View.VISIBLE) {
				showLoadingState();
			}
		});

		ViewCompat.setOnApplyWindowInsetsListener(binding.Coordinator, (v, insets) -> {
			Insets sb = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			float density = getResources().getDisplayMetrics().density;
			binding.collapsingtoolbar1.setPadding(sb.left, sb.top, sb.right, 0);
			binding.statusBarScrim.setStatusBarHeight(sb.top);
			ViewGroup.LayoutParams tapLp = binding.topScrollTapZone.getLayoutParams();
			tapLp.height = sb.top + Math.round(24 * density);
			binding.topScrollTapZone.setLayoutParams(tapLp);

			int listExtra = Math.round(104 * density);
			binding.recyclerview1.setPadding(
					Math.round(12 * density) + sb.left,
					binding.recyclerview1.getPaddingTop(),
					Math.round(12 * density) + sb.right,
					sb.bottom + listExtra);
			binding.listview1.setPadding(
					Math.round(12 * density) + sb.left,
					binding.listview1.getPaddingTop(),
					Math.round(12 * density) + sb.right,
					sb.bottom + listExtra);

			ViewGroup.MarginLayoutParams tlp = (ViewGroup.MarginLayoutParams) binding.floatingToolbar.getLayoutParams();
			tlp.bottomMargin = sb.bottom + Math.round(16 * density);
			binding.floatingToolbar.setLayoutParams(tlp);
			return insets;
		});

		binding.AppBar.addOnOffsetChangedListener((AppBarLayout.OnOffsetChangedListener) (abl, offset) -> {
			int range = abl.getTotalScrollRange();
			appBarCollapsed = range > 0 && Math.abs(offset) >= range / 2;
			binding.topScrollTapZone.setVisibility(appBarCollapsed ? View.VISIBLE : View.GONE);
		});

		binding.swipeRefresh.setOnRefreshListener(() -> {
			if (scroller != null) scroller.setForceHidden(true);
			LocalUtils.invalidateLibraryCache();
			loadMusic();
		});

		base_url = ProviderUtils.BASE_URL;
		currentLyricsSheet = (LyricsBottomSheet) getSupportFragmentManager().findFragmentByTag(LyricsBottomSheet.TAG);
		if (currentLyricsSheet != null && currentLyricsSheet.isWaitingForLyrics()) {
			// In-flight fetch was cancelled in previous onDestroy(); dismiss orphaned loading sheet
			dismissLyricsSheet();
		}
		SortBottomSheet.listenForChanges(getSupportFragmentManager(), this, () -> applySort());
		batchDownloader = new BatchDownloader(this);
		binding.recyclerview1.setLayoutManager(new LinearLayoutManager(this));
		binding.listview1.setLayoutManager(new LinearLayoutManager(this));

		binding.recyclerview1.setHasFixedSize(true);
		binding.listview1.setHasFixedSize(true);

		RecyclerView.ItemAnimator animator = binding.recyclerview1.getItemAnimator();
		if (animator instanceof SimpleItemAnimator) {
			((SimpleItemAnimator) animator).setSupportsChangeAnimations(false);
		}

		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			if (checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_DENIED) {
				requestPermissions(new String[]{android.Manifest.permission.READ_MEDIA_AUDIO}, 1000);
			} else {
				loadMusic();
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			if (checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_DENIED) {
				requestPermissions(new String[]{android.Manifest.permission.READ_EXTERNAL_STORAGE}, 1000);
			} else {
				loadMusic();
			}
		} else {
			loadMusic();
		}
	}

	private boolean fastScrollerBuilt = false;

	private void setupFastScroller() {
		if (fastScrollerBuilt) return;
		fastScrollerBuilt = true;
		binding.recyclerview1.post(() -> {
			float density = getResources().getDisplayMetrics().density;
			int headerHeight = (int) (56 * density);
			RecyclerView.ViewHolder header = binding.recyclerview1.findViewHolderForAdapterPosition(0);
			if (header != null && header.itemView.getHeight() > 0) {
				headerHeight = header.itemView.getHeight();
			}
			int top = binding.recyclerview1.getPaddingTop() + headerHeight;
			int bottom = binding.recyclerview1.getPaddingBottom();
			int popupTextColor = com.google.android.material.color.MaterialColors.getColor(binding.recyclerview1, com.google.android.material.R.attr.colorOnPrimaryContainer, 0);
			if (scroller == null) scroller = new FastScrollerBuilder(binding.recyclerview1)
				.useMd2Style()
				.setPopupStyle(popup -> {
					popup.setTextColor(popupTextColor);
					popup.setTextSize(18f);
					popup.setGravity(android.view.Gravity.CENTER);
					popup.setBackgroundResource(R.drawable.shape_clover);
				}).setPopupTextProvider((view, position) -> {
					int songIndex = position - 1;
					if (localSongAdapter == null || songIndex < 0 || songIndex >= localSongAdapter.getCount()) return null;
					String title = localSongAdapter.getTitleAt(songIndex);
					if (title == null) return null;
					String s = title.trim();
					if (s.isEmpty()) return "#";
					return String.valueOf(Character.toUpperCase(s.charAt(0)));
				}).setPadding(0, top, 0, bottom).build();
		});
	}

	public void _searchInListmap(final String _value, final ArrayList<HashMap<String, Object>> _listmap, final String _key) {
		if (localSongAdapter == null || localMusic == null) return;
		_listmap.clear();
		String needle = _value != null ? _value.toLowerCase(java.util.Locale.ROOT) : "";
		for (int i = 0; i < localMusic.size(); i++) {
			HashMap<String, Object> item = localMusic.get(i);
			if (item == null) continue;
			Object titleObj = item.get(_key);
			Object authorObj = item.get("author");
			String titleStr = titleObj != null ? titleObj.toString().toLowerCase(java.util.Locale.ROOT) : "";
			String authorStr = authorObj != null ? authorObj.toString().toLowerCase(java.util.Locale.ROOT) : "";
			if (titleStr.contains(needle) || authorStr.contains(needle)) {
				_listmap.add(item);
			}
		}
		localSongAdapter.updateData(needle.isEmpty() ? localMusic : new ArrayList<>(_listmap));
		refreshHeaderCount();
	}

	private boolean hasAudioReadPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
			return checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			return checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
		}
		return true;
	}

	private void openLoadingLyricsSheet(String providerKey) {
		dismissLyricsSheet();
		if (isDestroyed() || isFinishing() || getSupportFragmentManager().isStateSaved()) return;
		String src = (providerKey != null && !providerKey.isEmpty()) ? providerKey : AppPreferences.getPrimarySource(this);
		LyricsBottomSheet sheet = LyricsBottomSheet.newLoadingInstance(trackName, authorName, resultFileName, trackId, src);
		currentLyricsSheet = sheet;
		sheet.show(getSupportFragmentManager(), LyricsBottomSheet.TAG);
	}

	private void deliverLyrics(String type, String lyrics, String ttmlContent, String appleJson, String providerKey) {
		String resolved = (providerKey != null && !providerKey.isEmpty()) ? providerKey : AppPreferences.getPrimarySource(this);
		if (currentLyricsSheet != null && currentLyricsSheet.isActiveOrPending()) {
			currentLyricsSheet.onLyricsReady(trackName, authorName, resultFileName, trackId, type, lyrics, ttmlContent, resolved);
		} else {
			showLyricsSheet(type, lyrics, ttmlContent, resolved);
		}
	}

	private void dismissLyricsSheet() {
		if (currentLyricsSheet != null) {
			currentLyricsSheet.dismissWhenReady();
			currentLyricsSheet = null;
		}
	}

	private void showLyricsSheet(String type, String lyrics, String ttmlContent, String providerKey) {
		if (isDestroyed() || isFinishing() || getSupportFragmentManager().isStateSaved()) return;
		String src = (providerKey != null && !providerKey.isEmpty()) ? providerKey : AppPreferences.getPrimarySource(this);
		LyricsBottomSheet sheet = LyricsBottomSheet.newInstance(trackName, authorName, resultFileName, trackId, type, lyrics, ttmlContent, src);
		currentLyricsSheet = sheet;
		sheet.show(getSupportFragmentManager(), LyricsBottomSheet.TAG);
	}

	private void startSearch(String query, String tag) {
		HttpClient.cancelByTag(tag == null || tag.isEmpty() ? "search" : tag);
		String src = AppPreferences.getPrimarySource(this);
		ProviderRouter.getProvider(src).search(query, tag, ProviderUtils.BASE_URL, trackName, authorName, searchResultListener, lyricsResultListener);
	}

	public void _searchClicked() {
		try {
			input = binding.edittext1.getText().toString();
			if (input.trim().isEmpty()) return;
			String extractedUrl = MusicLinkResolver.extractFirstUrl(input);
			if (extractedUrl != null) {
				resolveAndFetchFromLink(extractedUrl);
				return;
			}
			showLoadingState();
			final String encodedInput = URLEncoder.encode(input, "UTF-8");
			startSearch(encodedInput, "");
		} catch (Exception e) {
			hideState();
			String msg = e.getMessage() != null && !e.getMessage().isEmpty()
					? e.getMessage() : getString(R.string.no_lyrics_found_label);
			Snackbar.make(binding.Coordinator, msg, Snackbar.LENGTH_SHORT).show();
		}
	}

	private void resolveAndFetchFromLink(String url) {
		final int reqGen = ++lyricsRequestGeneration;
		HttpClient.cancelByTag("directly");
		HttpClient.cancelByTag("search");
		trackName = "";
		authorName = "";
		resultFileName = "";
		trackId = "";
		activeLyricsProviderKey = "";
		openLoadingLyricsSheet(AppPreferences.getPrimarySource(this));

		MusicLinkResolver.resolve(url, new MusicLinkResolver.Callback() {
			@Override
			public void onResolved(@androidx.annotation.NonNull MusicLinkResolver.ResolvedLink resolved) {
				if (reqGen != lyricsRequestGeneration || isDestroyed() || isFinishing()) return;
				trackName = resolved.title;
				authorName = resolved.artist;
				resultFileName = "";
				trackId = resolved.trackId != null ? resolved.trackId : "";

				if (resolved.directProvider != null && resolved.trackId != null && !resolved.trackId.isEmpty()) {
					fetchDirectFromResolvedLink(resolved);
				} else if (resolved.hasQuery()) {
					fetchViaFallbackFromResolvedLink(resolved);
				} else {
					dismissLyricsSheet();
					Snackbar.make(binding.Coordinator, R.string.link_resolve_failed, Snackbar.LENGTH_SHORT).show();
				}
			}

			@Override
			public void onError(@androidx.annotation.NonNull String message) {
				if (isDestroyed() || isFinishing()) return;
				dismissLyricsSheet();
				Snackbar.make(binding.Coordinator,
						message.isEmpty() ? getString(R.string.link_resolve_failed) : message,
						Snackbar.LENGTH_SHORT).show();
			}
		});
	}

	private void fetchDirectFromResolvedLink(MusicLinkResolver.ResolvedLink resolved) {
		final String providerKey = resolved.directProvider;
		LyricsProvider provider = ProviderRouter.findProvider(providerKey);
		if (provider == null) {
			fetchViaFallbackFromResolvedLink(resolved);
			return;
		}
		activeLyricsProviderKey = providerKey;

		HashMap<String, Object> trackData = new HashMap<>();
		trackData.put("id", resolved.trackId);
		trackData.put("isrc", resolved.trackId);
		trackData.put("songName", resolved.title);
		trackData.put("title", resolved.title);
		trackData.put("artistName", resolved.artist);
		trackData.put("artist", resolved.artist);
		if (resolved.storefront != null && !resolved.storefront.isEmpty()) {
			trackData.put("storefront", resolved.storefront);
		}

		provider.getLyrics(trackData, "directly", ProviderUtils.BASE_URL, new LyricsResultListener() {
			@Override
			public void onTrackDetailsExtracted(String tName, String aName, String rFileName, String tId) {
				if (tName != null && !tName.isEmpty()) trackName = tName;
				if (aName != null && !aName.isEmpty()) authorName = aName;
				if (tId != null && !tId.isEmpty()) trackId = tId;
				resultFileName = "";
			}

			@Override
			public void onLyricsSuccess(String typeData, String lyricsData, String ttmLyricsData, String appleJson, boolean isBatch) {
				if (isDestroyed() || isFinishing()) return;
				deliverLyrics(typeData, lyricsData, ttmLyricsData, appleJson, providerKey);
			}

			@Override
			public void onLyricsError(String error, boolean isBatch) {
				if (isDestroyed() || isFinishing()) return;
				if (resolved.hasQuery()) {
					fetchViaFallbackFromResolvedLink(resolved);
				} else {
					dismissLyricsSheet();
					Snackbar.make(binding.Coordinator,
							(error != null && !error.isEmpty()) ? error : getString(R.string.no_lyrics_found_label),
							Snackbar.LENGTH_SHORT).show();
				}
			}
		});
	}

	private void fetchViaFallbackFromResolvedLink(MusicLinkResolver.ResolvedLink resolved) {
		String query = resolved.buildSearchQuery();
		if (query.isEmpty()) {
			dismissLyricsSheet();
			Snackbar.make(binding.Coordinator, R.string.link_resolve_failed, Snackbar.LENGTH_SHORT).show();
			return;
		}
		String encodedQuery = ProviderUtils.urlEncode(query);
		FallbackLyricsFetcher.fetch(this, encodedQuery, "directly", resolved.title, resolved.artist,
				new FallbackLyricsFetcher.Callback() {
					@Override
					public void onTrackResolved(String providerKey, String tName, String aName, String tId) {
						if (isDestroyed() || isFinishing()) return;
						if (tName != null && !tName.isEmpty()) trackName = tName;
						if (aName != null && !aName.isEmpty()) authorName = aName;
						if (tId != null && !tId.isEmpty()) trackId = tId;
						resultFileName = "";
						activeLyricsProviderKey = providerKey;
					}

					@Override
					public void onSuccess(String providerKey, String typeData, String lyricsData, String ttmlData, String appleJson) {
						if (isDestroyed() || isFinishing()) return;
						deliverLyrics(typeData, lyricsData, ttmlData, appleJson, providerKey);
					}

					@Override
					public void onAllFailed(String lastError, boolean noLyricsOnly) {
						if (isDestroyed() || isFinishing()) return;
						dismissLyricsSheet();
						Snackbar.make(binding.Coordinator,
								(lastError != null && !lastError.isEmpty()) ? lastError : getString(R.string.no_lyrics_found_label),
								Snackbar.LENGTH_SHORT).show();
					}
				});
	}

	private void showLoadingState() {
		binding.stateMessage.setVisibility(View.GONE);
		binding.stateIndicator.setVisibility(View.VISIBLE);
		binding.stateContainer.setVisibility(View.VISIBLE);
	}

	private void showEmptyState(String message) {
		binding.stateIndicator.setVisibility(View.GONE);
		binding.stateMessage.setText(message);
		binding.stateMessage.setVisibility(View.VISIBLE);
		binding.stateContainer.setVisibility(View.VISIBLE);
	}

	private void hideState() {
		binding.stateContainer.setVisibility(View.GONE);
	}

	@Override
	public void onRequestPermissionsResult(int requestCode, @androidx.annotation.NonNull String[] permissions, @androidx.annotation.NonNull int[] grantResults) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults);
		if (requestCode == 1000 && grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
			LocalUtils.invalidateLibraryCache();
			loadMusic();
		}
	}

	@Override
	protected void onResume() {
		super.onResume();
		if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
			recreate();
			return;
		}
		if (App.localMusicListMap == null && hasAudioReadPermission()) {
			loadMusic();
		}
		if (BatchDownloadService.isRunning() && batchDownloader != null) {
			batchDownloader.showProgressSheetIfNeeded();
		}
		refreshNowPlaying();
		if (mediaSessionManager != null) {
			try {
				mediaSessionManager.addOnActiveSessionsChangedListener(sessionsChangedListener, new ComponentName(this, com.paxsenix.lyrically.listener.MediaNotificationListener.class));
			} catch (SecurityException ignored) {
			}
		}
	}

	@Override
	protected void onDestroy() {
		super.onDestroy();
		HttpClient.cancelByTag("search");
		HttpClient.cancelByTag("directly");
		mainHandler.removeCallbacksAndMessages(null);
		ioExecutor.shutdownNow();
	}

	@Override
	protected void onPause() {
		super.onPause();
		if (mediaSessionManager != null) {
			mediaSessionManager.removeOnActiveSessionsChangedListener(sessionsChangedListener);
		}
		if (nowPlayingController != null) {
			nowPlayingController.unregisterCallback(nowPlayingCallback);
			nowPlayingController = null;
		}
	}

	private void refreshNowPlaying() {
		if (mediaSessionManager == null) return;
		List<MediaController> controllers;
		try {
			controllers = mediaSessionManager.getActiveSessions(new ComponentName(this, com.paxsenix.lyrically.listener.MediaNotificationListener.class));
		} catch (SecurityException e) {
			nowPlayingNeedsPermission = true;
			binding.nowPlayingText.setText(R.string.now_playing_enable_text);
			binding.nowPlayingCard.setVisibility(View.VISIBLE);
			return;
		}
		nowPlayingNeedsPermission = false;

		MediaController best = null;
		if (controllers != null) {
			for (MediaController c : controllers) {
				MediaMetadata md = c.getMetadata();
				if (md == null || md.getString(MediaMetadata.METADATA_KEY_TITLE) == null) continue;
				best = c;
				PlaybackState ps = c.getPlaybackState();
				if (ps != null && ps.getState() == PlaybackState.STATE_PLAYING) break;
			}
		}

		if (best == null) {
			if (nowPlayingController != null) {
				nowPlayingController.unregisterCallback(nowPlayingCallback);
				nowPlayingController = null;
			}
			binding.nowPlayingCard.setVisibility(View.GONE);
			return;
		}
		if (best != nowPlayingController) {
			if (nowPlayingController != null) nowPlayingController.unregisterCallback(nowPlayingCallback);
			nowPlayingController = best;
			nowPlayingController.registerCallback(nowPlayingCallback);
		}
		updateNowPlayingText();
	}

	private void updateNowPlayingText() {
		if (nowPlayingController == null) {
			binding.nowPlayingCard.setVisibility(View.GONE);
			return;
		}
		MediaMetadata md = nowPlayingController.getMetadata();
		String title = md != null
				? ProviderUtils.cleanMediaTitle(md.getString(MediaMetadata.METADATA_KEY_TITLE))
				: null;
		if (title == null || title.isEmpty()) {
			binding.nowPlayingCard.setVisibility(View.GONE);
			return;
		}
		String artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST);
		nowPlayingTitle = title;
		nowPlayingArtist = artist;
		nowPlayingQuery = (artist != null && !artist.isEmpty()) ? title + " " + artist : title;
		binding.nowPlayingText.setText((artist != null && !artist.isEmpty()) ? title + "  •  " + artist : title);
		binding.nowPlayingCard.setVisibility(View.VISIBLE);
	}

	private void onNowPlayingClicked() {
		if (nowPlayingNeedsPermission) {
			try {
				startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
			} catch (Exception e) {
				Snackbar.make(binding.Coordinator, R.string.unavailable_text, Snackbar.LENGTH_SHORT).show();
			}
			return;
		}
		if (nowPlayingQuery == null || nowPlayingQuery.isEmpty()) return;
		binding.edittext1.setText(nowPlayingQuery);
		_searchClicked();
	}

	private void openNowPlayingLyricsViewer() {
		if (nowPlayingNeedsPermission) {
			onNowPlayingClicked();
			return;
		}
		if (nowPlayingTitle == null || nowPlayingTitle.isEmpty()) return;
		Intent intent = new Intent(this, LyricsViewActivity.class);
		intent.putExtra(LyricsViewActivity.EXTRA_TITLE, nowPlayingTitle);
		intent.putExtra(LyricsViewActivity.EXTRA_ARTIST, nowPlayingArtist != null ? nowPlayingArtist : "");
		if (localMusic != null && !localMusic.isEmpty()) {
			int matchIdx = ProviderUtils.findConfidentLocalMatchIndex(localMusic, nowPlayingTitle, nowPlayingArtist);
			if (matchIdx >= 0 && matchIdx < localMusic.size()) {
				Object dataObj = localMusic.get(matchIdx).get("data");
				if (dataObj != null) {
					intent.putExtra(LyricsViewActivity.EXTRA_FILE_PATH, dataObj.toString());
				}
			}
		}
		if (nowPlayingController != null) {
			intent.putExtra(LyricsViewActivity.EXTRA_TOKEN, nowPlayingController.getSessionToken());
		}
		startActivity(intent);
	}
}
