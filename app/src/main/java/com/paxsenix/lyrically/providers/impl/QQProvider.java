package com.paxsenix.lyrically.providers.impl;

import com.google.gson.reflect.TypeToken;
import com.paxsenix.lyrically.net.HttpClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class QQProvider implements LyricsProvider {

	private static final Type STRING_LIST_TYPE = new TypeToken<ArrayList<String>>() {}.getType();

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				resolveBaseUrl(baseUrl) + "/qq/search?q=" + encodedQuery,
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
			JSONObject dataObj = new JSONObject(response).optJSONObject("data");
			JSONObject songObj = dataObj != null ? dataObj.optJSONObject("song") : null;
			JSONArray array = songObj != null ? songObj.optJSONArray("list") : null;
			if (array == null || array.length() == 0) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
			for (int i = 0; i < array.length(); i++) {
				JSONObject obj = array.optJSONObject(i);
				if (obj == null) continue;
				long songId = obj.optLong("songid", -1L);
				if (songId < 0) continue;

				ArrayList<String> singers = new ArrayList<>();
				JSONArray singerArr = obj.optJSONArray("singer");
				if (singerArr != null) {
					for (int l = 0; l < singerArr.length(); l++) {
						JSONObject s = singerArr.optJSONObject(l);
						if (s != null) {
							String name = s.optString("name", "").trim();
							if (!name.isEmpty()) singers.add(name);
						}
					}
				}
				String artistStr = String.join(", ", singers);
				String albumMid = obj.optString("albummid", "");

				HashMap<String, Object> mm = new HashMap<>();
				mm.put("title", obj.optString("songname", ""));
				mm.put("artist", artistStr);
				mm.put("artistJson", ProviderUtils.GSON.toJson(singers));
				mm.put("imgUrl", albumMid.isEmpty() ? "" : "https://y.qq.com/music/photo_new/T002R300x300M000" + albumMid + ".jpg");
				mm.put("songmid", obj.optString("songmid", ""));
				mm.put("album", obj.optString("albumname", ""));
				mm.put("dur", obj.optInt("interval", 0));
				mm.put("songid", songId);
				listmap.add(mm);
			}

			if (listmap.isEmpty()) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> best = listmap.get(bestIndex);
				long songId = parseLongSafe(best.get("songid"));
				String trackName = String.valueOf(best.getOrDefault("title", ""));
				String authorName = String.valueOf(best.getOrDefault("artist", ""));
				String albumName = String.valueOf(best.getOrDefault("album", ""));
				int duration = (int) parseLongSafe(best.get("dur"));
				ArrayList<String> singers = ProviderUtils.GSON.fromJson(String.valueOf(best.get("artistJson")), STRING_LIST_TYPE);
				if (singers == null) singers = new ArrayList<>();

				HttpClient.runOnMain(() -> listener.onTrackDetailsExtracted(trackName, authorName, "", String.valueOf(songId)));

				HashMap<String, Object> qqPostMap = new HashMap<>();
				qqPostMap.put("songid", songId);
				qqPostMap.put("title", trackName);
				qqPostMap.put("album", albumName);
				qqPostMap.put("artist", singers);
				qqPostMap.put("duration", duration);

				requestLyrics(resolveBaseUrl(baseUrl) + "/qq/lyrics-metadata", qqPostMap, tag, lyricsListener);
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
		long songId = parseLongSafe(trackData.get("songid"));

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, String.valueOf(songId)));

		ArrayList<String> singers = null;
		Object artistJson = trackData.get("artistJson");
		if (artistJson != null) {
			singers = ProviderUtils.GSON.fromJson(artistJson.toString(), STRING_LIST_TYPE);
		}
		if (singers == null) {
			singers = new ArrayList<>();
			if (!authorName.isEmpty()) singers.add(authorName);
		}

		HashMap<String, Object> qqPostMap = new HashMap<>();
		qqPostMap.put("songid", songId);
		qqPostMap.put("title", trackName);
		qqPostMap.put("album", String.valueOf(trackData.getOrDefault("album", "")));
		qqPostMap.put("artist", singers);
		qqPostMap.put("duration", (int) parseLongSafe(trackData.get("dur")));

		requestLyrics(resolveBaseUrl(baseUrl) + "/qq/lyrics-metadata", qqPostMap, tag, lyricsListener);
	}

	private void requestLyrics(String url, HashMap<String, Object> body, String tag, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		HttpClient.postJson(url, ProviderUtils.backendHeaders(), ProviderUtils.GSON.toJson(body), requestTagFor(tag), new HttpClient.Callback() {
			@Override
			public void onResponse(String response) {
				parseLyricsResponse(tag, response, lyricsListener);
			}

			@Override
			public void onHttpError(int statusCode, String bodyStr) {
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
			if (response == null || response.trim().isEmpty()) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			JSONObject root = new JSONObject(response);
			if (root.has("error") && !root.isNull("error")) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			JSONArray parsed = root.optJSONArray("lyrics");
			if (parsed == null || parsed.length() == 0) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			LyricsSerializer.SerializedLyrics result = LyricsSerializer.serialize(parsed);
			if (result == null) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			HttpClient.runOnMain(() -> listener.onLyricsSuccess(result.type, result.lrc, result.ttml, "", isBatch));
		} catch (Exception e) {
			HttpClient.runOnMain(() -> listener.onLyricsError(
					e.getMessage() != null ? e.getMessage() : "No lyrics found", isBatch));
		}
	}

	private static long parseLongSafe(Object obj) {
		if (obj == null) return 0L;
		if (obj instanceof Number) return ((Number) obj).longValue();
		try {
			return (long) Double.parseDouble(obj.toString().trim());
		} catch (NumberFormatException e) {
			return 0L;
		}
	}

	private static String resolveBaseUrl(String baseUrl) {
		return (baseUrl != null && !baseUrl.isEmpty()) ? baseUrl : ProviderUtils.BASE_URL;
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
