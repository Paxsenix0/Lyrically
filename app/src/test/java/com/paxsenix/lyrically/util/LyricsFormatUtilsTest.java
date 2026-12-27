package com.paxsenix.lyrically.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class LyricsFormatUtilsTest {

	@Test
	public void toSyncedStripsInlineWordStampsAndSpeakerTags() {
		String input = "[00:10.000]v1: <00:10.000>Hello <00:10.500>world<00:11.000>\n"
				+ "[00:12.000]v2: <00:12.000>Second <00:12.400>line<00:13.000>";
		String synced = LyricsFormatUtils.toSynced(input);
		assertEquals("[00:10.000] Hello world\n[00:12.000] Second line", synced);
	}

	@Test
	public void toUnsyncedPreservesSectionMarkersAndStripsMetadata() {
		String input = "[ti:Test Song]\n[ar:Artist]\n[offset:+250]\n"
				+ "[00:05.00][Chorus]\n[00:10.00]Hello <world>";
		String unsynced = LyricsFormatUtils.toUnsynced(input, LyricsFormatUtils.TYPE_SYNCED);
		assertTrue(unsynced.contains("[Chorus]"));
		assertTrue(unsynced.contains("Hello <world>"));
	}

	@Test
	public void convertRespectsDesiredType() {
		String syllable = "[00:01.000]v1: <00:01.000>Hi <00:01.500>there<00:02.000>";
		assertEquals("[00:01.000] Hi there",
				LyricsFormatUtils.convert(syllable, LyricsFormatUtils.TYPE_SYLLABLE, LyricsFormatUtils.TYPE_SYNCED));
		assertEquals("Hi there",
				LyricsFormatUtils.convert(syllable, LyricsFormatUtils.TYPE_SYLLABLE, LyricsFormatUtils.TYPE_UNSYNCED));
	}
}
