package com.paxsenix.lyrically.editor.model;

import com.paxsenix.lyrically.providers.LyricsSerializer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Generates Apple Music-compatible TTML (inline {@code <p>} layout
 * as well as Syllable ELRC and standard Synced LRC from timed {@link SyllableData}.
 */
public final class TtmlGenerator {

    private TtmlGenerator() {}

    public static String generate(SyllableData data, String xmlLang) {
        if (data == null || data.lines.isEmpty()) return "";

        boolean hasV2 = data.hasSecondVocalist();
        StringBuilder sample = new StringBuilder();
        long fullDuration = 0L;
        for (SyllableData.Line l : data.lines) {
            sample.append(l.fullText());
            long end = l.endMs();
            if (end > fullDuration) fullDuration = end;
        }
        String resolvedLang = (xmlLang != null && !xmlLang.trim().isEmpty())
                ? xmlLang.trim()
                : detectLang(sample.toString());

        StringBuilder sb = new StringBuilder();
        sb.append("<?xml version=\"1.0\" encoding=\"utf-8\"?>\n");
        sb.append("<tt xmlns=\"http://www.w3.org/ns/ttml\"")
                .append(" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\"")
                .append(" xmlns:ttm=\"http://www.w3.org/ns/ttml#metadata\"")
                .append(" itunes:timing=\"Word\"")
                .append(" xml:lang=\"").append(escape(resolvedLang)).append("\">\n");

        sb.append("  <head>\n");
        sb.append("    <metadata>\n");
        sb.append("      <ttm:agent type=\"person\" xml:id=\"v1\"/>\n");
        if (hasV2) {
            sb.append("      <ttm:agent type=\"person\" xml:id=\"v2\"/>\n");
        }
        sb.append("      <iTunesMetadata xmlns=\"http://music.apple.com/lyric-ttml-internal\">\n");
        sb.append("        <translations/>\n");
        sb.append("      </iTunesMetadata>\n");
        sb.append("    </metadata>\n");
        sb.append("  </head>\n");
        sb.append("  <body dur=\"").append(LyricsSerializer.formatDuration(fullDuration)).append("\">\n");

        List<List<Integer>> sections = new ArrayList<>();
        String currentPart = null;
        for (int i = 0; i < data.lines.size(); i++) {
            SyllableData.Line l = data.lines.get(i);
            if (l.syllables.isEmpty()) continue;
            if (sections.isEmpty() || !l.songPart.equals(currentPart)) {
                sections.add(new ArrayList<>());
                currentPart = l.songPart;
            }
            sections.get(sections.size() - 1).add(i);
        }

        int keyCounter = 1;
        for (List<Integer> section : sections) {
            if (section.isEmpty()) continue;
            String part = data.lines.get(section.get(0)).songPart;
            long divBegin = Math.max(0L, data.lines.get(section.get(0)).startMs());
            long divEnd = Math.max(divBegin, data.lines.get(section.get(section.size() - 1)).endMs());

            sb.append("    <div begin=\"").append(LyricsSerializer.formatDuration(divBegin))
                    .append("\" end=\"").append(LyricsSerializer.formatDuration(divEnd)).append('"');
            if (!part.isEmpty()) {
                sb.append(" itunes:songPart=\"").append(escape(part)).append('"');
            }
            sb.append(">\n");

            for (int lineIdx : section) {
                SyllableData.Line line = data.lines.get(lineIdx);
                String key = "L" + (keyCounter++);
                String agent = (line.vocalist == 2) ? "v2" : "v1";
                long lineStart = Math.max(0L, line.startMs());
                long lineEnd = Math.max(lineStart, line.endMs());

                sb.append("      <p begin=\"").append(LyricsSerializer.formatDuration(lineStart))
                        .append("\" end=\"").append(LyricsSerializer.formatDuration(lineEnd))
                        .append("\" itunes:key=\"").append(key)
                        .append("\" ttm:agent=\"").append(agent).append("\">");

                if (line.isBackground) {
                    sb.append("<span ttm:role=\"x-bg\">");
                }

                List<SyllableData.Syllable> nonEmpty = new ArrayList<>();
                for (SyllableData.Syllable syl : line.syllables) {
                    if (syl != null && !syl.text.trim().isEmpty()) {
                        nonEmpty.add(syl);
                    }
                }
                boolean alreadyParen = !nonEmpty.isEmpty()
                        && nonEmpty.get(0).text.trim().startsWith("(")
                        && nonEmpty.get(nonEmpty.size() - 1).text.trim().endsWith(")");
                for (int si = 0; si < nonEmpty.size(); si++) {
                    SyllableData.Syllable syl = nonEmpty.get(si);
                    long sBegin = syl.startMs >= 0 ? syl.startMs : lineStart;
                    long sEnd = syl.endMs >= sBegin ? syl.endMs : sBegin + 250L;
                    String piece = syl.text.trim();
                    if (line.isBackground && !alreadyParen) {
                        if (si == 0) piece = "(" + piece;
                        if (si == nonEmpty.size() - 1) piece = piece + ")";
                    }
                    sb.append("<span begin=\"").append(LyricsSerializer.formatDuration(sBegin))
                            .append("\" end=\"").append(LyricsSerializer.formatDuration(sEnd))
                            .append("\">").append(escape(piece)).append("</span>");
                    if (si + 1 < nonEmpty.size()
                            && (syl.text.endsWith(" ") || nonEmpty.get(si + 1).text.startsWith(" "))) {
                        sb.append(' ');
                    }
                }

                if (line.isBackground) {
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

    /** Generates Syllable-synced Enhanced LRC from timed {@link SyllableData}. */
    public static String generateElrc(SyllableData data, boolean includeSpeakers) {
        if (data == null || data.lines.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (SyllableData.Line line : data.lines) {
            if (line == null || line.syllables.isEmpty()) continue;
            long lineStart = Math.max(0L, line.startMs());
            sb.append('[').append(LyricsSerializer.formatTimestamp(lineStart)).append(']');
            if (includeSpeakers) {
                sb.append('v').append(line.vocalist == 2 ? 2 : 1).append(": ");
            }
            long lastEnd = lineStart;
            for (SyllableData.Syllable syl : line.syllables) {
                long ws = syl.startMs >= 0 ? syl.startMs : lineStart;
                long we = syl.endMs >= ws ? syl.endMs : ws + 250L;
                lastEnd = Math.max(lastEnd, we);
                sb.append('<').append(LyricsSerializer.formatTimestamp(ws)).append('>').append(syl.text);
            }
            sb.append('<').append(LyricsSerializer.formatTimestamp(lastEnd)).append(">\n");
        }
        return sb.toString().trim();
    }

    /** Generates standard line-synced LRC from timed {@link SyllableData}. */
    public static String generateSyncedLrc(SyllableData data) {
        if (data == null || data.lines.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (SyllableData.Line line : data.lines) {
            if (line == null || line.syllables.isEmpty()) continue;
            String text = line.fullText();
            if (text.isEmpty()) continue;
            long lineStart = Math.max(0L, line.startMs());
            sb.append('[').append(LyricsSerializer.formatTimestamp(lineStart)).append("] ")
                    .append(text).append('\n');
        }
        return sb.toString().trim();
    }

    /** Format milliseconds for display: "M:SS.s". */
    public static String formatTimeShort(long ms) {
        if (ms < 0) return "-:--";
        long minutes = ms / 60_000;
        long seconds = (ms % 60_000) / 1000;
        long tenths = (ms % 1000) / 100;
        return String.format(Locale.US, "%d:%02d.%d", minutes, seconds, tenths);
    }

    private static String detectLang(String text) {
        if (text == null || text.isEmpty()) return "en";
        int ja = 0, ko = 0, cjk = 0, cyr = 0, ar = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= 0x3040 && c <= 0x30FF) ja++;
            else if ((c >= 0xAC00 && c <= 0xD7AF) || (c >= 0x1100 && c <= 0x11FF)) ko++;
            else if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
            else if (c >= 0x0400 && c <= 0x04FF) cyr++;
            else if (c >= 0x0600 && c <= 0x06FF) ar++;
        }
        if (ja >= 2) return "ja";
        if (ko >= 2) return "ko";
        if (cjk >= 4) return "zh";
        if (cyr >= 4) return "ru";
        if (ar >= 4) return "ar";
        return "en";
    }

    private static String escape(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }
}
