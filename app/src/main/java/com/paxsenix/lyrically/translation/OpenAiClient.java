package com.paxsenix.lyrically.translation;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * Minimal OpenAI-compatible Chat Completions client supporting both standard JSON
 * and Server-Sent Events (SSE) responses for AI lyrics translation.
 */
public final class OpenAiClient {

    private static final String TAG = "Lyrically-AI";
    private static final int CONNECT_TIMEOUT_MS = 15_000;
    private static final int READ_TIMEOUT_MS = 90_000;

    private final String baseUrl;
    private final String apiKey;
    private final String model;

    public OpenAiClient(@Nullable String baseUrl, @Nullable String apiKey, @Nullable String model) {
        String b = baseUrl == null ? "" : baseUrl.trim();
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        this.baseUrl = b;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model == null ? "" : model.trim();
    }

    @Nullable
    public String chat(@Nullable String systemPrompt, @NonNull String userPrompt) {
        Result r = chatFull(systemPrompt, userPrompt, false);
        return r.ok ? r.content : null;
    }

    public static final class Result {
        public final boolean ok;
        @Nullable public final String content;
        @Nullable public final String error;

        private Result(boolean ok, @Nullable String content, @Nullable String error) {
            this.ok = ok;
            this.content = content;
            this.error = error;
        }

        @NonNull
        public static Result success(@NonNull String content) {
            return new Result(true, content, null);
        }

        @NonNull
        public static Result failure(@NonNull String error) {
            return new Result(false, null, error);
        }
    }

    @NonNull
    public Result chatFull(@Nullable String systemPrompt, @NonNull String userPrompt) {
        return chatFull(systemPrompt, userPrompt, false);
    }

    @NonNull
    public Result chatFull(@Nullable String systemPrompt,
                           @NonNull String userPrompt,
                           boolean stream) {
        if (baseUrl.isEmpty() || model.isEmpty()) {
            return Result.failure("Base URL and model are required");
        }
        String endpoint = baseUrl + "/chat/completions";
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (stream) {
                conn.setRequestProperty("Accept", "text/event-stream, application/json");
                conn.setRequestProperty("Cache-Control", "no-cache");
            }
            if (!apiKey.isEmpty()) {
                conn.setRequestProperty("Authorization", "Bearer " + apiKey);
            }

            JSONArray messages = new JSONArray();
            if (systemPrompt != null && !systemPrompt.isEmpty()) {
                messages.put(new JSONObject()
                        .put("role", "system")
                        .put("content", systemPrompt));
            }
            messages.put(new JSONObject()
                    .put("role", "user")
                    .put("content", userPrompt));

            JSONObject payload = new JSONObject()
                    .put("model", model)
                    .put("messages", messages);
            if (stream) {
                payload.put("stream", true);
            }

            byte[] body = payload.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = conn.getOutputStream()) {
                out.write(body);
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String errorBody = readAll(conn.getErrorStream());
                Log.w(TAG, "Chat call failed HTTP " + code + " body=" + truncate(errorBody, 400));
                return Result.failure("HTTP " + code + ": " + truncate(errorBody, 180));
            }

            if (stream) {
                String contentType = conn.getContentType();
                boolean declaredSse = contentType != null
                        && contentType.toLowerCase(Locale.US).contains("text/event-stream");
                return readStreamOrFallback(conn.getInputStream(), declaredSse);
            }

            String responseBody = readAll(conn.getInputStream());
            return parseStandardJson(responseBody);
        } catch (Throwable t) {
            Log.w(TAG, "Chat call threw", t);
            return Result.failure(t.getClass().getSimpleName()
                    + (t.getMessage() == null ? "" : ": " + t.getMessage()));
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @NonNull
    private Result readStreamOrFallback(@Nullable InputStream in, boolean declaredSse) throws IOException {
        if (in == null) return Result.failure("Empty response stream");
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            if (declaredSse) {
                return parseSseLines(reader, null);
            }
            String firstLine;
            while ((firstLine = reader.readLine()) != null) {
                if (!firstLine.trim().isEmpty()) break;
            }
            if (firstLine == null) return Result.failure("Empty response body");
            if (firstLine.startsWith("data:") || firstLine.startsWith("event:")) {
                return parseSseLines(reader, firstLine);
            }
            StringBuilder raw = new StringBuilder(firstLine);
            String line;
            while ((line = reader.readLine()) != null) {
                raw.append('\n').append(line);
            }
            return parseStandardJson(raw.toString());
        }
    }

    @NonNull
    private Result parseSseLines(@NonNull BufferedReader reader, @Nullable String firstLine) throws IOException {
        StringBuilder fullContent = new StringBuilder();
        String line = firstLine != null ? firstLine : reader.readLine();
        while (line != null) {
            if (line.startsWith("data:")) {
                String data = line.substring(5).trim();
                if ("[DONE]".equals(data)) break;
                if (!data.isEmpty()) {
                    try {
                        JSONObject chunk = new JSONObject(data);
                        String piece = extractChunkContent(chunk);
                        if (piece != null) fullContent.append(piece);
                    } catch (Throwable ignored) {}
                }
            }
            line = reader.readLine();
        }
        return fullContent.length() == 0
                ? Result.failure("Stream ended with no content")
                : Result.success(fullContent.toString());
    }

    @Nullable
    private static String extractChunkContent(@NonNull JSONObject chunk) {
        JSONArray choices = chunk.optJSONArray("choices");
        if (choices == null || choices.length() == 0) return null;
        JSONObject first = choices.optJSONObject(0);
        if (first == null) return null;
        JSONObject delta = first.optJSONObject("delta");
        if (delta != null && !delta.isNull("content")) {
            return delta.optString("content", null);
        }
        JSONObject message = first.optJSONObject("message");
        if (message != null && !message.isNull("content")) {
            return message.optString("content", null);
        }
        return null;
    }

    @NonNull
    private Result parseStandardJson(@NonNull String responseBody) {
        try {
            JSONObject root = new JSONObject(responseBody);
            JSONArray choices = root.optJSONArray("choices");
            if (choices == null || choices.length() == 0) {
                return Result.failure("No choices in response");
            }
            JSONObject message = choices.getJSONObject(0).optJSONObject("message");
            String content = (message == null || message.isNull("content"))
                    ? null
                    : message.optString("content", null);
            if (content == null) return Result.failure("No content in response");
            return Result.success(content);
        } catch (Throwable t) {
            return Result.failure("Invalid JSON: " + t.getMessage());
        }
    }

    @NonNull
    private static String readAll(@Nullable InputStream in) throws IOException {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (sb.length() > 0) sb.append('\n');
                sb.append(line);
            }
        }
        return sb.toString();
    }

    @NonNull
    private static String truncate(@Nullable String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : (s.substring(0, max) + "…");
    }
}
