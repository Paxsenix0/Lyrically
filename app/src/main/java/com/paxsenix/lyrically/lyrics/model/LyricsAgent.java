package com.paxsenix.lyrically.lyrics.model;

/**
 * Singer/agent classification used for duet and group lyric alignment.
 */
public final class LyricsAgent {
	public enum AgentType {
		Character,
		Group,
		None,
		Organization,
		Other,
		Person
	}

	private LyricsAgent() {
	}
}
