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

public class NeteaseProvider implements LyricsProvider {

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				resolveBaseUrl(baseUrl) + "/netease/search?q=" + encodedQuery,
				ProviderUtils.backendHeaders(),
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
			JSONObject resultObj = new JSONObject(response).optJSONObject("result");
			JSONArray array = resultObj != null ? resultObj.optJSONArray("songs") : null;
			if (array == null || array.length() == 0) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
			for (int i = 0; i < array.length(); i++) {
				JSONObject obj = array.optJSONObject(i);
				if (obj == null) continue;
				String id = obj.optString("id", "");
				if (id.isEmpty()) continue;

				StringBuilder artistsBuilder = new StringBuilder();
				JSONArray artists = obj.optJSONArray("artists");
				if (artists != null) {
					for (int l = 0; l < artists.length(); l++) {
						JSONObject a = artists.optJSONObject(l);
						if (a != null) {
							String name = a.optString("name", "").trim();
							if (!name.isEmpty()) {
								if (artistsBuilder.length() > 0) artistsBuilder.append(", ");
								artistsBuilder.append(name);
							}
						}
					}
				}
				JSONObject album = obj.optJSONObject("album");
				String picUrl = album != null ? album.optString("picUrl", "") : "";

				HashMap<String, Object> mm = new HashMap<>();
				mm.put("title", obj.optString("name", ""));
				mm.put("artist", artistsBuilder.toString());
				mm.put("picUrl", picUrl);
				mm.put("id", id);
				mm.put("durationMs", obj.optLong("duration", 0L));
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
				requestLyrics(resolveBaseUrl(baseUrl) + "/netease/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId) + "&word=true", tag, lyricsListener);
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
		requestLyrics(resolveBaseUrl(baseUrl) + "/netease/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId) + "&word=true", tag, lyricsListener);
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

			String lrc = obj.optString("lrc", "");
			if (!lrc.trim().isEmpty()) {
				HttpClient.runOnMain(() -> listener.onLyricsSuccess("Synced", lrc, "", "", isBatch));
				return;
			}
			String plain = obj.optString("plain", "");
			if (!plain.trim().isEmpty()) {
				HttpClient.runOnMain(() -> listener.onLyricsSuccess("Unsynced", plain, "", "", isBatch));
				return;
			}
			HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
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
