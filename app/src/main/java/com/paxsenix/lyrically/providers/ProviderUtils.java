package com.paxsenix.lyrically.providers;

import com.google.gson.Gson;
import com.paxsenix.lyrically.BuildConfig;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public final class ProviderUtils {

	public static final String BASE_URL = "https://lyrics.paxsenix.org";
	public static final String USER_AGENT = "Lyrically/" + BuildConfig.VERSION_NAME + " (Android)";
	public static final Gson GSON = new Gson();

	private static final String SIGNATURE = "IfYouReadThisItsTooLateNow";

	private static final Pattern EXPLICIT_BRACKET_CHECK = Pattern.compile(
			".*(?:\\[|\\(|\\{|【)\\s*(?:explicit|explicita|expl\\.?|e)\\s*(?:\\]|\\)|\\}|】).*");
	private static final Pattern EXPLICIT_SUFFIX_CHECK = Pattern.compile(
			".*(?:^|[-–—|•])\\s*(?:explicit|explicita|expl\\.?)\\s*$");
	private static final Pattern EXPLICIT_BRACKET_STRIP = Pattern.compile(
			"(?i)\\s*[\\[\\(\\{【]\\s*(?:explicit|explicita|expl\\.?|e)\\s*[\\]\\)\\}】]");
	private static final Pattern EXPLICIT_SUFFIX_STRIP = Pattern.compile(
			"(?i)\\s*(?:[-–—|•])\\s*(?:explicit|explicita|expl\\.?)\\s*$");
	private static final Pattern MULTI_SPACE = Pattern.compile("\\s{2,}");
	private static final Pattern NON_ALNUM_UNICODE = Pattern.compile("[^\\p{L}\\p{Nd}]");
	private static final Pattern DIACRITICS = Pattern.compile("\\p{M}+");
	private static final Pattern VERSION_TAG = Pattern.compile(
			"(?i)\\b(live|remix|acoustic|instrumental|sped\\s*up|slowed|reverb|karaoke|radio\\s*edit|demo|remaster(?:ed)?)\\b");

	private ProviderUtils() {
	}

	/** Safe default headers for third-party APIs (Deezer, Genius, LRCLIB, etc.). */
	public static Map<String, String> defaultHeaders() {
		Map<String, String> headers = new LinkedHashMap<>();
		headers.put("User-Agent", USER_AGENT);
		return headers;
	}

	/** Headers specifically for the Lyrically backend API. */
	public static Map<String, String> backendHeaders() {
		Map<String, String> headers = new LinkedHashMap<>();
		headers.put("User-Agent", USER_AGENT);
		headers.put("X-Signature", SIGNATURE);
		return headers;
	}

	public static String urlEncode(String value) {
		if (value == null) return "";
		try {
			return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
		} catch (UnsupportedEncodingException e) {
			return value;
		}
	}

	/** Converts numeric values (including Gson Doubles like 213.0) to clean integer strings. */
	public static String toCleanIntString(Object value) {
		if (value == null) return "";
		if (value instanceof Number) {
			return String.valueOf(((Number) value).longValue());
		}
		String s = value.toString().trim();
		if (s.endsWith(".0")) {
			return s.substring(0, s.length() - 2);
		}
		try {
			if (s.contains(".")) {
				return String.valueOf((long) Double.parseDouble(s));
			}
		} catch (NumberFormatException ignored) {
		}
		return s;
	}

	public static int findBestMatchIndex(List<HashMap<String, Object>> tracks, String targetTitle, String targetArtist) {
		return findBestMatchIndex(tracks, targetTitle, targetArtist, -1L);
	}

	public static int findBestMatchIndex(List<HashMap<String, Object>> tracks, String targetTitle, String targetArtist, long targetDurationMs) {
		if (tracks == null || tracks.isEmpty()) return 0;
		if ((targetTitle == null || targetTitle.trim().isEmpty())
				&& (targetArtist == null || targetArtist.trim().isEmpty())) {
			return 0;
		}

		TitleInfo target = parseTitle(targetTitle);
		String tTitle = normalize(target.cleanTitle);
		String tArtist = normalize(targetArtist);
		if (tTitle.isEmpty() && tArtist.isEmpty()) return 0;

		int bestIndex = 0;
		int highestScore = Integer.MIN_VALUE;

		for (int i = 0; i < tracks.size(); i++) {
			HashMap<String, Object> track = tracks.get(i);
			if (track == null) continue;
			int score = scoreCandidate(track, target, tTitle, tArtist, targetDurationMs);
			if (score > highestScore) {
				highestScore = score;
				bestIndex = i;
			}
		}
		return bestIndex;
	}

	/**
	 * Finds a confident matching local song index for manual search embedding, or -1 if no match is confident enough.
	 */
	public static int findConfidentLocalMatchIndex(List<HashMap<String, Object>> localSongs, String targetTitle, String targetArtist) {
		if (localSongs == null || localSongs.isEmpty()) return -1;
		if (targetTitle == null || targetTitle.trim().isEmpty()) return -1;

		TitleInfo target = parseTitle(targetTitle);
		String tTitle = normalize(target.cleanTitle);
		String tArtist = normalize(targetArtist);
		if (tTitle.isEmpty()) return -1;

		int bestIndex = -1;
		int bestScore = Integer.MIN_VALUE;

		for (int i = 0; i < localSongs.size(); i++) {
			HashMap<String, Object> song = localSongs.get(i);
			if (song == null) continue;
			String trackTitle = firstValue(song, "title", "songName", "name", "trackName");
			String trackArtist = firstValue(song, "author", "artist", "artistName");
			TitleInfo candidate = parseTitle(trackTitle);
			String cTitle = normalize(candidate.cleanTitle);
			String cArtist = normalize(trackArtist);

			int tScore = titleScore(tTitle, cTitle);
			int aScore = artistScore(tArtist, cArtist);
			boolean confident = tScore >= 8 && (tArtist.isEmpty() || aScore >= 4);
			if (!confident) continue;

			int total = tScore + aScore;
			if (total > bestScore) {
				bestScore = total;
				bestIndex = i;
			}
		}
		return bestIndex;
	}

	private static int scoreCandidate(HashMap<String, Object> track, TitleInfo target, String tTitle, String tArtist, long targetDurationMs) {
		int score = 0;
		String trackTitle = firstValue(track, "title", "songName", "name", "trackName");
		String trackArtist = firstValue(track, "artist", "artistName", "author");

		TitleInfo candidate = parseTitle(trackTitle);
		String cleanTrackTitle = normalize(candidate.cleanTitle);
		String cleanTrackArtist = normalize(trackArtist);

		int tScore = titleScore(tTitle, cleanTrackTitle);
		int aScore = artistScore(tArtist, cleanTrackArtist);
		score += tScore;
		score += aScore;

		// Penalize mismatched version tags (Live, Remix, Acoustic, Instrumental, Sped Up, etc.)
		String targetVersion = extractVersionTag(target.cleanTitle);
		String candVersion = extractVersionTag(candidate.cleanTitle);
		if (!targetVersion.equals(candVersion)) {
			score -= 4;
		}

		// Duration proximity bonus/penalty if both target and candidate have duration
		if (targetDurationMs > 0) {
			long candDurationMs = extractDurationMs(track);
			if (candDurationMs > 0) {
				long diffMs = Math.abs(targetDurationMs - candDurationMs);
				if (diffMs <= 2000L) score += 4;
				else if (diffMs <= 5000L) score += 2;
				else if (diffMs >= 20000L) score -= 4;
			}
		}

		boolean targetExplicit = target.explicit;
		boolean candidateExplicit = candidate.explicit || isExplicitTrack(track);
		boolean plausibleSameTrack = tScore >= 6 && (tArtist.isEmpty() || aScore > 0);
		if (plausibleSameTrack) {
			if (candidateExplicit) score += targetExplicit ? 8 : 3;
			else if (targetExplicit) score -= 5;
		}
		return score;
	}

	/** Cleans noisy media-session titles like Amazon Music's "Song [Explicit]". */
	public static String cleanMediaTitle(String value) {
		return parseTitle(value).cleanTitle;
	}

	private static int titleScore(String target, String candidate) {
		if (target == null || candidate == null || target.isEmpty() || candidate.isEmpty()) return 0;
		if (candidate.equals(target)) return 12;
		if (candidate.contains(target) || target.contains(candidate)) {
			int minLen = Math.min(target.length(), candidate.length());
			int maxLen = Math.max(target.length(), candidate.length());
			double ratio = maxLen > 0 ? (double) minLen / (double) maxLen : 0.0;
			if (ratio >= 0.6) return 8;
			if (ratio >= 0.35 && minLen >= 3) return 5;
			return 2;
		}
		int distance = levenshtein(target, candidate);
		int max = Math.max(target.length(), candidate.length());
		if (max == 0) return 0;
		double similarity = 1.0 - (distance / (double) max);
		if (similarity >= 0.92) return 7;
		if (similarity >= 0.85) return 5;
		if (similarity >= 0.75) return 3;
		return 0;
	}

	private static int artistScore(String target, String candidate) {
		if (target == null || candidate == null || target.isEmpty() || candidate.isEmpty()) return 0;
		if (candidate.equals(target)) return 8;
		if (candidate.contains(target) || target.contains(candidate)) {
			int minLen = Math.min(target.length(), candidate.length());
			int maxLen = Math.max(target.length(), candidate.length());
			double ratio = maxLen > 0 ? (double) minLen / (double) maxLen : 0.0;
			return ratio >= 0.4 ? 5 : 2;
		}
		int distance = levenshtein(target, candidate);
		int max = Math.max(target.length(), candidate.length());
		if (max == 0) return 0;
		double similarity = 1.0 - (distance / (double) max);
		if (similarity >= 0.90) return 4;
		if (similarity >= 0.80) return 2;
		return 0;
	}

	private static String extractVersionTag(String title) {
		if (title == null || title.isEmpty()) return "";
		java.util.regex.Matcher m = VERSION_TAG.matcher(title);
		return m.find() ? m.group(1).toLowerCase(Locale.ROOT).replaceAll("\\s+", "") : "";
	}

	private static long extractDurationMs(HashMap<String, Object> track) {
		for (String key : new String[]{"durationMs", "durationInMillis", "duration", "interval", "dur"}) {
			Object v = track.get(key);
			if (v == null) continue;
			try {
				double num = (v instanceof Number) ? ((Number) v).doubleValue() : Double.parseDouble(v.toString().trim());
				if (num <= 0) continue;
				// Values <= 3600 are in seconds (e.g., Deezer, LRCLIB, QQ, Musixmatch); larger values are ms.
				return num <= 3600.0 ? (long) (num * 1000.0) : (long) num;
			} catch (NumberFormatException ignored) {
			}
		}
		return -1L;
	}

	private static boolean isExplicitTrack(HashMap<String, Object> track) {
		if (track == null) return false;
		for (String key : new String[]{"explicit", "isExplicit", "explicit_lyrics", "contentRating", "rating", "parentalAdvisory"}) {
			Object value = track.get(key);
			if (value == null) continue;
			String s = value.toString().trim().toLowerCase(Locale.ROOT);
			if (s.equals("true") || s.equals("1") || s.equals("explicit") || s.equals("e")) return true;
		}
		return false;
	}

	private static TitleInfo parseTitle(String value) {
		String title = value == null ? "" : value.trim();
		boolean explicit = false;
		String lower = title.toLowerCase(Locale.ROOT);
		if (EXPLICIT_BRACKET_CHECK.matcher(lower).matches() || EXPLICIT_SUFFIX_CHECK.matcher(lower).matches()) {
			explicit = true;
		}
		title = EXPLICIT_BRACKET_STRIP.matcher(title).replaceAll("");
		title = EXPLICIT_SUFFIX_STRIP.matcher(title).replaceAll("");
		title = MULTI_SPACE.matcher(title).replaceAll(" ").trim();
		return new TitleInfo(title, explicit);
	}

	/**
	 * Unicode-aware normalization: strips accents/diacritics and punctuation while preserving
	 * Latin, CJK, Japanese, Korean, Cyrillic, Arabic, and digits.
	 */
	public static String normalize(String value) {
		if (value == null || value.isEmpty()) return "";
		String decomposed = Normalizer.normalize(value, Normalizer.Form.NFKD);
		String noDiacritics = DIACRITICS.matcher(decomposed).replaceAll("");
		return NON_ALNUM_UNICODE.matcher(noDiacritics.toLowerCase(Locale.ROOT)).replaceAll("");
	}

	private static int levenshtein(String a, String b) {
		int[] costs = new int[b.length() + 1];
		for (int j = 0; j < costs.length; j++) costs[j] = j;
		for (int i = 1; i <= a.length(); i++) {
			costs[0] = i;
			int nw = i - 1;
			for (int j = 1; j <= b.length(); j++) {
				int cj = Math.min(1 + Math.min(costs[j], costs[j - 1]),
						a.charAt(i - 1) == b.charAt(j - 1) ? nw : nw + 1);
				nw = costs[j];
				costs[j] = cj;
			}
		}
		return costs[b.length()];
	}

	private static String firstValue(HashMap<String, Object> track, String... keys) {
		for (String key : keys) {
			Object val = track.get(key);
			if (val != null) {
				String s = val.toString().trim();
				if (!s.isEmpty()) return s;
			}
		}
		return "";
	}

	public static String httpErrorMessage(int statusCode) {
		return (statusCode == 404 || statusCode == 204)
				? "No lyrics found"
				: "HTTP " + statusCode;
	}

	private static final class TitleInfo {
		final String cleanTitle;
		final boolean explicit;

		TitleInfo(String cleanTitle, boolean explicit) {
			this.cleanTitle = cleanTitle == null ? "" : cleanTitle;
			this.explicit = explicit;
		}
	}
}
