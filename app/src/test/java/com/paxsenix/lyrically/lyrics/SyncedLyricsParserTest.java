package com.paxsenix.lyrically.lyrics;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class SyncedLyricsParserTest {

	@Test
	public void parseSkipsMetadataHeadersAndAppliesOffset() {
		String lrc = "[ti:Title]\n[ar:Artist]\n[offset:+500]\n"
				+ "[00:10.00]First line\n[00:15.00]Second line";
		List<SyncedLyricLine> lines = SyncedLyricsParser.parse(lrc);
		assertEquals(2, lines.size());
		assertTrue(SyncedLyricsParser.hasAnyTimedLine(lines));
		assertEquals(9500L, lines.get(0).startMs);
		assertEquals("First line", lines.get(0).text);
	}

	@Test
	public void parseExpandsCompressedMultiTimestampLines() {
		String lrc = "[00:10.00][01:10.00]Chorus line\n[00:30.00]Verse line";
		List<SyncedLyricLine> lines = SyncedLyricsParser.parse(lrc);
		assertEquals(3, lines.size());
		assertEquals(10_000L, lines.get(0).startMs);
		assertEquals(30_000L, lines.get(1).startMs);
		assertEquals(70_000L, lines.get(2).startMs);
	}

	@Test
	public void parsePreservesClosingWordTimestampAndDuetSpeaker() {
		String elrc = "[00:05.000]v2: <00:05.000>Hello <00:05.500>world<00:06.200>\n"
				+ "[00:30.000]v1: <00:30.000>Later<00:31.000>";
		List<SyncedLyricLine> lines = SyncedLyricsParser.parse(elrc);
		assertEquals(2, lines.size());
		assertTrue(lines.get(0).oppositeTurn);
		assertEquals("v2", lines.get(0).agent);
		assertEquals(6200L, lines.get(0).endMs);
		assertEquals(6200L, lines.get(0).words.get(1).endMs);
	}
}
