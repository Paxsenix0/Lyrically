package com.paxsenix.lyrically.providers;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class ProviderUtilsTest {

	@Test
	public void normalizePreservesUnicodeScriptsAndStripsAccents() {
		assertEquals("café".replace("é", "e"), ProviderUtils.normalize("Café!"));
		assertFalse(ProviderUtils.normalize("夜に駆ける").isEmpty());
		assertEquals("夜に駆ける", ProviderUtils.normalize("夜に駆ける (Official)"));
		assertEquals("아이유", ProviderUtils.normalize("아이유"));
	}

	@Test
	public void findBestMatchHandlesAuthorKeyAndVersionTags() {
		ArrayList<HashMap<String, Object>> candidates = new ArrayList<>();
		HashMap<String, Object> remix = new HashMap<>();
		remix.put("title", "Blinding Lights (Live Remix)");
		remix.put("author", "The Weeknd");
		candidates.add(remix);

		HashMap<String, Object> studio = new HashMap<>();
		studio.put("title", "Blinding Lights");
		studio.put("author", "The Weeknd");
		candidates.add(studio);

		assertEquals(1, ProviderUtils.findBestMatchIndex(candidates, "Blinding Lights", "The Weeknd"));
	}

	@Test
	public void findConfidentLocalMatchReturnsNegativeOneWhenNoMatch() {
		ArrayList<HashMap<String, Object>> local = new ArrayList<>();
		HashMap<String, Object> song = new HashMap<>();
		song.put("title", "Bohemian Rhapsody");
		song.put("author", "Queen");
		local.add(song);

		assertEquals(0, ProviderUtils.findConfidentLocalMatchIndex(local, "Bohemian Rhapsody", "Queen"));
		assertEquals(-1, ProviderUtils.findConfidentLocalMatchIndex(local, "Completely Different Song", "Someone Else"));
	}
}
