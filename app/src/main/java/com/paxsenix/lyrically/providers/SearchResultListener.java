package com.paxsenix.lyrically.providers;

import java.util.ArrayList;
import java.util.HashMap;

public interface SearchResultListener {
    void onSearchSuccess(ArrayList<HashMap<String, Object>> listmap, boolean isDirectly, boolean isBatch);
    void onSearchError(String error, boolean isBatch);
    void onDirectLyricsFound(String trackName, String authorName, String resultFileName, String type, String lyrics, boolean isBatch);
    void onTrackDetailsExtracted(String trackName, String authorName, String resultFileName, String trackId);
}
