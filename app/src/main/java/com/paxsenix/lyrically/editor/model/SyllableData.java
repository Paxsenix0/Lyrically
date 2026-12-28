package com.paxsenix.lyrically.editor.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.parsers.DocumentBuilderFactory;

public final class SyllableData {

    private static final String NS_TTML = "http://www.w3.org/ns/ttml";
    private static final String NS_TTM = "http://www.w3.org/ns/ttml#metadata";
    private static final String NS_ITUNES = "http://music.apple.com/lyric-ttml-internal";

    public static final String[] SONG_PARTS = {
            "", "Intro", "Verse", "Pre-Chorus", "Chorus", "Post-Chorus", "Bridge", "Outro"
    };

    private static final Pattern LRC_LINE_TAG = Pattern.compile("^\\[(\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?)\\](.*)$");
    private static final Pattern LRC_META_TAG = Pattern.compile("^\\[[A-Za-z#]+:.*\\]$");
    private static final Pattern SONG_PART_TAG = Pattern.compile(
            "^\\[(Intro|Verse|Pre-Chorus|Chorus|Post-Chorus|Bridge|Outro|Hook|Interlude)(?:\\s*\\d*)?\\]$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern VOCALIST_PREFIX = Pattern.compile("^(v[12]):\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BG_PREFIX = Pattern.compile("^bg:\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern INLINE_WORD_TAG = Pattern.compile("<\\d{1,3}:\\d{1,2}(?:[.:]\\d{1,3})?>");

    /** A single timed syllable / word token. */
    public static final class Syllable {
        @NonNull public String text;
        /** Start time in milliseconds. -1 = not yet timed. */
        public long startMs = -1;
        /** End time in milliseconds. -1 = not yet timed. */
        public long endMs = -1;

        public Syllable(@NonNull String text) {
            this.text = text;
        }

        public boolean hasStarted() {
            return startMs >= 0;
        }

        public boolean isTimed() {
            return startMs >= 0 && endMs >= 0;
        }
    }

    /** A single line of lyrics containing one or more syllables. */
    public static final class Line {
        public final List<Syllable> syllables = new ArrayList<>();
        /** Line-level start time (-1 = not yet timed). */
        public long lineStartMs = -1;
        /** Optional computed end time (-1 = inferred). */
        public long lineEndMs = -1;
        /** Vocalist identifier for duet lyrics (1 = v1, 2 = v2). */
        public int vocalist = 1;
        /** True if this line is an Apple Music background vocal ({@code ttm:role="x-bg"}). */
        public boolean isBackground = false;
        /** Optional Apple Music song section ({@code itunes:songPart}, e.g. "Chorus"). */
        @NonNull public String songPart = "";

        @NonNull
        public String fullText() {
            StringBuilder sb = new StringBuilder();
            for (Syllable s : syllables) sb.append(s.text);
            return sb.toString().trim();
        }

        /** Reconstruct editable text preserving `|` boundaries between intra-word syllables. */
        @NonNull
        public String toEditableText() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < syllables.size(); i++) {
                String t = syllables.get(i).text;
                sb.append(t);
                if (i + 1 < syllables.size() && !t.endsWith(" ") && !t.endsWith("-")) {
                    sb.append('|');
                }
            }
            return sb.toString().trim();
        }

        public long startMs() {
            for (Syllable s : syllables) {
                if (s.startMs >= 0) return s.startMs;
            }
            return lineStartMs;
        }

        public long endMs() {
            for (int i = syllables.size() - 1; i >= 0; i--) {
                if (syllables.get(i).endMs >= 0) return syllables.get(i).endMs;
            }
            return lineEndMs;
        }

        public boolean isAnyTimed() {
            if (lineStartMs >= 0) return true;
            for (Syllable s : syllables) {
                if (s.startMs >= 0) return true;
            }
            return false;
        }

        public boolean isFullyTimed() {
            if (syllables.isEmpty()) return false;
            for (Syllable s : syllables) {
                if (!s.isTimed()) return false;
            }
            return true;
        }

        public void clearTimings() {
            lineStartMs = -1;
            lineEndMs = -1;
            for (Syllable s : syllables) {
                s.startMs = -1;
                s.endMs = -1;
            }
        }

        public void resplit(@NonNull String newText, boolean charByChar) {
            syllables.clear();
            lineStartMs = -1;
            lineEndMs = -1;
            splitIntoSyllables(newText.trim(), charByChar, syllables);
        }
    }

    public final List<Line> lines = new ArrayList<>();
    public boolean charByChar = false;
    public boolean duetMode = false;

    /** True if the raw text looks like an Apple Music TTML XML document. */
    public static boolean looksLikeTtml(@Nullable String input) {
        if (input == null) return false;
        String t = input.trim();
        return t.startsWith("<tt") || (t.startsWith("<?xml") && t.contains("<tt"));
    }

    /**
     * Parse plain text, LRC, or existing Apple Music TTML into {@link SyllableData}.
     */
    @NonNull
    public static SyllableData parse(@Nullable String input,
                                     boolean charByChar,
                                     boolean duetMode) {
        if (looksLikeTtml(input)) {
            SyllableData fromXml = fromTtml(input);
            if (!fromXml.lines.isEmpty()) {
                fromXml.charByChar = charByChar;
                if (duetMode) fromXml.duetMode = true;
                return fromXml;
            }
        }

        SyllableData data = new SyllableData();
        data.charByChar = charByChar;
        data.duetMode = duetMode;
        if (input == null || input.trim().isEmpty()) return data;

        String activeSongPart = "";
        String[] rawLines = input.split("\\r?\\n");
        for (String raw : rawLines) {
            String trimmed = raw.trim();
            if (trimmed.isEmpty()) continue;

            Matcher partMatcher = SONG_PART_TAG.matcher(trimmed);
            if (partMatcher.matches()) {
                activeSongPart = normalizeSongPart(partMatcher.group(1));
                continue;
            }

            if (LRC_META_TAG.matcher(trimmed).matches()) continue;

            long parsedLineStart = -1;
            String body = trimmed;

            Matcher lrcMatcher = LRC_LINE_TAG.matcher(trimmed);
            if (lrcMatcher.matches()) {
                long ts = parseLrcTimestamp(lrcMatcher.group(1));
                if (ts >= 0) {
                    parsedLineStart = ts;
                    String rest = lrcMatcher.group(2);
                    body = rest == null ? "" : rest.trim();
                }
            }

            body = INLINE_WORD_TAG.matcher(body).replaceAll("").trim();
            if (body.isEmpty()) continue;

            int vocalist = 1;
            Matcher vocMatcher = VOCALIST_PREFIX.matcher(body);
            if (vocMatcher.matches()) {
                String tag = vocMatcher.group(1);
                if (tag != null && tag.equalsIgnoreCase("v2")) {
                    vocalist = 2;
                    data.duetMode = true;
                }
                String rest = vocMatcher.group(2);
                body = rest == null ? "" : rest.trim();
            }

            boolean isBg = false;
            Matcher bgMatcher = BG_PREFIX.matcher(body);
            if (bgMatcher.matches()) {
                isBg = true;
                String rest = bgMatcher.group(1);
                body = rest == null ? "" : rest.trim();
            } else if (body.length() > 2 && body.startsWith("(") && body.endsWith(")")
                    && body.indexOf('(', 1) < 0) {
                isBg = true;
            }

            if (body.isEmpty()) continue;

            Line line = new Line();
            line.lineStartMs = parsedLineStart;
            line.vocalist = vocalist;
            line.isBackground = isBg;
            line.songPart = activeSongPart;
            splitIntoSyllables(body, charByChar, line.syllables);
            if (!line.syllables.isEmpty()) {
                data.lines.add(line);
            }
        }

        for (int i = 0; i < data.lines.size() - 1; i++) {
            Line cur = data.lines.get(i);
            Line next = data.lines.get(i + 1);
            if (cur.lineStartMs >= 0 && next.lineStartMs > cur.lineStartMs) {
                cur.lineEndMs = next.lineStartMs;
            }
        }

        return data;
    }

    @NonNull
    public static SyllableData fromTtml(@Nullable String ttmlXml) {
        SyllableData data = new SyllableData();
        if (ttmlXml == null || ttmlXml.trim().isEmpty()) return data;

        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setNamespaceAware(true);
            try { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true); } catch (Exception ignored) {}
            try { f.setFeature("http://xml.org/sax/features/external-general-entities", false); } catch (Exception ignored) {}
            try { f.setFeature("http://xml.org/sax/features/external-parameter-entities", false); } catch (Exception ignored) {}
            Document doc = f.newDocumentBuilder()
                    .parse(new InputSource(new ByteArrayInputStream(ttmlXml.getBytes(StandardCharsets.UTF_8))));

            NodeList divs = doc.getElementsByTagNameNS(NS_TTML, "div");
            if (divs.getLength() > 0) {
                for (int d = 0; d < divs.getLength(); d++) {
                    Element div = (Element) divs.item(d);
                    String songPart = attrNS(div, NS_ITUNES, "songPart", "itunes:songPart");
                    parseParagraphsUnder(div, normalizeSongPart(songPart), data);
                }
            } else {
                NodeList bodies = doc.getElementsByTagNameNS(NS_TTML, "body");
                if (bodies.getLength() > 0) {
                    parseParagraphsUnder((Element) bodies.item(0), "", data);
                } else {
                    parseParagraphsUnder(doc.getDocumentElement(), "", data);
                }
            }
        } catch (Throwable ignored) {}

        return data;
    }

    private static void parseParagraphsUnder(@Nullable Element parent,
                                             @NonNull String songPart,
                                             @NonNull SyllableData data) {
        if (parent == null) return;
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (!(n instanceof Element)) continue;
            Element el = (Element) n;
            if (!"p".equals(el.getLocalName())) continue;

            Line line = new Line();
            line.songPart = songPart;
            line.lineStartMs = parseTtmlTime(el.getAttribute("begin"));
            line.lineEndMs = parseTtmlTime(el.getAttribute("end"));

            String agent = attrNS(el, NS_TTM, "agent", "ttm:agent");
            if ("v2".equalsIgnoreCase(agent)) {
                line.vocalist = 2;
                data.duetMode = true;
            }

            Line bgLine = null;
            boolean sawAnySpan = false;
            boolean sawMainSpan = false;

            NodeList pChildren = el.getChildNodes();
            for (int c = 0; c < pChildren.getLength(); c++) {
                Node child = pChildren.item(c);
                if (child.getNodeType() == Node.TEXT_NODE) {
                    String txt = child.getTextContent();
                    if (txt != null && txt.contains(" ") && !line.syllables.isEmpty()) {
                        Syllable last = line.syllables.get(line.syllables.size() - 1);
                        if (!last.text.endsWith(" ")) last.text += " ";
                    }
                    continue;
                }
                if (!(child instanceof Element)) continue;
                Element span = (Element) child;
                if (!"span".equals(span.getLocalName())) continue;
                sawAnySpan = true;

                String role = attrNS(span, NS_TTM, "role", "ttm:role");
                if ("x-bg".equalsIgnoreCase(role)) {
                    if (bgLine == null) {
                        bgLine = new Line();
                        bgLine.songPart = songPart;
                        bgLine.vocalist = line.vocalist;
                        bgLine.isBackground = true;
                        bgLine.lineStartMs = parseTtmlTime(span.getAttribute("begin"));
                        bgLine.lineEndMs = parseTtmlTime(span.getAttribute("end"));
                    }
                    collectSpansIntoLine(span, bgLine);
                } else {
                    sawMainSpan = true;
                    appendSpanToken(span, line);
                }
            }

            if (!sawAnySpan) {
                String plain = el.getTextContent();
                if (plain != null) {
                    plain = plain.replaceAll("\\s+", " ").trim();
                    if (!plain.isEmpty()) {
                        splitIntoSyllables(plain, false, line.syllables);
                    }
                }
            }

            if ((sawMainSpan || !sawAnySpan) && !line.syllables.isEmpty()) {
                data.lines.add(line);
            }
            if (bgLine != null && !bgLine.syllables.isEmpty()) {
                data.lines.add(bgLine);
            }
        }
    }

    private static void collectSpansIntoLine(@NonNull Element container, @NonNull Line target) {
        NodeList children = container.getChildNodes();
        boolean foundNested = false;
        for (int i = 0; i < children.getLength(); i++) {
            Node n = children.item(i);
            if (n.getNodeType() == Node.TEXT_NODE) {
                String txt = n.getTextContent();
                if (txt != null && txt.contains(" ") && !target.syllables.isEmpty()) {
                    Syllable last = target.syllables.get(target.syllables.size() - 1);
                    if (!last.text.endsWith(" ")) last.text += " ";
                }
            } else if (n instanceof Element) {
                Element span = (Element) n;
                if ("span".equals(span.getLocalName())) {
                    foundNested = true;
                    appendSpanToken(span, target);
                }
            }
        }
        if (!foundNested) {
            appendSpanToken(container, target);
        }
    }

    private static void appendSpanToken(@NonNull Element span, @NonNull Line target) {
        String text = span.getTextContent();
        if (text == null || text.isEmpty()) return;
        Syllable syl = new Syllable(text);
        syl.startMs = parseTtmlTime(span.getAttribute("begin"));
        syl.endMs = parseTtmlTime(span.getAttribute("end"));
        target.syllables.add(syl);
    }

    @NonNull
    private static String attrNS(@NonNull Element el,
                                 @NonNull String ns,
                                 @NonNull String local,
                                 @NonNull String fallback) {
        String v = el.getAttributeNS(ns, local);
        if (v == null || v.isEmpty()) {
            v = el.getAttribute(fallback);
        }
        return v == null ? "" : v.trim();
    }

    public static long parseTtmlTime(@Nullable String raw) {
        if (raw == null) return -1;
        String s = raw.trim();
        if (s.isEmpty()) return -1;
        try {
            if (s.endsWith("ms")) {
                return Math.round(Double.parseDouble(s.substring(0, s.length() - 2)));
            }
            if (s.endsWith("s")) {
                double sec = Double.parseDouble(s.substring(0, s.length() - 1));
                return Math.round(sec * 1000.0);
            }
            String[] parts = s.split(":");
            if (parts.length == 3) {
                long h = Long.parseLong(parts[0]);
                long m = Long.parseLong(parts[1]);
                double sec = Double.parseDouble(parts[2]);
                return h * 3_600_000L + m * 60_000L + Math.round(sec * 1000.0);
            } else if (parts.length == 2) {
                long m = Long.parseLong(parts[0]);
                double sec = Double.parseDouble(parts[1]);
                return m * 60_000L + Math.round(sec * 1000.0);
            } else if (parts.length == 1) {
                double sec = Double.parseDouble(parts[0]);
                return Math.round(sec * 1000.0);
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    @NonNull
    private static String normalizeSongPart(@Nullable String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String lower = raw.trim().toLowerCase(Locale.US);
        for (String known : SONG_PARTS) {
            if (!known.isEmpty() && known.toLowerCase(Locale.US).equals(lower)) {
                return known;
            }
        }
        return raw.trim();
    }

    private static void splitIntoSyllables(@NonNull String text,
                                           boolean charByChar,
                                           @NonNull List<Syllable> out) {
        if (text.isEmpty()) return;

        if (charByChar) {
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '|' || c == '\r' || c == '\n') continue;
                if (!Character.isLetterOrDigit(c) && !out.isEmpty()) {
                    out.get(out.size() - 1).text += c;
                } else {
                    out.add(new Syllable(String.valueOf(c)));
                }
            }
            return;
        }

        String[] words = text.split("\\s+");
        for (int wi = 0; wi < words.length; wi++) {
            String word = words[wi];
            if (word.isEmpty()) continue;
            boolean hasTrailingSpace = wi < words.length - 1;

            List<String> parts = splitWordParts(word);
            for (int pi = 0; pi < parts.size(); pi++) {
                String p = parts.get(pi);
                if (p.isEmpty()) continue;
                boolean isLastPart = (pi == parts.size() - 1);
                String token = isLastPart && hasTrailingSpace ? (p + " ") : p;
                out.add(new Syllable(token));
            }
        }
    }

    @NonNull
    private static List<String> splitWordParts(@NonNull String word) {
        List<String> result = new ArrayList<>();
        String normalized = word.replace("<>", "|");
        String[] pipeParts = normalized.split("\\|");
        for (String segment : pipeParts) {
            if (segment.isEmpty()) continue;
            int start = 0;
            for (int i = 0; i < segment.length(); i++) {
                if (segment.charAt(i) == '-' && i > start && i < segment.length() - 1) {
                    result.add(segment.substring(start, i + 1));
                    start = i + 1;
                }
            }
            if (start < segment.length()) {
                result.add(segment.substring(start));
            }
        }
        return result;
    }

    private static long parseLrcTimestamp(@Nullable String tag) {
        if (tag == null) return -1;
        try {
            String[] parts = tag.trim().split(":");
            int minutes;
            int seconds;
            int millis = 0;
            if (parts.length == 2) {
                minutes = Integer.parseInt(parts[0].trim());
                String[] secParts = parts[1].split("\\.");
                seconds = Integer.parseInt(secParts[0].trim());
                if (secParts.length > 1) {
                    millis = parseFractionalMillis(secParts[1].trim());
                }
            } else if (parts.length == 3) {
                minutes = Integer.parseInt(parts[0].trim());
                seconds = Integer.parseInt(parts[1].trim());
                millis = parseFractionalMillis(parts[2].trim());
            } else {
                return -1;
            }
            return (long) minutes * 60_000L + (long) seconds * 1000L + millis;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static int parseFractionalMillis(@NonNull String msStr) {
        if (msStr.isEmpty()) return 0;
        if (msStr.length() == 1) return Integer.parseInt(msStr) * 100;
        if (msStr.length() == 2) return Integer.parseInt(msStr) * 10;
        return Integer.parseInt(msStr.substring(0, 3));
    }

    public void shiftAllTimings(long deltaMs) {
        if (deltaMs == 0L) return;
        for (Line l : lines) {
            if (l.lineStartMs >= 0) l.lineStartMs = Math.max(0L, l.lineStartMs + deltaMs);
            if (l.lineEndMs >= 0) {
                l.lineEndMs = Math.max(Math.max(0L, l.lineStartMs), l.lineEndMs + deltaMs);
            }
            for (Syllable s : l.syllables) {
                if (s.startMs >= 0) s.startMs = Math.max(0L, s.startMs + deltaMs);
                if (s.endMs >= 0) {
                    s.endMs = Math.max(Math.max(0L, s.startMs), s.endMs + deltaMs);
                }
            }
        }
    }

    public int totalSyllables() {
        int n = 0;
        for (Line l : lines) n += l.syllables.size();
        return n;
    }

    public int timedLinesCount() {
        int n = 0;
        for (Line l : lines) {
            if (l.isFullyTimed()) n++;
        }
        return n;
    }

    public boolean hasSecondVocalist() {
        for (Line l : lines) {
            if (l.vocalist == 2) return true;
        }
        return false;
    }

    @NonNull
    public SyllableData copyWithFallbackTimings(long songDuration) {
        SyllableData copy = new SyllableData();
        copy.charByChar = this.charByChar;
        copy.duetMode = this.duetMode;

        long cursor = 0L;
        for (int li = 0; li < lines.size(); li++) {
            Line src = lines.get(li);
            Line dst = new Line();
            dst.vocalist = src.vocalist;
            dst.isBackground = src.isBackground;
            dst.songPart = src.songPart;
            dst.lineStartMs = src.lineStartMs;
            dst.lineEndMs = src.lineEndMs;

            long lineStart = src.startMs() >= 0 ? src.startMs() : cursor;
            long nextLineStart;
            if (li + 1 < lines.size() && lines.get(li + 1).startMs() > lineStart) {
                nextLineStart = lines.get(li + 1).startMs();
            } else if (src.lineEndMs > lineStart) {
                nextLineStart = src.lineEndMs;
            } else {
                long cap = songDuration > lineStart ? songDuration : lineStart + 3000L;
                nextLineStart = Math.max(lineStart + 2500L, Math.min(cap, lineStart + 3000L));
            }

            int count = Math.max(1, src.syllables.size());
            long step = Math.max(120L, (nextLineStart - lineStart) / count);

            for (int si = 0; si < src.syllables.size(); si++) {
                Syllable ss = src.syllables.get(si);
                Syllable ds = new Syllable(ss.text);
                ds.startMs = ss.startMs >= 0 ? ss.startMs : (lineStart + si * step);
                if (ss.endMs >= ds.startMs) {
                    ds.endMs = ss.endMs;
                } else if (si + 1 < src.syllables.size() && src.syllables.get(si + 1).startMs > ds.startMs) {
                    ds.endMs = src.syllables.get(si + 1).startMs;
                } else {
                    ds.endMs = ds.startMs + step;
                }
                dst.syllables.add(ds);
                cursor = Math.max(cursor, ds.endMs);
            }

            if (dst.lineStartMs < 0) dst.lineStartMs = lineStart;
            if (dst.lineEndMs < dst.lineStartMs) dst.lineEndMs = cursor;
            copy.lines.add(dst);
        }
        return copy;
    }
}
