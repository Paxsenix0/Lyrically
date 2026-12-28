package com.paxsenix.lyrically.providers;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shared serializer turning backend word/line JSON arrays into ELRC/LRC + TTML outputs.
 * Uses {@link Locale#US} everywhere so timestamps are never corrupted by non-Latin digit locales.
 */
public final class LyricsSerializer {

	public static final class SerializedLyrics {
		public final String type;
		public final String lrc;
		public final String ttml;

		public SerializedLyrics(String type, String lrc, String ttml) {
			this.type = type;
			this.lrc = lrc;
			this.ttml = ttml;
		}
	}

	private LyricsSerializer() {
	}

	public static SerializedLyrics serialize(JSONArray parsed) throws Exception {
		if (parsed == null || parsed.length() == 0) {
			return null;
		}

		boolean isWordByWord = false;
		for (int i = 0; i < parsed.length(); i++) {
			JSONObject line = parsed.optJSONObject(i);
			if (line == null) continue;
			JSONArray textArr = line.optJSONArray("text");
			if (textArr != null && textArr.length() > 1) {
				isWordByWord = true;
				break;
			}
		}

		if (isWordByWord) {
			return serializeWordByWord(parsed);
		}
		return serializeLineSynced(parsed);
	}

	private static SerializedLyrics serializeWordByWord(JSONArray parsed) throws Exception {
		StringBuilder lrcBuilder = new StringBuilder();
		long startDuration = -1L;
		long fullDuration = 0L;

		for (int b = 0; b < parsed.length(); b++) {
			JSONObject line = parsed.optJSONObject(b);
			if (line == null) continue;
			JSONArray textArray = line.optJSONArray("text");
			if (textArray == null || textArray.length() == 0) continue;

			long lineStart = line.optLong("timestamp", 0L);
			long lineEnd = line.optLong("endtime", lineStart);
			if (startDuration < 0) startDuration = lineStart;
			if (lineEnd > fullDuration) fullDuration = lineEnd;

			boolean includeSpeakers = com.paxsenix.lyrically.data.prefs.AppPreferences.isIncludeSpeakerLabels(
					com.paxsenix.lyrically.App.getContext());
			lrcBuilder.append('[').append(formatTimestamp(lineStart)).append(']');
			if (includeSpeakers) {
				lrcBuilder.append("v1: ");
			}
			long lastWordEnd = lineEnd;
			for (int i = 0; i < textArray.length(); i++) {
				JSONObject word = textArray.optJSONObject(i);
				if (word == null) continue;
				String text = word.optString("text", "");
				boolean part = word.optBoolean("part", false);
				long wStart = word.optLong("timestamp", lineStart);
				long wEnd = word.optLong("endtime", lineEnd);
				if (wEnd > fullDuration) fullDuration = wEnd;
				lastWordEnd = wEnd;

				lrcBuilder.append('<').append(formatTimestamp(wStart)).append('>')
						.append((part || text.endsWith(" ")) ? text : (text + " "));
			}
			lrcBuilder.append('<').append(formatTimestamp(lastWordEnd)).append(">\n");
		}

		if (lrcBuilder.length() == 0) return null;
		if (startDuration < 0) startDuration = 0L;

		String ttml = buildTtml(parsed, startDuration, fullDuration);
		return new SerializedLyrics("Syllable", lrcBuilder.toString(), ttml);
	}

	private static final Pattern TTML_P_BLOCK = Pattern.compile("<p\\b.*?</p>", Pattern.DOTALL);
	private static final Pattern TTML_AFTER_P_OPEN = Pattern.compile("(<p\\b[^>]*>)\\s*\\r?\\n\\s*");
	private static final Pattern TTML_BEFORE_P_CLOSE = Pattern.compile("\\s*\\r?\\n\\s*(</p>)");
	private static final Pattern TTML_AFTER_XBG_OPEN = Pattern.compile("(<span\\b[^>]*ttm:role=\"x-bg\"[^>]*>)\\s*\\r?\\n\\s*");
	private static final Pattern TTML_BEFORE_XBG_CLOSE = Pattern.compile("(</span>)\\s*\\r?\\n\\s*(</span>)");
	private static final Pattern TTML_TRAILING_SPAN_SPACE_BEFORE_SPAN = Pattern.compile("([^\\s<>])\\s+(</span>)(?=\\s*<span\\b)");
	private static final Pattern TTML_TRAILING_SPAN_SPACE = Pattern.compile("([^\\s<>])\\s+(</span>)");
	private static final Pattern TTML_BETWEEN_SPANS = Pattern.compile("(</span>)\\s+(<span\\b)");
	private static final Pattern TTML_HAS_XML_LANG = Pattern.compile("<tt\\b[^>]*\\bxml:lang=");
	private static final Pattern TTML_OPEN_TAG = Pattern.compile("<tt\\b");

	private static String buildTtml(JSONArray parsed, long startDuration, long fullDuration) {
		return buildTtmlFromJsonArray(parsed, true);
	}

	/**
	 * Builds Apple-spec TTML directly from a backend JSON {@code lyrics} array, preserving exact
	 * per-word and per-line {@code timestamp}/{@code endtime}/{@code duration}, {@code part} splits,
	 * {@code backgroundText} ({@code ttm:role="x-bg"}), {@code agent}/{@code oppositeTurn},
	 * {@code key}, and {@code structure} ({@code itunes:songPart}) sections.
	 */
	public static String buildTtmlFromJsonArray(JSONArray parsed, boolean wordByWord) {
		if (parsed == null || parsed.length() == 0) return "";

		List<JSONObject> validLines = new ArrayList<>();
		LinkedHashSet<String> agents = new LinkedHashSet<>();
		StringBuilder allTextSample = new StringBuilder();
		long minBegin = -1L;
		long maxEnd = 0L;
		boolean hasAnyTimed = false;

		for (int i = 0; i < parsed.length(); i++) {
			JSONObject line = parsed.optJSONObject(i);
			if (line == null) continue;
			String plain = extractJsonLinePlainText(line);
			if (plain.isEmpty()) continue;
			validLines.add(line);
			allTextSample.append(plain);

			long ts = optLong(line, -1L, "timestamp", "begin");
			long end = resolveLineEndMs(line, parsed, i, ts);
			if (ts >= 0) {
				hasAnyTimed = true;
				if (minBegin < 0 || ts < minBegin) minBegin = ts;
				if (end > maxEnd) maxEnd = end;
			}
			JSONArray bgArr = line.optJSONArray("backgroundText");
			if (bgArr != null) {
				for (int k = 0; k < bgArr.length(); k++) {
					JSONObject bw = bgArr.optJSONObject(k);
					if (bw == null) continue;
					long bEnd = resolveWordEndMs(bw, bgArr, k, end);
					if (bEnd > maxEnd) maxEnd = bEnd;
				}
			}
			agents.add(resolveLineAgent(line));
		}

		if (validLines.isEmpty()) return "";
		if (agents.isEmpty()) agents.add("v1");
		if (minBegin < 0) minBegin = 0L;

		String timingMode = !hasAnyTimed ? "None" : (wordByWord ? "Word" : "Line");
		String lang = detectXmlLang(allTextSample.toString());

		StringBuilder sb = new StringBuilder();
		sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
		sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\"")
				.append(" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"");
		if (hasAnyTimed) {
			sb.append(" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"");
		}
		sb.append(" itunes:timing=\"").append(timingMode).append('"')
				.append(" xml:lang=\"").append(escapeXmlAttr(lang)).append("\">\n");
		sb.append("  <head>\n");
		sb.append("    <metadata>\n");
		if (hasAnyTimed) {
			for (String agentId : agents) {
				String agentType = isGroupAgent(agentId) ? "group" : "person";
				sb.append("      <ttm:agent type=\"").append(agentType)
						.append("\" xml:id=\"").append(escapeXmlAttr(agentId)).append("\"/>\n");
			}
		}
		sb.append("      <iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">\n");
		sb.append("        <translations/>\n");
		sb.append("      </iTunesMetadata>\n");
		sb.append("    </metadata>\n");
		sb.append("  </head>\n");

		sb.append("  <body");
		if (hasAnyTimed) {
			sb.append(" dur=\"").append(formatDuration(maxEnd)).append('"');
		}
		sb.append(">\n");

		// Group consecutive lines by structure / sectionBegin into <div> blocks
		List<List<JSONObject>> sections = new ArrayList<>();
		String prevSectionKey = null;
		for (JSONObject line : validLines) {
			String structure = line.optString("structure", "").trim();
			long secBegin = line.optLong("sectionBegin", -1L);
			String secKey = structure + "#" + secBegin;
			if (sections.isEmpty() || !secKey.equals(prevSectionKey)) {
				sections.add(new ArrayList<>());
				prevSectionKey = secKey;
			}
			sections.get(sections.size() - 1).add(line);
		}

		int keyIndex = 1;
		for (List<JSONObject> section : sections) {
			if (section.isEmpty()) continue;
			JSONObject first = section.get(0);
			String songPart = first.optString("structure", "").trim();
			long divBegin = first.optLong("sectionBegin", -1L);
			long divEnd = first.optLong("sectionEnd", -1L);
			if (hasAnyTimed) {
				if (divBegin < 0) {
					divBegin = Math.max(0L, optLong(first, minBegin, "timestamp", "begin"));
				}
				if (divEnd < divBegin) {
					for (JSONObject l : section) {
						long le = resolveLineEndMs(l, parsed, -1, optLong(l, divBegin, "timestamp", "begin"));
						if (le > divEnd) divEnd = le;
					}
					if (divEnd < divBegin) divEnd = divBegin;
				}
			}

			sb.append("    <div");
			if (hasAnyTimed) {
				sb.append(" begin=\"").append(formatDuration(divBegin))
						.append("\" end=\"").append(formatDuration(divEnd)).append('"');
			}
			if (!songPart.isEmpty()) {
				sb.append(" itunes:songPart=\"").append(escapeXmlAttr(songPart)).append('"');
			}
			sb.append(">\n");

			for (int si = 0; si < section.size(); si++) {
				JSONObject line = section.get(si);
				long lineStart = optLong(line, -1L, "timestamp", "begin");
				long nextStart = (si + 1 < section.size()) ? optLong(section.get(si + 1), -1L, "timestamp", "begin") : -1L;
				long lineEnd = resolveLineEndMsWithFallback(line, lineStart, nextStart);
				String key = line.optString("key", "").trim();
				if (key.isEmpty()) key = "L" + keyIndex;
				keyIndex++;
				String agent = resolveLineAgent(line);

				sb.append("      <p");
				if (hasAnyTimed && lineStart >= 0) {
					sb.append(" begin=\"").append(formatDuration(lineStart))
							.append("\" end=\"").append(formatDuration(Math.max(lineStart, lineEnd))).append('"')
							.append(" itunes:key=\"").append(escapeXmlAttr(key)).append('"')
							.append(" ttm:agent=\"").append(escapeXmlAttr(agent)).append('"');
				}
				sb.append('>');

				JSONArray textArray = line.optJSONArray("text");
				if (wordByWord && textArray != null && textArray.length() > 0) {
					appendJsonWordSpans(sb, textArray, Math.max(0L, lineStart), Math.max(0L, lineEnd), false);
				} else {
					sb.append(escapeXmlText(extractJsonLinePlainText(line)));
				}

				JSONArray bgArray = line.optJSONArray("backgroundText");
				if (hasAnyTimed && bgArray != null && bgArray.length() > 0) {
					sb.append(" <span ttm:role=\"x-bg\">");
					appendJsonWordSpans(sb, bgArray, Math.max(0L, lineStart), Math.max(0L, lineEnd), true);
					sb.append("</span>");
				}
				sb.append("</p>\n");
			}
			sb.append("    </div>\n");
		}

		sb.append("  </body>\n");
		sb.append("</tt>\n");
		return sb.toString();
	}

	private static void appendJsonWordSpans(StringBuilder sb, JSONArray textArray,
											long lineStart, long lineEnd, boolean wrapParentheses) {
		List<JSONObject> words = new ArrayList<>();
		for (int i = 0; i < textArray.length(); i++) {
			JSONObject word = textArray.optJSONObject(i);
			if (word != null && !word.optString("text", "").trim().isEmpty()) {
				words.add(word);
			}
		}
		if (words.isEmpty()) return;
		boolean alreadyParen = words.get(0).optString("text", "").trim().startsWith("(")
				&& words.get(words.size() - 1).optString("text", "").trim().endsWith(")");

		for (int i = 0; i < words.size(); i++) {
			JSONObject word = words.get(i);
			String rawText = word.optString("text", "");
			String cleanText = rawText.trim();
			if (wrapParentheses && !alreadyParen) {
				if (i == 0) cleanText = "(" + cleanText;
				if (i == words.size() - 1) cleanText = cleanText + ")";
			}
			boolean part = word.optBoolean("part", false);
			long wStart = optLong(word, lineStart, "timestamp", "begin");
			long wEnd = resolveWordEndFromList(word, words, i, wStart, lineEnd);

			sb.append("<span begin=\"").append(formatDuration(wStart))
					.append("\" end=\"").append(formatDuration(wEnd)).append("\">")
					.append(escapeXmlText(cleanText))
					.append("</span>");

			if (i < words.size() - 1) {
				boolean nextStartsWithSpace = words.get(i + 1).optString("text", "").startsWith(" ");
				boolean needSpace = !part || rawText.endsWith(" ") || nextStartsWithSpace;
				if (needSpace) sb.append(' ');
			}
		}
	}

	private static long resolveWordEndFromList(JSONObject word, List<JSONObject> words, int idx,
											   long wStart, long lineEnd) {
		long explicit = optLong(word, -1L, "endtime", "end");
		if (explicit >= wStart && explicit >= 0) return explicit;
		long dur = optLong(word, -1L, "duration");
		if (dur > 0) return wStart + dur;
		if (idx + 1 < words.size()) {
			long nextStart = optLong(words.get(idx + 1), -1L, "timestamp", "begin");
			if (nextStart >= wStart) return nextStart;
		}
		return Math.max(wStart, lineEnd);
	}

	private static long resolveWordEndMs(JSONObject word, JSONArray arr, int idx, long fallbackEnd) {
		long wStart = optLong(word, 0L, "timestamp", "begin");
		long explicit = optLong(word, -1L, "endtime", "end");
		if (explicit >= wStart && explicit >= 0) return explicit;
		long dur = optLong(word, -1L, "duration");
		if (dur > 0) return wStart + dur;
		if (arr != null && idx + 1 < arr.length() && arr.optJSONObject(idx + 1) != null) {
			long nextStart = optLong(arr.optJSONObject(idx + 1), -1L, "timestamp", "begin");
			if (nextStart >= wStart) return nextStart;
		}
		return Math.max(wStart, fallbackEnd);
	}

	private static long resolveLineEndMs(JSONObject line, JSONArray parsed, int idx, long lineStart) {
		long nextStart = -1L;
		if (parsed != null && idx >= 0) {
			for (int j = idx + 1; j < parsed.length(); j++) {
				JSONObject next = parsed.optJSONObject(j);
				if (next != null) {
					long ns = optLong(next, -1L, "timestamp", "begin");
					if (ns > lineStart) {
						nextStart = ns;
						break;
					}
				}
			}
		}
		return resolveLineEndMsWithFallback(line, lineStart, nextStart);
	}

	private static long resolveLineEndMsWithFallback(JSONObject line, long lineStart, long nextLineStart) {
		long explicit = optLong(line, -1L, "endtime", "end");
		if (explicit > lineStart && explicit >= 0) return explicit;
		long dur = optLong(line, -1L, "duration");
		if (lineStart >= 0 && dur > 0) return lineStart + dur;
		JSONArray textArr = line.optJSONArray("text");
		if (textArr != null && textArr.length() > 0) {
			long lastWordEnd = -1L;
			for (int i = 0; i < textArr.length(); i++) {
				JSONObject w = textArr.optJSONObject(i);
				if (w == null) continue;
				long we = optLong(w, -1L, "endtime", "end");
				if (we < 0) {
					long ws = optLong(w, -1L, "timestamp", "begin");
					long wd = optLong(w, -1L, "duration");
					if (ws >= 0 && wd > 0) we = ws + wd;
				}
				if (we > lastWordEnd) lastWordEnd = we;
			}
			if (lastWordEnd > lineStart) return lastWordEnd;
		}
		if (nextLineStart > lineStart) return nextLineStart;
		return lineStart >= 0 ? (lineStart + 4000L) : 0L;
	}

	private static String resolveLineAgent(JSONObject line) {
		String agent = line.optString("agent", "").trim();
		if (!agent.isEmpty()) return agent;
		return line.optBoolean("oppositeTurn", false) ? "v2" : "v1";
	}

	private static String extractJsonLinePlainText(JSONObject line) {
		Object textObj = line.opt("text");
		if (textObj instanceof JSONArray) {
			JSONArray arr = (JSONArray) textObj;
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < arr.length(); i++) {
				JSONObject w = arr.optJSONObject(i);
				if (w != null) {
					String t = w.optString("text", "");
					boolean part = w.optBoolean("part", false);
					sb.append((part || t.endsWith(" ")) ? t : (t + " "));
				}
			}
			return sb.toString().trim();
		} else if (textObj instanceof String) {
			return ((String) textObj).trim();
		}
		return "";
	}

	private static long optLong(JSONObject obj, long fallback, String... keys) {
		if (obj == null) return fallback;
		for (String k : keys) {
			if (obj.has(k) && !obj.isNull(k)) {
				long v = obj.optLong(k, Long.MIN_VALUE);
				if (v != Long.MIN_VALUE) return v;
			}
		}
		return fallback;
	}

	private static SerializedLyrics serializeLineSynced(JSONArray parsed) {
		StringBuilder lrcBuilder = new StringBuilder();
		for (int b = 0; b < parsed.length(); b++) {
			JSONObject line = parsed.optJSONObject(b);
			if (line == null) continue;
			long ts = optLong(line, -1L, "timestamp", "begin");
			String lineText = extractJsonLinePlainText(line);
			if (lineText.isEmpty()) continue;
			if (ts >= 0) {
				lrcBuilder.append('[').append(formatTimestamp(ts)).append(']').append(lineText).append('\n');
			} else {
				lrcBuilder.append(lineText).append('\n');
			}
		}
		if (lrcBuilder.length() == 0) return null;
		String ttml = buildTtmlFromJsonArray(parsed, false);
		return new SerializedLyrics("Synced", lrcBuilder.toString(), ttml);
	}

	/**
	 * Converts any LRC / ELRC / plain lyrics string into Apple-style W3C TTML XML
	 * (matching the layout Apple ships: no line breaks inside {@code <p>},
	 * clean word spans separated by single spaces, and {@code xml:lang} on {@code <tt>}).
	 */
	public static String buildTtmlFromLrc(String lrc, String fallbackType) {
		if (lrc == null || lrc.trim().isEmpty()) return "";
		try {
			List<com.paxsenix.lyrically.lyrics.model.SyncedLyricLine> lines =
					com.paxsenix.lyrically.lyrics.parser.SyncedLyricsParser.parse(lrc);
			if (lines == null || lines.isEmpty()) return "";

			boolean hasWord = false;
			boolean hasTimed = false;
			long startDuration = -1L;
			long fullDuration = 0L;
			LinkedHashSet<String> agents = new LinkedHashSet<>();
			StringBuilder langSample = new StringBuilder();

			for (com.paxsenix.lyrically.lyrics.model.SyncedLyricLine line : lines) {
				if (line == null || line.isDots || line.isCredits) continue;
				if (line.text != null) langSample.append(line.text);
				if (line.isTimed()) {
					hasTimed = true;
					if (startDuration < 0 || line.startMs < startDuration) startDuration = line.startMs;
					long end = Math.max(line.endMs, line.effectiveEndMs());
					if (end > fullDuration) fullDuration = end;
				}
				if (line.hasWordTiming() && line.words != null && line.words.size() > 1) {
					hasWord = true;
				}
				String agent = (line.agent != null && !line.agent.trim().isEmpty()) ? line.agent.trim() : "v1";
				agents.add(agent);
			}
			if (agents.isEmpty()) agents.add("v1");
			if (startDuration < 0) startDuration = 0L;

			String timingMode = hasWord ? "Word" : (hasTimed ? "Line" : "None");
			String lang = detectXmlLang(langSample.toString());

			StringBuilder sb = new StringBuilder();
			sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
			sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\"")
					.append(" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"");
			if (hasTimed) {
				sb.append(" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"");
			}
			sb.append(" itunes:timing=\"").append(timingMode).append('"')
					.append(" xml:lang=\"").append(escapeXmlAttr(lang)).append("\">\n");
			sb.append("  <head>\n");
			sb.append("    <metadata>\n");
			if (hasTimed) {
				for (String agentId : agents) {
					String agentType = isGroupAgent(agentId) ? "group" : "person";
					sb.append("      <ttm:agent type=\"").append(agentType)
							.append("\" xml:id=\"").append(escapeXmlAttr(agentId)).append("\"/>\n");
				}
			}
			sb.append("      <iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">\n");
			sb.append("        <translations/>\n");
			sb.append("      </iTunesMetadata>\n");
			sb.append("    </metadata>\n");
			sb.append("  </head>\n");
			sb.append("  <body");
			if (hasTimed) {
				sb.append(" dur=\"").append(formatDuration(fullDuration)).append('"');
			}
			sb.append(">\n");
			sb.append("    <div");
			if (hasTimed) {
				sb.append(" begin=\"").append(formatDuration(startDuration))
						.append("\" end=\"").append(formatDuration(fullDuration)).append('"');
			}
			sb.append(">\n");

			int keyIndex = 1;
			for (com.paxsenix.lyrically.lyrics.model.SyncedLyricLine line : lines) {
				if (line == null || line.isDots || line.isCredits) continue;
				if (line.text == null || line.text.trim().isEmpty()) continue;

				String agent = (line.agent != null && !line.agent.trim().isEmpty()) ? line.agent.trim() : "v1";
				sb.append("      <p");
				if (hasTimed && line.isTimed()) {
					long lineEnd = Math.max(line.endMs, line.effectiveEndMs());
					if (lineEnd <= line.startMs) lineEnd = line.startMs + 4000L;
					sb.append(" begin=\"").append(formatDuration(line.startMs))
							.append("\" end=\"").append(formatDuration(lineEnd)).append('"')
							.append(" itunes:key=\"L").append(keyIndex++).append('"')
							.append(" ttm:agent=\"").append(escapeXmlAttr(agent)).append('"');
				}
				sb.append('>');

				if (hasWord && line.hasWordTiming() && line.words != null && !line.words.isEmpty()) {
					appendWordSpans(sb, line.words, false);
				} else {
					sb.append(escapeXmlText(line.text.trim()));
				}
				if (hasTimed && line.backgroundWords != null && !line.backgroundWords.isEmpty()) {
					sb.append(" <span ttm:role=\"x-bg\">");
					appendWordSpans(sb, line.backgroundWords, true);
					sb.append("</span>");
				}
				sb.append("</p>\n");
			}

			sb.append("    </div>\n");
			sb.append("  </body>\n");
			sb.append("</tt>\n");
			return sb.toString();
		} catch (Exception e) {
			return "";
		}
	}

	private static boolean isGroupAgent(String agentId) {
		if (agentId == null) return false;
		String lower = agentId.trim().toLowerCase(Locale.US);
		return "v1000".equals(lower) || "group".equals(lower);
	}

	private static void appendWordSpans(StringBuilder sb,
										List<com.paxsenix.lyrically.lyrics.model.SyncedLyricLine.Word> rawWords,
										boolean wrapParentheses) {
		List<com.paxsenix.lyrically.lyrics.model.SyncedLyricLine.Word> words = new ArrayList<>();
		for (com.paxsenix.lyrically.lyrics.model.SyncedLyricLine.Word w : rawWords) {
			if (w != null && w.text != null && !w.text.trim().isEmpty()) {
				words.add(w);
			}
		}
		if (words.isEmpty()) return;
		boolean alreadyParen = words.get(0).text.trim().startsWith("(")
				&& words.get(words.size() - 1).text.trim().endsWith(")");
		for (int i = 0; i < words.size(); i++) {
			com.paxsenix.lyrically.lyrics.model.SyncedLyricLine.Word w = words.get(i);
			long ws = Math.max(0L, w.startMs);
			long we = w.endMs > ws ? w.endMs : ws;
			String piece = w.text.trim();
			if (wrapParentheses && !alreadyParen) {
				if (i == 0) piece = "(" + piece;
				if (i == words.size() - 1) piece = piece + ")";
			}
			sb.append("<span begin=\"").append(formatDuration(ws))
					.append("\" end=\"").append(formatDuration(we)).append("\">")
					.append(escapeXmlText(piece))
					.append("</span>");
			if (i < words.size() - 1) {
				boolean nextStartsWithSpace = words.get(i + 1).text.startsWith(" ");
				boolean needSpace = !w.part || w.text.endsWith(" ") || nextStartsWithSpace;
				if (needSpace) {
					sb.append(' ');
				}
			}
		}
	}

	/**
	 * Normalizes a pretty-printed Apple-style TTML into the compact inline {@code <p>} layout
	 * Apple ships: no line breaks after {@code <p>} / {@code x-bg} or
	 * before {@code </p>} / closing {@code </span>}, no trailing space inside word spans,
	 * exactly one space between separated word spans, and {@code xml:lang} on {@code <tt>}.
	 */
	public static String normalizeAppleTtml(String ttml) {
		if (ttml == null || ttml.trim().isEmpty()) return ttml != null ? ttml : "";
		Matcher matcher = TTML_P_BLOCK.matcher(ttml);
		StringBuffer out = new StringBuffer(ttml.length());
		while (matcher.find()) {
			String p = matcher.group(0);
			p = TTML_AFTER_P_OPEN.matcher(p).replaceAll("$1");
			p = TTML_BEFORE_P_CLOSE.matcher(p).replaceAll("$1");
			p = TTML_AFTER_XBG_OPEN.matcher(p).replaceAll("$1");
			p = TTML_BEFORE_XBG_CLOSE.matcher(p).replaceAll("$1$2");
			p = TTML_TRAILING_SPAN_SPACE_BEFORE_SPAN.matcher(p).replaceAll("$1$2 ");
			p = TTML_TRAILING_SPAN_SPACE.matcher(p).replaceAll("$1$2");
			p = TTML_BETWEEN_SPANS.matcher(p).replaceAll("$1 $2");
			matcher.appendReplacement(out, Matcher.quoteReplacement(p));
		}
		matcher.appendTail(out);
		String result = out.toString();

		if (!TTML_HAS_XML_LANG.matcher(result).find()) {
			String lang = detectXmlLang(result.replaceAll("<[^>]+>", " "));
			result = TTML_OPEN_TAG.matcher(result).replaceFirst("<tt xml:lang=\"" + escapeXmlAttr(lang) + "\"");
		}
		return result;
	}

	private static String detectXmlLang(String sample) {
		if (sample == null || sample.isEmpty()) return "en";
		int ja = 0, ko = 0, cjk = 0, cyr = 0, ar = 0, he = 0, th = 0, hi = 0;
		for (int i = 0; i < sample.length(); i++) {
			char c = sample.charAt(i);
			if ((c >= 0x3040 && c <= 0x30FF)) ja++;
			else if ((c >= 0xAC00 && c <= 0xD7AF) || (c >= 0x1100 && c <= 0x11FF)) ko++;
			else if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
			else if (c >= 0x0400 && c <= 0x04FF) cyr++;
			else if (c >= 0x0600 && c <= 0x06FF) ar++;
			else if (c >= 0x0590 && c <= 0x05FF) he++;
			else if (c >= 0x0E00 && c <= 0x0E7F) th++;
			else if (c >= 0x0900 && c <= 0x097F) hi++;
		}
		if (ja >= 2) return "ja";
		if (ko >= 2) return "ko";
		if (cjk >= 4) return "zh";
		if (cyr >= 4) return "ru";
		if (ar >= 4) return "ar";
		if (he >= 4) return "he";
		if (th >= 4) return "th";
		if (hi >= 4) return "hi";
		return "en";
	}

	private static String escapeXmlText(String text) {
		if (text == null || text.isEmpty()) return "";
		StringBuilder sb = new StringBuilder(text.length());
		for (int i = 0; i < text.length(); i++) {
			char c = text.charAt(i);
			if (c == '&') sb.append("&amp;");
			else if (c == '<') sb.append("&lt;");
			else if (c == '>') sb.append("&gt;");
			else if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') sb.append(c);
		}
		return sb.toString();
	}

	private static String escapeXmlAttr(String attr) {
		if (attr == null || attr.isEmpty()) return "";
		StringBuilder sb = new StringBuilder(attr.length());
		for (int i = 0; i < attr.length(); i++) {
			char c = attr.charAt(i);
			if (c == '&') sb.append("&amp;");
			else if (c == '<') sb.append("&lt;");
			else if (c == '>') sb.append("&gt;");
			else if (c == '"') sb.append("&quot;");
			else if (c >= 0x20 || c == '\t') sb.append(c);
		}
		return sb.toString();
	}

	public static String formatTimestamp(long timestampMs) {
		long safe = Math.max(0L, timestampMs);
		long minutes = (safe / 1000L) / 60L;
		long seconds = (safe / 1000L) % 60L;
		long milliseconds = safe % 1000L;
		return String.format(Locale.US, "%02d:%02d.%03d", minutes, seconds, milliseconds);
	}

	public static String formatDuration(long millis) {
		long safe = Math.max(0L, millis);
		if (safe < 60_000L) {
			long seconds = safe / 1000L;
			long ms = safe % 1000L;
			return String.format(Locale.US, "%d.%03d", seconds, ms);
		} else {
			long minutes = (safe / 1000L) / 60L;
			long seconds = (safe / 1000L) % 60L;
			long ms = safe % 1000L;
			return String.format(Locale.US, "%d:%02d.%03d", minutes, seconds, ms);
		}
	}
}
