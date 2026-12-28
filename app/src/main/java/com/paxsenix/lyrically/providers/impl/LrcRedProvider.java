package com.paxsenix.lyrically.providers.impl;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.BuildConfig;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class LrcRedProvider implements LyricsProvider {

	private static final String BASE_URL = "https://lrc.red";
	private static final String USER_AGENT = "Lyrically/" + BuildConfig.VERSION_NAME + " (https://lyrics.paxsenix.org; alex24dzn@proton.me)";

	private static Map<String, String> lrcRedHeaders() {
		Map<String, String> headers = new LinkedHashMap<>();
		headers.put("User-Agent", USER_AGENT);
		headers.put("Accept", "*/*");
		return headers;
	}

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName,
					   SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = ensureEncoded(query);
		String searchUrl = BASE_URL + "/search.json?q=" + encodedQuery;

		HttpClient.get(searchUrl, lrcRedHeaders(), requestTagFor(tag), new HttpClient.Callback() {
			@Override
			public void onResponse(String response) {
				parseSearchResponse(tag, response, currentTrackName, currentAuthorName, searchListener, lyricsListener);
			}

			@Override
			public void onHttpError(int statusCode, String body) {
				HttpClient.runOnMain(() -> searchListener.onSearchError(
						statusCode == 404 ? "No lyrics found" : "HTTP " + statusCode, isBatch));
			}

			@Override
			public void onFailure(String message) {
				HttpClient.runOnMain(() -> searchListener.onSearchError(message, isBatch));
			}
		});
	}

	private void parseSearchResponse(String tag, String response, String currentTrackName, String currentAuthorName,
									 SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		boolean isDirectly = "directly".equals(tag) || "lyrics_view".equals(tag);

		try {
			JSONObject root = new JSONObject(response);
			JSONArray hits = root.optJSONArray("hits");
			if (hits == null || hits.length() == 0) {
				HttpClient.runOnMain(() -> searchListener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>(hits.length());
			for (int i = 0; i < hits.length(); i++) {
				JSONObject item = hits.optJSONObject(i);
				if (item == null) continue;
				String isrc = item.optString("isrc", "").trim();
				if (isrc.isEmpty()) continue;

				HashMap<String, Object> map = new HashMap<>();
				map.put("isrc", isrc);
				map.put("id", isrc);
				map.put("title", item.optString("title", ""));
				map.put("artist", item.optString("artist", ""));
				map.put("album", item.optString("album", ""));
				if (item.has("year") && !item.isNull("year")) {
					map.put("year", item.optInt("year", 0));
				}
				if (item.has("duration") && !item.isNull("duration")) {
					map.put("duration", item.optDouble("duration", 0.0));
				}
				String cover = item.optString("cover", "");
				if (!cover.isEmpty()) {
					map.put("cover", cover);
				}
				listmap.add(map);
			}

			if (listmap.isEmpty()) {
				HttpClient.runOnMain(() -> searchListener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> best = listmap.get(bestIndex);
				String isrc = String.valueOf(best.getOrDefault("isrc", ""));
				String title = String.valueOf(best.getOrDefault("title", ""));
				String artist = String.valueOf(best.getOrDefault("artist", ""));

				HttpClient.runOnMain(() -> searchListener.onTrackDetailsExtracted(title, artist, "", isrc));
				requestTtmlByIsrc(isrc, tag, lyricsListener);
			} else {
				HttpClient.runOnMain(() -> searchListener.onSearchSuccess(listmap, false, false));
			}
		} catch (Exception e) {
			HttpClient.runOnMain(() -> searchListener.onSearchError(
					e.getMessage() != null ? e.getMessage() : "No lyrics found", isBatch));
		}
	}

	@Override
	public void getLyrics(HashMap<String, Object> trackData, String tag, String baseUrl, LyricsResultListener lyricsListener) {
		String title = String.valueOf(trackData.getOrDefault("title", ""));
		String artist = String.valueOf(trackData.getOrDefault("artist", ""));
		String isrc = trackData.get("isrc") != null
				? String.valueOf(trackData.get("isrc"))
				: String.valueOf(trackData.getOrDefault("id", ""));
		String resultFileName = title + " - " + artist;

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(title, artist, resultFileName, isrc));
		requestTtmlByIsrc(isrc, tag, lyricsListener);
	}

	@Override
	public void fetchTtml(String trackId, String baseUrl, LyricsResultListener lyricsListener) {
		requestTtmlByIsrc(trackId, "TTML", lyricsListener);
	}

	private void requestTtmlByIsrc(String isrc, String tag, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		if (isrc == null || isrc.trim().isEmpty()) {
			HttpClient.runOnMain(() -> lyricsListener.onLyricsError("No lyrics found", isBatch));
			return;
		}
		String url = BASE_URL + "/s/" + ProviderUtils.urlEncode(isrc.trim()) + ".ttml";
		HttpClient.get(url, lrcRedHeaders(), requestTagFor(tag), new HttpClient.Callback() {
			@Override
			public void onResponse(String response) {
				parseTtmlResponse(response, isBatch, lyricsListener);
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

	private static void parseTtmlResponse(String rawResponse, boolean isBatch, LyricsResultListener lyricsListener) {
		if (rawResponse == null || !rawResponse.trim().startsWith("<")) {
			HttpClient.runOnMain(() -> lyricsListener.onLyricsError("No lyrics found", isBatch));
			return;
		}

		String standardTtml = LyricsSerializer.normalizeAppleTtml(toStandardAppleTtml(rawResponse.trim()));
		AppleTtmlParser.ParsedTtml parsed = AppleTtmlParser.parse(standardTtml);
		if (parsed == null) {
			HttpClient.runOnMain(() -> lyricsListener.onLyricsError("Lyrics found but could not be parsed", isBatch));
			return;
		}

		String type = parsed.lyricallyType;
		String lyrics;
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
		final String finalTtml = standardTtml;
		final String jsonEnvelope = parsed.toJsonEnvelope();
		HttpClient.runOnMain(() -> lyricsListener.onLyricsSuccess(
				finalType, finalLyrics, finalTtml, jsonEnvelope, isBatch));
	}

	/**
	 * Converts lrc.red's custom {@code lrc:} / {@code sourceMetadata} TTML namespace into standard
	 * Apple-compatible {@code itunes:} / {@code iTunesMetadata} TTML so all players and Lyrically's
	 * translation/romanization pipeline parse it seamlessly.
	 */
	static String toStandardAppleTtml(String xml) {
		if (xml == null || xml.isEmpty()) return "";
		return xml
				.replace("xmlns:lrc=\"http://lrc.red/lyric-ttml-internal\"",
						"xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"")
				.replace("xmlns=\"http://lrc.red/lyric-ttml-internal\"",
						"xmlns=\"http://music.apple.com/lyric-ttml-internal\"")
				.replace("<sourceMetadata", "<iTunesMetadata")
				.replace("</sourceMetadata>", "</iTunesMetadata>")
				.replace(" lrc:timing=", " itunes:timing=")
				.replace(" lrc:songPart=", " itunes:songPart=")
				.replace(" lrc:key=", " itunes:key=");
	}

	private static String ensureEncoded(String query) {
		if (query == null) return "";
		return query.contains("%") || !query.contains(" ") ? query : ProviderUtils.urlEncode(query);
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
