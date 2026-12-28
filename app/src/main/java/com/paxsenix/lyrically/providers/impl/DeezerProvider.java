package com.paxsenix.lyrically.providers.impl;

import com.paxsenix.lyrically.net.HttpClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class DeezerProvider implements LyricsProvider {

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				"https://api.deezer.com/search?type=track&q=" + encodedQuery,
				ProviderUtils.defaultHeaders(),
				requestTagFor(tag),
				new HttpClient.Callback() {
					@Override
					public void onResponse(String response) {
						parseSearchResponse(tag, response, baseUrl, currentTrackName, currentAuthorName, searchListener, lyricsListener);
					}

					@Override
					public void onFailure(String message) {
						HttpClient.runOnMain(() -> searchListener.onSearchError(message, isBatch));
					}
				});
	}

	private void parseSearchResponse(String tag, String response, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener listener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		boolean isDirectly = "directly".equals(tag) || "lyrics_view".equals(tag);
		try {
			JSONArray array = new JSONObject(response).optJSONArray("data");
			if (array == null || array.length() == 0) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
			for (int i = 0; i < array.length(); i++) {
				JSONObject obj = array.optJSONObject(i);
				if (obj == null) continue;
				JSONObject artistObj = obj.optJSONObject("artist");
				String artistName = artistObj != null ? artistObj.optString("name", "") : "";
				String idStr = obj.optString("id", "");
				if (idStr.isEmpty()) continue;

				HashMap<String, Object> mm = new HashMap<>();
				mm.put("title", obj.optString("title", ""));
				mm.put("artist", artistName);
				mm.put("md5_image", obj.optString("md5_image", ""));
				mm.put("id", idStr);
				mm.put("duration", obj.optLong("duration", 0L));
				mm.put("explicit_lyrics", obj.optBoolean("explicit_lyrics", false));
				listmap.add(mm);
			}

			if (listmap.isEmpty()) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> best = listmap.get(bestIndex);
				String trackId = String.valueOf(best.get("id"));
				String trackName = String.valueOf(best.get("title"));
				String authorName = String.valueOf(best.get("artist"));

				HttpClient.runOnMain(() -> listener.onTrackDetailsExtracted(trackName, authorName, "", trackId));
				requestLyrics(resolveBaseUrl(baseUrl) + "/deezer/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId), tag, lyricsListener);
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
		String trackName = String.valueOf(trackData.getOrDefault("title", ""));
		String authorName = String.valueOf(trackData.getOrDefault("artist", ""));
		String resultFileName = trackName + " - " + authorName;
		String trackId = ProviderUtils.toCleanIntString(trackData.get("id"));

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, trackId));
		requestLyrics(resolveBaseUrl(baseUrl) + "/deezer/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId), tag, lyricsListener);
	}

	private void requestLyrics(String url, String tag, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		HttpClient.get(url, ProviderUtils.backendHeaders(), requestTagFor(tag), new HttpClient.Callback() {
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
			JSONObject obj = new JSONObject(response);
			if (obj.has("error") && !obj.isNull("error")) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			JSONArray parsed = obj.optJSONArray("lyrics");
			if (parsed != null && parsed.length() > 0) {
				LyricsSerializer.SerializedLyrics result = LyricsSerializer.serialize(parsed);
				if (result != null) {
					HttpClient.runOnMain(() -> listener.onLyricsSuccess(result.type, result.lrc, result.ttml, "", isBatch));
					return;
				}
			}

			String plain = obj.optString("plain", "");
			if (!plain.trim().isEmpty()) {
				HttpClient.runOnMain(() -> listener.onLyricsSuccess("Unsynced", plain, "", "", isBatch));
			} else {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
			}
		} catch (Exception e) {
			HttpClient.runOnMain(() -> listener.onLyricsError(
					e.getMessage() != null ? e.getMessage() : "No lyrics found", isBatch));
		}
	}

	private static String resolveBaseUrl(String baseUrl) {
		return (baseUrl != null && !baseUrl.isEmpty()) ? baseUrl : ProviderUtils.BASE_URL;
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
