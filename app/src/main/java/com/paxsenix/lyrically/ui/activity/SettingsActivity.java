package com.paxsenix.lyrically.ui.activity;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.view.View;

import androidx.activity.EdgeToEdge;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import android.transition.AutoTransition;
import android.transition.TransitionManager;
import android.view.animation.PathInterpolator;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.snackbar.Snackbar;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.data.cache.LyricsCache;
import com.paxsenix.lyrically.databinding.SettingsBinding;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.translation.KuromojiDictionaryManager;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.data.cache.TranslationCache;
import com.paxsenix.lyrically.ui.sheet.AiTranslationConfigBottomSheet;
import com.paxsenix.lyrically.ui.sheet.AppleCookiesBottomSheet;
import com.paxsenix.lyrically.ui.sheet.AppleRegionBottomSheet;
import com.paxsenix.lyrically.ui.sheet.RomanizeLanguagesBottomSheet;
import com.paxsenix.lyrically.ui.sheet.SwitchSourceBottomSheet;
import com.paxsenix.lyrically.ui.sheet.TargetLanguageBottomSheet;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.ThemeManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public class SettingsActivity extends AppCompatActivity {

	private SettingsBinding binding;
	private SharedPreferences preferences;
	private int appliedDynamicColorVersion;

	@Override
	protected void onCreate(Bundle savedInstanceState) {
		EdgeToEdge.enable(this);
		appliedDynamicColorVersion = ThemeManager.getDynamicColorVersion();

		super.onCreate(savedInstanceState);
		binding = SettingsBinding.inflate(getLayoutInflater());
		setContentView(binding.getRoot());

		preferences = getSharedPreferences("theme", MODE_PRIVATE);

		setupToolbar();
		setupThemeToggle();
		setupProviderAndViewer();
		setupAppleMusicSettings();
		setupTranslationAndRomanization();
		setupFilters();
		setupNavigation();
		setupInsets();
		attachSpringFeedback();

		getSupportFragmentManager().setFragmentResultListener(
				SwitchSourceBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshProviderSummary()
		);
		getSupportFragmentManager().setFragmentResultListener(
				AppleRegionBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshAppleMusicSummaries()
		);
		getSupportFragmentManager().setFragmentResultListener(
				AppleCookiesBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshAppleMusicSummaries()
		);
		getSupportFragmentManager().setFragmentResultListener(
				TargetLanguageBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshTranslationAndRomanizationUi(false)
		);
		getSupportFragmentManager().setFragmentResultListener(
				RomanizeLanguagesBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshTranslationAndRomanizationUi(false)
		);
		getSupportFragmentManager().setFragmentResultListener(
				AiTranslationConfigBottomSheet.RESULT_KEY,
				this,
				(key, bundle) -> refreshTranslationAndRomanizationUi(false)
		);
	}

	@Override
	public void onResume() {
		super.onResume();
		if (appliedDynamicColorVersion != ThemeManager.getDynamicColorVersion()) {
			recreate();
			return;
		}
		refreshSwitches();
		refreshProviderSummary();
		refreshAppleMusicSummaries();
		refreshTranslationAndRomanizationUi(false);
	}

	private void setupToolbar() {
		binding.Toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
	}

	private void attachSpringFeedback() {
		ExpressiveMotion.attachSpringPress(binding.pureBlackRow);
		ExpressiveMotion.attachSpringPress(binding.dynamicColorRow);
		ExpressiveMotion.attachSpringPress(binding.changeSourceRow);
		ExpressiveMotion.attachSpringPress(binding.includeSpeakerLabelsRow);
		ExpressiveMotion.attachSpringPress(binding.preferLocalViewerRow);
		ExpressiveMotion.attachSpringPress(binding.clearCacheRow);
		ExpressiveMotion.attachSpringPress(binding.appleRegionRow);
		ExpressiveMotion.attachSpringPress(binding.appleCookiesRow);
		ExpressiveMotion.attachSpringPress(binding.appleSkipCacheRow);
		ExpressiveMotion.attachSpringPress(binding.translationEnableRow);
		ExpressiveMotion.attachSpringPress(binding.translationAiConfigRow);
		ExpressiveMotion.attachSpringPress(binding.translationLangRow);
		ExpressiveMotion.attachSpringPress(binding.romanizationEnableRow);
		ExpressiveMotion.attachSpringPress(binding.romanizationLangsRow);
		ExpressiveMotion.attachSpringPress(binding.romanizationTtmlLineLevelRow);
		ExpressiveMotion.attachSpringPress(binding.showExplicitRow);
		ExpressiveMotion.attachSpringPress(binding.showWithoutLyricsRow);
		ExpressiveMotion.attachSpringPress(binding.excludeFoldersRow);
	}

	private void setupThemeToggle() {
		int checkedId;
		switch (ThemeManager.getMode(this)) {
			case ThemeManager.MODE_LIGHT:
				checkedId = R.id.theme_light_button;
				break;
			case ThemeManager.MODE_DARK:
				checkedId = R.id.theme_dark_button;
				break;
			case ThemeManager.MODE_SYSTEM:
			default:
				checkedId = R.id.theme_system_button;
				break;
		}
		binding.themeToggleGroup.check(checkedId);
		binding.themeToggleGroup.addOnButtonCheckedListener((group, buttonId, isChecked) -> {
			if (!isChecked) return;
			int mode;
			if (buttonId == R.id.theme_light_button) {
				mode = ThemeManager.MODE_LIGHT;
			} else if (buttonId == R.id.theme_dark_button) {
				mode = ThemeManager.MODE_DARK;
			} else {
				mode = ThemeManager.MODE_SYSTEM;
			}
			if (mode != ThemeManager.getMode(SettingsActivity.this)) {
				ThemeManager.setMode(SettingsActivity.this, mode);
				refreshAppearanceGroupUi(true);
			}
		});

		binding.pureBlackRow.setOnClickListener(v -> {
			boolean next = !binding.pureBlackSwitch.isChecked();
			binding.pureBlackSwitch.setChecked(next);
			ThemeManager.setPureBlackEnabled(this, next);
			if (ThemeManager.isNightModeActive(this)) {
				recreate();
			}
		});

		if (ThemeManager.isDynamicColorAvailable()) {
			binding.dynamicColorRow.setOnClickListener(v -> {
				boolean next = !binding.dynamicColorSwitch.isChecked();
				binding.dynamicColorSwitch.setChecked(next);
				ThemeManager.setDynamicColorEnabled(this, next);
				recreate();
			});
		}
		refreshAppearanceGroupUi(false);
	}

	private void refreshAppearanceGroupUi(boolean animate) {
		if (animate) {
			beginExpressiveLayoutTransition();
		}
		boolean showPureBlack = ThemeManager.getMode(this) != ThemeManager.MODE_LIGHT;
		boolean showDynamic = ThemeManager.isDynamicColorAvailable();
		binding.pureBlackRow.setVisibility(showPureBlack ? View.VISIBLE : View.GONE);
		binding.dynamicColorRow.setVisibility(showDynamic ? View.VISIBLE : View.GONE);

		List<View> visibleRows = new ArrayList<>();
		visibleRows.add(binding.themeCard);
		if (showPureBlack) visibleRows.add(binding.pureBlackRow);
		if (showDynamic) visibleRows.add(binding.dynamicColorRow);

		int count = visibleRows.size();
		for (int i = 0; i < count; i++) {
			int bgRes;
			if (count == 1) {
				bgRes = R.drawable.rv_ripple_single;
			} else if (i == 0) {
				bgRes = R.drawable.rv_ripple_top;
			} else if (i == count - 1) {
				bgRes = R.drawable.rv_ripple_bottom;
			} else {
				bgRes = R.drawable.rv_ripple;
			}
			visibleRows.get(i).setBackgroundResource(bgRes);
		}
	}

	private void setupProviderAndViewer() {
		binding.includeSpeakerLabelsRow.setOnClickListener(v -> {
			boolean next = !binding.includeSpeakerLabelsSwitch.isChecked();
			binding.includeSpeakerLabelsSwitch.setChecked(next);
			AppPreferences.setIncludeSpeakerLabels(this, next);
		});

		binding.preferLocalViewerRow.setOnClickListener(v -> {
			boolean next = !binding.preferLocalViewerSwitch.isChecked();
			binding.preferLocalViewerSwitch.setChecked(next);
			AppPreferences.setPreferLocalLyricsInViewer(this, next);
		});

		binding.clearCacheRow.setOnClickListener(v -> {
			LyricsCache.clear(this);
			TranslationCache.clear(this);
			Snackbar.make(binding.Coordinator, R.string.cache_cleared_message, Snackbar.LENGTH_SHORT).show();
		});
	}

	private void setupAppleMusicSettings() {
		binding.appleRegionRow.setOnClickListener(v ->
				new AppleRegionBottomSheet().show(getSupportFragmentManager(), AppleRegionBottomSheet.TAG));

		binding.appleCookiesRow.setOnClickListener(v ->
				new AppleCookiesBottomSheet().show(getSupportFragmentManager(), AppleCookiesBottomSheet.TAG));

		binding.appleSkipCacheRow.setOnClickListener(v -> {
			boolean next = !binding.appleSkipCacheSwitch.isChecked();
			binding.appleSkipCacheSwitch.setChecked(next);
			AppPreferences.setAppleSkipCache(this, next);
		});
	}

	private void setupTranslationAndRomanization() {
		binding.translationEnableRow.setOnClickListener(v -> {
			boolean next = !binding.translationEnableSwitch.isChecked();
			binding.translationEnableSwitch.setChecked(next);
			AppPreferences.setTranslationEnabled(this, next);
			refreshTranslationAndRomanizationUi(true);
		});

		binding.translationProviderToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
			if (!isChecked) return;
			String nextProvider = (checkedId == R.id.translation_provider_ai_btn)
					? AppPreferences.TRANSLATION_PROVIDER_OPENAI
					: AppPreferences.TRANSLATION_PROVIDER_GOOGLE;
			if (!nextProvider.equals(AppPreferences.getTranslationProvider(this))) {
				AppPreferences.setTranslationProvider(this, nextProvider);
				refreshTranslationAndRomanizationUi(true);
			}
		});

		binding.translationAiConfigRow.setOnClickListener(v ->
				new AiTranslationConfigBottomSheet().show(getSupportFragmentManager(), AiTranslationConfigBottomSheet.TAG));

		binding.translationLangRow.setOnClickListener(v ->
				new TargetLanguageBottomSheet().show(getSupportFragmentManager(), TargetLanguageBottomSheet.TAG));

		binding.translationModeToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
			if (!isChecked) return;
			String mode = (checkedId == R.id.translation_mode_replace_btn)
					? AppPreferences.LRC_MODE_REPLACE
					: AppPreferences.LRC_MODE_BOTH;
			AppPreferences.setTranslationLrcMode(this, mode);
		});

		binding.romanizationEnableRow.setOnClickListener(v -> {
			boolean next = !binding.romanizationEnableSwitch.isChecked();
			binding.romanizationEnableSwitch.setChecked(next);
			AppPreferences.setRomanizationEnabled(this, next);
			refreshTranslationAndRomanizationUi(true);
		});

		binding.romanizationLangsRow.setOnClickListener(v ->
				new RomanizeLanguagesBottomSheet().show(getSupportFragmentManager(), RomanizeLanguagesBottomSheet.TAG));

		binding.romanizationModeToggleGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
			if (!isChecked) return;
			String mode = (checkedId == R.id.romanization_mode_replace_btn)
					? AppPreferences.LRC_MODE_REPLACE
					: AppPreferences.LRC_MODE_BOTH;
			AppPreferences.setRomanizationLrcMode(this, mode);
		});

		binding.romanizationTtmlLineLevelRow.setOnClickListener(v -> {
			boolean next = !binding.romanizationTtmlLineLevelSwitch.isChecked();
			binding.romanizationTtmlLineLevelSwitch.setChecked(next);
			AppPreferences.setTtmlLineLevelRomanization(this, next);
		});

		binding.romanizationJaDictRow.setOnClickListener(v -> onJapaneseDictionaryClicked());

		refreshTranslationAndRomanizationUi(false);
	}

	private void onJapaneseDictionaryClicked() {
		if (KuromojiDictionaryManager.isDownloading()) {
			KuromojiDictionaryManager.cancelDownload();
			refreshJapaneseDictRow(false, 0);
			return;
		}
		if (KuromojiDictionaryManager.isDownloaded(this)) {
			String sizeLabel = formatMb(KuromojiDictionaryManager.getInstalledSizeBytes(this));
			new MaterialAlertDialogBuilder(this)
					.setTitle(R.string.ja_dict_delete_confirm_title)
					.setMessage(getString(R.string.ja_dict_delete_confirm_msg, sizeLabel))
					.setNegativeButton(R.string.cancel_text, null)
					.setPositiveButton(R.string.remove_text, (d, which) -> {
						KuromojiDictionaryManager.delete(this);
						refreshJapaneseDictRow(false, 0);
						Snackbar.make(binding.Coordinator, R.string.ja_dict_deleted, Snackbar.LENGTH_SHORT).show();
					})
					.show();
			return;
		}
		refreshJapaneseDictRow(true, -1);
		KuromojiDictionaryManager.downloadAsync(this, null);
	}

	private final KuromojiDictionaryManager.DownloadCallback jaDictListener =
			new KuromojiDictionaryManager.DownloadCallback() {
				@Override
				public void onProgress(long downloadedBytes, long totalBytes) {
					if (isDestroyed() || isFinishing() || binding == null) return;
					int pct = totalBytes > 0 ? (int) Math.min(100L, (downloadedBytes * 100L) / totalBytes) : -1;
					refreshJapaneseDictRow(true, pct);
				}

				@Override
				public void onSuccess() {
					if (isDestroyed() || isFinishing() || binding == null) return;
					refreshJapaneseDictRow(false, 0);
					Snackbar.make(binding.Coordinator, R.string.ja_dict_download_success, Snackbar.LENGTH_SHORT).show();
				}

				@Override
				public void onError(String message) {
					if (isDestroyed() || isFinishing() || binding == null) return;
					refreshJapaneseDictRow(false, 0);
					if (!"Cancelled".equalsIgnoreCase(message)) {
						Snackbar.make(binding.Coordinator,
								getString(R.string.ja_dict_download_failed, message),
								Snackbar.LENGTH_LONG).show();
					}
				}
			};

	@Override
	protected void onStart() {
		super.onStart();
		KuromojiDictionaryManager.addListener(jaDictListener);
		refreshJapaneseDictRow(KuromojiDictionaryManager.isDownloading(), -1);
	}

	@Override
	protected void onStop() {
		KuromojiDictionaryManager.removeListener(jaDictListener);
		super.onStop();
	}

	private void refreshJapaneseDictRow(boolean downloading, int percent) {
		if (binding == null) return;
		if (downloading) {
			binding.romanizationJaDictProgress.setVisibility(View.VISIBLE);
			if (percent < 0) {
				binding.romanizationJaDictProgress.setIndeterminate(true);
				binding.romanizationJaDictStatus.setText(R.string.ja_dict_downloading_indeterminate);
			} else {
				binding.romanizationJaDictProgress.setIndeterminate(false);
				binding.romanizationJaDictProgress.setProgressCompat(percent, true);
				binding.romanizationJaDictStatus.setText(getString(R.string.ja_dict_downloading, percent));
			}
			binding.romanizationJaDictIcon.setImageResource(R.drawable.ic_close);
		} else {
			binding.romanizationJaDictProgress.setVisibility(View.GONE);
			if (KuromojiDictionaryManager.isDownloaded(this)) {
				String sizeLabel = formatMb(KuromojiDictionaryManager.getInstalledSizeBytes(this));
				binding.romanizationJaDictStatus.setText(getString(R.string.ja_dict_downloaded, sizeLabel));
				binding.romanizationJaDictIcon.setImageResource(R.drawable.ic_check_circle_24);
			} else {
				binding.romanizationJaDictStatus.setText(R.string.ja_dict_not_downloaded);
				binding.romanizationJaDictIcon.setImageResource(R.drawable.ic_download);
			}
		}
	}

	private static String formatMb(long bytes) {
		return String.format(Locale.US, "%.1f MB", Math.max(0L, bytes) / (1024.0 * 1024.0));
	}

	private void beginExpressiveLayoutTransition() {
		AutoTransition transition = new AutoTransition();
		transition.setDuration(260L);
		transition.setInterpolator(new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f));
		TransitionManager.beginDelayedTransition(binding.body, transition);
	}

	private void refreshTranslationAndRomanizationUi(boolean animate) {
		if (animate) {
			beginExpressiveLayoutTransition();
		}

		boolean transOn = AppPreferences.isTranslationEnabled(this);
		binding.translationEnableSwitch.setChecked(transOn);
		binding.translationOptionsContainer.setVisibility(transOn ? View.VISIBLE : View.GONE);
		binding.translationEnableRow.setBackgroundResource(
				transOn ? R.drawable.rv_ripple_top : R.drawable.rv_ripple_single);

		boolean isAi = AppPreferences.TRANSLATION_PROVIDER_OPENAI.equals(AppPreferences.getTranslationProvider(this));
		binding.translationProviderToggleGroup.check(
				isAi ? R.id.translation_provider_ai_btn : R.id.translation_provider_google_btn);
		binding.translationAiConfigRow.setVisibility(isAi ? View.VISIBLE : View.GONE);
		String model = AppPreferences.getAiModel(this);
		boolean hasKey = !AppPreferences.getAiApiKey(this).isEmpty();
		binding.translationAiConfigValue.setText(getString(
				hasKey ? R.string.ai_config_summary_ready : R.string.ai_config_summary_no_key, model));

		String targetCode = AppPreferences.getTargetTranslationLang(this);
		binding.translationLangValue.setText(formatTargetLanguageLabel(targetCode));

		String transMode = AppPreferences.getTranslationLrcMode(this);
		binding.translationModeToggleGroup.check(
				AppPreferences.LRC_MODE_REPLACE.equals(transMode)
						? R.id.translation_mode_replace_btn
						: R.id.translation_mode_both_btn);

		boolean romOn = AppPreferences.isRomanizationEnabled(this);
		binding.romanizationEnableSwitch.setChecked(romOn);
		binding.romanizationOptionsContainer.setVisibility(romOn ? View.VISIBLE : View.GONE);
		binding.romanizationEnableRow.setBackgroundResource(
				romOn ? R.drawable.rv_ripple_top : R.drawable.rv_ripple_single);

		binding.romanizationLangsValue.setText(formatRomanizeLanguagesLabel(AppPreferences.getRomanizeLanguages(this)));

		String romMode = AppPreferences.getRomanizationLrcMode(this);
		binding.romanizationModeToggleGroup.check(
				AppPreferences.LRC_MODE_REPLACE.equals(romMode)
						? R.id.romanization_mode_replace_btn
						: R.id.romanization_mode_both_btn);
		binding.romanizationTtmlLineLevelSwitch.setChecked(
				AppPreferences.isTtmlLineLevelRomanization(this));
		refreshJapaneseDictRow(KuromojiDictionaryManager.isDownloading(), -1);
	}

	private String formatTargetLanguageLabel(String code) {
		for (String[] pair : LyricsProcessor.TARGET_LANGUAGE_CHOICES) {
			if (pair[0].equalsIgnoreCase(code)) {
				return pair[1] + " (" + pair[0] + ")";
			}
		}
		return code;
	}

	private String formatRomanizeLanguagesLabel(Set<String> selected) {
		if (selected == null || selected.isEmpty() || selected.contains(AppPreferences.ROMANIZE_LANG_ALL)) {
			return getString(R.string.romanization_langs_all);
		}
		List<String> names = new ArrayList<>();
		for (int i = 1; i < LyricsProcessor.ROMANIZE_LANGUAGE_CHOICES.length; i++) {
			if (selected.contains(LyricsProcessor.ROMANIZE_LANGUAGE_CHOICES[i][0])) {
				names.add(LyricsProcessor.ROMANIZE_LANGUAGE_CHOICES[i][1]);
			}
		}
		if (names.isEmpty()) return getString(R.string.romanization_langs_all);
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < names.size(); i++) {
			if (i > 0) sb.append(", ");
			sb.append(names.get(i));
		}
		return sb.toString();
	}

	private void setupFilters() {
		binding.showExplicitRow.setOnClickListener(v -> {
			boolean target = !binding.showExplicitSwitch.isChecked();
			binding.showExplicitSwitch.setChecked(target);
			if (target) {
				preferences.edit().remove("hideExplicitSongs").apply();
			} else {
				preferences.edit().putString("hideExplicitSongs", "true").apply();
			}
		});

		binding.showWithoutLyricsRow.setOnClickListener(v -> {
			boolean target = !binding.showWithoutLyricsSwitch.isChecked();
			if (target && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
				try {
					startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
							Uri.parse("package:" + getApplicationContext().getPackageName())));
				} catch (ActivityNotFoundException e) {
					try {
						startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
					} catch (ActivityNotFoundException ignored) {
						Snackbar.make(binding.Coordinator, R.string.storage_permission_unavailable, Snackbar.LENGTH_SHORT).show();
					}
				}
				return;
			}
			binding.showWithoutLyricsSwitch.setChecked(target);
			if (target) {
				preferences.edit().putString("showSongsWithoutLyrics", "true").apply();
			} else {
				preferences.edit().remove("showSongsWithoutLyrics").apply();
			}
			LocalUtils.invalidateLibraryCache();
		});

		refreshSwitches();
	}

	private void refreshSwitches() {
		binding.pureBlackSwitch.setChecked(ThemeManager.isPureBlackEnabled(this));
		binding.dynamicColorSwitch.setChecked(ThemeManager.isDynamicColorEnabled(this));
		binding.includeSpeakerLabelsSwitch.setChecked(AppPreferences.isIncludeSpeakerLabels(this));
		binding.preferLocalViewerSwitch.setChecked(AppPreferences.isPreferLocalLyricsInViewer(this));
		binding.appleSkipCacheSwitch.setChecked(AppPreferences.isAppleSkipCache(this));
		binding.showExplicitSwitch.setChecked(!preferences.contains("hideExplicitSongs"));
		binding.showWithoutLyricsSwitch.setChecked(preferences.contains("showSongsWithoutLyrics"));
	}

	private void refreshProviderSummary() {
		String primary = AppPreferences.getPrimarySource(this);
		binding.changeSourceDesc.setText(ProviderRouter.getDisplayName(primary));
	}

	private void refreshAppleMusicSummaries() {
		String region = AppPreferences.getAppleStorefront(this).toUpperCase(Locale.US);
		binding.appleRegionValue.setText(region);
		boolean hasCookies = !AppPreferences.getAppleCookies(this).isEmpty();
		binding.appleCookiesValue.setText(hasCookies ? R.string.apple_cookies_configured : R.string.apple_cookies_not_set);
	}

	private void setupNavigation() {
		binding.changeSourceRow.setOnClickListener(v -> new SwitchSourceBottomSheet()
				.show(getSupportFragmentManager(), SwitchSourceBottomSheet.TAG));

		binding.excludeFoldersRow.setOnClickListener(v ->
				startActivity(new Intent(SettingsActivity.this, ExcludeFoldersActivity.class)));
	}

	private void setupInsets() {
		final int baseBottom = dp(32);
		ViewCompat.setOnApplyWindowInsetsListener(binding.Coordinator, (v, insets) -> {
			Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
			binding.nestedScroll.setPadding(bars.left, 0, bars.right, bars.bottom + baseBottom);
			return insets;
		});
	}

	private int dp(int value) {
		return Math.round(value * getResources().getDisplayMetrics().density);
	}
}
