package com.paxsenix.lyrically.translation;

import android.icu.text.Transliterator;
import android.os.Build;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.atilika.kuromoji.ipadic.Token;
import com.atilika.kuromoji.ipadic.Tokenizer;
import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.data.prefs.AppPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Offline lyrics romanizer supporting Kuromoji (Japanese Kanji -> Hepburn Romaji),
 * Revised Romanization (Korean Hangul), and Android ICU Transliterator (Chinese, Cyrillic,
 * Arabic, Thai, Hindi, Greek, Hebrew, etc.), with user-configurable language filtering.
 */
public final class OfflineRomanizer {

    private static final String TAG = "Lyrically-Rom";

    private static volatile Tokenizer kuromoji;
    private static volatile boolean kuromojiFailed = false;

    private static final Map<String, String> KANA_DIGRAPHS = new HashMap<>();
    private static final Map<Character, String> KANA_SINGLES = new HashMap<>();

    private static final String[] HANGUL_L = {
            "g", "kk", "n", "d", "tt", "r", "m", "b", "pp", "s", "ss", "",
            "j", "jj", "ch", "k", "t", "p", "h"
    };
    private static final String[] HANGUL_V = {
            "a", "ae", "ya", "yae", "eo", "e", "yeo", "ye", "o", "wa", "wae",
            "oe", "yo", "u", "wo", "we", "wi", "yu", "eu", "ui", "i"
    };
    private static final String[] HANGUL_T = {
            "", "k", "k", "k", "n", "n", "n", "t", "l", "k", "m", "l",
            "l", "l", "l", "l", "m", "p", "p", "t", "t", "ng", "t", "t",
            "k", "t", "p", "t"
    };

    static {
        String[][] digraphs = {
                {"キャ", "kya"}, {"キュ", "kyu"}, {"キョ", "kyo"},
                {"シャ", "sha"}, {"シュ", "shu"}, {"ショ", "sho"}, {"シェ", "she"},
                {"チャ", "cha"}, {"チュ", "chu"}, {"チョ", "cho"}, {"チェ", "che"},
                {"ニャ", "nya"}, {"ニュ", "nyu"}, {"ニョ", "nyo"},
                {"ヒャ", "hya"}, {"ヒュ", "hyu"}, {"ヒョ", "hyo"},
                {"ミャ", "mya"}, {"ミュ", "myu"}, {"ミョ", "myo"},
                {"リャ", "rya"}, {"リュ", "ryu"}, {"リョ", "ryo"},
                {"ギャ", "gya"}, {"ギュ", "gyu"}, {"ギョ", "gyo"},
                {"ジャ", "ja"},  {"ジュ", "ju"},  {"ジョ", "jo"},  {"ジェ", "je"},
                {"ヂャ", "ja"},  {"ヂュ", "ju"},  {"ヂョ", "jo"},
                {"ビャ", "bya"}, {"ビュ", "byu"}, {"ビョ", "byo"},
                {"ピャ", "pya"}, {"ピュ", "pyu"}, {"ピョ", "pyo"},
                {"ファ", "fa"},  {"フィ", "fi"},  {"フェ", "fe"},  {"フォ", "fo"}, {"フュ", "fyu"},
                {"ティ", "ti"},  {"ディ", "di"},  {"トゥ", "tu"},  {"ドゥ", "du"},
                {"テュ", "tyu"}, {"デュ", "dyu"},
                {"ウィ", "wi"},  {"ウェ", "we"},  {"ウォ", "wo"},
                {"ヴァ", "va"},  {"ヴィ", "vi"},  {"ヴェ", "ve"},  {"ヴォ", "vo"}, {"ヴュ", "vyu"},
                {"ツァ", "tsa"}, {"ツィ", "tsi"}, {"ツェ", "tse"}, {"ツォ", "tso"}
        };
        for (String[] pair : digraphs) KANA_DIGRAPHS.put(pair[0], pair[1]);

        Object[][] singles = {
                {'ア', "a"},  {'イ', "i"},  {'ウ', "u"},  {'エ', "e"},  {'オ', "o"},
                {'カ', "ka"}, {'キ', "ki"}, {'ク', "ku"}, {'ケ', "ke"}, {'コ', "ko"},
                {'サ', "sa"}, {'シ', "shi"},{'ス', "su"}, {'セ', "se"}, {'ソ', "so"},
                {'タ', "ta"}, {'チ', "chi"},{'ツ', "tsu"},{'テ', "te"}, {'ト', "to"},
                {'ナ', "na"}, {'ニ', "ni"}, {'ヌ', "nu"}, {'ネ', "ne"}, {'ノ', "no"},
                {'ハ', "ha"}, {'ヒ', "hi"}, {'フ', "fu"}, {'ヘ', "he"}, {'ホ', "ho"},
                {'マ', "ma"}, {'ミ', "mi"}, {'ム', "mu"}, {'メ', "me"}, {'モ', "mo"},
                {'ヤ', "ya"}, {'ユ', "yu"}, {'ヨ', "yo"},
                {'ラ', "ra"}, {'リ', "ri"}, {'ル', "ru"}, {'レ', "re"}, {'ロ', "ro"},
                {'ワ', "wa"}, {'ヰ', "i"},  {'ヱ', "e"},  {'ヲ', "o"},  {'ン', "n"},
                {'ガ', "ga"}, {'ギ', "gi"}, {'グ', "gu"}, {'ゲ', "ge"}, {'ゴ', "go"},
                {'ザ', "za"}, {'ジ', "ji"}, {'ズ', "zu"}, {'ゼ', "ze"}, {'ゾ', "zo"},
                {'ダ', "da"}, {'ヂ', "ji"}, {'ヅ', "zu"}, {'デ', "de"}, {'ド', "do"},
                {'バ', "ba"}, {'ビ', "bi"}, {'ブ', "bu"}, {'ベ', "be"}, {'ボ', "bo"},
                {'パ', "pa"}, {'ピ', "pi"}, {'プ', "pu"}, {'ペ', "pe"}, {'ポ', "po"},
                {'ヴ', "vu"},
                {'ァ', "a"},  {'ィ', "i"},  {'ゥ', "u"},  {'ェ', "e"},  {'ォ', "o"},
                {'ャ', "ya"}, {'ュ', "yu"}, {'ョ', "yo"}, {'ヮ', "wa"}
        };
        for (Object[] pair : singles) KANA_SINGLES.put((Character) pair[0], (String) pair[1]);
    }

    private OfflineRomanizer() {}

    public static final class TimedSpan {
        @NonNull public final String text;
        @NonNull public final String begin;
        @NonNull public final String end;
        public final boolean isBackground;
        public final boolean spaceBefore;

        public TimedSpan(@NonNull String text,
                         @NonNull String begin,
                         @NonNull String end,
                         boolean isBackground,
                         boolean spaceBefore) {
            this.text = text;
            this.begin = begin;
            this.end = end;
            this.isBackground = isBackground;
            this.spaceBefore = spaceBefore;
        }
    }

    public static final class TimedOutput {
        @NonNull public final List<List<TimedSpan>> lineSpans;
        @NonNull public final String translitLangTag;

        TimedOutput(@NonNull List<List<TimedSpan>> lineSpans, @NonNull String translitLangTag) {
            this.lineSpans = lineSpans;
            this.translitLangTag = translitLangTag;
        }
    }

    /**
     * Checks whether the lyrics match at least one of the user's selected romanization languages.
     * Supports "all" (any non-Latin script) or specific language codes: ja, ko, zh, ru, ar, th, hi, el, he.
     */
    public static boolean shouldRomanize(@NonNull List<String> plainLines,
                                         @Nullable String xmlLang,
                                         @Nullable Set<String> allowedLanguages) {
        ScriptProfile profile = analyzeScript(plainLines, xmlLang);
        if (!profile.hasNonLatin) return false;
        if (allowedLanguages == null || allowedLanguages.isEmpty()
                || allowedLanguages.contains(AppPreferences.ROMANIZE_LANG_ALL)) {
            return true;
        }
        return allowedLanguages.contains(profile.scriptCode);
    }

    @Nullable
    public static TimedOutput romanizeTimedLines(@NonNull List<List<TimedSpan>> allLineSpans,
                                                 @Nullable String xmlLang,
                                                 @Nullable Set<String> allowedLanguages) {
        if (allLineSpans.isEmpty()) return null;

        List<String> plainLines = new ArrayList<>(allLineSpans.size());
        for (List<TimedSpan> spans : allLineSpans) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < spans.size(); i++) {
                TimedSpan sp = spans.get(i);
                if (i > 0 && sp.spaceBefore) sb.append(' ');
                sb.append(sp.text);
            }
            plainLines.add(sb.toString());
        }

        ScriptProfile profile = analyzeScript(plainLines, xmlLang);
        if (!profile.hasNonLatin) return null;
        if (allowedLanguages != null && !allowedLanguages.isEmpty()
                && !allowedLanguages.contains(AppPreferences.ROMANIZE_LANG_ALL)
                && !allowedLanguages.contains(profile.scriptCode)) {
            return null;
        }

        List<List<TimedSpan>> out = new ArrayList<>(allLineSpans.size());

        if ("ja".equals(profile.scriptCode)) {
            Tokenizer tok = getKuromoji();
            if (tok == null && containsAnyKanji(plainLines)) {
                // On-demand Kuromoji dictionary not downloaded yet: return null so LyricsProcessor
                // falls back to online Google Translate dt=rm for accurate Kanji readings.
                return null;
            }
            for (List<TimedSpan> spans : allLineSpans) {
                out.add(romanizeJapaneseTimedLine(spans, tok));
            }
            return new TimedOutput(out, "ja-Latn");
        }

        if ("ko".equals(profile.scriptCode)) {
            for (List<TimedSpan> spans : allLineSpans) {
                List<TimedSpan> rLine = new ArrayList<>(spans.size());
                for (TimedSpan sp : spans) {
                    String rom = romanizeKoreanSpan(sp.text);
                    rLine.add(new TimedSpan(rom, sp.begin, sp.end, sp.isBackground, sp.spaceBefore));
                }
                out.add(rLine);
            }
            return new TimedOutput(out, "ko-Latn");
        }

        if ("zh".equals(profile.scriptCode)) {
            String base = primarySubtag(xmlLang);
            String langTag = (base.isEmpty() ? "zh" : base) + "-Latn";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                Transliterator tr;
                try {
                    tr = Transliterator.getInstance(
                            "Han-Latin; NFD; [:Nonspacing Mark:] Remove; NFC");
                } catch (Throwable ignored) {
                    return null;
                }
                for (List<TimedSpan> spans : allLineSpans) {
                    List<TimedSpan> rLine = new ArrayList<>(spans.size());
                    for (TimedSpan sp : spans) {
                        String rom = cleanSpacing(tr.transliterate(sp.text));
                        rLine.add(new TimedSpan(rom, sp.begin, sp.end, sp.isBackground, sp.spaceBefore));
                    }
                    out.add(rLine);
                }
                return new TimedOutput(out, langTag);
            }
            return null;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Transliterator tr;
            try {
                tr = Transliterator.getInstance("Any-Latin; Latin-ASCII");
            } catch (Throwable ignored) {
                return null;
            }
            for (List<TimedSpan> spans : allLineSpans) {
                List<TimedSpan> rLine = new ArrayList<>(spans.size());
                for (TimedSpan sp : spans) {
                    String rom = cleanSpacing(tr.transliterate(sp.text));
                    rLine.add(new TimedSpan(rom, sp.begin, sp.end, sp.isBackground, sp.spaceBefore));
                }
                out.add(rLine);
            }
            String base = primarySubtag(xmlLang);
            String langTag = (base.isEmpty() ? profile.scriptCode : base) + "-Latn";
            return new TimedOutput(out, langTag);
        }

        return null;
    }

    /** Romanize plain lines offline (returning null if skipped by language filter or unsupported on API < 29). */
    @Nullable
    public static List<String> romanizePlainLines(@NonNull List<String> plainLines,
                                                  @Nullable String xmlLang,
                                                  @Nullable Set<String> allowedLanguages) {
        if (plainLines.isEmpty()) return null;
        List<List<TimedSpan>> wrapped = new ArrayList<>(plainLines.size());
        for (String line : plainLines) {
            wrapped.add(Collections.singletonList(new TimedSpan(line == null ? "" : line, "", "", false, false)));
        }
        TimedOutput out = romanizeTimedLines(wrapped, xmlLang, allowedLanguages);
        if (out == null) return null;
        List<String> result = new ArrayList<>(out.lineSpans.size());
        for (List<TimedSpan> lineSpans : out.lineSpans) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < lineSpans.size(); i++) {
                if (i > 0) sb.append(' ');
                sb.append(lineSpans.get(i).text);
            }
            result.add(cleanSpacing(sb.toString()));
        }
        return result;
    }

    /** Clears cached Kuromoji instance after downloading or deleting the on-demand dictionary. */
    public static void resetKuromoji() {
        synchronized (OfflineRomanizer.class) {
            kuromoji = null;
            kuromojiFailed = false;
        }
    }

    /** Offline Kana-only Hepburn fallback when Japanese Kanji dictionary &amp; network are both unavailable. */
    @NonNull
    public static List<String> romanizeJapaneseKanaFallback(@NonNull List<String> plainLines) {
        List<String> out = new ArrayList<>(plainLines.size());
        for (String line : plainLines) {
            out.add(cleanSpacing(kanaToHepburn(line != null ? line : "")));
        }
        return out;
    }

    private static boolean containsAnyKanji(@NonNull List<String> lines) {
        for (String line : lines) {
            if (line == null) continue;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if ((c >= '\u4E00' && c <= '\u9FFF') || (c >= '\u3400' && c <= '\u4DBF')) {
                    return true;
                }
            }
        }
        return false;
    }

    @Nullable
    private static Tokenizer getKuromoji() {
        if (kuromoji != null) return kuromoji;
        if (kuromojiFailed) return null;
        synchronized (OfflineRomanizer.class) {
            if (kuromoji != null) return kuromoji;
            if (kuromojiFailed) return null;
            try {
                Tokenizer downloaded = KuromojiDictionaryManager.createTokenizer(App.getContext());
                if (downloaded != null) {
                    kuromoji = downloaded;
                    return kuromoji;
                }
                return null;
            } catch (Throwable t) {
                kuromojiFailed = true;
                Log.w(TAG, "Failed to initialize Kuromoji tokenizer", t);
                return null;
            }
        }
    }

    @NonNull
    private static List<TimedSpan> romanizeJapaneseTimedLine(@NonNull List<TimedSpan> spans,
                                                             @Nullable Tokenizer tok) {
        if (spans.isEmpty()) return spans;
        if (tok == null) {
            List<TimedSpan> fallback = new ArrayList<>(spans.size());
            for (TimedSpan sp : spans) {
                fallback.add(new TimedSpan(cleanSpacing(kanaToHepburn(sp.text)),
                        sp.begin, sp.end, sp.isBackground, sp.spaceBefore));
            }
            return fallback;
        }

        List<TimedSpan> result = new ArrayList<>(spans.size());
        int idx = 0;
        while (idx < spans.size()) {
            boolean bg = spans.get(idx).isBackground;
            int endIdx = idx + 1;
            while (endIdx < spans.size() && spans.get(endIdx).isBackground == bg) {
                endIdx++;
            }
            result.addAll(romanizeJapaneseRun(spans.subList(idx, endIdx), tok, bg));
            idx = endIdx;
        }
        return result;
    }

    @NonNull
    private static List<TimedSpan> romanizeJapaneseRun(@NonNull List<TimedSpan> run,
                                                       @NonNull Tokenizer tok,
                                                       boolean isBg) {
        if (run.size() == 1) {
            TimedSpan only = run.get(0);
            String rom = romanizeJapaneseText(only.text, tok);
            return Collections.singletonList(new TimedSpan(rom, only.begin, only.end, isBg, only.spaceBefore));
        }

        StringBuilder full = new StringBuilder();
        int[] spanStart = new int[run.size()];
        int[] spanEnd = new int[run.size()];
        for (int i = 0; i < run.size(); i++) {
            TimedSpan sp = run.get(i);
            if (i > 0 && sp.spaceBefore) full.append(' ');
            spanStart[i] = full.length();
            full.append(sp.text);
            spanEnd[i] = full.length();
        }

        List<Token> tokens = tok.tokenize(full.toString());
        if (tokens.isEmpty()) {
            List<TimedSpan> fallback = new ArrayList<>(run.size());
            for (TimedSpan sp : run) {
                fallback.add(new TimedSpan(cleanSpacing(kanaToHepburn(sp.text)),
                        sp.begin, sp.end, isBg, sp.spaceBefore));
            }
            return fallback;
        }

        List<TimedSpan> out = new ArrayList<>(run.size());
        int si = 0, ti = 0;
        while (si < run.size()) {
            int groupSpanFirst = si;
            int groupSpanLast = si;
            int groupCharEnd = spanEnd[si];
            int groupTokFirst = ti;
            while (ti < tokens.size()) {
                Token t = tokens.get(ti);
                int tStart = t.getPosition();
                int tEnd = tStart + (t.getSurface() == null ? 0 : t.getSurface().length());
                if (tEnd <= spanStart[groupSpanFirst]) {
                    ti++;
                    groupTokFirst = ti;
                    continue;
                }
                if (tStart >= groupCharEnd) break;
                while (groupSpanLast + 1 < run.size() && spanStart[groupSpanLast + 1] < tEnd) {
                    groupSpanLast++;
                    groupCharEnd = Math.max(groupCharEnd, spanEnd[groupSpanLast]);
                }
                ti++;
            }

            StringBuilder groupRom = new StringBuilder();
            boolean prevSpaceOrOpen = true;
            for (int k = groupTokFirst; k < ti; k++) {
                Token t = tokens.get(k);
                String piece = tokenToRomaji(t);
                if (piece.isEmpty()) continue;
                if (piece.trim().isEmpty()) {
                    if (!prevSpaceOrOpen) {
                        groupRom.append(' ');
                        prevSpaceOrOpen = true;
                    }
                    continue;
                }
                boolean isAux = "助動詞".equals(t.getPartOfSpeechLevel1());
                boolean attachNoSpace = isClosingOrPunct(piece) || isAux;
                if (!prevSpaceOrOpen && !attachNoSpace) groupRom.append(' ');
                groupRom.append(piece);
                prevSpaceOrOpen = isOpeningBracket(piece);
            }

            String romText = cleanSpacing(groupRom.toString());
            if (romText.isEmpty()) {
                StringBuilder raw = new StringBuilder();
                for (int s = groupSpanFirst; s <= groupSpanLast; s++) raw.append(run.get(s).text);
                romText = cleanSpacing(kanaToHepburn(raw.toString()));
            }

            TimedSpan first = run.get(groupSpanFirst);
            TimedSpan last = run.get(groupSpanLast);
            boolean spaceBefore = first.spaceBefore || (!out.isEmpty() && !isClosingOrPunct(romText));
            out.add(new TimedSpan(romText, first.begin, last.end, isBg, spaceBefore));
            si = groupSpanLast + 1;
        }
        return out;
    }

    @NonNull
    private static String romanizeJapaneseText(@NonNull String text, @NonNull Tokenizer tok) {
        List<Token> tokens = tok.tokenize(text);
        StringBuilder sb = new StringBuilder(text.length() * 2);
        boolean prevSpaceOrOpen = true;
        for (Token t : tokens) {
            String piece = tokenToRomaji(t);
            if (piece.isEmpty()) continue;
            if (piece.trim().isEmpty()) {
                if (!prevSpaceOrOpen) {
                    sb.append(' ');
                    prevSpaceOrOpen = true;
                }
                continue;
            }
            boolean isAux = "助動詞".equals(t.getPartOfSpeechLevel1());
            boolean attachNoSpace = isClosingOrPunct(piece) || isAux;
            if (!prevSpaceOrOpen && !attachNoSpace) sb.append(' ');
            sb.append(piece);
            prevSpaceOrOpen = isOpeningBracket(piece);
        }
        return cleanSpacing(sb.toString());
    }

    @NonNull
    private static String tokenToRomaji(@NonNull Token t) {
        String surface = t.getSurface();
        if (surface == null || surface.isEmpty()) return "";
        if (surface.trim().isEmpty()) return " ";
        String pos1 = t.getPartOfSpeechLevel1();
        if (isPureLatinOrAscii(surface)) return surface;
        if ("記号".equals(pos1)) return normalizeJapanesePunctuation(surface);
        if ("助詞".equals(pos1)) {
            if ("は".equals(surface)) return "wa";
            if ("へ".equals(surface)) return "e";
            if ("を".equals(surface)) return "o";
        }
        String reading = t.getReading();
        if (reading == null || reading.isEmpty() || "*".equals(reading)) reading = surface;
        return kanaToHepburn(reading);
    }

    @NonNull
    static String kanaToHepburn(@NonNull String input) {
        String kata = toKatakana(input);
        StringBuilder out = new StringBuilder(kata.length() * 2);
        int n = kata.length();
        int i = 0;
        while (i < n) {
            char c = kata.charAt(i);
            if (c == 'ッ') {
                String nextRom = peekRomaji(kata, i + 1);
                if (!nextRom.isEmpty()) {
                    if (nextRom.startsWith("ch")) out.append('t');
                    else if (isConsonant(nextRom.charAt(0))) out.append(nextRom.charAt(0));
                }
                i++;
                continue;
            }
            if (c == 'ー') {
                if (out.length() > 0 && isVowel(out.charAt(out.length() - 1))) {
                    out.append(out.charAt(out.length() - 1));
                }
                i++;
                continue;
            }
            if (i + 1 < n) {
                String dig = KANA_DIGRAPHS.get(kata.substring(i, i + 2));
                if (dig != null) {
                    out.append(dig);
                    i += 2;
                    continue;
                }
            }
            if (c == 'ン') {
                out.append('n');
                String nextRom = peekRomaji(kata, i + 1);
                if (!nextRom.isEmpty() && (isVowel(nextRom.charAt(0)) || nextRom.charAt(0) == 'y')) {
                    out.append('\'');
                }
                i++;
                continue;
            }
            String single = KANA_SINGLES.get(c);
            out.append(single != null ? single : String.valueOf(c));
            i++;
        }
        return out.toString();
    }

    @NonNull
    private static String peekRomaji(@NonNull String kata, int idx) {
        if (idx >= kata.length()) return "";
        if (idx + 1 < kata.length()) {
            String dig = KANA_DIGRAPHS.get(kata.substring(idx, idx + 2));
            if (dig != null) return dig;
        }
        String single = KANA_SINGLES.get(kata.charAt(idx));
        return single != null ? single : "";
    }

    @NonNull
    private static String toKatakana(@NonNull String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            sb.append((c >= '\u3041' && c <= '\u3096') ? (char) (c + 0x60) : c);
        }
        return sb.toString();
    }

    @NonNull
    private static String romanizeKoreanSpan(@NonNull String spanText) {
        StringBuilder sb = new StringBuilder(spanText.length() * 3);
        boolean prevWasHangul = false;
        for (int i = 0; i < spanText.length(); i++) {
            char c = spanText.charAt(i);
            if (c >= '\uAC00' && c <= '\uD7A3') {
                if (prevWasHangul) sb.append(' ');
                int code = c - 0xAC00;
                int l = code / (21 * 28);
                int v = (code % (21 * 28)) / 28;
                int t = code % 28;
                sb.append(HANGUL_L[l]).append(HANGUL_V[v]).append(HANGUL_T[t]);
                prevWasHangul = true;
            } else {
                sb.append(c);
                prevWasHangul = false;
            }
        }
        return sb.toString();
    }

    private static final class ScriptProfile {
        boolean hasNonLatin;
        String scriptCode = "und";
    }

    @NonNull
    private static ScriptProfile analyzeScript(@NonNull List<String> lines, @Nullable String xmlLang) {
        ScriptProfile p = new ScriptProfile();
        int nonLatin = 0, kana = 0, hangul = 0, han = 0, cyr = 0, ar = 0, th = 0, hi = 0, el = 0, he = 0;

        for (String line : lines) {
            if (line == null) continue;
            for (int i = 0; i < line.length(); i++) {
                char c = line.charAt(i);
                if (!Character.isLetter(c)) continue;
                Character.UnicodeBlock b = Character.UnicodeBlock.of(c);
                if (b == null
                        || b == Character.UnicodeBlock.BASIC_LATIN
                        || b == Character.UnicodeBlock.LATIN_1_SUPPLEMENT
                        || b == Character.UnicodeBlock.LATIN_EXTENDED_A
                        || b == Character.UnicodeBlock.LATIN_EXTENDED_B
                        || b == Character.UnicodeBlock.LATIN_EXTENDED_ADDITIONAL) {
                    continue;
                }
                nonLatin++;
                if (b == Character.UnicodeBlock.HIRAGANA || b == Character.UnicodeBlock.KATAKANA) kana++;
                else if (b == Character.UnicodeBlock.HANGUL_SYLLABLES
                        || b == Character.UnicodeBlock.HANGUL_JAMO
                        || b == Character.UnicodeBlock.HANGUL_COMPATIBILITY_JAMO) hangul++;
                else if (b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                        || b == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A) han++;
                else if (b == Character.UnicodeBlock.CYRILLIC) cyr++;
                else if (b == Character.UnicodeBlock.ARABIC) ar++;
                else if (b == Character.UnicodeBlock.THAI) th++;
                else if (b == Character.UnicodeBlock.DEVANAGARI) hi++;
                else if (b == Character.UnicodeBlock.GREEK) el++;
                else if (b == Character.UnicodeBlock.HEBREW) he++;
            }
        }

        p.hasNonLatin = nonLatin >= 3;
        if (!p.hasNonLatin) return p;

        String lang = primarySubtag(xmlLang);
        if ("ja".equals(lang) || kana > 0) p.scriptCode = "ja";
        else if ("ko".equals(lang) || hangul > 0) p.scriptCode = "ko";
        else if ("zh".equals(lang) || han > 0) p.scriptCode = "zh";
        else if (cyr >= 2 || "ru".equals(lang)) p.scriptCode = "ru";
        else if (ar >= 2 || "ar".equals(lang)) p.scriptCode = "ar";
        else if (th >= 2 || "th".equals(lang)) p.scriptCode = "th";
        else if (hi >= 2 || "hi".equals(lang)) p.scriptCode = "hi";
        else if (el >= 2 || "el".equals(lang)) p.scriptCode = "el";
        else if (he >= 2 || "he".equals(lang)) p.scriptCode = "he";
        else p.scriptCode = lang.isEmpty() ? "und" : lang;

        return p;
    }

    @NonNull
    public static String primarySubtag(@Nullable String lang) {
        if (lang == null || lang.trim().isEmpty()) return "";
        String norm = lang.trim().toLowerCase(Locale.US).replace('_', '-');
        int dash = norm.indexOf('-');
        return dash > 0 ? norm.substring(0, dash) : norm;
    }

    private static boolean isPureLatinOrAscii(@NonNull String s) {
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) > 0x024F) return false;
        }
        return true;
    }

    @NonNull
    private static String normalizeJapanesePunctuation(@NonNull String s) {
        return s.replace('、', ',').replace('。', '.').replace('！', '!').replace('？', '?')
                .replace('（', '(').replace('）', ')').replace('「', '"').replace('」', '"')
                .replace('『', '"').replace('』', '"').replace('　', ' ');
    }

    private static boolean isClosingOrPunct(@NonNull String s) {
        if (s.isEmpty()) return false;
        char c = s.charAt(0);
        return c == ',' || c == '.' || c == '!' || c == '?' || c == ')' || c == ']'
                || c == ';' || c == ':' || c == '…' || c == '\'' || c == '"';
    }

    private static boolean isOpeningBracket(@NonNull String s) {
        if (s.isEmpty()) return false;
        char c = s.charAt(s.length() - 1);
        return c == '(' || c == '[' || c == ' ';
    }

    private static boolean isVowel(char c) {
        return c == 'a' || c == 'e' || c == 'i' || c == 'o' || c == 'u';
    }

    private static boolean isConsonant(char c) {
        return c >= 'a' && c <= 'z' && !isVowel(c);
    }

    @NonNull
    private static String cleanSpacing(@NonNull String s) {
        return s.replaceAll("\\s+([,.!?;:)])", "$1")
                .replaceAll("(\\()\\s+", "$1")
                .replaceAll("\\s{2,}", " ")
                .trim();
    }
}
