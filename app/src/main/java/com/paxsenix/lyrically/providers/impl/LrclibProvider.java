package com.paxsenix.lyrically.providers.impl;

import com.google.gson.reflect.TypeToken;
import com.paxsenix.lyrically.net.HttpClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import com.paxsenix.lyrically.providers.LyricsProvider;
import com.paxsenix.lyrically.providers.LyricsResultListener;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.providers.ProviderUtils;
import com.paxsenix.lyrically.providers.SearchResultListener;

public class LrclibProvider implements LyricsProvider {

	private static final Type LIST_TYPE = new TypeToken<ArrayList<HashMap<String, Object>>>() {}.getType();

	@Override
	public void search(String query, String tag, String baseUrl, String currentTrackName, String currentAuthorName, SearchResultListener searchListener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String encodedQuery = (query != null && !query.contains(" ")) ? query : ProviderUtils.urlEncode(query);
		HttpClient.get(
				"https://lrclib.net/api/search?q=" + encodedQuery,
				ProviderUtils.defaultHeaders(),
				requestTagFor(tag),
				new HttpClient.Callback() {
					@Override
					public void onResponse(String response) {
						parseSearchResponse(tag, response, currentTrackName, currentAuthorName, searchListener, lyricsListener);
					}

					@Override
					public void onFailure(String message) {
						HttpClient.runOnMain(() -> searchListener.onSearchError(message, isBatch));
					}
				});
	}

	private void parseSearchResponse(String tag, String response, String currentTrackName, String currentAuthorName, SearchResultListener listener, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		boolean isDirectly = "directly".equals(tag) || "lyrics_view".equals(tag);
		try {
			ArrayList<HashMap<String, Object>> listmap = ProviderUtils.GSON.fromJson(response, LIST_TYPE);
			if (listmap == null || listmap.isEmpty()) {
				HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
				return;
			}

			if (isBatch || isDirectly) {
				int bestIndex = pickBestMatchPreferringWordSync(listmap, currentTrackName, currentAuthorName);
				HashMap<String, Object> data = listmap.get(bestIndex);
				String trackName = String.valueOf(data.getOrDefault("trackName", ""));
				String authorName = String.valueOf(data.getOrDefault("artistName", ""));
				String trackId = data.get("id") != null ? String.valueOf(data.get("id")) : "";

				ResolvedLyrics resolved = resolveTrackLyrics(data);
				if (resolved == null) {
					HttpClient.runOnMain(() -> listener.onSearchError("No lyrics found", isBatch));
					return;
				}

				if (lyricsListener != null) {
					HttpClient.runOnMain(() -> {
						listener.onTrackDetailsExtracted(trackName, authorName, "", trackId);
						lyricsListener.onLyricsSuccess(resolved.type, resolved.lyrics, resolved.ttml, "", isBatch);
					});
				} else {
					HttpClient.runOnMain(() -> listener.onDirectLyricsFound(trackName, authorName, "", resolved.type, resolved.lyrics, isBatch));
				}
			} else {
				HttpClient.runOnMain(() -> listener.onSearchSuccess(listmap, false, false));
			}
		} catch (Exception e) {
			HttpClient.runOnMain(() -> listener.onSearchError(
					e.getMessage() != null ? e.getMessage() : "No lyrics found", isBatch));
		}
	}

	@Override
	public void getLyrics(HashMap<String, Object> trackData, String tag, String baseUrl, LyricsResultListener lyricsListener) {
		boolean isBatch = "batch".equals(tag);
		String trackName = String.valueOf(trackData.getOrDefault("trackName", ""));
		String authorName = String.valueOf(trackData.getOrDefault("artistName", ""));
		String resultFileName = trackName + " - " + authorName;
		String trackId = trackData.get("id") != null ? String.valueOf(trackData.get("id")) : "";

		HttpClient.runOnBackground(() -> {
			ResolvedLyrics resolved = resolveTrackLyrics(trackData);
			HttpClient.runOnMain(() -> {
				lyricsListener.onTrackDetailsExtracted(trackName, authorName, resultFileName, trackId);
				if (resolved != null) {
					lyricsListener.onLyricsSuccess(resolved.type, resolved.lyrics, resolved.ttml, "", isBatch);
				} else {
					lyricsListener.onLyricsError("No lyrics found", isBatch);
				}
			});
		});
	}

	private static final class ResolvedLyrics {
		final String type;
		final String lyrics;
		final String ttml;

		ResolvedLyrics(String type, String lyrics, String ttml) {
			this.type = type;
			this.lyrics = lyrics;
			this.ttml = ttml != null ? ttml : "";
		}
	}

	private static ResolvedLyrics resolveTrackLyrics(HashMap<String, Object> data) {
		if (data == null) return null;

		String lyricsfile = data.get("lyricsfile") != null ? data.get("lyricsfile").toString() : "";
		if (!lyricsfile.trim().isEmpty()) {
			ParsedLyricsFile parsedFile = parseLyricsFileYaml(lyricsfile);
			if (parsedFile != null && parsedFile.hasWordSync && parsedFile.linesJson.length() > 0) {
				try {
					LyricsSerializer.SerializedLyrics serialized = LyricsSerializer.serialize(parsedFile.linesJson);
					if (serialized != null && serialized.lrc != null && !serialized.lrc.trim().isEmpty()) {
						return new ResolvedLyrics(serialized.type, serialized.lrc, serialized.ttml);
					}
				} catch (Exception ignored) {
				}
			}
		}

		String synced = data.get("syncedLyrics") != null ? data.get("syncedLyrics").toString().trim() : "";
		String plain = data.get("plainLyrics") != null ? data.get("plainLyrics").toString().trim() : "";

		if (!synced.isEmpty()) {
			return new ResolvedLyrics("Synced", synced, "");
		}
		if (!lyricsfile.trim().isEmpty()) {
			ParsedLyricsFile parsedFile = parseLyricsFileYaml(lyricsfile);
			if (parsedFile != null && parsedFile.linesJson.length() > 0) {
				try {
					LyricsSerializer.SerializedLyrics serialized = LyricsSerializer.serialize(parsedFile.linesJson);
					if (serialized != null && serialized.lrc != null && !serialized.lrc.trim().isEmpty()) {
						return new ResolvedLyrics(serialized.type, serialized.lrc, serialized.ttml);
					}
				} catch (Exception ignored) {
				}
			}
		}
		if (!plain.isEmpty()) {
			return new ResolvedLyrics("Unsynced", plain, "");
		}
		return null;
	}

	private static int pickBestMatchPreferringWordSync(ArrayList<HashMap<String, Object>> list, String targetTitle, String targetArtist) {
		int bestIdx = ProviderUtils.findBestMatchIndex(list, targetTitle, targetArtist);
		if (bestIdx < 0 || bestIdx >= list.size()) return 0;
		HashMap<String, Object> best = list.get(bestIdx);
		if (hasWordSyncFlag(best)) return bestIdx;

		String bestTitle = norm(best.get("trackName"));
		String bestArtist = norm(best.get("artistName"));
		for (int i = 0; i < list.size(); i++) {
			HashMap<String, Object> item = list.get(i);
			if (!hasWordSyncFlag(item)) continue;
			if (norm(item.get("trackName")).equals(bestTitle) && norm(item.get("artistName")).equals(bestArtist)) {
				return i;
			}
		}
		return bestIdx;
	}

	private static boolean hasWordSyncFlag(HashMap<String, Object> item) {
		if (item == null) return false;
		Object flag = item.get("hasWordSync");
		if (flag instanceof Boolean) return (Boolean) flag;
		if (flag != null && "true".equalsIgnoreCase(flag.toString().trim())) return true;
		Object lf = item.get("lyricsfile");
		return lf != null && lf.toString().contains("\n  words:");
	}

	private static String norm(Object value) {
		if (value == null) return "";
		return value.toString().trim().toLowerCase(Locale.US);
	}

	private static final class YamlWord {
		String rawText = "";
		long startMs = -1L;
		long endMs = -1L;
	}

	private static final class YamlLine {
		String text = "";
		long startMs = -1L;
		long endMs = -1L;
		final List<YamlWord> words = new ArrayList<>();
	}

	private static final class ParsedLyricsFile {
		final JSONArray linesJson;
		final boolean hasWordSync;

		ParsedLyricsFile(JSONArray linesJson, boolean hasWordSync) {
			this.linesJson = linesJson;
			this.hasWordSync = hasWordSync;
		}
	}

	/**
	 * Parses LRCLIB's YAML {@code lyricsfile} format (version 1.0) containing {@code lines:}
	 * with per-line {@code start_ms}/{@code end_ms} and optional per-word {@code words:} timings.
	 */
	static ParsedLyricsFile parseLyricsFileYaml(String yaml) {
		if (yaml == null || yaml.trim().isEmpty()) return null;
		String[] rawLines = yaml.split("\\r?\\n");

		List<YamlLine> lines = new ArrayList<>();
		boolean inLines = false;
		boolean inWords = false;
		int lineItemIndent = -1;
		int wordItemIndent = -1;
		YamlLine currentLine = null;
		YamlWord currentWord = null;

		for (String raw : rawLines) {
			if (raw.trim().isEmpty()) continue;
			int indent = countLeadingSpaces(raw);
			String trimmed = raw.substring(indent);

			if (!inLines) {
				if (indent == 0 && trimmed.equals("lines:")) {
					inLines = true;
				}
				continue;
			}

			// Stop when another top-level YAML key (e.g. "plain: |-") begins
			if (indent == 0 && !trimmed.startsWith("-")) {
				break;
			}

			if (trimmed.startsWith("- ") || trimmed.equals("-")) {
				if (lineItemIndent < 0) {
					lineItemIndent = indent;
				}
				if (indent <= lineItemIndent) {
					// New lyric line entry
					inWords = false;
					wordItemIndent = -1;
					currentWord = null;
					currentLine = new YamlLine();
					lines.add(currentLine);
					String rest = trimmed.length() > 1 ? trimmed.substring(1).trim() : "";
					if (!rest.isEmpty()) {
						applyLineField(currentLine, rest);
					}
				} else if (inWords && currentLine != null) {
					// New word entry under currentLine.words
					if (wordItemIndent < 0) {
						wordItemIndent = indent;
					}
					currentWord = new YamlWord();
					currentLine.words.add(currentWord);
					String rest = trimmed.length() > 1 ? trimmed.substring(1).trim() : "";
					if (!rest.isEmpty()) {
						applyWordField(currentWord, rest);
					}
				}
				continue;
			}

			if (inWords && currentWord != null && indent > wordItemIndent) {
				applyWordField(currentWord, trimmed);
			} else if (currentLine != null) {
				if (trimmed.equals("words:")) {
					inWords = true;
					wordItemIndent = -1;
					currentWord = null;
				} else {
					inWords = false;
					currentWord = null;
					applyLineField(currentLine, trimmed);
				}
			}
		}

		if (lines.isEmpty()) return null;

		JSONArray arr = new JSONArray();
		boolean anyWordSync = false;

		for (int li = 0; li < lines.size(); li++) {
			YamlLine yl = lines.get(li);
			long lineStart = yl.startMs >= 0 ? yl.startMs : 0L;
			long nextLineStart = (li + 1 < lines.size() && lines.get(li + 1).startMs >= lineStart)
					? lines.get(li + 1).startMs
					: -1L;
			long lineEnd = yl.endMs >= lineStart
					? yl.endMs
					: (nextLineStart > lineStart ? nextLineStart : lineStart + 3000L);

			try {
				JSONObject lineObj = new JSONObject();
				lineObj.put("timestamp", lineStart);
				lineObj.put("endtime", lineEnd);
				lineObj.put("duration", Math.max(0L, lineEnd - lineStart));
				lineObj.put("background", false);
				lineObj.put("backgroundText", new JSONArray());
				lineObj.put("oppositeTurn", false);

				if (!yl.words.isEmpty()) {
					anyWordSync = true;
					JSONArray wordsArr = new JSONArray();
					for (int wi = 0; wi < yl.words.size(); wi++) {
						YamlWord w = yl.words.get(wi);
						String rawWord = w.rawText != null ? w.rawText : "";
						boolean hadTrailingSpace = !rawWord.isEmpty()
								&& Character.isWhitespace(rawWord.charAt(rawWord.length() - 1));
						String cleanWord = rawWord.trim();
						if (cleanWord.isEmpty()) continue;

						long wStart = w.startMs >= 0 ? w.startMs : lineStart;
						long wEnd;
						if (w.endMs >= wStart) {
							wEnd = w.endMs;
						} else if (wi + 1 < yl.words.size() && yl.words.get(wi + 1).startMs >= wStart) {
							wEnd = yl.words.get(wi + 1).startMs;
						} else {
							wEnd = lineEnd > wStart ? lineEnd : wStart + 500L;
						}

						boolean isLastWord = (wi == yl.words.size() - 1);
						boolean part = !isLastWord && !hadTrailingSpace;

						JSONObject wObj = new JSONObject();
						wObj.put("text", cleanWord);
						wObj.put("timestamp", wStart);
						wObj.put("endtime", wEnd);
						wObj.put("duration", Math.max(0L, wEnd - wStart));
						wObj.put("part", part);
						wordsArr.put(wObj);
					}
					if (wordsArr.length() == 0) continue;
					lineObj.put("text", wordsArr);
				} else {
					String lineText = yl.text != null ? yl.text.trim() : "";
					if (lineText.isEmpty()) continue;
					lineObj.put("text", lineText);
				}

				arr.put(lineObj);
			} catch (Exception ignored) {
			}
		}

		if (arr.length() == 0) return null;
		return new ParsedLyricsFile(arr, anyWordSync);
	}

	private static void applyLineField(YamlLine line, String kv) {
		int colon = kv.indexOf(':');
		if (colon <= 0) return;
		String key = kv.substring(0, colon).trim();
		String val = kv.substring(colon + 1).trim();
		if ("text".equals(key)) {
			line.text = unquoteYamlString(val);
		} else if ("start_ms".equals(key)) {
			line.startMs = parseLongSafe(val, line.startMs);
		} else if ("end_ms".equals(key)) {
			line.endMs = parseLongSafe(val, line.endMs);
		}
	}

	private static void applyWordField(YamlWord word, String kv) {
		int colon = kv.indexOf(':');
		if (colon <= 0) return;
		String key = kv.substring(0, colon).trim();
		String val = kv.substring(colon + 1).trim();
		if ("text".equals(key)) {
			word.rawText = unquoteYamlString(val);
		} else if ("start_ms".equals(key)) {
			word.startMs = parseLongSafe(val, word.startMs);
		} else if ("end_ms".equals(key)) {
			word.endMs = parseLongSafe(val, word.endMs);
		}
	}

	private static String unquoteYamlString(String val) {
		if (val == null || val.isEmpty()) return "";
		if (val.length() >= 2 && val.startsWith("'") && val.endsWith("'")) {
			return val.substring(1, val.length() - 1).replace("''", "'");
		}
		if (val.length() >= 2 && val.startsWith("\"") && val.endsWith("\"")) {
			String inner = val.substring(1, val.length() - 1);
			StringBuilder sb = new StringBuilder(inner.length());
			for (int i = 0; i < inner.length(); i++) {
				char c = inner.charAt(i);
				if (c == '\\' && i + 1 < inner.length()) {
					char next = inner.charAt(++i);
					if (next == 'n') sb.append('\n');
					else if (next == 'r') sb.append('\r');
					else if (next == 't') sb.append('\t');
					else if (next == 'u' && i + 4 < inner.length()) {
						String hex = inner.substring(i + 1, i + 5);
						try {
							sb.append((char) Integer.parseInt(hex, 16));
							i += 4;
						} catch (NumberFormatException ignored) {
							sb.append('u');
						}
					} else sb.append(next);
				} else {
					sb.append(c);
				}
			}
			return sb.toString();
		}
		return val;
	}

	private static long parseLongSafe(String val, long fallback) {
		if (val == null || val.isEmpty()) return fallback;
		try {
			return Math.round(Double.parseDouble(val));
		} catch (NumberFormatException ignored) {
			return fallback;
		}
	}

	private static int countLeadingSpaces(String s) {
		int i = 0;
		while (i < s.length() && s.charAt(i) == ' ') i++;
		return i;
	}

	private static Object requestTagFor(String tag) {
		return (tag == null || tag.isEmpty()) ? "search" : tag;
	}
}
