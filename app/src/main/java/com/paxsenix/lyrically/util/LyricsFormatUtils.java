package com.paxsenix.lyrically.util;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class LyricsFormatUtils {

	public static final String TYPE_SYLLABLE = "Syllable";
	public static final String TYPE_SYNCED = "Synced";
	public static final String TYPE_UNSYNCED = "Unsynced";

	private static final Pattern INLINE_WORD_STAMP = Pattern.compile("<\\d{1,3}:\\d{2}[.:]\\d{1,3}>");
	private static final Pattern LINE_STAMP = Pattern.compile("\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]");
	private static final Pattern LRC_METADATA_LINE = Pattern.compile("(?im)^\\[(?:ti|ar|al|au|lr|length|by|offset|re|tool|ve|#):[^\\]]*\\]\\r?\\n?");
	private static final Pattern SPEAKER_PREFIX = Pattern.compile("(?m)^((?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]\\s*)*)(?:v\\d+|bg):\\s*");
	private static final Pattern VOCALIST_PREFIX = Pattern.compile("(?m)^((?:\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\]\\s*)*)v\\d+:\\s*");
	private static final Pattern SPACE_AFTER_LINE_STAMP = Pattern.compile("(\\[\\d{1,3}:\\d{2}(?:[.:]\\d{1,3})?\\])\\s+");
	private static final Pattern OFFSET_TAG_LINE = Pattern.compile("(?im)^\\[offset\\s*:\\s*([+-]?\\d+)\\s*\\]\\r?\\n?");
	private static final Pattern OFFSET_TAG_INLINE = Pattern.compile("(?im)^\\[offset\\s*:\\s*([+-]?\\d+)\\s*\\]");

	private LyricsFormatUtils() {
	}

	public static String stripGeneratedBanner(String lyrics) {
		if (lyrics == null) return "";
		return lyrics.replace("[by:Generated using Lyrically API]\n", "")
				.replace("[by:Generated using Lyrically API]\r\n", "");
	}

	/**
	 * Strips vocalist prefixes such as "v1: " and "v2: " from LRC/ELRC lines
	 * while preserving line timestamps and inline word timings.
	 */
	public static String stripSpeakerPrefixes(String lyrics) {
		if (lyrics == null || lyrics.isEmpty()) return "";
		return VOCALIST_PREFIX.matcher(lyrics).replaceAll("$1");
	}

	public static int extractOffsetMs(String lyrics) {
		if (lyrics == null || lyrics.isEmpty()) return 0;
		Matcher m = OFFSET_TAG_INLINE.matcher(lyrics);
		if (m.find()) {
			try {
				return Integer.parseInt(m.group(1));
			} catch (NumberFormatException ignored) {
			}
		}
		return 0;
	}

	public static String stripOffsetTag(String lyrics) {
		if (lyrics == null || lyrics.isEmpty()) return "";
		return OFFSET_TAG_LINE.matcher(lyrics).replaceAll("");
	}

	/**
	 * Inserts, updates, or removes the LRC [offset:+X] metadata tag.
	 */
	public static String applyOffsetTag(String lyrics, int offsetMs) {
		if (lyrics == null) return "";
		String formattedTag = formatOffsetTag(offsetMs);
		Matcher m = OFFSET_TAG_INLINE.matcher(lyrics);
		if (offsetMs == 0) {
			return OFFSET_TAG_LINE.matcher(lyrics).replaceAll("");
		}
		if (m.find()) {
			return m.replaceFirst(Matcher.quoteReplacement(formattedTag));
		}
		return formattedTag + "\n" + lyrics;
	}

	public static String formatOffsetTag(int offsetMs) {
		return String.format(Locale.US, "[offset:%+d]", offsetMs);
	}

	public static String toSynced(String syllableLyrics) {
		if (syllableLyrics == null) return "";
		String out = INLINE_WORD_STAMP.matcher(syllableLyrics).replaceAll("");
		out = SPEAKER_PREFIX.matcher(out).replaceAll("$1");
		out = SPACE_AFTER_LINE_STAMP.matcher(out).replaceAll("$1 ");
		return out.trim();
	}

	public static String toUnsynced(String lyrics, String type) {
		if (lyrics == null) return "";
		String out = LRC_METADATA_LINE.matcher(lyrics).replaceAll("");
		out = INLINE_WORD_STAMP.matcher(out).replaceAll("");
		out = SPEAKER_PREFIX.matcher(out).replaceAll("$1");
		out = LINE_STAMP.matcher(out).replaceAll("");
		StringBuilder cleaned = new StringBuilder();
		String[] lines = out.split("\\r?\\n", -1);
		for (int i = 0; i < lines.length; i++) {
			if (i > 0) cleaned.append('\n');
			cleaned.append(lines[i].trim());
		}
		return cleaned.toString().trim();
	}

	public static String convert(String lyrics, String providerType, String desiredType) {
		if (lyrics == null) return "";
		if (TYPE_UNSYNCED.equals(desiredType)) {
			return toUnsynced(lyrics, providerType);
		}
		if (TYPE_SYNCED.equals(desiredType)) {
			if (TYPE_SYLLABLE.equals(providerType)) {
				return toSynced(lyrics);
			}
			return lyrics.trim();
		}
		return lyrics;
	}
}
