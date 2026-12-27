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
    private static final String ENDPOINT = "https://translate.googleapis.com/translate_a/single";
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 15_000;
    private static final int MAX_CHUNK_CHARS = 1_100;

    public static final class Result {
        @NonNull public final List<String> translations;
        @NonNull public final List<String> romanizations;
        @Nullable public final String detectedSourceLang;

        Result(@NonNull List<String> translations,
               @NonNull List<String> romanizations,
               @Nullable String detectedSourceLang) {
            this.translations = translations;
            this.romanizations = romanizations;
            this.detectedSourceLang = detectedSourceLang;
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

        int i = 0;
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

            ChunkResponse cr = requestChunk(chunk, targetLang, wantTranslation, wantRomanization);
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
                    for (String single : chunk) {
                        ChunkResponse one = requestChunk(
                                Collections.singletonList(single), targetLang, true, false);
                        if (one != null && !one.translations.isEmpty()) {
                            allTrans.add(one.translations.get(0));
                        } else {
                            allTrans.add(single);
                        }
                    }
                }
            }

            if (wantRomanization) {
                if (cr.romanizations.size() == chunk.size()) {
                    allRom.addAll(cr.romanizations);
                } else {
                    for (int k = 0; k < chunk.size(); k++) {
                        if (k < cr.romanizations.size() && !cr.romanizations.get(k).isEmpty()) {
                            allRom.add(cr.romanizations.get(k));
                        } else {
                            ChunkResponse one = requestChunk(
                                    Collections.singletonList(chunk.get(k)), targetLang, false, true);
                            if (one != null && !one.romanizations.isEmpty()) {
                                allRom.add(one.romanizations.get(0));
                            } else {
                                allRom.add(chunk.get(k));
                            }
                        }
                    }
                }
            }
        }

        return new Result(allTrans, allRom, detectedLang);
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
    private ChunkResponse requestChunk(@NonNull List<String> chunk,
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
            StringBuilder urlBuilder = new StringBuilder(ENDPOINT)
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
                Log.w(TAG, "Google Translate HTTP " + code);
                return null;
            }

            String resp = readAll(conn.getInputStream());
            return parseResponse(resp);
        } catch (Throwable t) {
            Log.w(TAG, "Google Translate request failed", t);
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

                if (!seg.isNull(0)) {
                    transSb.append(seg.optString(0, ""));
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
