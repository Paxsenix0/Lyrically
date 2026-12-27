package com.paxsenix.lyrically.providers;

public interface LyricsResultListener {
    void onLyricsSuccess(String type, String lyrics, String ttmLyrics, String appleJson, boolean isBatch);
    void onLyricsError(String error, boolean isBatch);
    void onTrackDetailsExtracted(String trackName, String authorName, String resultFileName, String trackId);
}
