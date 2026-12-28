package com.paxsenix.lyrically.providers.impl;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class AppleMusicProvider implements LyricsProvider {

	private static final String DIRECT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/156.0.0.0 Safari/537.36";

	private final AppleTokenManager tokenManager;

	public AppleMusicProvider() {
		this.tokenManager = new AppleTokenManager();
	}

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		searchInternal(query, tag, baseUrl, currentTrackName, currentAuthorName, searchListener, lyricsListener, false);
	}

	private void searchInternal(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener, boolean isRetry) {
		final boolean isBatch = "batch".equals(tag);
		final Object reqTag = requestTagFor(tag);

		tokenManager.getToken(new AppleTokenManager.TokenCallback() {
			@Override
			public void onTokenReceived(String token) {
				try {
					Map<String, String> headers = new LinkedHashMap<>();
					headers.put("Authorization", "Bearer " + token);
					headers.put("Origin", "https://music.apple.com");
					headers.put("Referer", "https://music.apple.com/");
					headers.put("User-Agent", DIRECT_USER_AGENT);
					headers.put("Accept", "application/json");
					headers.put("Accept-Language", "en-US,en;q=0.5");
					headers.put("x-apple-renewal", "true");

					String userCookies = AppPreferences.getAppleCookies(App.getContext());
					if (!userCookies.isEmpty()) {
						attachUserAuthHeaders(headers, userCookies);
					}

					String storefront = AppPreferences.getAppleStorefront(App.getContext());
					String encodedQuery = ensureEncoded(query);
					String searchUrl = "https://amp-api.music.apple.com/v1/catalog/" + storefront + "/search?term=" + encodedQuery + "&types=songs&limit=25&l=en-US&platform=web&format[resources]=map&include[songs]=artists&extend=artistUrl";

					HttpClient.get(searchUrl, headers, reqTag, new HttpClient.Callback() {
						@Override
						public void onResponse(String response) {
							parseSearchResponse(tag, response, baseUrl, currentTrackName, currentAuthorName, searchListener, lyricsListener);
						}

						@Override
						public void onHttpError(int statusCode, String body) {
							if ((statusCode == 401 || statusCode == 403) && !isRetry) {
								tokenManager.clearToken();
								searchInternal(query, tag, baseUrl, currentTrackName, currentAuthorName, searchListener, lyricsListener, true);
								return;
							}
							HttpClient.runOnMain(() -> searchListener.onSearchError(
									statusCode == 401 ? "Apple Music token expired. Please retry." : "HTTP " + statusCode,
									isBatch));
						}

						@Override
						public void onFailure(String message) {
							HttpClient.runOnMain(() -> searchListener.onSearchError(message, isBatch));
						}
					});
				} catch (Exception e) {
					HttpClient.runOnMain(() -> searchListener.onSearchError(
							e.getMessage() != null ? e.getMessage() : "Apple Music search failed", isBatch));
				}
			}

			@Override
			public void onError(Exception e) {
				HttpClient.runOnMain(() -> searchListener.onSearchError(
						e.getMessage() != null ? e.getMessage() : "Failed to fetch Apple Music token", isBatch));
			}
		});
	}

	private void parseSearchResponse(String tag, String response, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener listener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		boolean isDirectly = "directly".equals(tag) || "lyrics_view".equals(tag);

		try {
			JSONObject root = new JSONObject(response);
			JSONObject results = root.optJSONObject("results");
			JSONObject songsSection = results != null ? results.optJSONObject("songs") : null;
			JSONArray data = songsSection != null ? songsSection.optJSONArray("data") : null;
			JSONObject resources = root.optJSONObject("resources");
			JSONObject resourcesSongs = resources != null ? resources.optJSONObject("songs") : null;
			if (data == null || resourcesSongs == null || data.length() == 0) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
			for (int i = 0; i < data.length(); i++) {
				JSONObject item = data.optJSONObject(i);
				if (item == null) continue;
				String songId = item.optString("id", "");
				if (songId.isEmpty()) continue;
				JSONObject songDetail = resourcesSongs.optJSONObject(songId);
				if (songDetail == null) continue;
				JSONObject attributes = songDetail.optJSONObject("attributes");
				if (attributes == null) continue;

				HashMap<String, Object> map = new HashMap<>();
				map.put("id", songId);
				map.put("songName", attributes.optString("name", ""));
				map.put("artistName", attributes.optString("artistName", ""));
				map.put("albumName", attributes.optString("albumName", ""));
				map.put("durationInMillis", attributes.optLong("durationInMillis", 0L));
				map.put("url", attributes.optString("url", ""));
				map.put("contentRating", attributes.optString("contentRating", ""));

				JSONObject artwork = attributes.optJSONObject("artwork");
				if (artwork != null) {
					String artworkUrl = artwork.optString("url", "")
							.replace("{w}", "100")
							.replace("{h}", "100")
							.replace("{f}", "png");
					map.put("artwork", artworkUrl);
				}
				listmap.add(map);
			}

			if (isBatch || isDirectly) {
				if (!listmap.isEmpty()) {
					int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
					HashMap<String, Object> best = listmap.get(bestIndex);
					String trackId = String.valueOf(best.get("id"));
					String trackName = best.get("songName") != null ? best.get("songName").toString() : "";
					String authorName = best.get("artistName") != null ? best.get("artistName").toString() : "";

					HttpClient.runOnMain(() -> listener.onTrackDetailsExtracted(trackName, authorName, "", trackId));
					fetchLyricsByTrackId(trackId, baseUrl, tag, lyricsListener);
				} else {
					HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				}
			} else {
				HttpClient.runOnMain(() -> listener.onSearchSuccess(listmap, false, false));
			}
		} catch (Exception e) {
			HttpClient.runOnMain(() -> listener.onSearchError(
					e.getMessage() != null ? e.getMessage() : "No lyrics found", isBatch));
		}
	}

	@Override
	public void getLyrics(HashMap<String, Object> trackData, String tag, String baseUrl, LyricsResultListener lyricsListener) {
		String trackName = trackData.containsKey("songName") && trackData.get("songName") != null
				? trackData.get("songName").toString()
				: String.valueOf(trackData.getOrDefault("title", ""));
		String authorName = trackData.containsKey("artistName") && trackData.get("artistName") != null
				? trackData.get("artistName").toString()
				: String.valueOf(trackData.getOrDefault("artist", ""));
		String resultFileName = trackName + " - " + authorName;
		String trackId = String.valueOf(trackData.get("id"));
		String storefrontOverride = trackData.get("storefront") != null
				? trackData.get("storefront").toString().trim()
				: null;

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, trackId));
		fetchLyricsByTrackId(trackId, baseUrl, tag, storefrontOverride, lyricsListener);
	}

	@Override
	public void fetchTtml(String trackId, String baseUrl, LyricsResultListener lyricsListener) {
		fetchLyricsByTrackId(trackId, baseUrl, "TTML", null, lyricsListener);
	}

	private void fetchLyricsByTrackId(String trackId, String baseUrl, String tag, LyricsResultListener lyricsListener) {
		fetchLyricsByTrackId(trackId, baseUrl, tag, null, lyricsListener);
	}

	private void fetchLyricsByTrackId(String trackId, String baseUrl, String tag, String storefrontOverride, LyricsResultListener lyricsListener) {
		String userCookies = AppPreferences.getAppleCookies(App.getContext());
		if (userCookies != null && !userCookies.trim().isEmpty()) {
			requestDirectAppleLyrics(trackId, tag, storefrontOverride, lyricsListener, false, false);
		} else {
			requestLyrics(buildLyricsUrl(baseUrl, trackId, storefrontOverride), tag, lyricsListener);
		}
	}

	/**
	 * Fetches TTML lyrics directly from Apple Music's catalog API using the user's
	 * {@code media-user-token} (or Cookie header) and storefront region,
	 */
	private void requestDirectAppleLyrics(String trackId, String tag, String storefrontOverride, LyricsResultListener lyricsListener,
										  boolean isAuthRetry, boolean useFallbackEndpoint) {
		final boolean isBatch = "batch".equals(tag);
		final String userCookies = AppPreferences.getAppleCookies(App.getContext());
		final String mediaUserToken = extractMediaUserToken(userCookies);
		if (mediaUserToken == null || mediaUserToken.isEmpty()) {
			HttpClient.runOnMain(() -> lyricsListener.onLyricsError(
					"Invalid Apple Music cookies: media-user-token not found", isBatch));
			return;
		}

		tokenManager.getToken(new AppleTokenManager.TokenCallback() {
			@Override
			public void onTokenReceived(String bearer) {
				String storefront = (storefrontOverride != null && !storefrontOverride.isEmpty())
						? AppPreferences.sanitizeStorefront(storefrontOverride)
						: AppPreferences.getAppleStorefront(App.getContext());
				String endpoint = useFallbackEndpoint ? "lyrics" : "syllable-lyrics";
				String url = "https://amp-api.music.apple.com/v1/catalog/"
						+ ProviderUtils.urlEncode(storefront)
						+ "/songs/"
						+ ProviderUtils.urlEncode(trackId)
						+ "/" + endpoint
						+ "?l[lyrics]=en-US&extend=ttmlLocalizations&l[script]=en-Latn";

				Map<String, String> headers = new LinkedHashMap<>();
				headers.put("User-Agent", DIRECT_USER_AGENT);
				headers.put("Authorization", "Bearer " + bearer);
				headers.put("media-user-token", mediaUserToken);
				headers.put("Accept", "*/*");
				headers.put("Origin", "https://music.apple.com");
				headers.put("Referer", "https://music.apple.com/");
				String cookieHeader = extractCookieHeader(userCookies);
				if (cookieHeader != null && !cookieHeader.isEmpty()) {
					headers.put("Cookie", cookieHeader);
				}

				HttpClient.get(url, headers, requestTagFor(tag), new HttpClient.Callback() {
					@Override
					public void onResponse(String response) {
						String ttml = extractTtmlFromAppleApiJson(response);
						if (ttml == null || ttml.trim().isEmpty()) {
							if (!useFallbackEndpoint) {
								requestDirectAppleLyrics(trackId, tag, storefrontOverride, lyricsListener, isAuthRetry, true);
								return;
							}
							HttpClient.runOnMain(() -> lyricsListener.onLyricsError("No lyrics found", isBatch));
							return;
						}

						String normalizedTtml = LyricsSerializer.normalizeAppleTtml(ttml);
						AppleTtmlParser.ParsedTtml parsed = AppleTtmlParser.parse(normalizedTtml);
						if (parsed == null) {
							HttpClient.runOnMain(() -> lyricsListener.onLyricsError("Lyrics found but could not be parsed", isBatch));
							return;
						}

						String lyrics;
						String type = parsed.lyricallyType;
						if ("Syllable".equals(type)) {
							boolean includeSpeakers = AppPreferences.isIncludeSpeakerLabels(App.getContext());
							if (includeSpeakers) {
								lyrics = parsed.elrcMultiPerson != null ? parsed.elrcMultiPerson
										: (parsed.elrc != null ? parsed.elrc : parsed.plain);
							} else {
								lyrics = parsed.elrc != null ? parsed.elrc
										: LyricsFormatUtils.stripSpeakerPrefixes(parsed.elrcMultiPerson != null ? parsed.elrcMultiPerson : "");
							}
						} else if ("Synced".equals(type)) {
							lyrics = parsed.lrc != null ? parsed.lrc : parsed.plain;
						} else {
							lyrics = parsed.plain;
						}

						final String finalType = type;
						final String finalLyrics = lyrics != null ? lyrics : "";
						final String finalTtml = normalizedTtml;
						final String jsonEnvelope = parsed.toJsonEnvelope();
						HttpClient.runOnMain(() -> lyricsListener.onLyricsSuccess(
								finalType, finalLyrics, finalTtml, jsonEnvelope, isBatch));
					}

					@Override
					public void onHttpError(int statusCode, String body) {
						if ((statusCode == 401 || statusCode == 403) && !isAuthRetry) {
							tokenManager.clearToken();
							requestDirectAppleLyrics(trackId, tag, storefrontOverride, lyricsListener, true, useFallbackEndpoint);
							return;
						}
						if (statusCode == 404 && !useFallbackEndpoint) {
							requestDirectAppleLyrics(trackId, tag, storefrontOverride, lyricsListener, isAuthRetry, true);
							return;
						}
						String msg;
						if (statusCode == 401 || statusCode == 403) {
							msg = "Apple Music authorization failed (HTTP " + statusCode + "). Check your custom cookies.";
						} else if (statusCode == 404) {
							msg = "No lyrics found";
						} else {
							msg = "Apple Music error (HTTP " + statusCode + ")";
						}
						HttpClient.runOnMain(() -> lyricsListener.onLyricsError(msg, isBatch));
					}

					@Override
					public void onFailure(String message) {
						HttpClient.runOnMain(() -> lyricsListener.onLyricsError(message, isBatch));
					}
				});
			}

			@Override
			public void onError(Exception e) {
				HttpClient.runOnMain(() -> lyricsListener.onLyricsError(
						e.getMessage() != null ? e.getMessage() : "Apple Music authorization failed", isBatch));
			}
		});
	}

	private static String extractTtmlFromAppleApiJson(String response) {
		if (response == null || response.trim().isEmpty()) return null;
		try {
			JSONObject root = new JSONObject(response);
			JSONArray data = root.optJSONArray("data");
			if (data == null || data.length() == 0) return null;
			JSONObject first = data.optJSONObject(0);
			if (first == null) return null;
			JSONObject attrs = first.optJSONObject("attributes");
			if (attrs == null) return null;
			if (!attrs.isNull("ttmlLocalizations")) {
				String localized = attrs.optString("ttmlLocalizations", "");
				if (!localized.trim().isEmpty()) return localized;
			}
			if (!attrs.isNull("ttml")) {
				String standard = attrs.optString("ttml", "");
				if (!standard.trim().isEmpty()) return standard;
			}
		} catch (Exception ignored) {
		}
		return null;
	}

	private String buildLyricsUrl(String baseUrl, String trackId, String storefrontOverride) {
		String storefront = (storefrontOverride != null && !storefrontOverride.isEmpty())
				? AppPreferences.sanitizeStorefront(storefrontOverride)
				: AppPreferences.getAppleStorefront(App.getContext());
		boolean skipCache = AppPreferences.isAppleSkipCache(App.getContext());
		StringBuilder url = new StringBuilder();
		url.append(baseUrl != null && !baseUrl.isEmpty() ? baseUrl : ProviderUtils.BASE_URL)
				.append("/apple-music/lyrics?v=2&id=")
				.append(ProviderUtils.urlEncode(trackId));
		if (skipCache) {
			url.append("&skip_cache=true");
		}
		return url.toString();
	}

	private void requestLyrics(String url, String tag, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		Map<String, String> headers = ProviderUtils.backendHeaders();
		if (AppPreferences.isAppleSkipCache(App.getContext())) {
			headers.put("Cache-Control", "no-cache");
		}
		HttpClient.get(url, headers, requestTagFor(tag), new HttpClient.Callback() {
			@Override
			public void onResponse(String response) {
				parseLyricsResponse(tag, response, lyricsListener);
			}

			@Override
			public void onHttpError(int statusCode, String body) {
				HttpClient.runOnMain(() -> lyricsListener.onLyricsError(ProviderUtils.httpErrorMessage(statusCode), isBatch));
			}

			@Override
			public void onFailure(String message) {
				HttpClient.runOnMain(() -> lyricsListener.onLyricsError(message, isBatch));
			}
		});
	}

	private void parseLyricsResponse(String tag, String response, LyricsResultListener listener) {
		boolean isBatch = "batch".equals(tag);
		try {
			String trimmed = response != null ? response.trim() : "";
			if (trimmed.startsWith("<")) {
				if (!trimmed.contains("<tt")) {
					HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
					return;
				}
				String normalized = LyricsSerializer.normalizeAppleTtml(trimmed);
				AppleTtmlParser.ParsedTtml parsedTtml = AppleTtmlParser.parse(normalized);
				if (parsedTtml == null || parsedTtml.lines.isEmpty()) {
					HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
					return;
				}
				String type = parsedTtml.lyricallyType;
				String lrc;
				if ("Syllable".equals(type)) {
					boolean includeSpeakers = AppPreferences.isIncludeSpeakerLabels(App.getContext());
					if (includeSpeakers) {
						lrc = parsedTtml.elrcMultiPerson != null ? parsedTtml.elrcMultiPerson
								: (parsedTtml.elrc != null ? parsedTtml.elrc : parsedTtml.plain);
					} else {
						lrc = parsedTtml.elrc != null ? parsedTtml.elrc
								: LyricsFormatUtils.stripSpeakerPrefixes(
										parsedTtml.elrcMultiPerson != null ? parsedTtml.elrcMultiPerson : "");
					}
				} else if ("Synced".equals(type)) {
					lrc = parsedTtml.lrc != null ? parsedTtml.lrc : parsedTtml.plain;
				} else {
					lrc = parsedTtml.plain;
				}
				final String finalType = type;
				final String finalLrc = lrc != null ? lrc : "";
				final String jsonEnvelope = parsedTtml.toJsonEnvelope();
				HttpClient.runOnMain(() -> listener.onLyricsSuccess(finalType, finalLrc, normalized, jsonEnvelope, isBatch));
				return;
			}
			JSONObject responseObj = new JSONObject(trimmed);
			if (responseObj.has("error") && !responseObj.isNull("error")) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			String lyricsType = responseObj.optString("syncType", "");
			String ttml = !responseObj.isNull("ttmlContent") ? responseObj.optString("ttmlContent", "") : "";
			if (ttml.trim().isEmpty() && !responseObj.isNull("ttml")) {
				ttml = responseObj.optString("ttml", "");
			}
			if (!ttml.trim().isEmpty()) {
				ttml = LyricsSerializer.normalizeAppleTtml(ttml);
			}
			String lyrics = "";
			String type = "";

			if ("Syllable".equalsIgnoreCase(lyricsType)) {
				type = "Syllable";
				boolean includeSpeakers = AppPreferences.isIncludeSpeakerLabels(App.getContext());
				if (includeSpeakers) {
					lyrics = responseObj.optString("elrcMultiPerson", "");
					if (lyrics.isEmpty()) lyrics = responseObj.optString("elrc", "");
				} else {
					lyrics = responseObj.optString("elrc", "");
					if (lyrics.isEmpty()) {
						lyrics = LyricsFormatUtils.stripSpeakerPrefixes(
								responseObj.optString("elrcMultiPerson", ""));
					}
				}
			} else if ("Line".equalsIgnoreCase(lyricsType)) {
				type = "Synced";
				lyrics = responseObj.optString("lrc", "");
			} else if ("None".equalsIgnoreCase(lyricsType) || "Unsynced".equalsIgnoreCase(lyricsType)) {
				type = "Unsynced";
				lyrics = responseObj.optString("plain", "");
			}

			if (lyrics.trim().isEmpty()) {
				String fallbackLrc = responseObj.optString("lrc", "");
				String fallbackPlain = responseObj.optString("plain", "");
				if (!fallbackLrc.trim().isEmpty()) {
					type = "Synced";
					lyrics = fallbackLrc;
				} else if (!fallbackPlain.trim().isEmpty()) {
					type = "Unsynced";
					lyrics = fallbackPlain;
				}
			}

			if (lyrics.trim().isEmpty() && ttml.trim().isEmpty()) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}

			final String finalType = type.isEmpty() ? "Synced" : type;
			final String finalLyrics = lyrics;
			final String finalTtml = ttml;
			HttpClient.runOnMain(() -> listener.onLyricsSuccess(finalType, finalLyrics, finalTtml, response, isBatch));
		} catch (Exception e) {
			HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
		}
	}

	/**
	 * Extracts the {@code media-user-token} value from:
	 * <ul>
	 *   <li>A raw token string</li>
	 *   <li>An HTTP {@code Cookie:} header ({@code a=b; media-user-token=...})</li>
	 *   <li>A Netscape {@code cookies.txt} file</li>
	 * </ul>
	 */
	public static String extractMediaUserToken(String raw) {
		if (raw == null) return "";
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) return "";

		// 1. Netscape cookies.txt (tab-delimited lines)
		if (trimmed.contains("\t")) {
			for (String line : trimmed.split("\\r?\\n")) {
				String l = line.trim();
				if (l.isEmpty() || l.startsWith("#")) continue;
				String[] cols = l.split("\t");
				if (cols.length >= 7 && "media-user-token".equalsIgnoreCase(cols[5].trim())) {
					return cleanTokenValue(cols[6]);
				}
			}
		}

		// 2. Strip optional "Cookie:" or "media-user-token:" header prefix
		String lower = trimmed.toLowerCase(Locale.US);
		if (lower.startsWith("cookie:")) {
			trimmed = trimmed.substring("cookie:".length()).trim();
		} else if (lower.startsWith("media-user-token:")) {
			return cleanTokenValue(trimmed.substring("media-user-token:".length()));
		}

		// 3. Key=value cookie string
		if (trimmed.contains(";") || trimmed.toLowerCase(Locale.US).contains("media-user-token=")) {
			for (String part : trimmed.split("[;\\r\\n]+")) {
				String p = part.trim();
				int eq = p.indexOf('=');
				if (eq > 0 && "media-user-token".equalsIgnoreCase(p.substring(0, eq).trim())) {
					return cleanTokenValue(p.substring(eq + 1));
				}
			}
			// If it looked like a key=value string without media-user-token, don't treat arbitrary junk as token
			if (trimmed.contains("=")) {
				return "";
			}
		}

		// 4. Raw media-user-token value (may contain trailing base64 '==' padding)
		return cleanTokenValue(trimmed);
	}

	private static String cleanTokenValue(String raw) {
		if (raw == null) return "";
		String v = raw.trim();
		if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
			v = v.substring(1, v.length() - 1).trim();
		}
		if (v.contains("%")) {
			try {
				// Preserve literal Base64 '+' characters before URL-decoding percent-encoded sequences
				v = URLDecoder.decode(v.replace("+", "%2B"), StandardCharsets.UTF_8.name());
			} catch (Exception ignored) {
			}
		}
		return v.trim();
	}

	private static String extractCookieHeader(String raw) {
		if (raw == null) return "";
		String trimmed = raw.trim();
		if (trimmed.isEmpty()) return "";

		if (trimmed.contains("\t")) {
			StringBuilder sb = new StringBuilder();
			for (String line : trimmed.split("\\r?\\n")) {
				String l = line.trim();
				if (l.isEmpty() || l.startsWith("#")) continue;
				String[] cols = l.split("\t");
				if (cols.length >= 7) {
					String name = cols[5].trim();
					String val = cols[6].trim();
					if (!name.isEmpty() && !val.isEmpty()) {
						if (sb.length() > 0) sb.append("; ");
						sb.append(name).append('=').append(val);
					}
				}
			}
			return sb.toString();
		}

		if (trimmed.toLowerCase(Locale.US).startsWith("cookie:")) {
			return trimmed.substring("cookie:".length()).trim().replaceAll("[\\r\\n]+", "; ");
		}
		if (trimmed.contains(";") || trimmed.toLowerCase(Locale.US).contains("media-user-token=")) {
			return trimmed.replaceAll("[\\r\\n]+", "; ");
		}
		return "";
	}

	private static void attachUserAuthHeaders(Map<String, String> headers, String raw) {
		String token = extractMediaUserToken(raw);
		if (!token.isEmpty()) {
			headers.put("media-user-token", token);
		}
		String cookieHeader = extractCookieHeader(raw);
		if (!cookieHeader.isEmpty()) {
			headers.put("Cookie", cookieHeader);
		}
	}

	private static String ensureEncoded(String query) {
		if (query == null) return "";
		return query.contains("%") || !query.contains(" ") ? query : ProviderUtils.urlEncode(query);
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
