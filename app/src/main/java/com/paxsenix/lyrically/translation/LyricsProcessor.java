package com.paxsenix.lyrically.translation;

import android.content.Context;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.paxsenix.lyrically.lyrics.model.SyncedLyricLine;
import com.paxsenix.lyrically.lyrics.parser.SyncedLyricsParser;
import com.paxsenix.lyrically.providers.LyricsSerializer;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import com.paxsenix.lyrically.data.cache.TranslationCache;

/**
 * Universal Translation & Romanization processor across ALL lyrics providers.
 *
 * <p>Produces both:
 * <ul>
 *   <li>Processed LRC/ELRC/Unsynced text respecting user preferences for Replace vs Both
 *       (and keeping translation lines Synced even when original lyrics are Syllable-timed).</li>
 *   <li>Apple-compliant TTML with injected {@code <iTunesMetadata>} {@code <translations>}
 *       and syllable-timed {@code <transliterations>} blocks.</li>
 * </ul>
 */
public final class LyricsProcessor {

    private static final String TAG = "Lyrically-Processor";
    private static final Pattern P_TAG_PATTERN = Pattern.compile("<p\\b([^>]*?)(?<!/)>(.*?)</p>", Pattern.DOTALL);
    private static final Pattern ITUNES_KEY_ATTR = Pattern.compile("\\bitunes:key=\"([^\"]+)\"");
    private static final Pattern BEGIN_ATTR = Pattern.compile("\\bbegin=\"([^\"]+)\"");
    private static final Pattern END_ATTR = Pattern.compile("\\bend=\"([^\"]+)\"");
    private static final Pattern EMPTY_TRANSLATIONS_TAG = Pattern.compile("<translations\\b[^>]*/>");
    private static final Pattern TRANSLATIONS_BLOCK = Pattern.compile("<translations\\b[^>]*>.*?</translations>", Pattern.DOTALL);
    private static final Pattern TRANSLITERATIONS_BLOCK = Pattern.compile("<transliterations\\b[^>]*>.*?</transliterations>|<transliterations\\s*/>", Pattern.DOTALL);
    private static final Pattern TRANSLITERATIONS_STRIP_BLOCK = Pattern.compile("[ \\t]*<transliterations\\b[^>]*>.*?</transliterations>[ \\t]*\\r?\\n?|[ \\t]*<transliterations\\s*/>[ \\t]*\\r?\\n?", Pattern.DOTALL);
    private static final Pattern TEXT_TAG_PATTERN = Pattern.compile("(<text\\b[^>]*>)(.*?)(</text>)", Pattern.DOTALL);
    private static final Pattern ITUNES_META_SELF_CLOSE = Pattern.compile("<iTunesMetadata\\b([^>]*)/>");
    private static final Pattern ITUNES_META_CLOSE = Pattern.compile("</iTunesMetadata>");
    private static final Pattern METADATA_CLOSE = Pattern.compile("</metadata>");
    private static final Pattern HEAD_CLOSE = Pattern.compile("</head>");
    private static final Pattern TT_OPEN_END = Pattern.compile("<tt\\b[^>]*>");

    public static final class ProcessedResult {
        @NonNull public final String type;
        @NonNull public final String lrc;
        @NonNull public final String ttml;
        public final boolean modified;

        public ProcessedResult(@NonNull String type, @NonNull String lrc, @NonNull String ttml, boolean modified) {
            this.type = type;
            this.lrc = lrc;
            this.ttml = ttml;
            this.modified = modified;
        }
    }

    private LyricsProcessor() {}

    public static boolean isAnyFeatureEnabled(@Nullable Context ctx) {
        if (ctx == null) return false;
        return AppPreferences.isTranslationEnabled(ctx) || AppPreferences.isRomanizationEnabled(ctx);
    }

    /**
     * Strips any {@code <transliterations>} block from Apple-style TTML XML
     * (used when Romanization is disabled in Settings).
     */
    @NonNull
    public static String stripTransliterations(@Nullable String ttmlXml) {
        if (ttmlXml == null || ttmlXml.isEmpty()) return "";
        if (!ttmlXml.contains("<transliteration")) return ttmlXml;
        return TRANSLITERATIONS_STRIP_BLOCK.matcher(ttmlXml).replaceAll("");
    }

    /**
     * Flattens word-timed {@code <span>} tags inside {@code <transliterations><transliteration><text>}
     * into plain line-level text while preserving {@code <span ttm:role="x-bg">} background vocal spans
     * (so stricter TTML parsers like Gramophone do not fail on per-word spans inside transliterations).
     */
    @NonNull
    public static String flattenTransliterations(@Nullable String ttmlXml) {
        if (ttmlXml == null || ttmlXml.isEmpty()) return "";
        if (!ttmlXml.contains("<transliteration")) return ttmlXml;
        Matcher bm = TRANSLITERATIONS_BLOCK.matcher(ttmlXml);
        StringBuffer out = new StringBuffer(ttmlXml.length());
        while (bm.find()) {
            String block = bm.group(0);
            Matcher tm = TEXT_TAG_PATTERN.matcher(block);
            StringBuffer blockOut = new StringBuffer(block.length());
            while (tm.find()) {
                String open = tm.group(1);
                String inner = tm.group(2) != null ? tm.group(2) : "";
                String close = tm.group(3);
                String flattened = flattenTransliterationTextInner(inner);
                tm.appendReplacement(blockOut, Matcher.quoteReplacement(open + flattened + close));
            }
            tm.appendTail(blockOut);
            bm.appendReplacement(out, Matcher.quoteReplacement(blockOut.toString()));
        }
        bm.appendTail(out);
        return out.toString();
    }

    @NonNull
    private static String flattenTransliterationTextInner(@NonNull String inner) {
        if (!inner.contains("<span")) {
            return inner.replaceAll("[ \\t]{2,}", " ").trim();
        }
        StringBuilder result = new StringBuilder(inner.length());
        StringBuilder plainBuf = new StringBuilder();
        int i = 0;
        int n = inner.length();

        while (i < n) {
            if (inner.startsWith("<span", i) && isTagBoundary(inner, i + 5)) {
                int gt = inner.indexOf('>', i + 5);
                if (gt < 0) {
                    plainBuf.append(inner.substring(i));
                    break;
                }
                String openTag = inner.substring(i, gt + 1);
                boolean isBg = openTag.contains("ttm:role=\"x-bg\"") || openTag.contains("ttm:role='x-bg'");
                if (isBg) {
                    flushPlainSegment(plainBuf, result);
                    int depth = 1;
                    int j = gt + 1;
                    int matchClose = -1;
                    while (j < n && depth > 0) {
                        int nextOpen = findNextSpanOpen(inner, j);
                        int nextClose = inner.indexOf("</span>", j);
                        if (nextClose < 0) break;
                        if (nextOpen >= 0 && nextOpen < nextClose) {
                            depth++;
                            int nestedGt = inner.indexOf('>', nextOpen + 5);
                            j = nestedGt >= 0 ? nestedGt + 1 : n;
                        } else {
                            depth--;
                            if (depth == 0) {
                                matchClose = nextClose;
                                break;
                            }
                            j = nextClose + 7;
                        }
                    }
                    if (matchClose >= 0) {
                        String bgRaw = inner.substring(gt + 1, matchClose);
                        String bgPlain = bgRaw.replaceAll("<[^>]+>", "")
                                .replaceAll("[ \\t]{2,}", " ")
                                .trim();
                        if (!bgPlain.isEmpty()) {
                            result.append("<span ttm:role=\"x-bg\" xmlns=\"http://www.w3.org/ns/ttml\">")
                                    .append(bgPlain)
                                    .append("</span>");
                        }
                        i = matchClose + 7;
                    } else {
                        i = gt + 1;
                    }
                } else {
                    i = gt + 1;
                }
            } else if (inner.startsWith("</span>", i)) {
                i += 7;
            } else {
                plainBuf.append(inner.charAt(i));
                i++;
            }
        }
        flushPlainSegment(plainBuf, result);
        return result.toString();
    }

    private static void flushPlainSegment(@NonNull StringBuilder plainBuf, @NonNull StringBuilder result) {
        if (plainBuf.length() == 0) return;
        String cleaned = plainBuf.toString().replaceAll("[ \\t]{2,}", " ").trim();
        plainBuf.setLength(0);
        if (!cleaned.isEmpty()) {
            result.append(cleaned);
        }
    }

    private static boolean isTagBoundary(@NonNull String s, int idx) {
        if (idx >= s.length()) return true;
        char c = s.charAt(idx);
        return c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == '>' || c == '/';
    }

    private static int findNextSpanOpen(@NonNull String s, int fromIndex) {
        int pos = fromIndex;
        while (pos < s.length()) {
            int idx = s.indexOf("<span", pos);
            if (idx < 0) return -1;
            if (isTagBoundary(s, idx + 5)) return idx;
            pos = idx + 5;
        }
        return -1;
    }

    /**
     * Runs universal translation & romanization synchronously (call off main thread).
     */
    @NonNull
    public static ProcessedResult process(@Nullable Context ctx,
                                          @Nullable String originalType,
                                          @Nullable String rawLrc,
                                          @Nullable String rawTtml) {
        String safeType = originalType != null ? originalType : "";
        String safeLrc = rawLrc != null ? rawLrc : "";
        String safeTtml = rawTtml != null ? rawTtml : "";

        if (ctx == null) {
            return new ProcessedResult(safeType, safeLrc, safeTtml, false);
        }

        boolean wantRom = AppPreferences.isRomanizationEnabled(ctx);
        boolean lineLevelTtmlRom = AppPreferences.isTtmlLineLevelRomanization(ctx);
        if (!wantRom) {
            safeTtml = stripTransliterations(safeTtml);
        } else if (lineLevelTtmlRom) {
            safeTtml = flattenTransliterations(safeTtml);
        }

        if (!isAnyFeatureEnabled(ctx)) {
            boolean modified = !safeTtml.equals(rawTtml != null ? rawTtml : "");
            return new ProcessedResult(safeType, safeLrc, safeTtml, modified);
        }

        boolean wantTrans = AppPreferences.isTranslationEnabled(ctx);
        String transProvider = AppPreferences.getTranslationProvider(ctx);
        String targetLang = AppPreferences.getTargetTranslationLang(ctx);
        String transMode = AppPreferences.getTranslationLrcMode(ctx);
        String aiBaseUrl = AppPreferences.getAiBaseUrl(ctx);
        String aiApiKey = AppPreferences.getAiApiKey(ctx);
        String aiModel = AppPreferences.getAiModel(ctx);
        String aiPrompt = AppPreferences.getAiSystemPrompt(ctx);

        Set<String> romLangs = AppPreferences.getRomanizeLanguages(ctx);
        String romMode = AppPreferences.getRomanizationLrcMode(ctx);
        boolean includeSpeakers = AppPreferences.isIncludeSpeakerLabels(ctx);

        boolean hasJaDict = KuromojiDictionaryManager.isDownloaded(ctx);
        // Cache lookup
        String cacheKey = buildCacheKey(safeType, safeLrc, safeTtml,
                wantTrans, transProvider, aiModel, aiPrompt, targetLang, transMode,
                wantRom, romLangs, romMode, lineLevelTtmlRom, includeSpeakers, hasJaDict);
        String cachedJson = TranslationCache.read(ctx, cacheKey);
        if (cachedJson != null) {
            try {
                JSONObject obj = new JSONObject(cachedJson);
                return new ProcessedResult(
                        obj.optString("type", safeType),
                        obj.optString("lrc", safeLrc),
                        obj.optString("ttml", safeTtml),
                        obj.optBoolean("modified", false));
            } catch (Throwable ignored) {}
        }

        // Parse lines from LRC (or TTML if LRC is empty)
        List<SyncedLyricLine> parsedLines = !safeLrc.trim().isEmpty()
                ? SyncedLyricsParser.parse(safeLrc)
                : SyncedLyricsParser.parseAuto(safeTtml);

        List<SyncedLyricLine> contentLines = new ArrayList<>();
        List<String> plainTexts = new ArrayList<>();
        for (SyncedLyricLine l : parsedLines) {
            if (l == null || l.isDots || l.isCredits) continue;
            String txt = l.text != null ? l.text.trim() : "";
            if (txt.isEmpty()) continue;
            contentLines.add(l);
            plainTexts.add(txt);
        }

        if (contentLines.isEmpty()) {
            return new ProcessedResult(safeType, safeLrc, safeTtml, false);
        }

        boolean isSyllableSource = LyricsFormatUtils.TYPE_SYLLABLE.equalsIgnoreCase(safeType);
        boolean isUnsyncedSource = LyricsFormatUtils.TYPE_UNSYNCED.equalsIgnoreCase(safeType)
                || !SyncedLyricsParser.hasAnyTimedLine(contentLines);

        // 1. Offline Romanization (filtered by user's selected languages)
        List<String> romanizedPlainLines = null;
        OfflineRomanizer.TimedOutput romanizedTimed = null;
        boolean romDegraded = false;
        boolean shouldRom = wantRom && OfflineRomanizer.shouldRomanize(plainTexts, null, romLangs);

        if (shouldRom) {
            List<List<OfflineRomanizer.TimedSpan>> allLineSpans = buildTimedSpansFromLines(contentLines);
            romanizedTimed = OfflineRomanizer.romanizeTimedLines(allLineSpans, null, romLangs);
            if (romanizedTimed != null && !romanizedTimed.lineSpans.isEmpty()) {
                romanizedPlainLines = flattenTimedSpans(romanizedTimed.lineSpans);
            } else {
                // Fallback to Google Translate dt=rm when offline dictionary is not downloaded
                // (e.g. Japanese Kanji without optional Kuromoji dict) or on API < 29.
                GoogleTranslateClient gt = new GoogleTranslateClient();
                GoogleTranslateClient.Result rmRes = gt.translateLines(plainTexts, "en", false, true);
                if (rmRes != null && rmRes.romanizations.size() == plainTexts.size()) {
                    romanizedPlainLines = rmRes.romanizations;
                    if (rmRes.partialFailure) romDegraded = true;
                } else {
                    romDegraded = true;
                    // Offline last-resort: convert any Hiragana/Katakana cleanly
                    List<String> kanaOnly = OfflineRomanizer.romanizeJapaneseKanaFallback(plainTexts);
                    if (!kanaOnly.equals(plainTexts)) {
                        romanizedPlainLines = kanaOnly;
                    }
                }
            }
        }

        // 2. Translation via OpenAI-compatible AI or Google Translate
        List<String> translatedLines = null;
        boolean transFailed = false;
        if (wantTrans) {
            boolean useAi = AppPreferences.TRANSLATION_PROVIDER_OPENAI.equals(transProvider)
                    && !aiBaseUrl.isEmpty() && !aiModel.isEmpty();
            if (useAi) {
                translatedLines = translateViaAi(plainTexts, targetLang, aiBaseUrl, aiApiKey, aiModel, aiPrompt);
                if (translatedLines == null || translatedLines.isEmpty()) {
                    transFailed = true;
                }
            } else {
                GoogleTranslateClient gt = new GoogleTranslateClient();
                GoogleTranslateClient.Result res = gt.translateLines(plainTexts, targetLang, true, false);
                if (res == null || res.translations.isEmpty()) {
                    transFailed = true;
                } else {
                    if (res.partialFailure) {
                        transFailed = true;
                    }
                    String detected = OfflineRomanizer.primarySubtag(res.detectedSourceLang);
                    String targetPrimary = OfflineRomanizer.primarySubtag(targetLang);
                    boolean sameLang = !detected.isEmpty() && detected.equals(targetPrimary);
                    // Only skip when the song is genuinely already in the target language;
                    // mixed-language songs (e.g. English intro + Korean/Japanese chorus) still have
                    // lines that actually translated even if chunk 1 detected the target language.
                    if (!sameLang || hasAnyMeaningfulTranslation(plainTexts, res.translations)) {
                        translatedLines = res.translations;
                    }
                }
            }
        }

        boolean didTrans = translatedLines != null && !translatedLines.isEmpty();
        boolean didRom = romanizedPlainLines != null && !romanizedPlainLines.isEmpty();

        if (!didTrans && !didRom) {
            boolean modified = !safeTtml.equals(rawTtml != null ? rawTtml : "");
            return new ProcessedResult(safeType, safeLrc, safeTtml, modified);
        }

        // 3. Build processed LRC obeying Replace vs Both rules
        String outType = safeType;
        String outLrc = safeLrc;
        if (!safeLrc.trim().isEmpty()) {
            boolean transReplace = didTrans && AppPreferences.LRC_MODE_REPLACE.equals(transMode);
            boolean romReplace = didRom && AppPreferences.LRC_MODE_REPLACE.equals(romMode);

            StringBuilder lrcSb = new StringBuilder();
            int offsetMs = LyricsFormatUtils.extractOffsetMs(safeLrc);
            if (offsetMs != 0 && !isUnsyncedSource) {
                lrcSb.append(LyricsFormatUtils.formatOffsetTag(offsetMs)).append('\n');
            }

            boolean keptAnySyllable = false;
            for (int i = 0; i < contentLines.size(); i++) {
                SyncedLyricLine line = contentLines.get(i);
                String origPlain = plainTexts.get(i);
                String romLine = (didRom && i < romanizedPlainLines.size()) ? romanizedPlainLines.get(i) : "";
                String transLine = (didTrans && i < translatedLines.size()) ? translatedLines.get(i) : "";
                boolean romDiffers = !romLine.trim().isEmpty() && !romLine.trim().equalsIgnoreCase(origPlain);
                boolean transDiffers = !transLine.trim().isEmpty() && !transLine.trim().equalsIgnoreCase(origPlain);

                String lineStamp = (!isUnsyncedSource && line.isTimed())
                        ? ("[" + LyricsSerializer.formatTimestamp(line.startMs) + "]")
                        : "";

                if (transReplace && !romReplace) {
                    // Translation replaces original (Synced for timed, plain for unsynced)
                    String primary = transDiffers ? transLine.trim() : origPlain;
                    lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(primary).append('\n');
                    if (didRom && romDiffers) {
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(romLine.trim()).append('\n');
                    }
                } else if (romReplace && !transReplace) {
                    // Romanization replaces original (preserving syllable timing if original is Syllable!)
                    if (isSyllableSource && line.hasWordTiming() && romanizedTimed != null && i < romanizedTimed.lineSpans.size()) {
                        appendSyllableSpansLine(lrcSb, line, romanizedTimed.lineSpans.get(i), includeSpeakers);
                        keptAnySyllable = true;
                    } else {
                        String primary = romDiffers ? romLine.trim() : origPlain;
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(primary).append('\n');
                    }
                    if (didTrans && transDiffers) {
                        // Translation MUST be Synced (never syllable) even when original is Syllable
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(transLine.trim()).append('\n');
                    }
                } else if (transReplace && romReplace) {
                    // Both enabled & both set to Replace -> show romanization (keeping syllable timing if available) + translation (synced)
                    if (romDiffers) {
                        if (isSyllableSource && line.hasWordTiming() && romanizedTimed != null && i < romanizedTimed.lineSpans.size()) {
                            appendSyllableSpansLine(lrcSb, line, romanizedTimed.lineSpans.get(i), includeSpeakers);
                            keptAnySyllable = true;
                        } else {
                            lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(romLine.trim()).append('\n');
                        }
                    }
                    String tr = transDiffers ? transLine.trim() : origPlain;
                    lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(tr).append('\n');
                } else {
                    // Both mode: keep original line (preserving syllable timing if Syllable)
                    if (isSyllableSource && line.hasWordTiming()) {
                        appendOriginalSyllableLine(lrcSb, line, includeSpeakers);
                        keptAnySyllable = true;
                    } else {
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(origPlain).append('\n');
                    }
                    if (didRom && romDiffers) {
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(romLine.trim()).append('\n');
                    }
                    if (didTrans && transDiffers) {
                        // Translation is always plain Synced (never syllable-timed)
                        lrcSb.append(lineStamp).append(lineStamp.isEmpty() ? "" : " ").append(transLine.trim()).append('\n');
                    }
                }

                // Preserve background vocal [bg: ...] lines when present on the source line
                if (!isUnsyncedSource && line.backgroundWords != null && !line.backgroundWords.isEmpty()) {
                    appendBackgroundVocalLine(lrcSb, line);
                }
            }

            outLrc = lrcSb.toString().trim();
            if (isUnsyncedSource) {
                outType = LyricsFormatUtils.TYPE_UNSYNCED;
            } else if (isSyllableSource && !keptAnySyllable) {
                outType = LyricsFormatUtils.TYPE_SYNCED;
            } else {
                outType = safeType;
            }
        }

        // 4. Build/Enrich universal Apple-style TTML with <translations> & <transliterations>
        String baseTtml = !safeTtml.trim().isEmpty()
                ? safeTtml
                : LyricsSerializer.buildTtmlFromLrc(safeLrc, safeType);
        String outTtml = baseTtml;
        if (!baseTtml.trim().isEmpty()) {
            // If TTML already exists, derive timed spans from TTML itself so exact word begin/end gaps are preserved
            OfflineRomanizer.TimedOutput ttmlRomOutput = romanizedTimed;
            boolean alreadyHasTranslit = baseTtml.contains("<transliteration");
            if (didRom && !alreadyHasTranslit && !safeTtml.trim().isEmpty()) {
                List<SyncedLyricLine> ttmlLines = SyncedLyricsParser.parseTtml(safeTtml);
                if (!ttmlLines.isEmpty()) {
                    OfflineRomanizer.TimedOutput fromTtml = OfflineRomanizer.romanizeTimedLines(
                            buildTimedSpansFromLines(ttmlLines), null, romLangs);
                    if (fromTtml != null && !fromTtml.lineSpans.isEmpty()) {
                        ttmlRomOutput = fromTtml;
                    }
                }
            }
            outTtml = injectIntoTtml(baseTtml,
                    didTrans ? translatedLines : null, targetLang,
                    (didRom && !alreadyHasTranslit) ? ttmlRomOutput : null,
                    (didRom && !alreadyHasTranslit) ? romanizedPlainLines : null,
                    lineLevelTtmlRom);
            if (wantRom && lineLevelTtmlRom) {
                outTtml = flattenTransliterations(outTtml);
            }
        }

        ProcessedResult result = new ProcessedResult(outType, outLrc, outTtml, true);
        // Never cache when a requested translation/romanization failed or only partially succeeded,
        // otherwise a single transient HTTP 429 / timeout poisons the cache permanently.
        if (!transFailed && !romDegraded) {
            try {
                JSONObject cacheObj = new JSONObject();
                cacheObj.put("type", result.type);
                cacheObj.put("lrc", result.lrc);
                cacheObj.put("ttml", result.ttml);
                cacheObj.put("modified", result.modified);
                TranslationCache.write(ctx, cacheKey, cacheObj.toString());
            } catch (Throwable ignored) {}
        }
        return result;
    }

    private static void appendOriginalSyllableLine(@NonNull StringBuilder sb,
                                                   @NonNull SyncedLyricLine line,
                                                   boolean includeSpeakers) {
        sb.append('[').append(LyricsSerializer.formatTimestamp(line.startMs)).append(']');
        if (includeSpeakers) {
            String agent = (line.agent != null && !line.agent.trim().isEmpty()) ? line.agent.trim() : "v1";
            sb.append(agent).append(": ");
        }
        long lastEnd = line.startMs;
        for (int wi = 0; wi < line.words.size(); wi++) {
            SyncedLyricLine.Word w = line.words.get(wi);
            if (w == null || w.text == null || w.text.isEmpty()) continue;
            long ws = Math.max(0L, w.startMs);
            long we = w.endMs > ws ? w.endMs : ws;
            lastEnd = Math.max(lastEnd, we);
            sb.append('<').append(LyricsSerializer.formatTimestamp(ws)).append('>').append(w.text);
        }
        sb.append('<').append(LyricsSerializer.formatTimestamp(Math.max(lastEnd, line.endMs))).append(">\n");
    }

    private static void appendBackgroundVocalLine(@NonNull StringBuilder sb,
                                                  @NonNull SyncedLyricLine line) {
        StringBuilder bg = new StringBuilder();
        long lastEnd = line.startMs;
        boolean anyTimed = false;
        for (SyncedLyricLine.Word w : line.backgroundWords) {
            if (w == null || w.text == null || w.text.isEmpty()) continue;
            if (w.timed && w.startMs >= 0) {
                anyTimed = true;
                long ws = Math.max(0L, w.startMs);
                long we = w.endMs > ws ? w.endMs : ws;
                lastEnd = Math.max(lastEnd, we);
                bg.append('<').append(LyricsSerializer.formatTimestamp(ws)).append('>').append(w.text);
            } else {
                bg.append(w.text);
            }
        }
        String bgStr = bg.toString().trim();
        if (bgStr.isEmpty()) return;
        sb.append("[bg: ").append(bgStr);
        if (anyTimed) {
            sb.append('<').append(LyricsSerializer.formatTimestamp(lastEnd)).append('>');
        }
        sb.append("]\n");
    }

    private static void appendSyllableSpansLine(@NonNull StringBuilder sb,
                                                @NonNull SyncedLyricLine line,
                                                @NonNull List<OfflineRomanizer.TimedSpan> spans,
                                                boolean includeSpeakers) {
        sb.append('[').append(LyricsSerializer.formatTimestamp(line.startMs)).append(']');
        if (includeSpeakers) {
            String agent = (line.agent != null && !line.agent.trim().isEmpty()) ? line.agent.trim() : "v1";
            sb.append(agent).append(": ");
        }
        long lastEnd = line.startMs;
        for (int si = 0; si < spans.size(); si++) {
            OfflineRomanizer.TimedSpan sp = spans.get(si);
            if (sp.text.trim().isEmpty()) continue;
            long ws = parseDurationToMs(sp.begin, line.startMs);
            long we = parseDurationToMs(sp.end, ws);
            lastEnd = Math.max(lastEnd, we);
            sb.append('<').append(LyricsSerializer.formatTimestamp(ws)).append('>')
                    .append(sp.text.trim());
            if (si + 1 < spans.size()) sb.append(' ');
        }
        sb.append('<').append(LyricsSerializer.formatTimestamp(Math.max(lastEnd, line.endMs))).append(">\n");
    }

    @NonNull
    private static List<List<OfflineRomanizer.TimedSpan>> buildTimedSpansFromLines(@NonNull List<SyncedLyricLine> lines) {
        List<List<OfflineRomanizer.TimedSpan>> result = new ArrayList<>(lines.size());
        for (SyncedLyricLine line : lines) {
            List<OfflineRomanizer.TimedSpan> spans = new ArrayList<>();
            if (line.hasWordTiming() && line.words != null && !line.words.isEmpty()) {
                for (int i = 0; i < line.words.size(); i++) {
                    SyncedLyricLine.Word w = line.words.get(i);
                    if (w == null || w.text == null || w.text.trim().isEmpty()) continue;
                    boolean spaceBefore = i > 0 && !line.words.get(i - 1).part;
                    String begin = w.startMs >= 0 ? LyricsSerializer.formatDuration(w.startMs) : "";
                    String end = w.endMs >= 0 ? LyricsSerializer.formatDuration(w.endMs) : "";
                    spans.add(new OfflineRomanizer.TimedSpan(w.text.trim(), begin, end, false, spaceBefore));
                }
            }
            if (spans.isEmpty()) {
                String begin = line.startMs >= 0 ? LyricsSerializer.formatDuration(line.startMs) : "";
                String end = line.endMs >= 0 ? LyricsSerializer.formatDuration(line.endMs) : "";
                spans.add(new OfflineRomanizer.TimedSpan(line.text != null ? line.text.trim() : "", begin, end, false, false));
            }
            result.add(spans);
        }
        return result;
    }

    @NonNull
    private static List<String> flattenTimedSpans(@NonNull List<List<OfflineRomanizer.TimedSpan>> allLineSpans) {
        List<String> out = new ArrayList<>(allLineSpans.size());
        for (List<OfflineRomanizer.TimedSpan> spans : allLineSpans) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < spans.size(); i++) {
                String t = spans.get(i).text.trim();
                if (t.isEmpty()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(t);
            }
            out.add(sb.toString());
        }
        return out;
    }

    /**
     * Surgically injects Apple-spec {@code <translations>} and {@code <transliterations>}
     * inside {@code <iTunesMetadata xmlns="http://music.apple.com/lyric-ttml-internal">}
     * without running DOM/Xalan serialization (which mangles namespaces with ns0: prefixes
     * and breaks inline {@code <p>} layout).
     */
    @NonNull
    private static String injectIntoTtml(@NonNull String ttmlXml,
                                         @Nullable List<String> translatedLines,
                                         @NonNull String targetLang,
                                         @Nullable OfflineRomanizer.TimedOutput romOutput,
                                         @Nullable List<String> fallbackRomLines,
                                         boolean lineLevelTranslit) {
        try {
            String normalized = LyricsSerializer.normalizeAppleTtml(ttmlXml);

            // 1. Collect (or assign) itunes:key="L..." + begin/end for every non-empty <p>
            List<String> pKeys = new ArrayList<>();
            List<String> pBegins = new ArrayList<>();
            List<String> pEnds = new ArrayList<>();

            Matcher pm = P_TAG_PATTERN.matcher(normalized);
            StringBuffer pOut = new StringBuffer(normalized.length() + 256);
            int keyCounter = 0;
            while (pm.find()) {
                String attrs = pm.group(1) != null ? pm.group(1) : "";
                String inner = pm.group(2) != null ? pm.group(2) : "";
                String plain = inner.replaceAll("<[^>]+>", "").trim();
                if (plain.isEmpty()) {
                    pm.appendReplacement(pOut, Matcher.quoteReplacement(pm.group(0)));
                    continue;
                }
                keyCounter++;
                Matcher km = ITUNES_KEY_ATTR.matcher(attrs);
                String key;
                String newAttrs = attrs;
                if (km.find()) {
                    key = km.group(1);
                } else {
                    key = "L" + keyCounter;
                    newAttrs = attrs + " itunes:key=\"" + key + "\"";
                }
                Matcher bm = BEGIN_ATTR.matcher(attrs);
                Matcher em = END_ATTR.matcher(attrs);
                pKeys.add(key);
                pBegins.add(bm.find() ? bm.group(1) : "");
                pEnds.add(em.find() ? em.group(1) : "");

                pm.appendReplacement(pOut, Matcher.quoteReplacement("<p" + newAttrs + ">" + inner + "</p>"));
            }
            pm.appendTail(pOut);
            if (pKeys.isEmpty()) return normalized;

            String working = pOut.toString();

            // Ensure xmlns:itunes is declared on <tt> whenever itunes:key is used
            if (working.contains("itunes:key=") && !working.contains("xmlns:itunes=")) {
                Matcher ttOpen = TT_OPEN_END.matcher(working);
                if (ttOpen.find()) {
                    String openTag = ttOpen.group(0);
                    String patched = openTag.substring(0, openTag.length() - 1)
                            + " xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\">";
                    working = ttOpen.replaceFirst(Matcher.quoteReplacement(patched));
                }
            }

            // 2. Build clean Apple-spec <translations> XML block
            String translationsXml = null;
            if (translatedLines != null && !translatedLines.isEmpty()) {
                StringBuilder tb = new StringBuilder();
                tb.append("<translations>\n");
                tb.append("          <translation type=\"subtitle\" xml:lang=\"")
                        .append(escapeXmlAttr(targetLang)).append("\">\n");
                int n = Math.min(pKeys.size(), translatedLines.size());
                for (int i = 0; i < n; i++) {
                    tb.append("            <text for=\"").append(escapeXmlAttr(pKeys.get(i))).append("\">")
                            .append(escapeXmlText(translatedLines.get(i)))
                            .append("</text>\n");
                }
                tb.append("          </translation>\n");
                tb.append("        </translations>");
                translationsXml = tb.toString();
            }

            // 3. Build clean Apple-spec <transliterations> XML block
            String translitsXml = null;
            if (romOutput != null && !romOutput.lineSpans.isEmpty()) {
                StringBuilder rb = new StringBuilder();
                rb.append("<transliterations>\n");
                rb.append("          <transliteration xml:lang=\"")
                        .append(escapeXmlAttr(romOutput.translitLangTag)).append("\">\n");
                int n = Math.min(pKeys.size(), romOutput.lineSpans.size());
                for (int i = 0; i < n; i++) {
                    List<OfflineRomanizer.TimedSpan> spans = romOutput.lineSpans.get(i);
                    List<OfflineRomanizer.TimedSpan> nonEmpty = new ArrayList<>();
                    for (OfflineRomanizer.TimedSpan sp : spans) {
                        if (sp != null && !sp.text.trim().isEmpty()) nonEmpty.add(sp);
                    }
                    if (nonEmpty.isEmpty()) continue;
                    rb.append("            <text for=\"").append(escapeXmlAttr(pKeys.get(i))).append("\">");
                    if (lineLevelTranslit) {
                        StringBuilder linePlain = new StringBuilder();
                        for (int si = 0; si < nonEmpty.size(); si++) {
                            if (si > 0) linePlain.append(' ');
                            linePlain.append(nonEmpty.get(si).text.trim());
                        }
                        rb.append(escapeXmlText(linePlain.toString()));
                    } else {
                        for (int si = 0; si < nonEmpty.size(); si++) {
                            OfflineRomanizer.TimedSpan sp = nonEmpty.get(si);
                            if (si > 0) rb.append(' ');
                            String begin = !sp.begin.isEmpty() ? sp.begin : pBegins.get(i);
                            String end = !sp.end.isEmpty() ? sp.end : pEnds.get(i);
                            rb.append("<span");
                            if (!begin.isEmpty()) rb.append(" begin=\"").append(escapeXmlAttr(begin)).append('"');
                            if (!end.isEmpty()) rb.append(" end=\"").append(escapeXmlAttr(end)).append('"');
                            rb.append(" xmlns=\"http://www.w3.org/ns/ttml\">")
                                    .append(escapeXmlText(sp.text.trim()))
                                    .append("</span>");
                        }
                    }
                    rb.append("</text>\n");
                }
                rb.append("          </transliteration>\n");
                rb.append("        </transliterations>");
                translitsXml = rb.toString();
            } else if (fallbackRomLines != null && !fallbackRomLines.isEmpty()) {
                StringBuilder rb = new StringBuilder();
                rb.append("<transliterations>\n");
                rb.append("          <transliteration xml:lang=\"und-Latn\">\n");
                int n = Math.min(pKeys.size(), fallbackRomLines.size());
                for (int i = 0; i < n; i++) {
                    rb.append("            <text for=\"").append(escapeXmlAttr(pKeys.get(i))).append("\">")
                            .append(escapeXmlText(fallbackRomLines.get(i)))
                            .append("</text>\n");
                }
                rb.append("          </transliteration>\n");
                rb.append("        </transliterations>");
                translitsXml = rb.toString();
            }

            // 4. Ensure <iTunesMetadata> exists and splice blocks cleanly without touching <body>
            working = ensureITunesMetadataContainer(working);

            if (translationsXml != null) {
                if (TRANSLATIONS_BLOCK.matcher(working).find()) {
                    working = TRANSLATIONS_BLOCK.matcher(working).replaceFirst(Matcher.quoteReplacement(translationsXml));
                } else if (EMPTY_TRANSLATIONS_TAG.matcher(working).find()) {
                    working = EMPTY_TRANSLATIONS_TAG.matcher(working).replaceFirst(Matcher.quoteReplacement(translationsXml));
                } else {
                    working = ITUNES_META_CLOSE.matcher(working).replaceFirst(
                            Matcher.quoteReplacement("        " + translationsXml + "\n      </iTunesMetadata>"));
                }
            }

            if (translitsXml != null) {
                if (TRANSLITERATIONS_BLOCK.matcher(working).find()) {
                    working = TRANSLITERATIONS_BLOCK.matcher(working).replaceFirst(Matcher.quoteReplacement(translitsXml));
                } else {
                    working = ITUNES_META_CLOSE.matcher(working).replaceFirst(
                            Matcher.quoteReplacement("        " + translitsXml + "\n      </iTunesMetadata>"));
                }
            }

            return working;
        } catch (Throwable t) {
            Log.w(TAG, "Failed injecting translation/romanization into TTML", t);
            return LyricsSerializer.normalizeAppleTtml(ttmlXml);
        }
    }

    @NonNull
    private static String ensureITunesMetadataContainer(@NonNull String xml) {
        if (ITUNES_META_CLOSE.matcher(xml).find()) {
            return xml;
        }
        Matcher selfClose = ITUNES_META_SELF_CLOSE.matcher(xml);
        if (selfClose.find()) {
            String attrs = selfClose.group(1) != null ? selfClose.group(1) : "";
            return selfClose.replaceFirst(Matcher.quoteReplacement(
                    "<iTunesMetadata" + attrs + ">\n      </iTunesMetadata>"));
        }
        String freshMeta = "      <iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">\n"
                + "        <translations/>\n"
                + "      </iTunesMetadata>\n";
        if (METADATA_CLOSE.matcher(xml).find()) {
            return METADATA_CLOSE.matcher(xml).replaceFirst(Matcher.quoteReplacement(freshMeta + "    </metadata>"));
        }
        if (HEAD_CLOSE.matcher(xml).find()) {
            return HEAD_CLOSE.matcher(xml).replaceFirst(Matcher.quoteReplacement(
                    "    <metadata>\n" + freshMeta + "    </metadata>\n  </head>"));
        }
        Matcher ttOpen = TT_OPEN_END.matcher(xml);
        if (ttOpen.find()) {
            return ttOpen.replaceFirst(Matcher.quoteReplacement(
                    ttOpen.group(0) + "\n  <head>\n    <metadata>\n" + freshMeta + "    </metadata>\n  </head>"));
        }
        return xml;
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

    private static long parseDurationToMs(String raw, long fallback) {
        if (raw == null || raw.trim().isEmpty()) return fallback;
        try {
            String s = raw.trim();
            if (s.endsWith("s")) s = s.substring(0, s.length() - 1);
            String[] parts = s.split(":");
            if (parts.length == 3) {
                return Long.parseLong(parts[0]) * 3_600_000L
                        + Long.parseLong(parts[1]) * 60_000L
                        + Math.round(Double.parseDouble(parts[2]) * 1000.0);
            } else if (parts.length == 2) {
                return Long.parseLong(parts[0]) * 60_000L
                        + Math.round(Double.parseDouble(parts[1]) * 1000.0);
            } else if (parts.length == 1) {
                return Math.round(Double.parseDouble(parts[0]) * 1000.0);
            }
        } catch (Throwable ignored) {}
        return fallback;
    }

    @Nullable
    private static List<String> translateViaAi(@NonNull List<String> plainTexts,
                                               @NonNull String targetLang,
                                               @NonNull String baseUrl,
                                               @NonNull String apiKey,
                                               @NonNull String model,
                                               @NonNull String systemPromptTemplate) {
        String targetDisplay = getLanguageDisplayName(targetLang);
        String sysPrompt = systemPromptTemplate.replace("{target_language}", targetDisplay);
        StringBuilder userPrompt = new StringBuilder(plainTexts.size() * 32);
        userPrompt.append("Translate the following song lyrics into ").append(targetDisplay)
                .append(". Return exactly ").append(plainTexts.size())
                .append(" lines, one translation per input line, in the same order. ")
                .append("Do not number the lines, do not add explanations.\n\n");
        for (int i = 0; i < plainTexts.size(); i++) {
            userPrompt.append(i + 1).append(". ").append(plainTexts.get(i)).append('\n');
        }
        OpenAiClient client = new OpenAiClient(baseUrl, apiKey, model);
        String resp = client.chat(sysPrompt, userPrompt.toString());
        if (resp == null || resp.trim().isEmpty()) return null;

        String[] raw = resp.split("\\r?\\n");
        List<String> out = new ArrayList<>(raw.length);
        for (String s : raw) {
            String trimmed = s.trim();
            if (trimmed.isEmpty()) continue;
            trimmed = trimmed.replaceFirst("^\\s*\\d+\\s*[\\.\\)\\-:]\\s*", "");
            out.add(trimmed);
        }
        return out.isEmpty() ? null : out;
    }

    /**
     * Generates line-aligned romanizations for {@code LyricsViewActivity} (call off main thread).
     * Reuses {@link OfflineRomanizer} + Google Translate {@code dt=rm} fallback and caches results.
     */
    public static final class ViewerRomanization {
        @NonNull public final List<String> plainLines;
        @NonNull public final List<List<SyncedLyricLine.Word>> leadPronWords;
        @NonNull public final List<List<SyncedLyricLine.Word>> bgPronWords;

        public ViewerRomanization(@NonNull List<String> plainLines,
                                  @NonNull List<List<SyncedLyricLine.Word>> leadPronWords,
                                  @NonNull List<List<SyncedLyricLine.Word>> bgPronWords) {
            this.plainLines = plainLines;
            this.leadPronWords = leadPronWords;
            this.bgPronWords = bgPronWords;
        }
    }

    /**
     * Generates syllable/word-timed pronunciation words (and line-level fallback text) for
     * {@code LyricsViewActivity} across all providers (call off main thread).
     *
     * <p>When lines have per-word timing and offline romanization succeeds (Korean, Japanese Kana /
     * Kuromoji Kanji, Chinese on API 29+, Cyrillic, Greek, Arabic, Thai, Hindi, etc.), returns
     * word-aligned {@link SyncedLyricLine.Word} lists for both lead and background vocals so
     * {@code SyncedLyricsAdapter} sweeps pronunciation word-by-word just like Apple Music.
     * Falls back cleanly to line-level romanization when offline word timing is unavailable.
     */
    @Nullable
    public static ViewerRomanization romanizeSyncedLinesForViewer(@Nullable Context ctx,
                                                                  @NonNull List<SyncedLyricLine> targetLines) {
        if (ctx == null || targetLines.isEmpty()) return null;
        int count = targetLines.size();
        List<String> plainTexts = new ArrayList<>(count);
        for (SyncedLyricLine l : targetLines) {
            plainTexts.add(l != null && l.text != null ? l.text.trim() : "");
        }
        Set<String> romLangs = AppPreferences.getRomanizeLanguages(ctx);
        if (!OfflineRomanizer.shouldRomanize(plainTexts, null, romLangs)) {
            return null;
        }

        List<List<OfflineRomanizer.TimedSpan>> leadSpans = buildTimedSpansFromLines(targetLines);
        OfflineRomanizer.TimedOutput offlineLead = OfflineRomanizer.romanizeTimedLines(leadSpans, null, romLangs);
        if (offlineLead != null && offlineLead.lineSpans.size() == count) {
            List<String> romPlain = flattenTimedSpans(offlineLead.lineSpans);
            List<List<SyncedLyricLine.Word>> leadPron = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                SyncedLyricLine line = targetLines.get(i);
                List<OfflineRomanizer.TimedSpan> spans = offlineLead.lineSpans.get(i);
                if (line != null && line.hasWordTiming() && spans != null && !spans.isEmpty()) {
                    leadPron.add(timedSpansToPronunciationWords(spans, line.startMs));
                } else {
                    leadPron.add(Collections.emptyList());
                }
            }

            List<List<SyncedLyricLine.Word>> bgPron = new ArrayList<>(count);
            boolean anyBgTimed = false;
            List<List<OfflineRomanizer.TimedSpan>> bgSpans = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                SyncedLyricLine line = targetLines.get(i);
                List<OfflineRomanizer.TimedSpan> sp = buildTimedSpansFromWordList(
                        line != null ? line.backgroundWords : null);
                if (!sp.isEmpty()) anyBgTimed = true;
                bgSpans.add(sp);
            }
            if (anyBgTimed) {
                String leadLangHint = OfflineRomanizer.primarySubtag(offlineLead.translitLangTag);
                OfflineRomanizer.TimedOutput offlineBg = OfflineRomanizer.romanizeTimedLines(
                        bgSpans, leadLangHint.isEmpty() ? null : leadLangHint, romLangs);
                for (int i = 0; i < count; i++) {
                    SyncedLyricLine line = targetLines.get(i);
                    List<OfflineRomanizer.TimedSpan> spans = (offlineBg != null && i < offlineBg.lineSpans.size())
                            ? offlineBg.lineSpans.get(i) : null;
                    if (line != null && spans != null && !spans.isEmpty()) {
                        bgPron.add(timedSpansToPronunciationWords(spans, line.startMs));
                    } else {
                        bgPron.add(Collections.emptyList());
                    }
                }
            } else {
                for (int i = 0; i < count; i++) {
                    bgPron.add(Collections.emptyList());
                }
            }
            return new ViewerRomanization(romPlain, leadPron, bgPron);
        }

        // Line-level fallback (e.g. Google Translate dt=rm when Kuromoji dict isn't downloaded)
        List<String> fallbackPlain = romanizeLinesForViewer(ctx, plainTexts);
        if (fallbackPlain == null || fallbackPlain.isEmpty()) return null;
        List<List<SyncedLyricLine.Word>> empty = new ArrayList<>(count);
        for (int i = 0; i < count; i++) empty.add(Collections.emptyList());
        return new ViewerRomanization(fallbackPlain, empty, empty);
    }

    @NonNull
    private static List<OfflineRomanizer.TimedSpan> buildTimedSpansFromWordList(
            @Nullable List<SyncedLyricLine.Word> words) {
        List<OfflineRomanizer.TimedSpan> spans = new ArrayList<>();
        if (words == null || words.isEmpty()) return spans;
        boolean hasTimed = false;
        for (SyncedLyricLine.Word w : words) {
            if (w != null && w.timed && w.startMs >= 0 && w.endMs > w.startMs) {
                hasTimed = true;
                break;
            }
        }
        if (!hasTimed) return spans;
        for (int i = 0; i < words.size(); i++) {
            SyncedLyricLine.Word w = words.get(i);
            if (w == null || w.text == null || w.text.trim().isEmpty()) continue;
            boolean spaceBefore = i > 0 && !words.get(i - 1).part;
            String begin = w.startMs >= 0 ? LyricsSerializer.formatDuration(w.startMs) : "";
            String end = w.endMs >= 0 ? LyricsSerializer.formatDuration(w.endMs) : "";
            spans.add(new OfflineRomanizer.TimedSpan(w.text.trim(), begin, end, true, spaceBefore));
        }
        return spans;
    }

    @NonNull
    private static List<SyncedLyricLine.Word> timedSpansToPronunciationWords(
            @NonNull List<OfflineRomanizer.TimedSpan> spans, long lineStartMs) {
        List<SyncedLyricLine.Word> out = new ArrayList<>(spans.size());
        for (int i = 0; i < spans.size(); i++) {
            OfflineRomanizer.TimedSpan sp = spans.get(i);
            String text = sp.text != null ? sp.text.trim() : "";
            if (text.isEmpty()) continue;
            long ws = parseDurationToMs(sp.begin, lineStartMs);
            long we = parseDurationToMs(sp.end, ws);
            OfflineRomanizer.TimedSpan next = (i + 1 < spans.size()) ? spans.get(i + 1) : null;
            String nextText = (next != null && next.text != null) ? next.text.trim() : "";
            boolean joined = next != null && !next.spaceBefore;
            boolean needSpace = next != null && (next.spaceBefore
                    || (endsWithWordChar(text) && startsWithWordChar(nextText)));
            SyncedLyricLine.Word pw = new SyncedLyricLine.Word(ws, needSpace ? (text + " ") : text);
            pw.endMs = we;
            pw.timed = (ws >= 0 && we > ws);
            pw.part = joined && !needSpace;
            out.add(pw);
        }
        return out;
    }

    private static boolean endsWithWordChar(String s) {
        if (s == null || s.isEmpty()) return false;
        return Character.isLetterOrDigit(s.charAt(s.length() - 1));
    }

    private static boolean startsWithWordChar(String s) {
        if (s == null || s.isEmpty()) return false;
        return Character.isLetterOrDigit(s.charAt(0));
    }

    @Nullable
    public static List<String> romanizeLinesForViewer(@Nullable Context ctx, @NonNull List<String> plainTexts) {
        if (ctx == null || plainTexts.isEmpty()) return null;
        Set<String> romLangs = AppPreferences.getRomanizeLanguages(ctx);
        if (!OfflineRomanizer.shouldRomanize(plainTexts, null, romLangs)) {
            return null;
        }
        List<String> sortedRom = new ArrayList<>(romLangs);
        Collections.sort(sortedRom);
        boolean hasJaDict = KuromojiDictionaryManager.isDownloaded(ctx);
        String cacheKey = "viewer_rom_v2|" + hasJaDict + "|" + sortedRom + "|" + plainTexts.hashCode() + "|" + plainTexts.size();
        List<String> cached = readStringListCache(ctx, cacheKey, plainTexts.size());
        if (cached != null) return cached;

        List<List<OfflineRomanizer.TimedSpan>> lineSpans = new ArrayList<>(plainTexts.size());
        for (String line : plainTexts) {
            List<OfflineRomanizer.TimedSpan> sp = new ArrayList<>(1);
            sp.add(new OfflineRomanizer.TimedSpan(line != null ? line : "", "", "", false, false));
            lineSpans.add(sp);
        }
        List<String> result = null;
        boolean partialRomFailure = false;
        OfflineRomanizer.TimedOutput offline = OfflineRomanizer.romanizeTimedLines(lineSpans, null, romLangs);
        if (offline != null && offline.lineSpans.size() == plainTexts.size()) {
            result = flattenTimedSpans(offline.lineSpans);
        } else {
            GoogleTranslateClient gt = new GoogleTranslateClient();
            GoogleTranslateClient.Result rmRes = gt.translateLines(plainTexts, "en", false, true);
            if (rmRes != null && rmRes.romanizations.size() == plainTexts.size()) {
                result = rmRes.romanizations;
                partialRomFailure = rmRes.partialFailure;
            }
        }
        if (result != null && result.size() == plainTexts.size()) {
            if (!partialRomFailure) {
                writeStringListCache(ctx, cacheKey, result);
            }
            return result;
        }
        return null;
    }

    /**
     * Generates line-aligned translations for {@code LyricsViewActivity} (call off main thread).
     * Respects user's configured engine (Google or OpenAI-compatible AI) and target language, with caching.
     */
    @Nullable
    public static List<String> translateLinesForViewer(@Nullable Context ctx, @NonNull List<String> plainTexts) {
        if (ctx == null || plainTexts.isEmpty()) return null;
        String transProvider = AppPreferences.getTranslationProvider(ctx);
        String targetLang = AppPreferences.getTargetTranslationLang(ctx);
        String aiBaseUrl = AppPreferences.getAiBaseUrl(ctx);
        String aiApiKey = AppPreferences.getAiApiKey(ctx);
        String aiModel = AppPreferences.getAiModel(ctx);
        String aiPrompt = AppPreferences.getAiSystemPrompt(ctx);

        boolean useAi = AppPreferences.TRANSLATION_PROVIDER_OPENAI.equals(transProvider)
                && !aiBaseUrl.isEmpty() && !aiModel.isEmpty();
        String enginePart = useAi ? ("ai|" + aiModel + "|" + aiPrompt.hashCode()) : "g";
        String cacheKey = "viewer_tr_v2|" + enginePart + "|" + targetLang + "|"
                + plainTexts.hashCode() + "|" + plainTexts.size();
        List<String> cached = readStringListCache(ctx, cacheKey, plainTexts.size());
        if (cached != null) return cached;

        List<String> translated = null;
        boolean partialFailure = false;
        if (useAi) {
            translated = translateViaAi(plainTexts, targetLang, aiBaseUrl, aiApiKey, aiModel, aiPrompt);
        } else {
            GoogleTranslateClient gt = new GoogleTranslateClient();
            GoogleTranslateClient.Result res = gt.translateLines(plainTexts, targetLang, true, false);
            if (res != null && !res.translations.isEmpty()) {
                partialFailure = res.partialFailure;
                String detected = OfflineRomanizer.primarySubtag(res.detectedSourceLang);
                String targetPrimary = OfflineRomanizer.primarySubtag(targetLang);
                boolean sameLang = !detected.isEmpty() && detected.equals(targetPrimary);
                if (!sameLang || hasAnyMeaningfulTranslation(plainTexts, res.translations)) {
                    translated = res.translations;
                }
            }
        }
        if (translated != null && !translated.isEmpty()) {
            if (!partialFailure) {
                writeStringListCache(ctx, cacheKey, translated);
            }
            return translated;
        }
        return null;
    }

    private static boolean hasAnyMeaningfulTranslation(@NonNull List<String> originals,
                                                       @NonNull List<String> translations) {
        int n = Math.min(originals.size(), translations.size());
        for (int i = 0; i < n; i++) {
            String o = normalizeForCompare(originals.get(i));
            String t = normalizeForCompare(translations.get(i));
            if (!o.isEmpty() && !t.isEmpty() && !o.equals(t)) {
                return true;
            }
        }
        return false;
    }

    @NonNull
    private static String normalizeForCompare(@Nullable String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                sb.append(Character.toLowerCase(c));
            }
        }
        return sb.toString();
    }

    @Nullable
    private static List<String> readStringListCache(@NonNull Context ctx, @NonNull String key, int expectedMin) {
        String raw = TranslationCache.read(ctx, key);
        if (raw == null) return null;
        try {
            org.json.JSONArray arr = new org.json.JSONArray(raw);
            if (arr.length() == 0) return null;
            List<String> out = new ArrayList<>(arr.length());
            for (int i = 0; i < arr.length(); i++) {
                out.add(arr.optString(i, ""));
            }
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void writeStringListCache(@NonNull Context ctx, @NonNull String key, @NonNull List<String> list) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray();
            for (String s : list) arr.put(s != null ? s : "");
            TranslationCache.write(ctx, key, arr.toString());
        } catch (Throwable ignored) {
        }
    }

    @NonNull
    public static String getLanguageDisplayName(@Nullable String code) {
        if (code == null || code.trim().isEmpty()) return "English";
        String norm = code.trim();
        for (String[] pair : TARGET_LANGUAGE_CHOICES) {
            if (pair[0].equalsIgnoreCase(norm)) return pair[1];
        }
        return norm;
    }

    public static final String[][] TARGET_LANGUAGE_CHOICES = {
            {"en", "English"},
            {"id", "Indonesian"},
            {"ja", "Japanese"},
            {"ko", "Korean"},
            {"zh-CN", "Chinese (Simplified)"},
            {"zh-TW", "Chinese (Traditional)"},
            {"es", "Spanish"},
            {"fr", "French"},
            {"de", "German"},
            {"pt", "Portuguese"},
            {"ru", "Russian"},
            {"ar", "Arabic"},
            {"hi", "Hindi"},
            {"th", "Thai"},
            {"vi", "Vietnamese"},
            {"tr", "Turkish"},
            {"it", "Italian"},
            {"nl", "Dutch"},
            {"pl", "Polish"},
            {"tl", "Filipino / Tagalog"}
    };

    public static final String[][] ROMANIZE_LANGUAGE_CHOICES = {
            {AppPreferences.ROMANIZE_LANG_ALL, "All languages"},
            {"ja", "Japanese"},
            {"ko", "Korean"},
            {"zh", "Chinese"},
            {"ru", "Cyrillic / Russian"},
            {"ar", "Arabic"},
            {"th", "Thai"},
            {"hi", "Hindi / Devanagari"},
            {"el", "Greek"},
            {"he", "Hebrew"}
    };

    private static String buildCacheKey(String type, String lrc, String ttml,
                                        boolean wantTrans, String transProvider, String aiModel, String aiPrompt,
                                        String targetLang, String transMode,
                                        boolean wantRom, Set<String> romLangs, String romMode,
                                        boolean lineLevelTtmlRom, boolean includeSpeakers, boolean hasJaDict) {
        List<String> sortedRom = new ArrayList<>(romLangs);
        Collections.sort(sortedRom);
        String aiPart = AppPreferences.TRANSLATION_PROVIDER_OPENAI.equals(transProvider)
                ? (aiModel + "|" + aiPrompt.hashCode())
                : "g";
        return "v6|" + type + "|" + wantTrans + "|" + transProvider + "|" + aiPart + "|"
                + targetLang + "|" + transMode + "|" + wantRom + "|" + sortedRom + "|" + romMode
                + "|" + lineLevelTtmlRom + "|" + includeSpeakers + "|" + hasJaDict + "|"
                + lrc.hashCode() + "|" + ttml.hashCode()
                + "|" + lrc.length() + "|" + ttml.length();
    }
}
