package com.paxsenix.lyrically.providers.impl;

import com.paxsenix.lyrically.net.HttpClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class GeniusProvider implements LyricsProvider {

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				"https://genius.com/api/search/song?q=" + encodedQuery + "&per_page=10",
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
			JSONObject resp = new JSONObject(response).optJSONObject("response");
			JSONArray sections = resp != null ? resp.optJSONArray("sections") : null;
			JSONObject firstSection = (sections != null && sections.length() > 0) ? sections.optJSONObject(0) : null;
			JSONArray hits = firstSection != null ? firstSection.optJSONArray("hits") : null;
			if (hits == null || hits.length() == 0) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			ArrayList<HashMap<String, Object>> listmap = new ArrayList<>();
			for (int i = 0; i < hits.length(); i++) {
				JSONObject hit = hits.optJSONObject(i);
				JSONObject result = hit != null ? hit.optJSONObject("result") : null;
				if (result == null) continue;
				String url = result.optString("url", "");
				if (url.isEmpty()) continue;

				HashMap<String, Object> mm = new HashMap<>();
				mm.put("title", result.optString("title", ""));
				mm.put("artist", result.optString("artist_names", ""));
				mm.put("header_image_thumbnail_url", result.optString("header_image_thumbnail_url", ""));
				mm.put("url", url);
				listmap.add(mm);
			}

			if (listmap.isEmpty()) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> best = listmap.get(bestIndex);
				String trackId = String.valueOf(best.get("url"));
				String trackName = String.valueOf(best.get("title"));
				String authorName = String.valueOf(best.get("artist"));

				HttpClient.runOnMain(() -> listener.onTrackDetailsExtracted(trackName, authorName, "", trackId));
				requestLyrics(resolveBaseUrl(baseUrl) + "/genius/lyrics?v=2&url=" + ProviderUtils.urlEncode(trackId), tag, lyricsListener);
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
		String trackId = String.valueOf(trackData.getOrDefault("url", ""));

		HttpClient.runOnMain(() -> lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, trackId));
		requestLyrics(resolveBaseUrl(baseUrl) + "/genius/lyrics?v=2&url=" + ProviderUtils.urlEncode(trackId), tag, lyricsListener);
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
			String plain = obj.optString("plain", "");
			if (plain.trim().isEmpty()) {
				plain = obj.optString("lyrics", "");
			}
			if (!plain.trim().isEmpty()) {
				final String finalPlain = plain;
				HttpClient.runOnMain(() -> listener.onLyricsSuccess("Unsynced", finalPlain, "", "", isBatch));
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
