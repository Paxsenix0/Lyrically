package com.paxsenix.lyrically.data.repository;

import android.content.Context;

import com.paxsenix.lyrically.util.LocalUtils;
import com.paxsenix.lyrically.util.SorterUtils;

import java.util.ArrayList;
import java.util.HashMap;

public class MusicRepository {

	public ArrayList<HashMap<String, Object>> loadSongs(Context context, String sortType, boolean ascending) {
		ArrayList<HashMap<String, Object>> allSongs = LocalUtils.getAllSongs(context);
		ArrayList<HashMap<String, Object>> filtered = LocalUtils.filterSongs();

		ArrayList<HashMap<String, Object>> songs = (filtered != null)
				? new ArrayList<>(filtered)
				: (allSongs != null ? new ArrayList<>(allSongs) : new ArrayList<>());

		if (sortType != null && !songs.isEmpty()) {
			SorterUtils.sortData(songs, sortType, ascending);
		}
		return songs;
	}
}
