package com.paxsenix.lyrically.providers;

import java.util.HashMap;

public interface LyricsProvider {

    void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener);

    void getLyrics(HashMap<String, Object> trackData, String tag, String baseUrl, LyricsResultListener lyricsListener);

    default void fetchTtml(String trackId, String baseUrl, LyricsResultListener lyricsListener) {
        lyricsListener.onLyricsError("No lyrics found", false);
    }
}
