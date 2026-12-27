package com.paxsenix.lyrically.providers;

import android.content.Context;

import com.paxsenix.lyrically.data.prefs.AppPreferences;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Executes direct/batch lyrics lookups sequentially across the user's prioritized provider chain.
 * Automatically falls back to the next enabled provider if one returns no lyrics or errors.
 */
public final class FallbackLyricsFetcher {

	public interface Callback {
		void onTrackResolved(String providerKey, String trackName, String authorName, String trackId);

		void onSuccess(String providerKey, String type, String lyrics, String ttmlLyrics, String appleJson);

		void onAllFailed(String lastError, boolean noLyricsOnly);
	}

	private FallbackLyricsFetcher() {
	}

	public static void fetch(
			Context context,
			String encodedQuery,
			String tag,
			String targetTitle,
			String targetArtist,
			Callback callback) {
		List<String> chain = AppPreferences.getEnabledProviderChain(context);
		fetchWithChain(chain, 0, encodedQuery, tag, targetTitle, targetArtist, "No lyrics found", true, callback);
	}

	public static void fetchWithChain(
			List<String> chain,
			int index,
			String encodedQuery,
			String tag,
			String targetTitle,
			String targetArtist,
			String lastError,
			boolean noLyricsOnly,
			Callback callback) {
		if (chain == null || index >= chain.size()) {
			callback.onAllFailed(lastError != null && !lastError.isEmpty() ? lastError : "No lyrics found", noLyricsOnly);
			return;
		}

		final String providerKey = chain.get(index);
		final LyricsProvider provider = ProviderRouter.findProvider(providerKey);
		if (provider == null) {
			fetchWithChain(chain, index + 1, encodedQuery, tag, targetTitle, targetArtist, lastError, noLyricsOnly, callback);
			return;
		}

		final AtomicBoolean settled = new AtomicBoolean(false);
		final Runnable[] advance = new Runnable[1];

		SearchResultListener searchListener = new SearchResultListener() {
			@Override
			public void onSearchSuccess(ArrayList<HashMap<String, Object>> listmap, boolean isDirectly, boolean isBatch) {
				// Direct/batch should not normally hit onSearchSuccess, fallback if it does with empty results
				if (listmap == null || listmap.isEmpty()) {
					if (settled.compareAndSet(false, true)) {
						fetchWithChain(chain, index + 1, encodedQuery, tag, targetTitle, targetArtist, "No lyrics found", noLyricsOnly, callback);
					}
					return;
				}
				int bestIndex = ProviderUtils.findBestMatchIndex(listmap, targetTitle, targetArtist);
				provider.getLyrics(listmap.get(bestIndex), tag, ProviderUtils.BASE_URL, new LyricsResultListener() {
					@Override
					public void onLyricsSuccess(String type, String lyrics, String ttmlLyrics, String appleJson, boolean batch) {
						if (settled.compareAndSet(false, true)) {
							callback.onSuccess(providerKey, type, lyrics, ttmlLyrics, appleJson);
						}
					}

					@Override
					public void onLyricsError(String error, boolean batch) {
						if (settled.compareAndSet(false, true)) {
							boolean isNoLyrics = isNoLyricsError(error);
							fetchWithChain(chain, index + 1, encodedQuery, tag, targetTitle, targetArtist,
									error, noLyricsOnly && isNoLyrics, callback);
						}
					}

					@Override
					public void onTrackDetailsExtracted(String trackName, String authorName, String resultFileName, String trackId) {
						if (!settled.get()) {
							callback.onTrackResolved(providerKey, trackName, authorName, trackId);
						}
					}
				});
			}

			@Override
			public void onSearchError(String error, boolean isBatch) {
				if (settled.compareAndSet(false, true)) {
					boolean isNoLyrics = isNoLyricsError(error);
					fetchWithChain(chain, index + 1, encodedQuery, tag, targetTitle, targetArtist,
							error, noLyricsOnly && isNoLyrics, callback);
				}
			}

			@Override
			public void onDirectLyricsFound(String trackName, String authorName, String resultFileName, String type, String lyrics, boolean isBatch) {
				if (settled.compareAndSet(false, true)) {
					callback.onTrackResolved(providerKey, trackName, authorName, "");
					callback.onSuccess(providerKey, type, lyrics, "", "");
				}
			}

			@Override
			public void onTrackDetailsExtracted(String trackName, String authorName, String resultFileName, String trackId) {
				if (!settled.get()) {
					callback.onTrackResolved(providerKey, trackName, authorName, trackId);
				}
			}
		};

		LyricsResultListener lyricsListener = new LyricsResultListener() {
			@Override
			public void onLyricsSuccess(String type, String lyrics, String ttmlLyrics, String appleJson, boolean isBatch) {
				if (settled.compareAndSet(false, true)) {
					callback.onSuccess(providerKey, type, lyrics, ttmlLyrics, appleJson);
				}
			}

			@Override
			public void onLyricsError(String error, boolean isBatch) {
				if (settled.compareAndSet(false, true)) {
					boolean isNoLyrics = isNoLyricsError(error);
					fetchWithChain(chain, index + 1, encodedQuery, tag, targetTitle, targetArtist,
							error, noLyricsOnly && isNoLyrics, callback);
				}
			}

			@Override
			public void onTrackDetailsExtracted(String trackName, String authorName, String resultFileName, String trackId) {
				if (!settled.get()) {
					callback.onTrackResolved(providerKey, trackName, authorName, trackId);
				}
			}
		};

		provider.search(encodedQuery, tag, ProviderUtils.BASE_URL, targetTitle, targetArtist, searchListener, lyricsListener);
	}

	private static boolean isNoLyricsError(String error) {
		return error == null || error.trim().isEmpty()
				|| "No lyrics found".equalsIgnoreCase(error.trim())
				|| "No synced lyrics found".equalsIgnoreCase(error.trim());
	}
}
