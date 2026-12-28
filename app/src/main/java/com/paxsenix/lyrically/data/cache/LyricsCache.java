package com.paxsenix.lyrically.data.cache;

import android.content.Context;
import android.util.Log;

import androidx.annotation.Nullable;

import com.paxsenix.lyrically.providers.ProviderUtils;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;

public final class LyricsCache {

	private static final String TAG = "LyricsCache";
	private static final String CACHE_DIR_NAME = "lyrics_cache";
	private static final int MAX_ENTRIES = 150;

	public static final class Entry {
		public final String providerKey;
		public final String type;
		public final String lyrics;
		public final String ttmlLyrics;
		public final String appleJson;
		public final long cachedAt;

		public Entry(String providerKey, String type, String lyrics, String ttmlLyrics, String appleJson, long cachedAt) {
			this.providerKey = providerKey != null ? providerKey : "";
			this.type = type != null ? type : "";
			this.lyrics = lyrics != null ? lyrics : "";
			this.ttmlLyrics = ttmlLyrics != null ? ttmlLyrics : "";
			this.appleJson = appleJson != null ? appleJson : "";
			this.cachedAt = cachedAt;
		}

		public boolean hasContent() {
			return !appleJson.trim().isEmpty() || !lyrics.trim().isEmpty() || !ttmlLyrics.trim().isEmpty();
		}
	}

	private LyricsCache() {
	}

	@Nullable
	public static Entry get(Context context, String title, String artist) {
		if (context == null || title == null || title.trim().isEmpty()) return null;
		File file = cacheFile(context, title, artist);
		if (file == null || !file.exists() || !file.isFile()) return null;

		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
			StringBuilder sb = new StringBuilder();
			String line;
			while ((line = reader.readLine()) != null) {
				sb.append(line);
			}
			JSONObject obj = new JSONObject(sb.toString());
			Entry entry = new Entry(
					obj.optString("providerKey", ""),
					obj.optString("type", ""),
					obj.optString("lyrics", ""),
					obj.optString("ttmlLyrics", ""),
					obj.optString("appleJson", ""),
					obj.optLong("cachedAt", 0L)
			);
			if (!entry.hasContent()) return null;
			// Touch mtime for LRU ordering
			//noinspection ResultOfMethodCallIgnored
			file.setLastModified(System.currentTimeMillis());
			return entry;
		} catch (Exception e) {
			Log.w(TAG, "Failed reading cache entry", e);
			return null;
		}
	}

	private static final Object LOCK = new Object();

	public static void put(Context context, String title, String artist, Entry entry) {
		if (context == null || title == null || title.trim().isEmpty() || entry == null || !entry.hasContent()) {
			return;
		}
		File dir = cacheDir(context);
		if (dir == null) return;
		if (!dir.exists() && !dir.mkdirs()) return;

		File file = cacheFile(context, title, artist);
		if (file == null) return;

		synchronized (LOCK) {
			try {
				JSONObject obj = new JSONObject();
				obj.put("providerKey", entry.providerKey);
				obj.put("type", entry.type);
				obj.put("lyrics", entry.lyrics);
				obj.put("ttmlLyrics", entry.ttmlLyrics);
				obj.put("appleJson", entry.appleJson);
				obj.put("cachedAt", entry.cachedAt > 0 ? entry.cachedAt : System.currentTimeMillis());

				File tmp = new File(dir, file.getName() + "." + System.nanoTime() + ".tmp");
				try (BufferedWriter writer = new BufferedWriter(
						new OutputStreamWriter(new FileOutputStream(tmp, false), StandardCharsets.UTF_8))) {
					writer.write(obj.toString());
					writer.flush();
				}
				if (!tmp.renameTo(file)) {
					if (file.exists()) {
						//noinspection ResultOfMethodCallIgnored
						file.delete();
					}
					if (!tmp.renameTo(file)) {
						//noinspection ResultOfMethodCallIgnored
						tmp.delete();
					}
				}
				trimIfNeeded(dir);
			} catch (Exception e) {
				Log.w(TAG, "Failed writing cache entry", e);
			}
		}
	}

	public static void clear(Context context) {
		if (context == null) return;
		File dir = cacheDir(context);
		if (dir == null || !dir.exists()) return;
		synchronized (LOCK) {
			File[] files = dir.listFiles();
			if (files == null) return;
			for (File f : files) {
				//noinspection ResultOfMethodCallIgnored
				f.delete();
			}
		}
	}

	private static void trimIfNeeded(File dir) {
		File[] raw = dir.listFiles((d, name) -> name != null && !name.endsWith(".tmp"));
		if (raw == null || raw.length <= MAX_ENTRIES) return;
		// Snapshot lastModified before sorting so TimSort comparator is strictly consistent
		final long[] mtimes = new long[raw.length];
		final Integer[] order = new Integer[raw.length];
		for (int i = 0; i < raw.length; i++) {
			mtimes[i] = raw[i].lastModified();
			order[i] = i;
		}
		Arrays.sort(order, (a, b) -> Long.compare(mtimes[a], mtimes[b]));
		int toRemove = raw.length - MAX_ENTRIES;
		for (int i = 0; i < toRemove; i++) {
			//noinspection ResultOfMethodCallIgnored
			raw[order[i]].delete();
		}
	}

	@Nullable
	private static File cacheDir(Context context) {
		File base = context.getApplicationContext().getCacheDir();
		return base != null ? new File(base, CACHE_DIR_NAME) : null;
	}

	@Nullable
	private static File cacheFile(Context context, String title, String artist) {
		File dir = cacheDir(context);
		if (dir == null) return null;
		String key = ProviderUtils.normalize(title) + "\u0000" + ProviderUtils.normalize(artist != null ? artist : "");
		return new File(dir, sha256(key) + ".json");
	}

	private static String sha256(String input) {
		try {
			MessageDigest md = MessageDigest.getInstance("SHA-256");
			byte[] bytes = md.digest(input.getBytes(StandardCharsets.UTF_8));
			StringBuilder hex = new StringBuilder(bytes.length * 2);
			for (byte b : bytes) {
				hex.append(Character.forDigit((b >> 4) & 0xF, 16));
				hex.append(Character.forDigit(b & 0xF, 16));
			}
			return hex.toString();
		} catch (Exception e) {
			return String.valueOf(input.hashCode());
		}
	}
}
