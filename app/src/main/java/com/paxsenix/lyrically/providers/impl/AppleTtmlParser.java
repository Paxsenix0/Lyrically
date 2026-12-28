package com.paxsenix.lyrically.providers.impl;

import android.util.Xml;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * Apple Music TTML parser.
 *
 * <p>Parses Apple Music {@code ttmlLocalizations} / {@code ttml} payloads fetched directly
 * from {@code amp-api.music.apple.com} into LRC, ELRC, multi-person ELRC (v1/v2 + [bg: ...]),
 * plain text, structured JSON lines, and raw TTML content.
 */
public final class AppleTtmlParser {

	public static final class WordSegment {
		@NonNull public final String text;
		public final long timestamp;
		public final long endtime;
		public final long duration;
		public final boolean part;

		public WordSegment(@NonNull String text, long timestamp, long endtime, long duration, boolean part) {
			this.text = text;
			this.timestamp = timestamp;
			this.endtime = endtime;
			this.duration = duration;
			this.part = part;
		}

		@NonNull
		public JSONObject toJson() {
			JSONObject obj = new JSONObject();
			try {
				obj.put("text", text);
				obj.put("timestamp", timestamp);
				obj.put("endtime", endtime);
				obj.put("duration", duration);
				obj.put("part", part);
			} catch (Exception ignored) {
			}
			return obj;
		}
	}

	public static final class LyricLine {
		public final long timestamp;
		public final long endtime;
		public final long duration;
		@NonNull public final String structure;
		@NonNull public final List<WordSegment> text;
		public final boolean background;
		@NonNull public final List<WordSegment> backgroundText;
		public final boolean oppositeTurn;
		@Nullable public final String agent;
		@Nullable public final String key;
		@Nullable public final Long sectionBegin;
		@Nullable public final Long sectionEnd;

		public LyricLine(long timestamp, long endtime, long duration, @NonNull String structure,
						 @NonNull List<WordSegment> text, boolean background,
						 @NonNull List<WordSegment> backgroundText, boolean oppositeTurn,
						 @Nullable String agent, @Nullable String key,
						 @Nullable Long sectionBegin, @Nullable Long sectionEnd) {
			this.timestamp = timestamp;
			this.endtime = endtime;
			this.duration = duration;
			this.structure = structure;
			this.text = text;
			this.background = background;
			this.backgroundText = backgroundText;
			this.oppositeTurn = oppositeTurn;
			this.agent = agent;
			this.key = key;
			this.sectionBegin = sectionBegin;
			this.sectionEnd = sectionEnd;
		}

		@NonNull
		public JSONObject toJson() {
			JSONObject obj = new JSONObject();
			try {
				obj.put("timestamp", timestamp);
				obj.put("endtime", endtime);
				obj.put("duration", duration);
				obj.put("structure", structure);
				JSONArray textArr = new JSONArray();
				for (WordSegment w : text) textArr.put(w.toJson());
				obj.put("text", textArr);
				obj.put("background", background);
				JSONArray bgArr = new JSONArray();
				for (WordSegment w : backgroundText) bgArr.put(w.toJson());
				obj.put("backgroundText", bgArr);
				obj.put("oppositeTurn", oppositeTurn);
				if (agent != null) obj.put("agent", agent);
				if (key != null) obj.put("key", key);
				if (sectionBegin != null) obj.put("sectionBegin", sectionBegin);
				if (sectionEnd != null) obj.put("sectionEnd", sectionEnd);
			} catch (Exception ignored) {
			}
			return obj;
		}
	}

	public static final class ParsedTtml {
		@NonNull public final String timingMode;
		@NonNull public final String syncType;
		@NonNull public final String lyricallyType;
		@NonNull public final List<LyricLine> lines;
		@Nullable public final String lrc;
		@Nullable public final String elrc;
		@Nullable public final String elrcMultiPerson;
		@NonNull public final String plain;
		@NonNull public final String ttmlContent;

		public ParsedTtml(@NonNull String timingMode,
						  @NonNull String syncType,
						  @NonNull String lyricallyType,
						  @NonNull List<LyricLine> lines,
						  @Nullable String lrc,
						  @Nullable String elrc,
						  @Nullable String elrcMultiPerson,
						  @NonNull String plain,
						  @NonNull String ttmlContent) {
			this.timingMode = timingMode;
			this.syncType = syncType;
			this.lyricallyType = lyricallyType;
			this.lines = lines;
			this.lrc = lrc;
			this.elrc = elrc;
			this.elrcMultiPerson = elrcMultiPerson;
			this.plain = plain;
			this.ttmlContent = ttmlContent;
		}

		@NonNull
		public String toJsonEnvelope() {
			JSONObject obj = new JSONObject();
			try {
				obj.put("provider", "apple_music");
				obj.put("source", "direct_cookie");
				obj.put("syncType", syncType);
				if (lrc != null) obj.put("lrc", lrc);
				if (elrc != null) obj.put("elrc", elrc);
				if (elrcMultiPerson != null) obj.put("elrcMultiPerson", elrcMultiPerson);
				obj.put("plain", plain);
				obj.put("ttmlContent", ttmlContent);
				JSONArray arr = new JSONArray();
				for (LyricLine line : lines) {
					arr.put(line.toJson());
				}
				obj.put("lyrics", arr);
			} catch (Exception ignored) {
			}
			return obj.toString();
		}
	}

	private interface XmlNode {
	}

	private static final class XmlText implements XmlNode {
		final String value;

		XmlText(String value) {
			this.value = value;
		}
	}

	private static final class XmlAttr {
		final String key;
		final String value;

		XmlAttr(String key, String value) {
			this.key = key;
			this.value = value;
		}
	}

	private static final class XmlElem implements XmlNode {
		final String localName;
		final List<XmlAttr> attrs = new ArrayList<>();
		final List<XmlNode> children = new ArrayList<>();

		XmlElem(String localName) {
			this.localName = localName;
		}

		@Nullable
		String attr(String key) {
			for (XmlAttr a : attrs) {
				if (a.key.equals(key)) return a.value;
			}
			for (XmlAttr a : attrs) {
				int colon = a.key.lastIndexOf(':');
				if (colon >= 0 && a.key.substring(colon + 1).equals(key)) {
					return a.value;
				}
			}
			return null;
		}

		@NonNull
		String directText() {
			StringBuilder sb = new StringBuilder();
			for (XmlNode c : children) {
				if (c instanceof XmlText) {
					sb.append(((XmlText) c).value);
				}
			}
			return sb.toString();
		}

		void iterText(StringBuilder out) {
			for (XmlNode c : children) {
				if (c instanceof XmlText) {
					out.append(((XmlText) c).value);
				} else if (c instanceof XmlElem) {
					((XmlElem) c).iterText(out);
				}
			}
		}

		@NonNull
		String allText() {
			StringBuilder sb = new StringBuilder();
			iterText(sb);
			return sb.toString();
		}

		@NonNull
		List<XmlElem> childElements() {
			List<XmlElem> out = new ArrayList<>();
			for (XmlNode c : children) {
				if (c instanceof XmlElem) {
					out.add((XmlElem) c);
				}
			}
			return out;
		}

		void findDescendants(String local, List<XmlElem> out) {
			for (XmlNode c : children) {
				if (c instanceof XmlElem) {
					XmlElem e = (XmlElem) c;
					if (e.localName.equals(local)) {
						out.add(e);
					}
					e.findDescendants(local, out);
				}
			}
		}

		@Nullable
		XmlElem findFirstDescendant(String local) {
			for (XmlNode c : children) {
				if (c instanceof XmlElem) {
					XmlElem e = (XmlElem) c;
					if (e.localName.equals(local)) {
						return e;
					}
					XmlElem found = e.findFirstDescendant(local);
					if (found != null) return found;
				}
			}
			return null;
		}
	}

	private AppleTtmlParser() {
	}

	@Nullable
	public static ParsedTtml parse(@Nullable String ttmlText) {
		if (ttmlText == null || ttmlText.trim().isEmpty()) return null;
		try {
			XmlElem root = parseXmlTree(ttmlText);
			if (root == null) return null;

			String rawTiming = root.attr("timing");
			String timingMode = capitalize(rawTiming != null && !rawTiming.isEmpty() ? rawTiming : "Line");

			List<LyricLine> lines = parseBody(root, timingMode);
			if (lines.isEmpty()) return null;

			String plain = turnToPlain(lines, timingMode);
			String lrc = turnToLrc(lines, timingMode);
			String elrc = turnToElrc(lines, timingMode);
			String elrcMultiPerson = turnToElrcMultiPerson(lines, timingMode);

			String syncType;
			String lyricallyType;
			if ("Word".equals(timingMode)) {
				syncType = "Syllable";
				lyricallyType = "Syllable";
			} else if ("None".equals(timingMode)) {
				syncType = "None";
				lyricallyType = "Unsynced";
			} else {
				syncType = "Line";
				lyricallyType = "Synced";
			}

			return new ParsedTtml(
					timingMode,
					syncType,
					lyricallyType,
					lines,
					lrc,
					elrc,
					elrcMultiPerson,
					plain,
					ttmlText);
		} catch (Throwable ignored) {
			return null;
		}
	}

	@Nullable
	private static XmlElem parseXmlTree(@NonNull String xml) throws Exception {
		XmlPullParser parser = Xml.newPullParser();
		parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
		parser.setInput(new StringReader(xml));

		Deque<XmlElem> stack = new ArrayDeque<>();
		XmlElem root = null;

		int event = parser.getEventType();
		while (event != XmlPullParser.END_DOCUMENT) {
			if (event == XmlPullParser.START_TAG) {
				String local = localNameOf(parser.getName());
				XmlElem elem = new XmlElem(local);
				int attrCount = parser.getAttributeCount();
				for (int i = 0; i < attrCount; i++) {
					String k = parser.getAttributeName(i);
					String v = parser.getAttributeValue(i);
					if (k != null && v != null) {
						elem.attrs.add(new XmlAttr(k, v));
					}
				}
				stack.push(elem);
			} else if (event == XmlPullParser.TEXT || event == XmlPullParser.CDSECT) {
				String text = parser.getText();
				if (text != null && !text.isEmpty() && !stack.isEmpty()) {
					stack.peek().children.add(new XmlText(text));
				}
			} else if (event == XmlPullParser.END_TAG) {
				if (!stack.isEmpty()) {
					XmlElem elem = stack.pop();
					if (!stack.isEmpty()) {
						stack.peek().children.add(elem);
					} else {
						root = elem;
					}
				}
			}
			event = parser.next();
		}
		return root;
	}

	private static String localNameOf(@Nullable String raw) {
		if (raw == null) return "";
		int colon = raw.lastIndexOf(':');
		return colon >= 0 ? raw.substring(colon + 1) : raw;
	}

	private static String capitalize(@NonNull String s) {
		if (s.isEmpty()) return "";
		return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1).toLowerCase(Locale.US);
	}

	public static long parseTimestamp(@Nullable String timespan) {
		if (timespan == null) return -1L;
		String ts = timespan.trim();
		if (ts.isEmpty()) return -1L;
		try {
			if (ts.endsWith("ms")) {
				return (long) Double.parseDouble(ts.substring(0, ts.length() - 2));
			} else if (ts.endsWith("h")) {
				return (long) (Double.parseDouble(ts.substring(0, ts.length() - 1)) * 3600.0 * 1000.0);
			} else if (ts.endsWith("m")) {
				return (long) (Double.parseDouble(ts.substring(0, ts.length() - 1)) * 60.0 * 1000.0);
			} else if (ts.endsWith("s")) {
				return (long) (Double.parseDouble(ts.substring(0, ts.length() - 1)) * 1000.0);
			}

			String[] parts = ts.split(":");
			if (parts.length == 1) {
				return Math.round(Double.parseDouble(parts[0]) * 1000.0);
			} else if (parts.length == 2) {
				long m = Long.parseLong(parts[0]);
				double s = Double.parseDouble(parts[1]);
				return Math.round((m * 60.0 + s) * 1000.0);
			} else if (parts.length == 3) {
				long h = Long.parseLong(parts[0]);
				long m = Long.parseLong(parts[1]);
				double s = Double.parseDouble(parts[2]);
				return Math.round((h * 3600.0 + m * 60.0 + s) * 1000.0);
			}
		} catch (NumberFormatException ignored) {
		}
		return -1L;
	}

	private static long parseTimestampOrZero(@Nullable String raw) {
		long v = parseTimestamp(raw);
		return v >= 0L ? v : 0L;
	}

	@Nullable
	private static Long parseTimestampOrNull(@Nullable String raw) {
		long v = parseTimestamp(raw);
		return v >= 0L ? v : null;
	}

	private static List<LyricLine> parseBody(@NonNull XmlElem root, @NonNull String timingMode) {
		List<LyricLine> parsedLines = new ArrayList<>();
		XmlElem body = root.findFirstDescendant("body");
		if (body == null) return parsedLines;

		List<XmlElem> agentElems = new ArrayList<>();
		root.findDescendants("agent", agentElems);
		String mainVocalistId = "v1";
		for (XmlElem a : agentElems) {
			if ("person".equals(a.attr("type"))) {
				String id = a.attr("xml:id");
				if (id == null) id = a.attr("id");
				if (id != null && !id.isEmpty()) {
					mainVocalistId = id;
					break;
				}
			}
		}

		boolean hadDiv = false;
		for (XmlElem child : body.childElements()) {
			if (!"div".equals(child.localName)) continue;
			hadDiv = true;
			String structure = child.attr("songPart");
			if (structure == null || structure.isEmpty()) structure = "Verse";
			Long divBegin = parseTimestampOrNull(child.attr("begin"));
			Long divEnd = parseTimestampOrNull(child.attr("end"));
			String divAgentId = child.attr("agent");

			for (XmlElem p : child.childElements()) {
				if (!"p".equals(p.localName)) continue;
				LyricLine line = parseP(p, timingMode, structure, mainVocalistId, divAgentId, divBegin, divEnd);
				if (line != null) parsedLines.add(line);
			}
		}

		if (!hadDiv) {
			for (XmlElem p : body.childElements()) {
				if (!"p".equals(p.localName)) continue;
				LyricLine line = parseP(p, timingMode, "Verse", mainVocalistId, null, null, null);
				if (line != null) parsedLines.add(line);
			}
		}

		return parsedLines;
	}

	@Nullable
	private static LyricLine parseP(@NonNull XmlElem p,
									@NonNull String timingMode,
									@NonNull String structure,
									@NonNull String mainVocalistId,
									@Nullable String divAgentId,
									@Nullable Long sectionBegin,
									@Nullable Long sectionEnd) {
		String key = p.attr("key");
		if ("Word".equals(timingMode)) {
			return parsePWordTimed(p, structure, mainVocalistId, divAgentId, key, sectionBegin, sectionEnd);
		} else if ("Line".equals(timingMode)) {
			return parsePLineTimed(p, structure, mainVocalistId, divAgentId, key, sectionBegin, sectionEnd);
		} else if ("None".equals(timingMode)) {
			return parsePUntimed(p, structure, key, sectionBegin, sectionEnd);
		}
		return null;
	}

	@Nullable
	private static LyricLine parsePUntimed(@NonNull XmlElem p,
										   @NonNull String structure,
										   @Nullable String key,
										   @Nullable Long sectionBegin,
										   @Nullable Long sectionEnd) {
		String fullText = p.directText().trim();
		if (fullText.isEmpty()) {
			fullText = p.allText().trim();
		}
		if (fullText.isEmpty()) return null;
		String agent = p.attr("agent");
		List<WordSegment> words = new ArrayList<>(1);
		words.add(new WordSegment(fullText, 0L, 0L, 0L, false));
		return new LyricLine(0L, 0L, 0L, structure, words, false, new ArrayList<>(),
				false, agent, key, sectionBegin, sectionEnd);
	}

	@NonNull
	private static LyricLine parsePLineTimed(@NonNull XmlElem p,
											 @NonNull String structure,
											 @NonNull String mainVocalistId,
											 @Nullable String divAgentId,
											 @Nullable String key,
											 @Nullable Long sectionBegin,
											 @Nullable Long sectionEnd) {
		long start = parseTimestampOrZero(p.attr("begin"));
		long end = resolveEndMs(p, start);
		String lineAgentId = p.attr("agent");
		if (lineAgentId == null) lineAgentId = divAgentId;
		boolean isDuet = lineAgentId != null && !lineAgentId.equals(mainVocalistId);

		String trimmed = p.allText().trim();
		String fullText = trimmed.isEmpty() ? "♪" : trimmed;
		List<WordSegment> words = new ArrayList<>(1);
		words.add(new WordSegment(fullText, start, end, Math.max(0L, end - start), false));
		return new LyricLine(start, end, Math.max(0L, end - start), structure, words, false, new ArrayList<>(),
				isDuet, lineAgentId, key, sectionBegin, sectionEnd);
	}

	private static long resolveEndMs(@NonNull XmlElem elem, long start) {
		Long endAttr = parseTimestamp(elem.attr("end"));
		if (endAttr != null && endAttr >= start) return endAttr;
		Long durAttr = parseTimestamp(elem.attr("dur"));
		if (durAttr != null && durAttr >= 0L) return start + durAttr;
		return start;
	}

	private static void collectWordSpans(@NonNull XmlElem parent,
										 boolean inBg,
										 @NonNull List<WordSegment> mainOut,
										 @NonNull List<WordSegment> bgOut) {
		List<XmlNode> children = parent.children;
		for (int idx = 0; idx < children.size(); idx++) {
			XmlNode node = children.get(idx);
			if (!(node instanceof XmlElem)) continue;
			XmlElem elem = (XmlElem) node;
			boolean isBgHere = inBg || "x-bg".equals(elem.attr("role"));

			if ("span".equals(elem.localName) && elem.attr("begin") != null) {
				String trimmed = elem.directText().trim();
				if (!trimmed.isEmpty()) {
					long start = parseTimestampOrZero(elem.attr("begin"));
					long end = resolveEndMs(elem, start);
					long dur = Math.max(0L, end - start);
					boolean part = (idx + 1 < children.size()) && (children.get(idx + 1) instanceof XmlElem);
					if (isBgHere) {
						String cleaned = trimmed.replace("(", "").replace(")", "");
						if (!cleaned.isEmpty()) {
							bgOut.add(new WordSegment(cleaned, start, end, dur, part));
						}
					} else {
						mainOut.add(new WordSegment(trimmed, start, end, dur, part));
					}
				}
			}

			if (!elem.children.isEmpty()) {
				collectWordSpans(elem, isBgHere, mainOut, bgOut);
			}
		}
	}

	@Nullable
	private static LyricLine parsePWordTimed(@NonNull XmlElem p,
											 @NonNull String structure,
											 @NonNull String mainVocalistId,
											 @Nullable String divAgentId,
											 @Nullable String key,
											 @Nullable Long sectionBegin,
											 @Nullable Long sectionEnd) {
		long pStart = parseTimestampOrZero(p.attr("begin"));
		long pEnd = resolveEndMs(p, pStart);
		String lineAgentId = p.attr("agent");
		if (lineAgentId == null) lineAgentId = divAgentId;
		boolean isDuet = lineAgentId != null && !lineAgentId.equals(mainVocalistId);

		List<WordSegment> mainWords = new ArrayList<>();
		List<WordSegment> bgWords = new ArrayList<>();
		boolean pIsBg = "x-bg".equals(p.attr("role"));
		collectWordSpans(p, pIsBg, mainWords, bgWords);

		if (mainWords.isEmpty() && bgWords.isEmpty()) {
			String fallbackText = p.allText().trim();
			if (fallbackText.isEmpty()) {
				return null;
			}
			mainWords.add(new WordSegment(fallbackText, pStart, pEnd, Math.max(0L, pEnd - pStart), false));
		}

		boolean hasBg = !bgWords.isEmpty();
		return new LyricLine(pStart, pEnd, Math.max(0L, pEnd - pStart), structure, mainWords, hasBg, bgWords,
				isDuet, lineAgentId, key, sectionBegin, sectionEnd);
	}

	@NonNull
	private static String formatTimestamp(long ms) {
		long safe = Math.max(0L, ms);
		long m = safe / 60_000L;
		long s = (safe % 60_000L) / 1000L;
		long rem = safe % 1000L;
		return String.format(Locale.US, "%02d:%02d.%03d", m, s, rem);
	}

	@NonNull
	private static String joinWords(@NonNull List<WordSegment> words) {
		StringBuilder sb = new StringBuilder(words.size() * 6);
		for (WordSegment w : words) {
			sb.append(w.text);
			if (!w.part) {
				sb.append(' ');
			}
		}
		return sb.toString().trim();
	}

	@NonNull
	private static String turnToPlain(@NonNull List<LyricLine> lines, @NonNull String mode) {
		StringBuilder out = new StringBuilder();
		String currentStruct = "";
		for (int i = 0; i < lines.size(); i++) {
			LyricLine line = lines.get(i);
			String text;
			String back = "";
			if ("Word".equals(mode)) {
				text = joinWords(line.text);
				if (!line.backgroundText.isEmpty()) {
					back = " (" + joinWords(line.backgroundText) + ")";
				}
			} else {
				text = line.text.isEmpty() ? "" : line.text.get(0).text;
			}

			if (!currentStruct.equals(line.structure)) {
				currentStruct = line.structure;
				if (!currentStruct.isEmpty()) {
					if (i > 0) out.append('\n');
					if (out.length() > 0) out.append('\n');
					out.append('[').append(currentStruct).append(']');
				}
			}
			if (out.length() > 0) out.append('\n');
			out.append(text).append(back);
		}
		return out.toString();
	}

	@Nullable
	private static String turnToLrc(@NonNull List<LyricLine> lines, @NonNull String mode) {
		if ("None".equals(mode)) return null;
		StringBuilder out = new StringBuilder(lines.size() * 48);
		for (int i = 0; i < lines.size(); i++) {
			LyricLine line = lines.get(i);
			String text;
			String back = "";
			if ("Word".equals(mode)) {
				text = joinWords(line.text);
				if (!line.backgroundText.isEmpty()) {
					back = " (" + joinWords(line.backgroundText) + ")";
				}
			} else {
				text = line.text.isEmpty() ? "" : line.text.get(0).text;
			}
			if (i > 0) out.append('\n');
			out.append('[').append(formatTimestamp(line.timestamp)).append(']').append(text).append(back);
		}
		return out.toString();
	}

	private static void appendElrcWords(@NonNull List<WordSegment> words, @NonNull StringBuilder out) {
		int lastIdx = words.size() - 1;
		for (int i = 0; i < words.size(); i++) {
			WordSegment w = words.get(i);
			boolean isEnd = (i == lastIdx);
			out.append('<').append(formatTimestamp(w.timestamp)).append('>').append(w.text);
			if (!w.part && !isEnd) {
				out.append(' ');
			}
			if (isEnd) {
				out.append('<').append(formatTimestamp(w.endtime)).append('>');
			}
		}
	}

	private static void appendElrcLineBody(@NonNull LyricLine line, @NonNull StringBuilder out) {
		appendElrcWords(line.text, out);
		if (!line.backgroundText.isEmpty()) {
			out.append("\n[bg: ");
			appendElrcWords(line.backgroundText, out);
			out.append(']');
		}
	}

	@Nullable
	private static String turnToElrc(@NonNull List<LyricLine> lines, @NonNull String mode) {
		if ("None".equals(mode) || "Line".equals(mode)) return null;
		StringBuilder out = new StringBuilder(lines.size() * 80);
		for (int i = 0; i < lines.size(); i++) {
			LyricLine line = lines.get(i);
			if (i > 0) out.append('\n');
			out.append('[').append(formatTimestamp(line.timestamp)).append(']');
			appendElrcLineBody(line, out);
		}
		return out.toString();
	}

	@Nullable
	private static String turnToElrcMultiPerson(@NonNull List<LyricLine> lines, @NonNull String mode) {
		if ("None".equals(mode) || "Line".equals(mode)) return null;
		StringBuilder out = new StringBuilder(lines.size() * 84);
		for (int i = 0; i < lines.size(); i++) {
			LyricLine line = lines.get(i);
			if (i > 0) out.append('\n');
			out.append('[').append(formatTimestamp(line.timestamp)).append(']');
			out.append(line.oppositeTurn ? "v2: " : "v1: ");
			appendElrcLineBody(line, out);
		}
		return out.toString();
	}
}
