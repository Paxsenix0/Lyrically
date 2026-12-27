package com.paxsenix.lyrically.data.prefs;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;

import androidx.annotation.Nullable;

import com.paxsenix.lyrically.providers.ProviderRouter;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class AppPreferences {

	private static final String PREFS_SOURCE = "source";
	private static final String PREFS_THEME = "theme";
	private static final String PREFS_APPLE_SECRETS = "apple_music_secrets";
	private static final String PREFS_AI_SECRETS = "ai_translation_secrets";
	private static final String PREFS_TRACK_OFFSETS = "lyrics_track_offsets";

	public static final int MAX_TRACK_LYRICS_OFFSET_MS = 10000;

	private static final String KEY_PRIMARY_SOURCE = "src";
	private static final String KEY_PROVIDER_ORDER = "provider_order";
	private static final String KEY_DISABLED_PROVIDERS = "disabled_providers";
	private static final String KEY_PREFER_LOCAL_VIEWER = "prefer_local_lyrics_viewer";
	private static final String KEY_SKIP_EXISTING_BATCH = "batch_skip_existing";
	private static final String KEY_APPLE_STOREFRONT = "apple_storefront";
	private static final String KEY_APPLE_COOKIES = "apple_cookies";
	private static final String KEY_APPLE_SKIP_CACHE = "apple_skip_cache";
	private static final String KEY_INCLUDE_SPEAKER_LABELS = "include_speaker_labels";
	private static final String KEY_TRANSLATION_ENABLED = "translation_enabled";
	private static final String KEY_TRANSLATION_TARGET_LANG = "translation_target_lang";
	private static final String KEY_TRANSLATION_LRC_MODE = "translation_lrc_mode";
	private static final String KEY_ROMANIZATION_ENABLED = "romanization_enabled";
	private static final String KEY_ROMANIZATION_LANGUAGES = "romanization_languages";
	private static final String KEY_ROMANIZATION_LRC_MODE = "romanization_lrc_mode";
	private static final String KEY_TTML_LINE_LEVEL_ROMANIZATION = "ttml_line_level_romanization";
	private static final String KEY_TRANSLATION_PROVIDER = "translation_provider";
	private static final String KEY_AI_BASE_URL = "ai_base_url";
	private static final String KEY_AI_API_KEY = "ai_api_key";
	private static final String KEY_AI_MODEL = "ai_model";
	private static final String KEY_AI_SYSTEM_PROMPT = "ai_system_prompt";
	private static final String KEY_LYRICS_FONT_PATH = "lyrics_custom_font_path";
	private static final String KEY_LYRICS_FONT_NAME = "lyrics_custom_font_name";
	private static final String KEY_LYRICS_TEXT_SIZE_SP = "lyrics_text_size_sp";
	private static final String KEY_LYRICS_ANIM_DURATION_MS = "lyrics_anim_duration_ms";
	private static final String KEY_LYRICS_LIFT_DP = "lyrics_lift_dp";
	private static final String KEY_LYRICS_GLOW_INTENSITY = "lyrics_glow_intensity";
	private static final String KEY_LYRICS_GLOW_THRESHOLD_MS = "lyrics_glow_threshold_ms";
	private static final String KEY_LYRICS_CURVE_X1 = "lyrics_curve_x1";
	private static final String KEY_LYRICS_CURVE_Y1 = "lyrics_curve_y1";
	private static final String KEY_LYRICS_CURVE_X2 = "lyrics_curve_x2";
	private static final String KEY_LYRICS_CURVE_Y2 = "lyrics_curve_y2";
	private static final String KEY_LYRICS_FONT_WEIGHT = "lyrics_font_weight";
	private static final String KEY_LYRICS_LETTER_SPACING = "lyrics_letter_spacing";
	private static final String KEY_LYRICS_LINE_SPACING_DP = "lyrics_line_spacing_dp";
	private static final String KEY_LYRICS_INACTIVE_SCALE = "lyrics_inactive_scale";
	private static final String KEY_LYRICS_ANCHOR_PERCENT = "lyrics_anchor_percent";
	private static final String KEY_LYRICS_LIFT_STIFFNESS = "lyrics_lift_stiffness";
	private static final String KEY_LYRICS_POP_SCALE = "lyrics_pop_scale";
	private static final String KEY_LYRICS_SWEEP_FEATHER_DP = "lyrics_sweep_feather_dp";
	private static final String KEY_LYRICS_INACTIVE_OPACITY = "lyrics_inactive_opacity";
	private static final String KEY_LYRICS_WAVE_STAGGER_MS = "lyrics_wave_stagger_ms";
	private static final String KEY_LYRICS_BG_ANIMATED = "lyrics_bg_animated";
	private static final String KEY_LYRICS_BG_SATURATION = "lyrics_bg_saturation";
	private static final String KEY_LYRICS_KEEP_SCREEN_ON = "lyrics_keep_screen_on";
	private static final String KEY_LYRICS_SHOW_CREDITS = "lyrics_show_credits";
	private static final String KEY_LYRICS_BLUR_ENABLED = "lyrics_blur_enabled";
	private static final String KEY_LYRICS_BLUR_STRENGTH = "lyrics_blur_strength";

	public static final String FONT_WEIGHT_REGULAR = "regular";
	public static final String FONT_WEIGHT_MEDIUM = "medium";
	public static final String FONT_WEIGHT_BOLD = "bold";

	public static final float DEFAULT_LYRICS_TEXT_SIZE_SP = 34f;
	public static final int DEFAULT_LYRICS_ANIM_DURATION_MS = 750;
	public static final float DEFAULT_LYRICS_LIFT_DP = 2.0f;
	public static final float DEFAULT_LYRICS_GLOW_INTENSITY = 1.0f;
	public static final int DEFAULT_LYRICS_GLOW_THRESHOLD_MS = 1000;
	public static final float DEFAULT_LYRICS_CURVE_X1 = 0.40f;
	public static final float DEFAULT_LYRICS_CURVE_Y1 = 0.10f;
	public static final float DEFAULT_LYRICS_CURVE_X2 = 0.00f;
	public static final float DEFAULT_LYRICS_CURVE_Y2 = 1.00f;
	public static final String DEFAULT_LYRICS_FONT_WEIGHT = FONT_WEIGHT_BOLD;
	public static final float DEFAULT_LYRICS_LETTER_SPACING = 0.00f;
	public static final int DEFAULT_LYRICS_LINE_SPACING_DP = 20;
	public static final float DEFAULT_LYRICS_INACTIVE_SCALE = 0.98f;
	public static final int DEFAULT_LYRICS_ANCHOR_PERCENT = 8;
	public static final float DEFAULT_LYRICS_LIFT_STIFFNESS = 25f;
	public static final float DEFAULT_LYRICS_POP_SCALE = 1.14f;
	public static final float DEFAULT_LYRICS_SWEEP_FEATHER_DP = 30f;
	public static final int DEFAULT_LYRICS_INACTIVE_OPACITY = 18;
	public static final int DEFAULT_LYRICS_WAVE_STAGGER_MS = 25;
	public static final boolean DEFAULT_LYRICS_BG_ANIMATED = true;
	public static final float DEFAULT_LYRICS_BG_SATURATION = 2.5f;
	public static final boolean DEFAULT_LYRICS_KEEP_SCREEN_ON = true;
	public static final boolean DEFAULT_LYRICS_SHOW_CREDITS = true;
	public static final boolean DEFAULT_LYRICS_BLUR_ENABLED = true;
	public static final float DEFAULT_LYRICS_BLUR_STRENGTH = 1.0f;

	public static final String DEFAULT_APPLE_STOREFRONT = "id";
	public static final String DEFAULT_TRANSLATION_LANG = "en";
	public static final String LRC_MODE_BOTH = "both";
	public static final String LRC_MODE_REPLACE = "replace";
	public static final String ROMANIZE_LANG_ALL = "all";
	public static final String TRANSLATION_PROVIDER_GOOGLE = "google";
	public static final String TRANSLATION_PROVIDER_OPENAI = "openai";
	public static final String DEFAULT_AI_BASE_URL = "https://api.openai.com/v1";
	public static final String DEFAULT_AI_MODEL = "gpt-4o-mini";
	public static final String DEFAULT_AI_SYSTEM_PROMPT =
			"You are a professional song lyrics translator. Translate the lyrics naturally into {target_language}, preserving emotion and line-by-line alignment. Output ONLY the translated lines in exact order with no numbering, no blank lines, and no commentary.";

	private AppPreferences() {
	}

	public static String getPrimarySource(Context context) {
		SharedPreferences sp = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE);
		return sp.getString(KEY_PRIMARY_SOURCE, ProviderRouter.DEFAULT_PROVIDER);
	}

	public static void setPrimarySource(Context context, String src) {
		if (src == null || src.isEmpty()) return;
		context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_PRIMARY_SOURCE, src)
				.apply();
	}

	public static List<String> getProviderPriorityOrder(Context context) {
		SharedPreferences sp = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE);
		String saved = sp.getString(KEY_PROVIDER_ORDER, "");
		List<String> allKeys = ProviderRouter.getAllProviderKeys();
		LinkedHashSet<String> ordered = new LinkedHashSet<>();

		if (!saved.isEmpty()) {
			for (String item : saved.split(",")) {
				String key = item.trim();
				if (allKeys.contains(key)) {
					ordered.add(key);
				}
			}
		} else {
			String primary = getPrimarySource(context);
			if (allKeys.contains(primary)) {
				ordered.add(primary);
			}
		}
		ordered.addAll(allKeys);
		return new ArrayList<>(ordered);
	}

	public static void setProviderPriorityOrder(Context context, List<String> order) {
		if (order == null || order.isEmpty()) return;
		StringBuilder sb = new StringBuilder();
		for (int i = 0; i < order.size(); i++) {
			if (i > 0) sb.append(',');
			sb.append(order.get(i));
		}
		SharedPreferences.Editor editor = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE).edit();
		editor.putString(KEY_PROVIDER_ORDER, sb.toString());

		Set<String> disabled = getDisabledProviders(context);
		for (String key : order) {
			if (!disabled.contains(key)) {
				editor.putString(KEY_PRIMARY_SOURCE, key);
				break;
			}
		}
		editor.apply();
	}

	public static Set<String> getDisabledProviders(Context context) {
		SharedPreferences sp = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE);
		String raw = sp.getString(KEY_DISABLED_PROVIDERS, "");
		Set<String> result = new HashSet<>();
		if (!raw.isEmpty()) {
			for (String item : raw.split(",")) {
				String key = item.trim();
				if (!key.isEmpty()) result.add(key);
			}
		}
		return result;
	}

	public static void setDisabledProviders(Context context, Set<String> disabled) {
		StringBuilder sb = new StringBuilder();
		if (disabled != null) {
			boolean first = true;
			for (String key : disabled) {
				if (key == null || key.trim().isEmpty()) continue;
				if (!first) sb.append(',');
				sb.append(key.trim());
				first = false;
			}
		}
		SharedPreferences.Editor editor = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE).edit();
		editor.putString(KEY_DISABLED_PROVIDERS, sb.toString());
		List<String> order = getProviderPriorityOrder(context);
		for (String key : order) {
			if (disabled == null || !disabled.contains(key)) {
				editor.putString(KEY_PRIMARY_SOURCE, key);
				break;
			}
		}
		editor.apply();
	}

	public static List<String> getEnabledProviderChain(Context context) {
		List<String> order = getProviderPriorityOrder(context);
		Set<String> disabled = getDisabledProviders(context);
		List<String> enabled = new ArrayList<>();
		for (String key : order) {
			if (!disabled.contains(key)) {
				enabled.add(key);
			}
		}
		if (enabled.isEmpty()) {
			enabled.add(getPrimarySource(context));
		}
		return enabled;
	}

	public static boolean isPreferLocalLyricsInViewer(Context context) {
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_PREFER_LOCAL_VIEWER, false);
	}

	public static void setPreferLocalLyricsInViewer(Context context, boolean preferLocal) {
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_PREFER_LOCAL_VIEWER, preferLocal)
				.apply();
	}

	public static boolean isSkipExistingInBatch(Context context) {
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_SKIP_EXISTING_BATCH, false);
	}

	public static void setSkipExistingInBatch(Context context, boolean skip) {
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_SKIP_EXISTING_BATCH, skip)
				.apply();
	}

	public static String getAppleStorefront(Context context) {
		if (context == null) return DEFAULT_APPLE_STOREFRONT;
		String raw = context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE)
				.getString(KEY_APPLE_STOREFRONT, DEFAULT_APPLE_STOREFRONT);
		return sanitizeStorefront(raw);
	}

	public static void setAppleStorefront(Context context, String storefront) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_APPLE_STOREFRONT, sanitizeStorefront(storefront))
				.apply();
	}

	public static String sanitizeStorefront(String raw) {
		if (raw == null) return DEFAULT_APPLE_STOREFRONT;
		String cleaned = raw.trim().toLowerCase(Locale.US).replaceAll("[^a-z]", "");
		return cleaned.length() == 2 ? cleaned : DEFAULT_APPLE_STOREFRONT;
	}

	public static String getAppleCookies(Context context) {
		if (context == null) return "";
		return context.getSharedPreferences(PREFS_APPLE_SECRETS, Context.MODE_PRIVATE)
				.getString(KEY_APPLE_COOKIES, "");
	}

	public static void setAppleCookies(Context context, String cookies) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_APPLE_SECRETS, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_APPLE_COOKIES, cookies != null ? cookies.trim() : "")
				.apply();
	}

	public static boolean isAppleSkipCache(Context context) {
		if (context == null) return false;
		return context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE)
				.getBoolean(KEY_APPLE_SKIP_CACHE, false);
	}

	public static void setAppleSkipCache(Context context, boolean skipCache) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_SOURCE, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_APPLE_SKIP_CACHE, skipCache)
				.apply();
	}

	public static boolean isIncludeSpeakerLabels(Context context) {
		if (context == null) return true;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_INCLUDE_SPEAKER_LABELS, true);
	}

	public static void setIncludeSpeakerLabels(Context context, boolean include) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_INCLUDE_SPEAKER_LABELS, include)
				.apply();
	}

	public static boolean isTranslationEnabled(Context context) {
		if (context == null) return false;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_TRANSLATION_ENABLED, false);
	}

	public static void setTranslationEnabled(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_TRANSLATION_ENABLED, enabled)
				.apply();
	}

	public static String getTargetTranslationLang(Context context) {
		if (context == null) return DEFAULT_TRANSLATION_LANG;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_TRANSLATION_TARGET_LANG, DEFAULT_TRANSLATION_LANG);
		return (val == null || val.trim().isEmpty()) ? DEFAULT_TRANSLATION_LANG : val.trim();
	}

	public static void setTargetTranslationLang(Context context, String langCode) {
		if (context == null) return;
		String clean = (langCode == null || langCode.trim().isEmpty())
				? DEFAULT_TRANSLATION_LANG : langCode.trim();
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_TRANSLATION_TARGET_LANG, clean)
				.apply();
	}

	public static String getTranslationLrcMode(Context context) {
		if (context == null) return LRC_MODE_BOTH;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_TRANSLATION_LRC_MODE, LRC_MODE_BOTH);
		return LRC_MODE_REPLACE.equals(val) ? LRC_MODE_REPLACE : LRC_MODE_BOTH;
	}

	public static void setTranslationLrcMode(Context context, String mode) {
		if (context == null) return;
		String safe = LRC_MODE_REPLACE.equals(mode) ? LRC_MODE_REPLACE : LRC_MODE_BOTH;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_TRANSLATION_LRC_MODE, safe)
				.apply();
	}

	public static boolean isRomanizationEnabled(Context context) {
		if (context == null) return false;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_ROMANIZATION_ENABLED, false);
	}

	public static void setRomanizationEnabled(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_ROMANIZATION_ENABLED, enabled)
				.apply();
	}

	public static Set<String> getRomanizeLanguages(Context context) {
		Set<String> result = new LinkedHashSet<>();
		if (context == null) {
			result.add(ROMANIZE_LANG_ALL);
			return result;
		}
		String raw = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_ROMANIZATION_LANGUAGES, ROMANIZE_LANG_ALL);
		if (raw == null || raw.trim().isEmpty()) {
			result.add(ROMANIZE_LANG_ALL);
			return result;
		}
		for (String part : raw.split(",")) {
			String code = part.trim().toLowerCase(Locale.US);
			if (!code.isEmpty()) result.add(code);
		}
		if (result.isEmpty()) result.add(ROMANIZE_LANG_ALL);
		return result;
	}

	public static void setRomanizeLanguages(Context context, Set<String> languages) {
		if (context == null) return;
		StringBuilder sb = new StringBuilder();
		if (languages != null && !languages.isEmpty()) {
			if (languages.contains(ROMANIZE_LANG_ALL)) {
				sb.append(ROMANIZE_LANG_ALL);
			} else {
				boolean first = true;
				for (String lang : languages) {
					if (lang == null || lang.trim().isEmpty()) continue;
					if (!first) sb.append(',');
					sb.append(lang.trim().toLowerCase(Locale.US));
					first = false;
				}
			}
		}
		String saved = sb.length() == 0 ? ROMANIZE_LANG_ALL : sb.toString();
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_ROMANIZATION_LANGUAGES, saved)
				.apply();
	}

	public static String getRomanizationLrcMode(Context context) {
		if (context == null) return LRC_MODE_BOTH;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_ROMANIZATION_LRC_MODE, LRC_MODE_BOTH);
		return LRC_MODE_REPLACE.equals(val) ? LRC_MODE_REPLACE : LRC_MODE_BOTH;
	}

	public static void setRomanizationLrcMode(Context context, String mode) {
		if (context == null) return;
		String safe = LRC_MODE_REPLACE.equals(mode) ? LRC_MODE_REPLACE : LRC_MODE_BOTH;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_ROMANIZATION_LRC_MODE, safe)
				.apply();
	}

	public static boolean isTtmlLineLevelRomanization(Context context) {
		if (context == null) return false;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_TTML_LINE_LEVEL_ROMANIZATION, false);
	}

	public static void setTtmlLineLevelRomanization(Context context, boolean lineLevel) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_TTML_LINE_LEVEL_ROMANIZATION, lineLevel)
				.apply();
	}

	public static String getTranslationProvider(Context context) {
		if (context == null) return TRANSLATION_PROVIDER_GOOGLE;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_TRANSLATION_PROVIDER, TRANSLATION_PROVIDER_GOOGLE);
		return TRANSLATION_PROVIDER_OPENAI.equals(val)
				? TRANSLATION_PROVIDER_OPENAI
				: TRANSLATION_PROVIDER_GOOGLE;
	}

	public static void setTranslationProvider(Context context, String provider) {
		if (context == null) return;
		String safe = TRANSLATION_PROVIDER_OPENAI.equals(provider)
				? TRANSLATION_PROVIDER_OPENAI
				: TRANSLATION_PROVIDER_GOOGLE;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_TRANSLATION_PROVIDER, safe)
				.apply();
	}

	public static String getAiBaseUrl(Context context) {
		if (context == null) return DEFAULT_AI_BASE_URL;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_AI_BASE_URL, DEFAULT_AI_BASE_URL);
		return (val == null || val.trim().isEmpty()) ? DEFAULT_AI_BASE_URL : val.trim();
	}

	public static void setAiBaseUrl(Context context, String baseUrl) {
		if (context == null) return;
		String clean = (baseUrl == null || baseUrl.trim().isEmpty())
				? DEFAULT_AI_BASE_URL : baseUrl.trim();
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_AI_BASE_URL, clean)
				.apply();
	}

	public static String getAiApiKey(Context context) {
		if (context == null) return "";
		return context.getSharedPreferences(PREFS_AI_SECRETS, Context.MODE_PRIVATE)
				.getString(KEY_AI_API_KEY, "");
	}

	public static void setAiApiKey(Context context, String apiKey) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_AI_SECRETS, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_AI_API_KEY, apiKey != null ? apiKey.trim() : "")
				.apply();
	}

	public static String getAiModel(Context context) {
		if (context == null) return DEFAULT_AI_MODEL;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_AI_MODEL, DEFAULT_AI_MODEL);
		return (val == null || val.trim().isEmpty()) ? DEFAULT_AI_MODEL : val.trim();
	}

	public static void setAiModel(Context context, String model) {
		if (context == null) return;
		String clean = (model == null || model.trim().isEmpty())
				? DEFAULT_AI_MODEL : model.trim();
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_AI_MODEL, clean)
				.apply();
	}

	public static String getAiSystemPrompt(Context context) {
		if (context == null) return DEFAULT_AI_SYSTEM_PROMPT;
		String val = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_AI_SYSTEM_PROMPT, DEFAULT_AI_SYSTEM_PROMPT);
		return (val == null || val.trim().isEmpty()) ? DEFAULT_AI_SYSTEM_PROMPT : val.trim();
	}

	public static void setAiSystemPrompt(Context context, String prompt) {
		if (context == null) return;
		String clean = (prompt == null || prompt.trim().isEmpty())
				? DEFAULT_AI_SYSTEM_PROMPT : prompt.trim();
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_AI_SYSTEM_PROMPT, clean)
				.apply();
	}

	public static List<String> getCommonAppleStorefronts() {
		return Arrays.asList("us", "id", "jp", "gb", "kr", "ca", "au", "de", "fr", "br", "mx", "sg", "ph", "in", "tw", "hk");
	}

	public static String getLyricsCustomFontPath(Context context) {
		if (context == null) return "";
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_LYRICS_FONT_PATH, "");
	}

	public static String getLyricsCustomFontName(Context context) {
		if (context == null) return "";
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_LYRICS_FONT_NAME, "");
	}

	public static void setLyricsCustomFont(Context context, String path, String displayName) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_LYRICS_FONT_PATH, path != null ? path : "")
				.putString(KEY_LYRICS_FONT_NAME, displayName != null ? displayName : "")
				.apply();
	}

	public static void clearLyricsCustomFont(Context context) {
		if (context == null) return;
		String oldPath = getLyricsCustomFontPath(context);
		if (!oldPath.isEmpty()) {
			try {
				File f = new File(oldPath);
				if (f.exists() && f.isFile()) {
					//noinspection ResultOfMethodCallIgnored
					f.delete();
				}
			} catch (Exception ignored) {
			}
		}
		setLyricsCustomFont(context, "", "");
	}

	@Nullable
	public static Typeface loadLyricsCustomTypeface(Context context) {
		if (context == null) return null;
		String path = getLyricsCustomFontPath(context);
		if (path == null || path.trim().isEmpty()) return null;
		try {
			File f = new File(path);
			if (!f.exists() || !f.isFile() || f.length() <= 0) return null;
			return Typeface.createFromFile(f);
		} catch (Exception ignored) {
			return null;
		}
	}

	public static float getLyricsTextSizeSp(Context context) {
		if (context == null) return DEFAULT_LYRICS_TEXT_SIZE_SP;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_TEXT_SIZE_SP, DEFAULT_LYRICS_TEXT_SIZE_SP);
		return Math.max(24f, Math.min(44f, v));
	}

	public static void setLyricsTextSizeSp(Context context, float sp) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_TEXT_SIZE_SP, Math.max(24f, Math.min(44f, sp)))
				.apply();
	}

	public static int getLyricsAnimDurationMs(Context context) {
		if (context == null) return DEFAULT_LYRICS_ANIM_DURATION_MS;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_ANIM_DURATION_MS, DEFAULT_LYRICS_ANIM_DURATION_MS);
		return Math.max(300, Math.min(1200, v));
	}

	public static void setLyricsAnimDurationMs(Context context, int durationMs) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_ANIM_DURATION_MS, Math.max(300, Math.min(1200, durationMs)))
				.apply();
	}

	public static float getLyricsLiftDp(Context context) {
		if (context == null) return DEFAULT_LYRICS_LIFT_DP;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_LIFT_DP, DEFAULT_LYRICS_LIFT_DP);
		return Math.max(0f, Math.min(8f, v));
	}

	public static void setLyricsLiftDp(Context context, float liftDp) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_LIFT_DP, Math.max(0f, Math.min(8f, liftDp)))
				.apply();
	}

	public static float getLyricsGlowIntensity(Context context) {
		if (context == null) return DEFAULT_LYRICS_GLOW_INTENSITY;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_GLOW_INTENSITY, DEFAULT_LYRICS_GLOW_INTENSITY);
		return Math.max(0f, Math.min(2f, v));
	}

	public static void setLyricsGlowIntensity(Context context, float intensity) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_GLOW_INTENSITY, Math.max(0f, Math.min(2f, intensity)))
				.apply();
	}

	public static int getLyricsGlowThresholdMs(Context context) {
		if (context == null) return DEFAULT_LYRICS_GLOW_THRESHOLD_MS;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_GLOW_THRESHOLD_MS, DEFAULT_LYRICS_GLOW_THRESHOLD_MS);
		return Math.max(300, Math.min(2500, v));
	}

	public static void setLyricsGlowThresholdMs(Context context, int thresholdMs) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_GLOW_THRESHOLD_MS, Math.max(300, Math.min(2500, thresholdMs)))
				.apply();
	}

	public static float[] getLyricsAnimCurve(Context context) {
		if (context == null) {
			return new float[]{DEFAULT_LYRICS_CURVE_X1, DEFAULT_LYRICS_CURVE_Y1,
					DEFAULT_LYRICS_CURVE_X2, DEFAULT_LYRICS_CURVE_Y2};
		}
		SharedPreferences sp = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE);
		float x1 = Math.max(0f, Math.min(1f, sp.getFloat(KEY_LYRICS_CURVE_X1, DEFAULT_LYRICS_CURVE_X1)));
		float y1 = Math.max(-0.5f, Math.min(1.5f, sp.getFloat(KEY_LYRICS_CURVE_Y1, DEFAULT_LYRICS_CURVE_Y1)));
		float x2 = Math.max(0f, Math.min(1f, sp.getFloat(KEY_LYRICS_CURVE_X2, DEFAULT_LYRICS_CURVE_X2)));
		float y2 = Math.max(-0.5f, Math.min(1.5f, sp.getFloat(KEY_LYRICS_CURVE_Y2, DEFAULT_LYRICS_CURVE_Y2)));
		return new float[]{x1, y1, x2, y2};
	}

	public static void setLyricsAnimCurve(Context context, float x1, float y1, float x2, float y2) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_CURVE_X1, Math.max(0f, Math.min(1f, x1)))
				.putFloat(KEY_LYRICS_CURVE_Y1, Math.max(-0.5f, Math.min(1.5f, y1)))
				.putFloat(KEY_LYRICS_CURVE_X2, Math.max(0f, Math.min(1f, x2)))
				.putFloat(KEY_LYRICS_CURVE_Y2, Math.max(-0.5f, Math.min(1.5f, y2)))
				.apply();
	}

	public static String getLyricsFontWeight(Context context) {
		if (context == null) return DEFAULT_LYRICS_FONT_WEIGHT;
		String v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getString(KEY_LYRICS_FONT_WEIGHT, DEFAULT_LYRICS_FONT_WEIGHT);
		if (FONT_WEIGHT_REGULAR.equals(v) || FONT_WEIGHT_MEDIUM.equals(v) || FONT_WEIGHT_BOLD.equals(v)) {
			return v;
		}
		return DEFAULT_LYRICS_FONT_WEIGHT;
	}

	public static void setLyricsFontWeight(Context context, String weight) {
		if (context == null) return;
		String clean = (FONT_WEIGHT_REGULAR.equals(weight) || FONT_WEIGHT_MEDIUM.equals(weight))
				? weight : FONT_WEIGHT_BOLD;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_LYRICS_FONT_WEIGHT, clean)
				.apply();
	}

	public static float getLyricsLetterSpacing(Context context) {
		if (context == null) return DEFAULT_LYRICS_LETTER_SPACING;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_LETTER_SPACING, DEFAULT_LYRICS_LETTER_SPACING);
		return Math.max(-0.05f, Math.min(0.10f, v));
	}

	public static void setLyricsLetterSpacing(Context context, float spacing) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_LETTER_SPACING, Math.max(-0.05f, Math.min(0.10f, spacing)))
				.apply();
	}

	public static int getLyricsLineSpacingDp(Context context) {
		if (context == null) return DEFAULT_LYRICS_LINE_SPACING_DP;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_LINE_SPACING_DP, DEFAULT_LYRICS_LINE_SPACING_DP);
		return Math.max(8, Math.min(56, v));
	}

	public static void setLyricsLineSpacingDp(Context context, int dp) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_LINE_SPACING_DP, Math.max(8, Math.min(56, dp)))
				.apply();
	}

	public static float getLyricsInactiveScale(Context context) {
		if (context == null) return DEFAULT_LYRICS_INACTIVE_SCALE;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_INACTIVE_SCALE, DEFAULT_LYRICS_INACTIVE_SCALE);
		return Math.max(0.85f, Math.min(1.00f, v));
	}

	public static void setLyricsInactiveScale(Context context, float scale) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_INACTIVE_SCALE, Math.max(0.85f, Math.min(1.00f, scale)))
				.apply();
	}

	public static int getLyricsAnchorPercent(Context context) {
		if (context == null) return DEFAULT_LYRICS_ANCHOR_PERCENT;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_ANCHOR_PERCENT, DEFAULT_LYRICS_ANCHOR_PERCENT);
		return Math.max(5, Math.min(40, v));
	}

	public static void setLyricsAnchorPercent(Context context, int percent) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_ANCHOR_PERCENT, Math.max(5, Math.min(40, percent)))
				.apply();
	}

	public static float getLyricsLiftStiffness(Context context) {
		if (context == null) return DEFAULT_LYRICS_LIFT_STIFFNESS;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_LIFT_STIFFNESS, DEFAULT_LYRICS_LIFT_STIFFNESS);
		return Math.max(10f, Math.min(120f, v));
	}

	public static void setLyricsLiftStiffness(Context context, float stiffness) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_LIFT_STIFFNESS, Math.max(10f, Math.min(120f, stiffness)))
				.apply();
	}

	public static float getLyricsPopScale(Context context) {
		if (context == null) return DEFAULT_LYRICS_POP_SCALE;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_POP_SCALE, DEFAULT_LYRICS_POP_SCALE);
		return Math.max(1.00f, Math.min(1.30f, v));
	}

	public static void setLyricsPopScale(Context context, float scale) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_POP_SCALE, Math.max(1.00f, Math.min(1.30f, scale)))
				.apply();
	}

	public static float getLyricsSweepFeatherDp(Context context) {
		if (context == null) return DEFAULT_LYRICS_SWEEP_FEATHER_DP;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_SWEEP_FEATHER_DP, DEFAULT_LYRICS_SWEEP_FEATHER_DP);
		return Math.max(4f, Math.min(60f, v));
	}

	public static void setLyricsSweepFeatherDp(Context context, float dp) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_SWEEP_FEATHER_DP, Math.max(4f, Math.min(60f, dp)))
				.apply();
	}

	public static int getLyricsInactiveOpacity(Context context) {
		if (context == null) return DEFAULT_LYRICS_INACTIVE_OPACITY;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_INACTIVE_OPACITY, DEFAULT_LYRICS_INACTIVE_OPACITY);
		return Math.max(8, Math.min(60, v));
	}

	public static void setLyricsInactiveOpacity(Context context, int percent) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_INACTIVE_OPACITY, Math.max(8, Math.min(60, percent)))
				.apply();
	}

	public static int getLyricsWaveStaggerMs(Context context) {
		if (context == null) return DEFAULT_LYRICS_WAVE_STAGGER_MS;
		int v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getInt(KEY_LYRICS_WAVE_STAGGER_MS, DEFAULT_LYRICS_WAVE_STAGGER_MS);
		return Math.max(0, Math.min(60, v));
	}

	public static void setLyricsWaveStaggerMs(Context context, int ms) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_LYRICS_WAVE_STAGGER_MS, Math.max(0, Math.min(60, ms)))
				.apply();
	}

	public static boolean isLyricsBgAnimated(Context context) {
		if (context == null) return DEFAULT_LYRICS_BG_ANIMATED;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_LYRICS_BG_ANIMATED, DEFAULT_LYRICS_BG_ANIMATED);
	}

	public static void setLyricsBgAnimated(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_LYRICS_BG_ANIMATED, enabled)
				.apply();
	}

	public static float getLyricsBgSaturation(Context context) {
		if (context == null) return DEFAULT_LYRICS_BG_SATURATION;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_BG_SATURATION, DEFAULT_LYRICS_BG_SATURATION);
		return Math.max(0.5f, Math.min(3.5f, v));
	}

	public static void setLyricsBgSaturation(Context context, float saturation) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_BG_SATURATION, Math.max(0.5f, Math.min(3.5f, saturation)))
				.apply();
	}

	public static boolean isLyricsKeepScreenOn(Context context) {
		if (context == null) return DEFAULT_LYRICS_KEEP_SCREEN_ON;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_LYRICS_KEEP_SCREEN_ON, DEFAULT_LYRICS_KEEP_SCREEN_ON);
	}

	public static void setLyricsKeepScreenOn(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_LYRICS_KEEP_SCREEN_ON, enabled)
				.apply();
	}

	public static boolean isLyricsShowCredits(Context context) {
		if (context == null) return DEFAULT_LYRICS_SHOW_CREDITS;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_LYRICS_SHOW_CREDITS, DEFAULT_LYRICS_SHOW_CREDITS);
	}

	public static void setLyricsShowCredits(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_LYRICS_SHOW_CREDITS, enabled)
				.apply();
	}

	public static boolean isLyricsBlurEnabled(Context context) {
		if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) return false;
		if (context == null) return DEFAULT_LYRICS_BLUR_ENABLED;
		return context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getBoolean(KEY_LYRICS_BLUR_ENABLED, DEFAULT_LYRICS_BLUR_ENABLED);
	}

	public static void setLyricsBlurEnabled(Context context, boolean enabled) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putBoolean(KEY_LYRICS_BLUR_ENABLED, enabled)
				.apply();
	}

	public static float getLyricsBlurStrength(Context context) {
		if (context == null) return DEFAULT_LYRICS_BLUR_STRENGTH;
		float v = context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.getFloat(KEY_LYRICS_BLUR_STRENGTH, DEFAULT_LYRICS_BLUR_STRENGTH);
		return Math.max(0.5f, Math.min(2.5f, v));
	}

	public static void setLyricsBlurStrength(Context context, float strength) {
		if (context == null) return;
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.putFloat(KEY_LYRICS_BLUR_STRENGTH, Math.max(0.5f, Math.min(2.5f, strength)))
				.apply();
	}

	private static String buildTrackOffsetKey(String title, String artist) {
		String t = title != null ? title.trim().toLowerCase(Locale.US) : "";
		String a = artist != null ? artist.trim().toLowerCase(Locale.US) : "";
		if (t.isEmpty() && a.isEmpty()) return "";
		return a + "|" + t;
	}

	public static int getTrackLyricsOffsetMs(Context context, String title, String artist) {
		if (context == null) return 0;
		String key = buildTrackOffsetKey(title, artist);
		if (key.isEmpty()) return 0;
		int v = context.getSharedPreferences(PREFS_TRACK_OFFSETS, Context.MODE_PRIVATE)
				.getInt(key, 0);
		return Math.max(-MAX_TRACK_LYRICS_OFFSET_MS, Math.min(MAX_TRACK_LYRICS_OFFSET_MS, v));
	}

	public static void setTrackLyricsOffsetMs(Context context, String title, String artist, int offsetMs) {
		if (context == null) return;
		String key = buildTrackOffsetKey(title, artist);
		if (key.isEmpty()) return;
		int clamped = Math.max(-MAX_TRACK_LYRICS_OFFSET_MS, Math.min(MAX_TRACK_LYRICS_OFFSET_MS, offsetMs));
		SharedPreferences.Editor editor = context.getSharedPreferences(PREFS_TRACK_OFFSETS, Context.MODE_PRIVATE).edit();
		if (clamped == 0) {
			editor.remove(key);
		} else {
			editor.putInt(key, clamped);
		}
		editor.apply();
	}

	public static void resetLyricsCustomization(Context context) {
		if (context == null) return;
		clearLyricsCustomFont(context);
		context.getSharedPreferences(PREFS_THEME, Context.MODE_PRIVATE)
				.edit()
				.remove(KEY_LYRICS_TEXT_SIZE_SP)
				.remove(KEY_LYRICS_ANIM_DURATION_MS)
				.remove(KEY_LYRICS_LIFT_DP)
				.remove(KEY_LYRICS_GLOW_INTENSITY)
				.remove(KEY_LYRICS_GLOW_THRESHOLD_MS)
				.remove(KEY_LYRICS_CURVE_X1)
				.remove(KEY_LYRICS_CURVE_Y1)
				.remove(KEY_LYRICS_CURVE_X2)
				.remove(KEY_LYRICS_CURVE_Y2)
				.remove(KEY_LYRICS_FONT_WEIGHT)
				.remove(KEY_LYRICS_LETTER_SPACING)
				.remove(KEY_LYRICS_LINE_SPACING_DP)
				.remove(KEY_LYRICS_INACTIVE_SCALE)
				.remove(KEY_LYRICS_ANCHOR_PERCENT)
				.remove(KEY_LYRICS_LIFT_STIFFNESS)
				.remove(KEY_LYRICS_POP_SCALE)
				.remove(KEY_LYRICS_SWEEP_FEATHER_DP)
				.remove(KEY_LYRICS_INACTIVE_OPACITY)
				.remove(KEY_LYRICS_WAVE_STAGGER_MS)
				.remove(KEY_LYRICS_BG_ANIMATED)
				.remove(KEY_LYRICS_BG_SATURATION)
				.remove(KEY_LYRICS_KEEP_SCREEN_ON)
				.remove(KEY_LYRICS_SHOW_CREDITS)
				.remove(KEY_LYRICS_BLUR_ENABLED)
				.remove(KEY_LYRICS_BLUR_STRENGTH)
				.apply();
	}
}
