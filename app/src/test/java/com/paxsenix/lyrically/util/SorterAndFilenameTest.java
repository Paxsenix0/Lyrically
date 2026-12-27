package com.paxsenix.lyrically.util;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class SorterAndFilenameTest {

	@Test
	public void sorterUsesNumericDurationAndDate() {
		ArrayList<HashMap<String, Object>> songs = new ArrayList<>();
		HashMap<String, Object> shortSong = new HashMap<>();
		shortSong.put("duration", "02:30");
		shortSong.put("durationMs", 150_000L);
		songs.add(shortSong);

		HashMap<String, Object> longSong = new HashMap<>();
		longSong.put("duration", "01:00:00");
		longSong.put("durationMs", 3_600_000L);
		songs.add(longSong);

		SorterUtils.sortData(songs, "duration", true);
		assertEquals(150_000L, songs.get(0).get("durationMs"));
		assertEquals(3_600_000L, songs.get(1).get("durationMs"));
	}

	@Test
	public void sanitizeFilenameRemovesUnsafePathCharacters() {
		String safe = LocalUtils.sanitizeFilename("../../AC/DC: Back*In?Black");
		assertFalse(safe.contains("/"));
		assertFalse(safe.contains(".."));
		assertFalse(safe.contains(":"));
		assertFalse(safe.contains("*"));
		assertFalse(safe.contains("?"));
	}
}
