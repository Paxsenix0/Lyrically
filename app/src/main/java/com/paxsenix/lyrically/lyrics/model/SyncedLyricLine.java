package com.paxsenix.lyrically.lyrics.model;

import java.util.List;

/**
 * One timed lyric line for the moving (karaoke) lyrics view. A line holds its overall
 * start/end time plus the individual timed words (for "Syllable" lyrics). For plain
 * "Synced" lyrics there is a single word spanning the whole line, and for unsynced text
 * {@link #startMs} is {@code -1}.
 */
public class SyncedLyricLine {

	public final long startMs;
	public long endMs;
	public final String text;
	public final List<Word> words;
	/** Background-vocal words (Apple's {@code backgroundText}); rendered smaller below the line. */
	public List<Word> backgroundWords = java.util.Collections.emptyList();
	/** True for the secondary singer (Apple's {@code oppositeTurn}); rendered right-aligned. */
	public boolean oppositeTurn;
	/** Direction detected from the lead text. Used by the row mask and instrumental dots. */
	public boolean rtlText;
	/** Direction detected from Apple's background-vocal text. */
	public boolean backgroundRtlText;
	/** Direction/alignment inherited by synthetic instrumental dots. */
	public boolean dotsReverse;
	/** Apple TTML/JSON line id. Defaults to adapter order when the provider omits it. */
	public int lineId = -1;
	/** Apple TTML/JSON agent id, used by the Apple model/view-model port. */
	public String agent = "";
	/** Apple TTML/JSON agent type, used for Apple turn-code and duet-width decisions. */
	public LyricsAgent.AgentType agentType = LyricsAgent.AgentType.None;
	/** Apple keep-parenthesis flag for background-vocal rendering. */
	public boolean keepParenthesis;
	/** True for a synthetic instrumental-interlude line (the three-dot indicator). */
	public boolean isDots;
	/** True for a synthetic songwriter-credits / provider-attribution line shown at the very bottom. */
	public boolean isCredits;
	/** Optional bold label prefix for credits (e.g. "Written by:"). */
	public String creditsPrefix = "";
	/** Optional smaller provider attribution line shown below songwriter credits. */
	public String providerAttribution = "";
	/** Apple TTML line key (e.g. "L1") for mapping translations &amp; transliterations. */
	public String key = "";
	/** Pronunciation / romanization text displayed below the lead line in LyricsViewActivity. */
	public String romanization = "";
	/** Word-timed pronunciation words paired with lead words (Apple Music 7.0.3 transliterations). */
	public List<Word> pronunciationWords = java.util.Collections.emptyList();
	/** Word-timed pronunciation words paired with background-vocal words. */
	public List<Word> bgPronunciationWords = java.util.Collections.emptyList();
	/** Translated text displayed below the lead line in LyricsViewActivity. */
	public String translation = "";
	/** Translated text for background vocals displayed below the bg line. */
	public String bgTranslation = "";
	/** Direction flags for pronunciation and translation text. */
	public boolean pronunciationRtlText;
	public boolean bgPronunciationRtlText;
	public boolean translationRtlText;
	public boolean bgTranslationRtlText;

	public SyncedLyricLine(long startMs, long endMs, String text, List<Word> words) {
		this.startMs = startMs;
		this.endMs = endMs;
		this.text = text;
		this.words = words;
	}

	/** Creates a synthetic interlude line that renders the three-dot indicator over [start, end]. */
	public static SyncedLyricLine dots(long startMs, long endMs) {
		SyncedLyricLine line = new SyncedLyricLine(startMs, endMs, "", java.util.Collections.emptyList());
		line.isDots = true;
		return line;
	}

	/** Creates a synthetic interlude line with alignment inherited from a nearby real lyric line. */
	public static SyncedLyricLine dots(long startMs, long endMs, SyncedLyricLine anchor) {
		SyncedLyricLine line = dots(startMs, endMs);
		if (anchor != null) {
			line.oppositeTurn = anchor.oppositeTurn;
			line.rtlText = anchor.rtlText;
			line.backgroundRtlText = anchor.backgroundRtlText;
			line.dotsReverse = anchor.oppositeTurn || anchor.rtlText || anchor.backgroundRtlText;
			line.agent = anchor.agent;
			line.agentType = anchor.agentType;
		}
		return line;
	}

	/** Creates a synthetic, untimed credits line (e.g. "Written by ...") for the bottom of the list. */
	public static SyncedLyricLine credits(String text) {
		return credits("", text, "");
	}

	/** Creates a credits / provider-attribution footer row for the bottom of the lyrics list. */
	public static SyncedLyricLine credits(String prefix, String writers, String providerAttribution) {
		SyncedLyricLine line = new SyncedLyricLine(-1, -1,
				writers != null ? writers : "", java.util.Collections.emptyList());
		line.isCredits = true;
		line.creditsPrefix = prefix != null ? prefix : "";
		line.providerAttribution = providerAttribution != null ? providerAttribution : "";
		return line;
	}

	public boolean isTimed() {
		return startMs >= 0;
	}

	/**
	 * True when this line carries per-word ("Syllable") timing, so the karaoke sweep should run
	 * word-by-word. Plain line-synced lyrics have a single word spanning the whole line.
	 */
	public boolean hasWordTiming() {
		if (words == null || words.isEmpty()) return false;
		for (Word w : words) {
			if (w != null && w.timed && w.startMs >= 0 && w.endMs > w.startMs) return true;
		}
		return false;
	}

	/** End time including held lead words and background vocals. */
	public long effectiveEndMs() {
		long end = endMs;
		if (words != null) {
			for (Word w : words) {
				if (w != null && w.endMs > end) end = w.endMs;
			}
		}
		if (backgroundWords != null) {
			for (Word w : backgroundWords) {
				if (w != null && w.endMs > end) end = w.endMs;
			}
		}
		return end;
	}

	/**
	 * Line end extended through held LEAD words only, NOT background vocals.
	 *
	 * <p>Apple gates a line's active window (and therefore its background-vocal layer's
	 * open/close) on the line's own timing, not on whether its bg-vocal words have finished.
	 * In Apple's engine the bg layer collapses when the line leaves the active set even if bg
	 * words still have later endtimes (ob.k.h0 deactivation is driven by the line set from R(),
	 * while bg word highlights are an independent callback stream). So the active-line window
	 * must use this lead-only end; {@link #effectiveEndMs()} (which also extends through bg
	 * words) stays in use only for interlude/dots gap detection so dots don't appear while bg
	 * vocals are still sounding.
	 */
	public long leadEndMs() {
		long end = endMs;
		if (words != null) {
			for (Word w : words) {
				if (w != null && w.endMs > end) end = w.endMs;
			}
		}
		return end;
	}

	/** A single timed word/syllable within a line. */
	public static class Word {
		public final long startMs;
		/** End time (start of the next word, or the line's end for the last word). May be -1. */
		public long endMs;
		public final String text;
		/** True only when timing came from an explicit Apple word timestamp/endtime pair. */
		public boolean timed;
		/**
		 * True when this syllable joins the next one without a space to form one display word
		 * (Apple's {@code part}), e.g. "hundred-" + "year" = "hundred-year". Used to group the
		 * scale "pop" so a split word grows as a single unit.
		 */
		public boolean part;

		public Word(long startMs, String text) {
			this.startMs = startMs;
			this.endMs = -1;
			this.text = text;
		}
	}
}
