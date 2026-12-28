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

public class KugouProvider implements LyricsProvider {

	private static final Type LIST_TYPE = new TypeToken<ArrayList<HashMap<String, Object>>>() {}.getType();

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				resolveBaseUrl(baseUrl) + "/kugou/search?q=" + encodedQuery,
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
			ArrayList<HashMap<String, Object>> listmap = ProviderUtils.GSON.fromJson(response, LIST_TYPE);
			if (listmap == null || listmap.isEmpty()) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> map = listmap.get(bestIndex);
				String trackId = String.valueOf(map.getOrDefault("hash", ""));
				String trackName = String.valueOf(map.getOrDefault("title", ""));
				String authorName = String.valueOf(map.getOrDefault("artist", "")).replace("、", ", ");

				HttpClient.runOnMain(() -> listener.onTrackDetailsExtracted(trackName, authorName, "", trackId));
				requestLyrics(resolveBaseUrl(baseUrl) + "/kugou/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId) + "&word=true", tag, lyricsListener);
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
		String authorName = String.valueOf(trackData.getOrDefault("artist", "")).replace("、", ", ");
		String resultFileName = trackName + " - " + authorName;
		String trackId = String.valueOf(trackData.getOrDefault("hash", ""));

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, trackId));
		requestLyrics(resolveBaseUrl(baseUrl) + "/kugou/lyrics?v=2&id=" + ProviderUtils.urlEncode(trackId) + "&word=true", tag, lyricsListener);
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
			JSONObject resp = new JSONObject(response);
			if (resp.has("error") && !resp.isNull("error")) {
				HttpClient.runOnMain(() -> listener.onLyricsError("No lyrics found", isBatch));
				return;
			}
			JSONArray parsed = resp.optJSONArray("lyrics");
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

	private static String resolveBaseUrl(String baseUrl) {
		return (baseUrl != null && !baseUrl.isEmpty()) ? baseUrl : ProviderUtils.BASE_URL;
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
