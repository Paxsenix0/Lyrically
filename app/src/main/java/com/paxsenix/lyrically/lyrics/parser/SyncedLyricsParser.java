package com.paxsenix.lyrically.lyrics.parser;

import android.util.Xml;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.paxsenix.lyrically.lyrics.model.LyricsAgent;
import com.paxsenix.lyrically.lyrics.model.SyncedLyricLine;

/**
 * Parses Apple JSON, TTML XML, Enhanced LRC (Syllable), standard LRC (Synced),
 * and plain text lyrics into {@link SyncedLyricLine}s.
 */
public final class SyncedLyricsParser {

	private static final Pattern LINE_STAMP = Pattern.compile("\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?\\]");
	private static final Pattern WORD_STAMP = Pattern.compile("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?>");
	private static final Pattern LRC_OFFSET_TAG = Pattern.compile("(?i)^\\[offset\\s*:\\s*([+-]?\\d+)\\s*\\]$");
	private static final Pattern LRC_METADATA_TAG = Pattern.compile("(?i)^\\[(?:ti|ar|al|au|lr|length|by|offset|re|tool|ve|#)\\s*:[^\\]]*\\]$");
	private static final Pattern BG_LINE_TAG = Pattern.compile("(?i)^\\[bg\\s*:\\s*(.*)\\]$");
	private static final Pattern SPEAKER_TAG = Pattern.compile("^(v\\d+)\\s*:\\s*");

	private SyncedLyricsParser() {
	}

	/** Auto-detects Apple JSON, TTML XML, or LRC/ELRC/plain text. */
	public static List<SyncedLyricLine> parseAuto(String raw) {
		if (raw == null || raw.trim().isEmpty()) return new ArrayList<>();
		String trimmed = raw.trim();
		if (trimmed.startsWith("{")) {
			List<SyncedLyricLine> fromJson = parseAppleJson(trimmed);
			if (!fromJson.isEmpty()) return fromJson;
		}
		if (trimmed.startsWith("<") && (trimmed.contains("<tt") || trimmed.contains("<p "))) {
			List<SyncedLyricLine> fromTtml = parseTtml(trimmed);
			if (!fromTtml.isEmpty()) return fromTtml;
		}
		return parse(trimmed);
	}

	public static List<SyncedLyricLine> parse(String lyrics) {
		List<SyncedLyricLine> lines = new ArrayList<>();
		if (lyrics == null || lyrics.trim().isEmpty()) return lines;

		long offsetMs = 0L;
		String[] rawLines = lyrics.split("\\r?\\n");

		// First pass: extract [offset:...] metadata tag
		for (String raw : rawLines) {
			if (raw == null) continue;
			String trimmed = raw.trim();
			Matcher om = LRC_OFFSET_TAG.matcher(trimmed);
			if (om.matches()) {
				try {
					offsetMs = Long.parseLong(om.group(1));
				} catch (NumberFormatException ignored) {
				}
			}
		}

		for (String raw : rawLines) {
			if (raw == null) continue;
			String trimmedRaw = raw.trim();
			if (trimmedRaw.isEmpty()) continue;

			// Skip pure LRC metadata lines ([ti:...], [ar:...], [by:...], [offset:...], etc.)
			if (LRC_METADATA_TAG.matcher(trimmedRaw).matches()) {
				continue;
			}

			// Attach [bg: <mm:ss.xxx>word ...] background vocal lines to the preceding lyric line
			Matcher bgm = BG_LINE_TAG.matcher(trimmedRaw);
			if (bgm.matches() && !lines.isEmpty()) {
				String bgBody = bgm.group(1) != null ? bgm.group(1).trim() : "";
				if (!bgBody.isEmpty()) {
					List<long[]> bgStamps = new ArrayList<>();
					Matcher bwm = WORD_STAMP.matcher(bgBody);
					while (bwm.find()) {
						bgStamps.add(new long[]{bwm.start(), bwm.end(), applyOffset(toMs(bwm.group(1), bwm.group(2), bwm.group(3)), offsetMs)});
					}
					List<SyncedLyricLine.Word> bgWords = new ArrayList<>();
					long bgExplicitEnd = -1L;
					if (bgStamps.isEmpty()) {
						SyncedLyricLine prevLine = lines.get(lines.size() - 1);
						bgWords.add(new SyncedLyricLine.Word(prevLine.startMs, bgBody));
					} else {
						for (int i = 0; i < bgStamps.size(); i++) {
							int tStart = (int) bgStamps.get(i)[1];
							int tEnd = (i + 1 < bgStamps.size()) ? (int) bgStamps.get(i + 1)[0] : bgBody.length();
							String wt = bgBody.substring(tStart, tEnd);
							long ws = bgStamps.get(i)[2];
							if (wt.isEmpty()) {
								if (!bgWords.isEmpty()) {
									SyncedLyricLine.Word prev = bgWords.get(bgWords.size() - 1);
									if (ws > prev.startMs) {
										prev.endMs = ws;
										bgExplicitEnd = Math.max(bgExplicitEnd, ws);
									}
								}
							} else {
								SyncedLyricLine.Word w = new SyncedLyricLine.Word(ws, wt);
								w.timed = true;
								w.part = !wt.endsWith(" ");
								bgWords.add(w);
							}
						}
						for (int i = 0; i < bgWords.size(); i++) {
							SyncedLyricLine.Word w = bgWords.get(i);
							if (w.endMs <= w.startMs) {
								long nextStart = (i + 1 < bgWords.size()) ? bgWords.get(i + 1).startMs : bgExplicitEnd;
								w.endMs = nextStart > w.startMs ? nextStart : w.startMs + 400L;
							}
						}
					}
					if (!bgWords.isEmpty()) {
						SyncedLyricLine prevLine = lines.get(lines.size() - 1);
						List<SyncedLyricLine.Word> merged = new ArrayList<>(prevLine.backgroundWords);
						merged.addAll(bgWords);
						prevLine.backgroundWords = merged;
						if (bgExplicitEnd > prevLine.endMs) {
							prevLine.endMs = bgExplicitEnd;
						}
					}
				}
				continue;
			}

			// Collect ALL line timestamps (supports compressed LRC like [00:12.00][01:12.00]Chorus)
			List<Long> lineStarts = new ArrayList<>();
			Matcher lm = LINE_STAMP.matcher(trimmedRaw);
			while (lm.find()) {
				lineStarts.add(applyOffset(toMs(lm.group(1), lm.group(2), lm.group(3)), offsetMs));
			}

			String body = LINE_STAMP.matcher(trimmedRaw).replaceAll("").trim();
			if (body.isEmpty()) continue;

			// Extract leading duet/speaker tag (v1:, v2:, etc.)
			String speakerAgent = "";
			Matcher sm = SPEAKER_TAG.matcher(body);
			if (sm.find()) {
				speakerAgent = sm.group(1).toLowerCase(Locale.US);
				body = body.substring(sm.end());
			}

			List<long[]> stamps = new ArrayList<>(); // [matchStart, matchEnd, timeMs]
			Matcher wm = WORD_STAMP.matcher(body);
			while (wm.find()) {
				long wMs = applyOffset(toMs(wm.group(1), wm.group(2), wm.group(3)), offsetMs);
				stamps.add(new long[]{wm.start(), wm.end(), wMs});
			}

			if (lineStarts.isEmpty()) {
				lineStarts.add(stamps.isEmpty() ? -1L : stamps.get(0)[2]);
			}

			for (int sIdx = 0; sIdx < lineStarts.size(); sIdx++) {
				long lineStart = lineStarts.get(sIdx);
				long explicitLineEnd = -1L;
				List<SyncedLyricLine.Word> words = new ArrayList<>();

				if (stamps.isEmpty()) {
					String text = body.trim();
					if (text.isEmpty()) continue;
					words.add(new SyncedLyricLine.Word(lineStart, text));
				} else {
					long shift = (sIdx == 0) ? 0L : (lineStart - stamps.get(0)[2]);
					for (int i = 0; i < stamps.size(); i++) {
						int textStart = (int) stamps.get(i)[1];
						int textEnd = (i + 1 < stamps.size()) ? (int) stamps.get(i + 1)[0] : body.length();
						String wText = body.substring(textStart, textEnd);
						long wStart = stamps.get(i)[2] + shift;

						if (wText.isEmpty()) {
							// Trailing closing word stamp <mm:ss.xxx>: records end time of previous word & line
							if (!words.isEmpty()) {
								SyncedLyricLine.Word prev = words.get(words.size() - 1);
								if (wStart > prev.startMs) {
									prev.endMs = wStart;
									explicitLineEnd = Math.max(explicitLineEnd, wStart);
								}
							}
						} else {
							SyncedLyricLine.Word word = new SyncedLyricLine.Word(wStart, wText);
							word.timed = true;
							word.part = !wText.endsWith(" ");
							words.add(word);
						}
					}
					if (lineStart < 0 && !words.isEmpty()) {
						lineStart = words.get(0).startMs;
					}
				}
				if (words.isEmpty()) continue;

				String text = renderLineText(words);
				if (text.isEmpty()) continue;

				SyncedLyricLine parsedLine = new SyncedLyricLine(lineStart, explicitLineEnd, text, words);
				parsedLine.rtlText = isRtlText(text);
				if (!speakerAgent.isEmpty()) {
					parsedLine.agent = speakerAgent;
					parsedLine.agentType = LyricsAgent.AgentType.Person;
					parsedLine.oppositeTurn = !"v1".equals(speakerAgent);
				}
				lines.add(parsedLine);
			}
		}

		// Sort timed lines chronologically (preserves relative order for ties / untimed lines)
		boolean hasAnyTimed = hasAnyTimedLine(lines);
		if (hasAnyTimed) {
			Collections.sort(lines, Comparator.comparingLong(a -> a.startMs < 0 ? Long.MAX_VALUE : a.startMs));
		}

		// Fill missing line ends with next line start (respecting explicit closing ELRC end stamps!)
		for (int i = 0; i < lines.size(); i++) {
			SyncedLyricLine line = lines.get(i);
			if (line.startMs < 0) {
				line.endMs = -1;
				continue;
			}
			if (line.endMs <= line.startMs) {
				long nextStart = -1L;
				for (int j = i + 1; j < lines.size(); j++) {
					if (lines.get(j).startMs > line.startMs) {
						nextStart = lines.get(j).startMs;
						break;
					}
				}
				line.endMs = nextStart > line.startMs ? nextStart : line.startMs + 4000L;
			}
		}

		// Fill each word's end if not already set by a closing word timestamp
		for (SyncedLyricLine line : lines) {
			List<SyncedLyricLine.Word> words = line.words;
			for (int i = 0; i < words.size(); i++) {
				SyncedLyricLine.Word word = words.get(i);
				if (word.startMs < 0) {
					word.endMs = -1;
					word.timed = false;
					continue;
				}
				if (word.endMs <= word.startMs) {
					long end = (i + 1 < words.size()) ? words.get(i + 1).startMs : line.endMs;
					word.endMs = end > word.startMs ? end : word.startMs + 400L;
				}
				word.timed = word.timed && word.startMs >= 0 && word.endMs > word.startMs;
			}
			List<SyncedLyricLine.Word> bgWordsList = line.backgroundWords;
			if (bgWordsList != null) {
				for (int i = 0; i < bgWordsList.size(); i++) {
					SyncedLyricLine.Word bw = bgWordsList.get(i);
					if (bw.startMs < 0) {
						bw.endMs = -1;
						bw.timed = false;
						continue;
					}
					if (bw.endMs <= bw.startMs) {
						long end = (i + 1 < bgWordsList.size()) ? bgWordsList.get(i + 1).startMs : line.endMs;
						bw.endMs = end > bw.startMs ? end : bw.startMs + 400L;
					}
					bw.timed = bw.timed && bw.startMs >= 0 && bw.endMs > bw.startMs;
				}
			}
		}
		return lines;
	}

	/**
	 * Parses Apple Music / W3C TTML XML into {@link SyncedLyricLine}s (supporting word spans,
	 * line timing, ttm:agent duets, and ttm:role="x-bg" background vocals).
	 */
	public static List<SyncedLyricLine> parseTtml(String ttml) {
		List<SyncedLyricLine> lines = new ArrayList<>();
		if (ttml == null || ttml.trim().isEmpty()) return lines;
		try {
			XmlPullParser parser = Xml.newPullParser();
			parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false);
			parser.setInput(new StringReader(ttml));

			Map<String, LyricsAgent.AgentType> agentTypes = new LinkedHashMap<>();
			Map<String, String> translationByKey = new LinkedHashMap<>();
			Map<String, String> bgTranslationByKey = new LinkedHashMap<>();
			Map<String, String> translitByKey = new LinkedHashMap<>();
			Map<String, List<SyncedLyricLine.Word>> translitWordsByKey = new LinkedHashMap<>();
			Map<String, List<SyncedLyricLine.Word>> bgTranslitWordsByKey = new LinkedHashMap<>();
			boolean inTranslation = false;
			boolean inTransliteration = false;
			boolean inMetaText = false;
			int metaBgDepth = 0;
			int metaSpanDepth = 0;
			boolean inMetaLeafSpan = false;
			long metaSpanBegin = -1L;
			long metaSpanEnd = -1L;
			StringBuilder metaSpanBuf = new StringBuilder();
			List<SyncedLyricLine.Word> metaLeadWords = null;
			List<SyncedLyricLine.Word> metaBgWords = null;
			String metaTextKey = "";
			StringBuilder metaTextBuf = new StringBuilder();
			StringBuilder metaBgTextBuf = new StringBuilder();
			boolean inP = false;
			boolean inBgSpan = false;
			int spanDepth = 0;
			int bgDepth = -1;

			long pBegin = -1L;
			long pEnd = -1L;
			String pAgent = "";
			String pKey = "";
			List<SyncedLyricLine.Word> leadWords = null;
			List<SyncedLyricLine.Word> bgWords = null;
			StringBuilder pPlainText = new StringBuilder();
			StringBuilder bgPlainText = new StringBuilder();
			long curBgBegin = -1L;
			long curBgEnd = -1L;

			long curSpanBegin = -1L;
			long curSpanEnd = -1L;
			StringBuilder curSpanText = new StringBuilder();
			boolean inLeafSpan = false;

			int event = parser.getEventType();
			while (event != XmlPullParser.END_DOCUMENT) {
				if (event == XmlPullParser.START_TAG) {
					String tag = localTagName(parser.getName());
					if ("translation".equals(tag)) {
						inTranslation = true;
					} else if ("transliteration".equals(tag)) {
						inTransliteration = true;
					} else if ((inTranslation || inTransliteration) && "text".equals(tag)) {
						inMetaText = true;
						metaSpanDepth = 0;
						metaBgDepth = 0;
						inMetaLeafSpan = false;
						metaTextKey = attrAny(parser, "for");
						metaTextBuf.setLength(0);
						metaBgTextBuf.setLength(0);
						metaLeadWords = new ArrayList<>();
						metaBgWords = new ArrayList<>();
					} else if (inMetaText && "span".equals(tag)) {
						metaSpanDepth++;
						String role = attrAny(parser, "ttm:role", "role");
						if ("x-bg".equalsIgnoreCase(role) && metaBgDepth == 0) {
							metaBgDepth = metaSpanDepth;
							inMetaLeafSpan = false;
						} else if (inTransliteration) {
							metaSpanBegin = parseTimeMs(attrAny(parser, "begin"), -1L);
							metaSpanEnd = parseTimeMs(attrAny(parser, "end"), -1L);
							metaSpanBuf.setLength(0);
							inMetaLeafSpan = true;
						}
					} else if ("agent".equals(tag)) {
						String id = attrAny(parser, "xml:id", "id");
						String type = attrAny(parser, "type");
						if (!id.isEmpty()) {
							agentTypes.put(normalizedAgent(id), parseAgentType(type));
						}
					} else if ("p".equals(tag)) {
						inP = true;
						spanDepth = 0;
						inBgSpan = false;
						bgDepth = -1;
						pBegin = parseTimeMs(attrAny(parser, "begin"), -1L);
						pEnd = parseTimeMs(attrAny(parser, "end"), -1L);
						pAgent = attrAny(parser, "ttm:agent", "agent");
						pKey = attrAny(parser, "itunes:key", "lrc:key", "key");
						leadWords = new ArrayList<>();
						bgWords = new ArrayList<>();
						pPlainText.setLength(0);
						bgPlainText.setLength(0);
						curBgBegin = -1L;
						curBgEnd = -1L;
					} else if (inP && "span".equals(tag)) {
						spanDepth++;
						String role = attrAny(parser, "ttm:role", "role");
						if ("x-bg".equalsIgnoreCase(role)) {
							inBgSpan = true;
							bgDepth = spanDepth;
							inLeafSpan = false;
							curBgBegin = parseTimeMs(attrAny(parser, "begin"), pBegin);
							curBgEnd = parseTimeMs(attrAny(parser, "end"), pEnd);
							bgPlainText.setLength(0);
						} else {
							curSpanBegin = parseTimeMs(attrAny(parser, "begin"), pBegin);
							curSpanEnd = parseTimeMs(attrAny(parser, "end"), pEnd);
							curSpanText.setLength(0);
							inLeafSpan = true;
						}
					}
				} else if (event == XmlPullParser.TEXT) {
					if (inMetaText) {
						String txt = parser.getText();
						if (txt != null) {
							if (inMetaLeafSpan) {
								metaSpanBuf.append(txt);
							} else if (inTransliteration) {
								boolean hasInlineSpace = txt.indexOf(' ') >= 0 && txt.indexOf('\n') < 0 && txt.indexOf('\r') < 0;
								if (hasInlineSpace) {
									List<SyncedLyricLine.Word> targetList = metaBgDepth > 0 ? metaBgWords : metaLeadWords;
									if (targetList != null && !targetList.isEmpty()) {
										SyncedLyricLine.Word prev = targetList.get(targetList.size() - 1);
										if (prev != null && prev.text != null && !prev.text.endsWith(" ")) {
											SyncedLyricLine.Word spaced = new SyncedLyricLine.Word(prev.startMs, prev.text + " ");
											spaced.endMs = prev.endMs;
											spaced.timed = prev.timed;
											spaced.part = false;
											targetList.set(targetList.size() - 1, spaced);
										}
									}
								}
								if (metaBgDepth == 0) metaTextBuf.append(txt);
							} else {
								if (metaBgDepth > 0) metaBgTextBuf.append(txt);
								else metaTextBuf.append(txt);
							}
						}
					} else if (inP) {
						String txt = parser.getText();
						if (txt != null) {
							if (inLeafSpan) {
								curSpanText.append(txt);
							} else {
								// Preserve explicit spaces between adjacent <span> word elements
								// (e.g. "<span>Hello</span> <span>world</span>"), while ignoring
								// pretty-printed XML newline indentation.
								boolean hasInlineSpace = txt.indexOf(' ') >= 0 && txt.indexOf('\n') < 0 && txt.indexOf('\r') < 0;
								if (hasInlineSpace) {
									List<SyncedLyricLine.Word> targetList = inBgSpan ? bgWords : leadWords;
									if (targetList != null && !targetList.isEmpty()) {
										SyncedLyricLine.Word prev = targetList.get(targetList.size() - 1);
										if (prev != null && prev.text != null && !prev.text.endsWith(" ")) {
											SyncedLyricLine.Word spaced = new SyncedLyricLine.Word(prev.startMs, prev.text + " ");
											spaced.endMs = prev.endMs;
											spaced.timed = prev.timed;
											spaced.part = false;
											targetList.set(targetList.size() - 1, spaced);
										}
									}
								}
								if (spanDepth == 0) {
									pPlainText.append(txt);
								} else if (inBgSpan && spanDepth == bgDepth) {
									bgPlainText.append(txt);
								}
							}
						}
					}
				} else if (event == XmlPullParser.END_TAG) {
					String tag = localTagName(parser.getName());
					if (inMetaText && "span".equals(tag)) {
						if (inMetaLeafSpan) {
							String wText = metaSpanBuf.toString();
							if (!wText.isEmpty() && !wText.trim().isEmpty()) {
								SyncedLyricLine.Word w = new SyncedLyricLine.Word(metaSpanBegin, wText);
								w.endMs = metaSpanEnd > metaSpanBegin ? metaSpanEnd
										: (metaSpanBegin >= 0 ? metaSpanBegin + 400L : -1L);
								w.timed = metaSpanBegin >= 0 && w.endMs > metaSpanBegin;
								w.part = !wText.endsWith(" ");
								if (metaBgDepth > 0) metaBgWords.add(w);
								else metaLeadWords.add(w);
							}
							inMetaLeafSpan = false;
						}
						if (metaBgDepth > 0 && metaSpanDepth == metaBgDepth) {
							metaBgDepth = 0;
						}
						metaSpanDepth = Math.max(0, metaSpanDepth - 1);
					} else if (inMetaText && "text".equals(tag)) {
						String cleaned = metaTextBuf.toString().replaceAll("\\s+", " ").trim();
						if (!metaTextKey.isEmpty()) {
							if (inTranslation) {
								if (!cleaned.isEmpty() && !translationByKey.containsKey(metaTextKey)) {
									translationByKey.put(metaTextKey, cleaned);
								}
								String bgCleaned = metaBgTextBuf.toString().replaceAll("\\s+", " ").trim();
								if (!bgCleaned.isEmpty() && !bgTranslationByKey.containsKey(metaTextKey)) {
									bgTranslationByKey.put(metaTextKey, bgCleaned);
								}
							} else if (inTransliteration) {
								if (metaLeadWords != null && !metaLeadWords.isEmpty()
										&& !translitWordsByKey.containsKey(metaTextKey)) {
									translitWordsByKey.put(metaTextKey, metaLeadWords);
									String joined = renderLineText(metaLeadWords);
									if (!joined.isEmpty() && !translitByKey.containsKey(metaTextKey)) {
										translitByKey.put(metaTextKey, joined);
									}
								} else if (!cleaned.isEmpty() && !translitByKey.containsKey(metaTextKey)) {
									translitByKey.put(metaTextKey, cleaned);
								}
								if (metaBgWords != null && !metaBgWords.isEmpty()
										&& !bgTranslitWordsByKey.containsKey(metaTextKey)) {
									bgTranslitWordsByKey.put(metaTextKey, metaBgWords);
								}
							}
						}
						inMetaText = false;
					} else if ("translation".equals(tag)) {
						inTranslation = false;
					} else if ("transliteration".equals(tag)) {
						inTransliteration = false;
					} else if (inP && "span".equals(tag)) {
						if (inLeafSpan) {
							String wText = curSpanText.toString();
							if (!wText.isEmpty() && !wText.trim().isEmpty()) {
								long ws = curSpanBegin >= 0 ? curSpanBegin : pBegin;
								long we = curSpanEnd > ws ? curSpanEnd : (pEnd > ws ? pEnd : (ws >= 0 ? ws + 400L : -1L));
								SyncedLyricLine.Word word = new SyncedLyricLine.Word(ws, wText);
								word.endMs = we;
								word.timed = ws >= 0 && we > ws;
								word.part = !wText.endsWith(" ");
								if (inBgSpan) {
									bgWords.add(word);
								} else {
									leadWords.add(word);
								}
							}
							inLeafSpan = false;
						}
						if (inBgSpan && spanDepth == bgDepth) {
							if (bgWords.isEmpty()) {
								String bgPlain = bgPlainText.toString().trim();
								if (!bgPlain.isEmpty()) {
									long bs = curBgBegin >= 0 ? curBgBegin : pBegin;
									long be = curBgEnd > bs ? curBgEnd : (pEnd > bs ? pEnd : -1L);
									SyncedLyricLine.Word bw = new SyncedLyricLine.Word(bs, bgPlain);
									bw.endMs = be;
									bw.timed = bs >= 0 && be > bs;
									bgWords.add(bw);
								}
							}
							inBgSpan = false;
							bgDepth = -1;
						}
						spanDepth = Math.max(0, spanDepth - 1);
					} else if (inP && "p".equals(tag)) {
						if (leadWords.isEmpty() && pPlainText.toString().trim().length() > 0) {
							String plain = pPlainText.toString().trim();
							SyncedLyricLine.Word w = new SyncedLyricLine.Word(pBegin, plain);
							w.endMs = pEnd > pBegin ? pEnd : -1L;
							leadWords.add(w);
						}
						String text = renderLineText(leadWords);
						String bgText = renderLineText(bgWords);
						if (!text.isEmpty() || !bgText.isEmpty()) {
							long start = pBegin;
							long firstLead = firstWordStart(leadWords, -1L);
							if (start < 0 && firstLead >= 0) start = firstLead;
							if (start < 0) start = firstWordStart(bgWords, -1L);
							long leadEnd = pEnd;
							long lastLead = lastWordEnd(leadWords, leadEnd);
							if (lastLead > leadEnd) leadEnd = lastLead;
							// Leave missing end <= start so normalizeJsonTiming() can extend to nextStart first.

							SyncedLyricLine line = new SyncedLyricLine(start, leadEnd, text, leadWords);
							line.key = pKey;
							line.backgroundWords = bgWords;
							line.rtlText = isRtlText(text);
							line.backgroundRtlText = isRtlText(bgText);
							line.agent = pAgent;
							line.oppositeTurn = !pAgent.isEmpty() && !"v1".equalsIgnoreCase(pAgent);
							line.agentType = agentTypes.getOrDefault(normalizedAgent(pAgent),
									isContentTurnAgent(pAgent) ? LyricsAgent.AgentType.Person : LyricsAgent.AgentType.None);
							lines.add(line);
						}
						inP = false;
					}
				}
				event = parser.next();
			}
			applyKeyedSecondaryLines(lines, translitByKey, translitWordsByKey,
					bgTranslitWordsByKey, translationByKey, bgTranslationByKey);
			normalizeJsonTiming(lines);
		} catch (Exception ignored) {
		}
		return lines;
	}

	public static boolean hasAnyTimedLine(List<SyncedLyricLine> lines) {
		if (lines == null) return false;
		for (SyncedLyricLine line : lines) {
			if (line != null && !line.isCredits && line.isTimed()) return true;
		}
		return false;
	}

	/**
	 * Builds lines directly from Apple Music's lyrics JSON.
	 */
	public static List<SyncedLyricLine> parseAppleJson(String json) {
		List<SyncedLyricLine> lines = new ArrayList<>();
		if (json == null || json.trim().isEmpty()) return lines;
		try {
			JSONObject root = new JSONObject(json);
			JSONObject metadata = root.optJSONObject("metadata");
			String type = firstNonEmpty(root.optString("syncType", ""), root.optString("type", ""));
			JSONArray content = optJSONArrayAny(root, "lyrics", "content");
			if (content == null) return lines;
			boolean timedContent = !"None".equalsIgnoreCase(type)
					&& !"Unsynced".equalsIgnoreCase(type);
			boolean wordLevel = timedContent
					&& ("Syllable".equalsIgnoreCase(type) || "Word".equalsIgnoreCase(type));
			if (!wordLevel && timedContent) {
				// Auto-detect word-level JSON arrays from providers like Musixmatch that omit syncType
				for (int i = 0; i < content.length(); i++) {
					JSONObject item = content.optJSONObject(i);
					if (item == null) continue;
					JSONArray arr = item.optJSONArray("text");
					if (arr != null && arr.length() > 1) {
						wordLevel = true;
						break;
					}
				}
			}
			Map<String, LyricsAgent.AgentType> agentTypes = collectAgentTypes(root, metadata);

			for (int i = 0; i < content.length(); i++) {
				JSONObject item = content.optJSONObject(i);
				if (item == null) continue;

				long lineStart = timedContent ? optTimeMs(item, "timestamp", "begin", -1) : -1;
				long durationEnd = -1;
				long duration = optLongValue(item, Long.MIN_VALUE, "duration");
				if (timedContent && lineStart >= 0 && duration != Long.MIN_VALUE && duration > 0) {
					durationEnd = lineStart + duration;
				}
				long lineEnd = timedContent
						? optTimeMs(item, "endtime", "end", durationEnd > lineStart ? durationEnd : -1)
						: -1;

				List<SyncedLyricLine.Word> words = parseWordArray(item.opt("text"),
						lineStart, lineEnd, wordLevel, timedContent);
				String text = renderLineText(words);
				List<SyncedLyricLine.Word> backgroundWords = parseWordArray(item.opt("backgroundText"),
						lineStart, lineEnd, wordLevel, timedContent);
				String backgroundText = renderLineText(backgroundWords);
				if (text.isEmpty() && backgroundText.isEmpty()) continue;
				if (timedContent) {
					long firstWordStart = firstWordStart(words, backgroundWords);
					if (firstWordStart >= 0 && (lineStart < 0 || firstWordStart < lineStart)) {
						lineStart = firstWordStart;
					}
					// Keep lineEnd scoped to LEAD words only so leadEndMs() is not polluted by bg vocals.
					long lastLeadEnd = lastWordEnd(words, lineEnd);
					if (lastLeadEnd > lineEnd) lineEnd = lastLeadEnd;
				}

				SyncedLyricLine syncedLine = new SyncedLyricLine(lineStart, lineEnd, text, words);
				syncedLine.key = optStringAny(item, "key");
				syncedLine.oppositeTurn = item.optBoolean("oppositeTurn", false);
				syncedLine.backgroundWords = backgroundWords;
				syncedLine.rtlText = isRtlText(text);
				syncedLine.backgroundRtlText = isRtlText(backgroundText);
				syncedLine.lineId = optIntValue(item, "lineId", "id", i);
				syncedLine.agent = firstNonEmpty(
						optAgentIdAny(item, "agent", "agentId", "speaker", "voice"),
						contentTurnAgent(syncedLine.oppositeTurn));
				syncedLine.agentType = resolveLineAgentType(item, agentTypes, syncedLine.agent);
				if (syncedLine.agentType == LyricsAgent.AgentType.None
						&& isContentTurnAgent(syncedLine.agent)) {
					syncedLine.agentType = LyricsAgent.AgentType.Person;
				}
				syncedLine.keepParenthesis = item.optBoolean("keepParenthesis", false);
				lines.add(syncedLine);
			}
			attachAppleJsonSecondaryLines(lines, metadata);
			normalizeJsonTiming(lines);
		} catch (Exception e) {
			return lines;
		}
		return lines;
	}

	private static List<SyncedLyricLine.Word> parseWordArray(Object textValue, long lineStart, long lineEnd,
															 boolean wordLevel, boolean timingEnabled) {
		List<SyncedLyricLine.Word> words = new ArrayList<>();
		if (textValue instanceof String) {
			String text = ((String) textValue).trim();
			if (!text.isEmpty()) {
				SyncedLyricLine.Word word = new SyncedLyricLine.Word(timingEnabled ? lineStart : -1, text);
				word.endMs = timingEnabled ? safeWordEnd(lineStart, lineEnd) : -1;
				words.add(word);
			}
			return words;
		}
		if (!(textValue instanceof JSONArray)) return words;
		JSONArray textArr = (JSONArray) textValue;
		for (int j = 0; j < textArr.length(); j++) {
			Object value = textArr.opt(j);
			if (!(value instanceof JSONObject)) {
				String t = value == null ? "" : value.toString();
				if (t.isEmpty()) continue;
				SyncedLyricLine.Word word = new SyncedLyricLine.Word(timingEnabled ? lineStart : -1,
						t.endsWith(" ") ? t : t + " ");
				word.endMs = timingEnabled ? safeWordEnd(lineStart, lineEnd) : -1;
				words.add(word);
				continue;
			}

			JSONObject wObj = (JSONObject) value;
			String t = firstNonEmpty(wObj.optString("text", ""),
					wObj.optString("value", ""),
					wObj.optString("content", ""));
			if (t.isEmpty()) continue;
			boolean part = wObj.optBoolean("part", false);
			boolean hasStart = hasAnyNonNull(wObj, "timestamp", "begin");
			boolean hasEnd = hasAnyNonNull(wObj, "endtime", "end");
			long ws = timingEnabled ? optTimeMs(wObj, "timestamp", "begin", lineStart) : -1;
			long duration = optLongValue(wObj, Long.MIN_VALUE, "duration");
			long durationEnd = timingEnabled && ws >= 0 && duration != Long.MIN_VALUE && duration > 0
					? ws + duration : -1;
			long we = timingEnabled
					? optTimeMs(wObj, "endtime", "end",
					durationEnd > ws ? durationEnd : (lineEnd > ws ? lineEnd : ws))
					: -1;
			String rendered = (part || t.endsWith(" ")) ? t : (t + " ");
			SyncedLyricLine.Word word = new SyncedLyricLine.Word(ws, rendered);
			word.endMs = timingEnabled && ws >= 0 ? (we > ws ? we : ws + 400) : -1;
			word.timed = timingEnabled && wordLevel && hasStart && (hasEnd || durationEnd > ws)
					&& word.startMs >= 0 && word.endMs > word.startMs;
			word.part = part;
			words.add(word);
		}
		return words;
	}

	private static long safeWordEnd(long startMs, long lineEndMs) {
		if (startMs >= 0 && lineEndMs > startMs) return lineEndMs;
		return startMs >= 0 ? startMs + 400 : -1;
	}

	private static String optStringAny(JSONObject obj, String... names) {
		if (obj == null || names == null) return "";
		for (String name : names) {
			if (name != null && obj.has(name) && !obj.isNull(name)) {
				String value = obj.optString(name, "");
				if (value != null && !value.trim().isEmpty()) return value.trim();
			}
		}
		return "";
	}

	private static int optIntValue(JSONObject obj, String primary, String secondary, int fallback) {
		long value = optLongValue(obj, fallback, primary, secondary);
		if (value < Integer.MIN_VALUE || value > Integer.MAX_VALUE) return fallback;
		return (int) value;
	}

	private static long optLongValue(JSONObject obj, long fallback, String... names) {
		if (obj == null || names == null) return fallback;
		for (String name : names) {
			if (name == null || !obj.has(name) || obj.isNull(name)) continue;
			Object value = obj.opt(name);
			if (value instanceof Number) return ((Number) value).longValue();
			try {
				String raw = String.valueOf(value).trim();
				if (!raw.isEmpty()) return Long.parseLong(raw);
			} catch (Exception ignored) {
			}
		}
		return fallback;
	}

	private static JSONArray optJSONArrayAny(JSONObject obj, String... names) {
		if (obj == null || names == null) return null;
		for (String name : names) {
			JSONArray array = obj.optJSONArray(name);
			if (array != null) return array;
		}
		return null;
	}

	private static LyricsAgent.AgentType parseAgentType(String raw) {
		if (raw == null) return LyricsAgent.AgentType.None;
		String type = raw.trim().toLowerCase(Locale.US);
		if ("person".equals(type)) return LyricsAgent.AgentType.Person;
		if ("group".equals(type)) return LyricsAgent.AgentType.Group;
		if ("organization".equals(type) || "organisation".equals(type)) {
			return LyricsAgent.AgentType.Organization;
		}
		if ("character".equals(type)) return LyricsAgent.AgentType.Character;
		if ("other".equals(type)) return LyricsAgent.AgentType.Other;
		return LyricsAgent.AgentType.None;
	}

	private static Map<String, LyricsAgent.AgentType> collectAgentTypes(JSONObject root, JSONObject metadata) {
		Map<String, LyricsAgent.AgentType> out = new LinkedHashMap<>();
		collectAgentTypesFromArray(out, optJSONArrayAny(root, "agents"));
		collectAgentTypesFromArray(out, optJSONArrayAny(metadata, "agents"));
		return out;
	}

	private static void collectAgentTypesFromArray(Map<String, LyricsAgent.AgentType> out, JSONArray array) {
		if (out == null || array == null) return;
		for (int i = 0; i < array.length(); i++) {
			JSONObject obj = array.optJSONObject(i);
			if (obj == null) continue;
			String id = firstNonEmpty(optStringAny(obj, "id", "agentId"),
					optStringAny(obj, "name", "fullName", "displayName"));
			if (id.isEmpty()) continue;
			String key = normalizedAgent(id);
			LyricsAgent.AgentType type = parseAgentType(optStringAny(obj, "type", "agentType"));
			LyricsAgent.AgentType existing = out.get(key);
			if (existing == null || existing == LyricsAgent.AgentType.None
					|| type != LyricsAgent.AgentType.None) {
				out.put(key, type);
			}
		}
	}

	private static String optAgentIdAny(JSONObject obj, String... names) {
		if (obj == null || names == null) return "";
		for (String name : names) {
			if (name == null || !obj.has(name) || obj.isNull(name)) continue;
			Object value = obj.opt(name);
			if (value instanceof JSONObject) {
				String id = firstNonEmpty(optStringAny((JSONObject) value, "id", "agentId"),
						optStringAny((JSONObject) value, "name", "fullName", "displayName"));
				if (!id.isEmpty()) return id;
			} else {
				String id = value != null ? value.toString().trim() : "";
				if (!id.isEmpty()) return id;
			}
		}
		return "";
	}

	private static LyricsAgent.AgentType resolveLineAgentType(JSONObject item,
															 Map<String, LyricsAgent.AgentType> agentTypes,
															 String agentId) {
		LyricsAgent.AgentType type = parseAgentType(firstNonEmpty(
				optStringAny(item, "agentType", "agent_type", "speakerType", "voiceType"),
				optAgentObjectType(item, "agent", "speaker", "voice")));
		if (type != LyricsAgent.AgentType.None) return type;
		if (agentTypes == null || agentId == null || agentId.trim().isEmpty()) {
			return LyricsAgent.AgentType.None;
		}
		type = agentTypes.get(normalizedAgent(agentId));
		return type != null ? type : LyricsAgent.AgentType.None;
	}

	private static String optAgentObjectType(JSONObject obj, String... names) {
		if (obj == null || names == null) return "";
		for (String name : names) {
			if (name == null || !obj.has(name) || obj.isNull(name)) continue;
			Object value = obj.opt(name);
			if (value instanceof JSONObject) {
				String type = optStringAny((JSONObject) value, "type", "agentType");
				if (!type.isEmpty()) return type;
			}
		}
		return "";
	}

	private static String normalizedAgent(String agent) {
		return agent == null ? "" : agent.trim().toLowerCase(Locale.US);
	}

	private static String contentTurnAgent(boolean oppositeTurn) {
		return oppositeTurn ? "v2" : "v1";
	}

	private static boolean isContentTurnAgent(String agent) {
		String normalized = normalizedAgent(agent);
		return "v1".equals(normalized) || "v2".equals(normalized);
	}

	private static void applyKeyedSecondaryLines(List<SyncedLyricLine> lines,
												 Map<String, String> translitByKey,
												 Map<String, List<SyncedLyricLine.Word>> translitWordsByKey,
												 Map<String, List<SyncedLyricLine.Word>> bgTranslitWordsByKey,
												 Map<String, String> translationByKey,
												 Map<String, String> bgTranslationByKey) {
		if (lines == null || lines.isEmpty()) return;
		for (SyncedLyricLine line : lines) {
			if (line == null || line.key == null || line.key.isEmpty()) continue;
			String orig = line.text != null ? line.text.trim() : "";
			if (translitByKey != null && translitByKey.containsKey(line.key)) {
				String rom = translitByKey.get(line.key);
				if (rom != null && !rom.trim().isEmpty() && !rom.trim().equalsIgnoreCase(orig)) {
					line.romanization = rom.trim();
					line.pronunciationRtlText = isRtlText(line.romanization);
				}
			}
			if (translitWordsByKey != null && translitWordsByKey.containsKey(line.key)) {
				List<SyncedLyricLine.Word> pWords = translitWordsByKey.get(line.key);
				if (pWords != null && !pWords.isEmpty()) {
					String joined = renderLineText(pWords);
					if (!joined.isEmpty() && !joined.equalsIgnoreCase(orig)) {
						line.pronunciationWords = pWords;
						if (line.romanization.isEmpty()) line.romanization = joined;
						line.pronunciationRtlText = isRtlText(joined);
					}
				}
			}
			if (bgTranslitWordsByKey != null && bgTranslitWordsByKey.containsKey(line.key)) {
				List<SyncedLyricLine.Word> bgPWords = bgTranslitWordsByKey.get(line.key);
				if (bgPWords != null && !bgPWords.isEmpty()) {
					String bgOrig = renderLineText(line.backgroundWords);
					String bgJoined = renderLineText(bgPWords);
					if (!bgJoined.isEmpty() && !bgJoined.equalsIgnoreCase(bgOrig)) {
						line.bgPronunciationWords = bgPWords;
						line.bgPronunciationRtlText = isRtlText(bgJoined);
					}
				}
			}
			if (translationByKey != null && translationByKey.containsKey(line.key)) {
				String tr = translationByKey.get(line.key);
				if (tr != null && !tr.trim().isEmpty() && !tr.trim().equalsIgnoreCase(orig)) {
					line.translation = tr.trim();
					line.translationRtlText = isRtlText(line.translation);
				}
			}
			if (bgTranslationByKey != null && bgTranslationByKey.containsKey(line.key)) {
				String bgTr = bgTranslationByKey.get(line.key);
				String bgOrig = renderLineText(line.backgroundWords);
				if (bgTr != null && !bgTr.trim().isEmpty() && !bgTr.trim().equalsIgnoreCase(bgOrig)) {
					line.bgTranslation = bgTr.trim();
					line.bgTranslationRtlText = isRtlText(line.bgTranslation);
				}
			}
		}
	}

	private static void attachAppleJsonSecondaryLines(List<SyncedLyricLine> lines, JSONObject metadata) {
		if (lines == null || lines.isEmpty() || metadata == null) return;
		Map<String, String> translitByKey = new LinkedHashMap<>();
		Map<String, List<SyncedLyricLine.Word>> translitWordsByKey = new LinkedHashMap<>();
		Map<String, List<SyncedLyricLine.Word>> bgTranslitWordsByKey = new LinkedHashMap<>();
		Map<String, String> translationByKey = new LinkedHashMap<>();
		Map<String, String> bgTranslationByKey = new LinkedHashMap<>();
		extractMetadataKeyedLines(metadata.optJSONArray("transliterations"),
				translitByKey, translitWordsByKey, bgTranslitWordsByKey, null);
		extractMetadataKeyedLines(metadata.optJSONArray("translations"),
				translationByKey, null, null, bgTranslationByKey);
		applyKeyedSecondaryLines(lines, translitByKey, translitWordsByKey,
				bgTranslitWordsByKey, translationByKey, bgTranslationByKey);
	}

	private static void extractMetadataKeyedLines(JSONArray groups,
												  Map<String, String> textOut,
												  Map<String, List<SyncedLyricLine.Word>> wordsOut,
												  Map<String, List<SyncedLyricLine.Word>> bgWordsOut,
												  Map<String, String> bgTextOut) {
		if (groups == null || groups.length() == 0) return;
		JSONObject first = groups.optJSONObject(0);
		if (first == null) return;
		JSONArray groupLines = first.optJSONArray("lines");
		if (groupLines == null) return;
		for (int i = 0; i < groupLines.length(); i++) {
			JSONObject entry = groupLines.optJSONObject(i);
			if (entry == null) continue;
			String key = entry.optString("key", "").trim();
			if (key.isEmpty()) continue;
			String txt = entry.optString("text", "").replaceAll("\\s+", " ").trim();
			JSONArray spans = entry.optJSONArray("spans");
			if (spans != null && spans.length() > 0) {
				List<SyncedLyricLine.Word> parsedWords = new ArrayList<>();
				StringBuilder sb = new StringBuilder();
				for (int s = 0; s < spans.length(); s++) {
					JSONObject sp = spans.optJSONObject(s);
					if (sp == null) continue;
					String st = sp.optString("text", "");
					if (st.isEmpty()) continue;
					boolean part = sp.optBoolean("part", false);
					long ws = optTimeMs(sp, "begin", "timestamp", -1L);
					long we = optTimeMs(sp, "end", "endtime", ws >= 0 ? ws + 400L : -1L);
					// Peek next span to infer inter-word spacing when Apple JSON omits "part"
					boolean addSpace = !part && !st.endsWith(" ") && (s + 1 < spans.length());
					String rendered = addSpace ? (st + " ") : st;
					SyncedLyricLine.Word w = new SyncedLyricLine.Word(ws, rendered);
					w.endMs = we > ws ? we : (ws >= 0 ? ws + 400L : -1L);
					w.timed = ws >= 0 && w.endMs > ws;
					w.part = part;
					parsedWords.add(w);
					sb.append(rendered);
				}
				if (wordsOut != null && !parsedWords.isEmpty()) {
					wordsOut.put(key, parsedWords);
				}
				if (txt.isEmpty()) {
					txt = sb.toString().replaceAll("\\s+", " ").trim();
				}
			}
			if (textOut != null && !txt.isEmpty()) {
				textOut.put(key, txt);
			}
			if (bgTextOut != null) {
				String bgTxt = entry.optString("backgroundText", "").replaceAll("\\s+", " ").trim();
				if (!bgTxt.isEmpty()) {
					bgTextOut.put(key, bgTxt);
				}
			}
		}
	}

	private static void normalizeJsonTiming(List<SyncedLyricLine> lines) {
		for (int i = 0; i < lines.size(); i++) {
			SyncedLyricLine line = lines.get(i);
			if (line == null || line.startMs < 0) continue;
			if (line.endMs <= line.startMs) {
				long nextStart = -1;
				for (int j = i + 1; j < lines.size(); j++) {
					SyncedLyricLine next = lines.get(j);
					if (next != null && next.startMs > line.startMs) {
						nextStart = next.startMs;
						break;
					}
				}
				line.endMs = nextStart > line.startMs ? nextStart : line.startMs + 4000;
			}
			normalizeWords(line.words, line.startMs, line.endMs);
			normalizeWords(line.backgroundWords, line.startMs, line.endMs);
		}
	}

	private static void normalizeWords(List<SyncedLyricLine.Word> words, long lineStart, long lineEnd) {
		if (words == null || words.isEmpty()) return;
		for (int i = 0; i < words.size(); i++) {
			SyncedLyricLine.Word word = words.get(i);
			if (word == null) continue;
			if (word.startMs < 0) {
				word.endMs = -1;
				word.timed = false;
				continue;
			}
			if (word.endMs <= word.startMs) {
				long nextStart = -1;
				for (int j = i + 1; j < words.size(); j++) {
					SyncedLyricLine.Word next = words.get(j);
					if (next != null && next.startMs > word.startMs) {
						nextStart = next.startMs;
						break;
					}
				}
				word.endMs = nextStart > word.startMs
						? nextStart
						: safeWordEnd(word.startMs, lineEnd);
			}
			if (word.startMs >= 0 && word.endMs <= word.startMs) {
				word.endMs = word.startMs + 200L;
			}
			word.timed = word.timed && word.startMs >= 0 && word.endMs > word.startMs;
		}
	}

	private static long firstWordStart(List<SyncedLyricLine.Word> words, List<SyncedLyricLine.Word> backgroundWords) {
		long first = firstWordStart(words, -1);
		long backgroundFirst = firstWordStart(backgroundWords, -1);
		if (first < 0) return backgroundFirst;
		if (backgroundFirst < 0) return first;
		return Math.min(first, backgroundFirst);
	}

	private static long firstWordStart(List<SyncedLyricLine.Word> words, long fallback) {
		long first = fallback;
		if (words == null) return first;
		for (SyncedLyricLine.Word word : words) {
			if (word != null && word.startMs >= 0 && (first < 0 || word.startMs < first)) {
				first = word.startMs;
			}
		}
		return first;
	}

	private static long lastWordEnd(List<SyncedLyricLine.Word> words, long fallback) {
		long end = fallback;
		if (words == null) return end;
		for (SyncedLyricLine.Word word : words) {
			if (word != null && word.endMs > end) end = word.endMs;
		}
		return end;
	}

	private static long optTimeMs(JSONObject obj, String primary, String secondary, long fallback) {
		if (obj == null) return fallback;
		if (hasNonNull(obj, primary)) return parseTimeMs(obj.opt(primary), fallback);
		if (hasNonNull(obj, secondary)) return parseTimeMs(obj.opt(secondary), fallback);
		return fallback;
	}

	public static long parseTimeMs(Object value, long fallback) {
		if (value == null || value == JSONObject.NULL) return fallback;
		if (value instanceof Number) {
			Number number = (Number) value;
			if (value instanceof Integer || value instanceof Long) {
				return number.longValue();
			}
			double d = number.doubleValue();
			if (Double.isNaN(d) || Double.isInfinite(d)) return fallback;
			// Floating point JSON timestamps: if fractional (or small exact float like 12.0s),
			// convert seconds -> ms; large exact floats (e.g. 12000.0) stay ms.
			if (Math.abs(d - Math.rint(d)) > 0.000001d || (d > 0d && d < 1000d)) {
				return Math.round(d * 1000d);
			}
			return Math.round(d);
		}

		String raw = value.toString().trim().replace(',', '.');
		if (raw.isEmpty()) return fallback;
		try {
			if (raw.endsWith("ms")) {
				return Math.round(Double.parseDouble(raw.substring(0, raw.length() - 2)));
			}
			if (raw.endsWith("s") && raw.indexOf(':') < 0) {
				return Math.round(Double.parseDouble(raw.substring(0, raw.length() - 1)) * 1000d);
			}
			if (raw.indexOf(':') >= 0) {
				String[] parts = raw.split(":");
				if (parts.length == 2) {
					long mins = Long.parseLong(parts[0].trim());
					double secs = Double.parseDouble(parts[1].trim());
					return Math.round((mins * 60d + secs) * 1000d);
				} else if (parts.length == 3) {
					long hours = Long.parseLong(parts[0].trim());
					long mins = Long.parseLong(parts[1].trim());
					double secs = Double.parseDouble(parts[2].trim());
					return Math.round((hours * 3600d + mins * 60d + secs) * 1000d);
				}
			}
			if (raw.contains(".")) {
				// String with decimal point (e.g. TTML "12.500" or "2.000") is always seconds.
				return Math.round(Double.parseDouble(raw) * 1000d);
			}
			return Long.parseLong(raw);
		} catch (Exception e) {
			return fallback;
		}
	}

	private static boolean hasAnyNonNull(JSONObject obj, String primary, String secondary) {
		return hasNonNull(obj, primary) || hasNonNull(obj, secondary);
	}

	private static boolean hasNonNull(JSONObject obj, String name) {
		return obj != null && obj.has(name) && !obj.isNull(name);
	}

	private static String firstNonEmpty(String... values) {
		if (values == null) return "";
		for (String value : values) {
			if (value != null && !value.isEmpty()) return value;
		}
		return "";
	}

	private static String renderLineText(List<SyncedLyricLine.Word> words) {
		if (words == null || words.isEmpty()) return "";
		StringBuilder sb = new StringBuilder();
		for (SyncedLyricLine.Word w : words) {
			if (w != null && w.text != null) sb.append(w.text);
		}
		return sb.toString().trim();
	}

	private static boolean isRtlText(String text) {
		if (text == null) return false;
		for (int i = 0; i < text.length(); i++) {
			byte direction = Character.getDirectionality(text.charAt(i));
			if (direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
					|| direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
					|| direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_EMBEDDING
					|| direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_OVERRIDE) {
				return true;
			}
			if (direction == Character.DIRECTIONALITY_LEFT_TO_RIGHT) return false;
		}
		return false;
	}

	/** Comma-joined songwriter credits from Apple Music JSON metadata, or "" if none. */
	public static String parseAppleSongwriters(String json) {
		if (json == null || json.trim().isEmpty()) return "";
		try {
			JSONObject metadata = new JSONObject(json).optJSONObject("metadata");
			if (metadata == null) return "";
			JSONArray writers = metadata.optJSONArray("songwriters");
			if (writers == null || writers.length() == 0) return "";
			StringBuilder sb = new StringBuilder();
			for (int i = 0; i < writers.length(); i++) {
				if (i > 0) sb.append(", ");
				sb.append(writers.optString(i, ""));
			}
			return sb.toString().trim();
		} catch (Exception e) {
			return "";
		}
	}

	private static long applyOffset(long timeMs, long offsetMs) {
		if (timeMs < 0) return -1L;
		// Standard LRC [offset:+X] shifts timestamps earlier by X ms (or later if negative)
		return Math.max(0L, timeMs - offsetMs);
	}

	private static long toMs(String min, String sec, String frac) {
		int f = 0;
		if (frac != null && !frac.isEmpty()) {
			f = Integer.parseInt(frac);
			if (frac.length() == 2) f *= 10;
			else if (frac.length() == 1) f *= 100;
		}
		return ((Long.parseLong(min) * 60L) + Long.parseLong(sec)) * 1000L + f;
	}

	private static String localTagName(String name) {
		if (name == null) return "";
		int colon = name.indexOf(':');
		return colon >= 0 ? name.substring(colon + 1) : name;
	}

	private static String attrAny(XmlPullParser parser, String... names) {
		for (String name : names) {
			String v = parser.getAttributeValue(null, name);
			if (v != null && !v.trim().isEmpty()) return v.trim();
		}
		return "";
	}
}
