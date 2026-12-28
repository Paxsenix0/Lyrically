package com.paxsenix.lyrically.translation;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Lightweight client for the unofficial Google Translate {@code gtx} endpoint.
 * Translates and/or romanizes lyric lines in 1-2 batched POST requests with no API key.
 */
public final class GoogleTranslateClient {

    private static final String TAG = "Lyrically-GTrans";
    private static final String PRIMARY_ENDPOINT = "https://translate.googleapis.com/translate_a/single";
    private static final String FALLBACK_ENDPOINT = "https://translate.google.com/translate_a/single";
    private static final String CHROME_EX_ENDPOINT = "https://clients5.google.com/translate_a/t";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_CHUNK_CHARS = 900;
    private static final int MAX_RETRIES = 2;

    public static final class Result {
        @NonNull public final List<String> translations;
        @NonNull public final List<String> romanizations;
        @Nullable public final String detectedSourceLang;
        public final boolean partialFailure;

        Result(@NonNull List<String> translations,
               @NonNull List<String> romanizations,
               @Nullable String detectedSourceLang,
               boolean partialFailure) {
            this.translations = translations;
            this.romanizations = romanizations;
            this.detectedSourceLang = detectedSourceLang;
            this.partialFailure = partialFailure;
        }
    }

    @Nullable
    public Result translateLines(@NonNull List<String> lines,
                                 @NonNull String targetLang,
                                 boolean wantTranslation,
                                 boolean wantRomanization) {
        if (lines.isEmpty()) return null;

        List<String> allTrans = new ArrayList<>(lines.size());
        List<String> allRom = new ArrayList<>(lines.size());
        String detectedLang = null;
        boolean[] hadFailure = new boolean[]{false};

        int i = 0;
        int chunkIndex = 0;
        while (i < lines.size()) {
            List<String> chunk = new ArrayList<>();
            int chunkChars = 0;
            while (i < lines.size()) {
                String line = lines.get(i);
                if (!chunk.isEmpty() && chunkChars + line.length() + 1 > MAX_CHUNK_CHARS) {
                    break;
                }
                chunk.add(line);
                chunkChars += line.length() + 1;
                i++;
            }

            if (chunkIndex > 0) {
                sleepQuietly(120L);
            }
            chunkIndex++;

            ChunkResponse cr = requestChunkWithRetry(chunk, targetLang, wantTranslation, wantRomanization);
            if (cr == null) {
                return null;
            }
            if (detectedLang == null && cr.detectedLang != null && !cr.detectedLang.isEmpty()) {
                detectedLang = cr.detectedLang;
            }

            if (wantTranslation) {
                if (cr.translations.size() == chunk.size()) {
                    allTrans.addAll(cr.translations);
                } else {
                    fillMismatchedTranslations(chunk, targetLang, allTrans, hadFailure, 0);
                }
            }

            if (wantRomanization) {
                if (cr.romanizations.size() == chunk.size()) {
                    allRom.addAll(cr.romanizations);
                } else {
                    fillMismatchedRomanizations(chunk, targetLang, cr.romanizations, allRom, hadFailure, 0);
                }
            }
        }

        return new Result(allTrans, allRom, detectedLang, hadFailure[0]);
    }

    private void fillMismatchedTranslations(@NonNull List<String> chunk,
                                            @NonNull String targetLang,
                                            @NonNull List<String> out,
                                            @NonNull boolean[] hadFailure,
                                            int depth) {
        if (chunk.size() <= 1) {
            String single = chunk.get(0);
            sleepQuietly(100L);
            ChunkResponse one = requestChunkWithRetry(
                    Collections.singletonList(single), targetLang, true, false);
            if (one != null && !one.translations.isEmpty()) {
                out.add(joinSpace(one.translations));
            } else {
                hadFailure[0] = true;
                out.add(single);
            }
            return;
        }

        int mid = chunk.size() / 2;
        List<List<String>> halves = new ArrayList<>(2);
        halves.add(chunk.subList(0, mid));
        halves.add(chunk.subList(mid, chunk.size()));

        for (List<String> half : halves) {
            sleepQuietly(120L);
            ChunkResponse hr = requestChunkWithRetry(half, targetLang, true, false);
            if (hr != null && hr.translations.size() == half.size()) {
                out.addAll(hr.translations);
            } else if (depth < 4) {
                fillMismatchedTranslations(half, targetLang, out, hadFailure, depth + 1);
            } else if (hr != null && !hr.translations.isEmpty()) {
                hadFailure[0] = true;
                for (int k = 0; k < half.size(); k++) {
                    out.add(k < hr.translations.size() ? hr.translations.get(k) : half.get(k));
                }
            } else {
                hadFailure[0] = true;
                out.addAll(half);
            }
        }
    }

    private void fillMismatchedRomanizations(@NonNull List<String> chunk,
                                             @NonNull String targetLang,
                                             @NonNull List<String> initialRom,
                                             @NonNull List<String> out,
                                             @NonNull boolean[] hadFailure,
                                             int depth) {
        if (chunk.size() <= 1) {
            String single = chunk.get(0);
            if (!initialRom.isEmpty()) {
                String joined = joinSpace(initialRom);
                if (!joined.isEmpty()) {
                    out.add(joined);
                    return;
                }
            }
            sleepQuietly(100L);
            ChunkResponse one = requestChunkWithRetry(
                    Collections.singletonList(single), targetLang, false, true);
            if (one != null && !one.romanizations.isEmpty()) {
                out.add(joinSpace(one.romanizations));
            } else {
                hadFailure[0] = true;
                out.add(single);
            }
            return;
        }

        int mid = chunk.size() / 2;
        List<List<String>> halves = new ArrayList<>(2);
        halves.add(chunk.subList(0, mid));
        halves.add(chunk.subList(mid, chunk.size()));

        for (List<String> half : halves) {
            sleepQuietly(120L);
            ChunkResponse hr = requestChunkWithRetry(half, targetLang, false, true);
            if (hr != null && hr.romanizations.size() == half.size()) {
                out.addAll(hr.romanizations);
            } else if (depth < 4) {
                fillMismatchedRomanizations(half, targetLang,
                        hr != null ? hr.romanizations : Collections.emptyList(),
                        out, hadFailure, depth + 1);
            } else if (hr != null && !hr.romanizations.isEmpty()) {
                hadFailure[0] = true;
                for (int k = 0; k < half.size(); k++) {
                    String val = k < hr.romanizations.size() ? hr.romanizations.get(k) : "";
                    out.add(!val.isEmpty() ? val : half.get(k));
                }
            } else {
                hadFailure[0] = true;
                out.addAll(half);
            }
        }
    }

    @NonNull
    private static String joinSpace(@NonNull List<String> parts) {
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (p == null) continue;
            String t = p.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(t);
        }
        return sb.toString();
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static final class ChunkResponse {
        final List<String> translations;
        final List<String> romanizations;
        @Nullable final String detectedLang;

        ChunkResponse(List<String> translations,
                      List<String> romanizations,
                      @Nullable String detectedLang) {
            this.translations = translations;
            this.romanizations = romanizations;
            this.detectedLang = detectedLang;
        }
    }

    @Nullable
    private ChunkResponse requestChunkWithRetry(@NonNull List<String> chunk,
                                                @NonNull String targetLang,
                                                boolean wantTranslation,
                                                boolean wantRomanization) {
        String[] endpoints = new String[]{PRIMARY_ENDPOINT, FALLBACK_ENDPOINT};
        for (int attempt = 0; attempt <= MAX_RETRIES; attempt++) {
            String ep = endpoints[attempt % endpoints.length];
            ChunkResponse res = requestSingleEndpoint(ep, chunk, targetLang, wantTranslation, wantRomanization);
            if (res != null) {
                return res;
            }
            if (attempt < MAX_RETRIES) {
                sleepQuietly(350L * (1L << attempt));
            }
        }
        // Final mirror fallback for translation-only requests (clients5 dict-chrome-ex endpoint)
        if (wantTranslation && !wantRomanization) {
            return requestChromeExEndpoint(chunk, targetLang);
        }
        return null;
    }

    @Nullable
    private ChunkResponse requestSingleEndpoint(@NonNull String endpoint,
                                                @NonNull List<String> chunk,
                                                @NonNull String targetLang,
                                                boolean wantTranslation,
                                                boolean wantRomanization) {
        HttpURLConnection conn = null;
        try {
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) joined.append('\n');
                joined.append(chunk.get(i));
            }

            String tl = URLEncoder.encode(targetLang.isEmpty() ? "en" : targetLang, "UTF-8");
            StringBuilder urlBuilder = new StringBuilder(endpoint)
                    .append("?client=gtx&sl=auto&tl=").append(tl);
            if (wantTranslation || !wantRomanization) {
                urlBuilder.append("&dt=t");
            }
            if (wantRomanization) {
                urlBuilder.append("&dt=rm");
            }

            URL url = new URL(urlBuilder.toString());
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");

            String body = "q=" + URLEncoder.encode(joined.toString(), "UTF-8");
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Google Translate HTTP " + code + " from " + endpoint);
                return null;
            }

            String resp = readAll(conn.getInputStream());
            return parseResponse(resp);
        } catch (Throwable t) {
            Log.w(TAG, "Google Translate request failed (" + endpoint + ")", t);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Nullable
    private ChunkResponse requestChromeExEndpoint(@NonNull List<String> chunk,
                                                  @NonNull String targetLang) {
        HttpURLConnection conn = null;
        try {
            StringBuilder joined = new StringBuilder();
            for (int i = 0; i < chunk.size(); i++) {
                if (i > 0) joined.append('\n');
                joined.append(chunk.get(i));
            }

            String tl = URLEncoder.encode(targetLang.isEmpty() ? "en" : targetLang, "UTF-8");
            String fullUrl = CHROME_EX_ENDPOINT + "?client=dict-chrome-ex&sl=auto&tl=" + tl;
            URL url = new URL(fullUrl);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36");

            String body = "q=" + URLEncoder.encode(joined.toString(), "UTF-8");
            byte[] payload = body.getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(payload);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Google Translate fallback HTTP " + code);
                return null;
            }

            String resp = readAll(conn.getInputStream());
            JSONArray root = new JSONArray(resp);
            String translatedText = null;
            String detected = null;
            if (root.length() > 0) {
                Object first = root.get(0);
                if (first instanceof JSONArray) {
                    JSONArray pair = (JSONArray) first;
                    if (pair.length() > 0) {
                        Object inner = pair.get(0);
                        if (inner instanceof JSONArray) {
                            JSONArray innerArr = (JSONArray) inner;
                            translatedText = innerArr.optString(0, "");
                            detected = innerArr.length() > 1 ? innerArr.optString(1, null) : null;
                        } else {
                            translatedText = pair.optString(0, "");
                            detected = pair.length() > 1 ? pair.optString(1, null) : null;
                        }
                    }
                } else if (first instanceof String) {
                    translatedText = (String) first;
                }
            }
            if (translatedText == null || translatedText.isEmpty()) return null;
            return new ChunkResponse(splitLines(translatedText), Collections.emptyList(), detected);
        } catch (Throwable t) {
            Log.w(TAG, "Google Translate fallback endpoint failed", t);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Nullable
    private ChunkResponse parseResponse(@NonNull String json) {
        try {
            JSONArray root = new JSONArray(json);
            JSONArray sentences = root.optJSONArray(0);
            if (sentences == null) return null;

            StringBuilder transSb = new StringBuilder();
            StringBuilder romSb = new StringBuilder();

            for (int i = 0; i < sentences.length(); i++) {
                JSONArray seg = sentences.optJSONArray(i);
                if (seg == null) continue;

                String tSeg = !seg.isNull(0) ? seg.optString(0, "") : "";
                String oSeg = (seg.length() >= 2 && !seg.isNull(1)) ? seg.optString(1, "") : "";
                if (!tSeg.isEmpty()) {
                    transSb.append(tSeg);
                    // Google's gtx endpoint occasionally drops trailing '\n' from translated segments
                    // even though the paired source segment (seg[1]) still ends with '\n'.
                    if (oSeg.endsWith("\n") && !tSeg.endsWith("\n")) {
                        transSb.append('\n');
                    }
                } else if (oSeg.endsWith("\n")) {
                    transSb.append('\n');
                }

                if (seg.length() >= 4 && !seg.isNull(3)) {
                    String rm = seg.optString(3, "");
                    if (!rm.isEmpty()) {
                        if (romSb.length() > 0 && romSb.charAt(romSb.length() - 1) != '\n') {
                            romSb.append('\n');
                        }
                        romSb.append(rm);
                    }
                }
            }

            String detected = root.length() > 2 && !root.isNull(2) ? root.optString(2, null) : null;
            return new ChunkResponse(splitLines(transSb.toString()), splitLines(romSb.toString()), detected);
        } catch (Throwable t) {
            Log.w(TAG, "Failed parsing Google Translate JSON", t);
            return null;
        }
    }

    @NonNull
    private static List<String> splitLines(@NonNull String text) {
        List<String> out = new ArrayList<>();
        if (text.isEmpty()) return out;
        String[] raw = text.split("\\r?\\n", -1);
        for (String s : raw) {
            out.add(s.trim());
        }
        while (out.size() > 1 && out.get(out.size() - 1).isEmpty()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    @NonNull
    private static String readAll(@NonNull InputStream in) throws Exception {
        try (InputStream is = in; ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = is.read(buf)) > 0) {
                baos.write(buf, 0, n);
            }
            return baos.toString(StandardCharsets.UTF_8.name());
        }
    }
}
