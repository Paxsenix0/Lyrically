package com.paxsenix.lyrically.util;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.media.MediaScannerConnection;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.util.Log;

import com.kyant.taglib.Metadata;
import com.kyant.taglib.TagLib;
import com.paxsenix.lyrically.App;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public class LocalUtils {

	private static final String TAG = "LocalUtils-Lyrically";
	private static final Pattern INVALID_FILENAME_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]+");
	private static final Pattern HAS_LRC_METADATA_HEADER = Pattern.compile("(?is)^\\s*\\[(?:ti|ar|al|by|offset):[^\\]]*\\]");
	private static final String[] EMBEDDED_LYRICS_KEYS = {"LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS"};

	private static final String AUDIO_SELECTION =
			"(" + MediaStore.Audio.Media.IS_MUSIC + " != 0 OR "
					+ MediaStore.Audio.Media.MIME_TYPE
					+ " IN ('audio/mpeg','audio/mp4','audio/flac','audio/x-flac','audio/ogg','audio/opus','audio/x-wav','audio/wav','audio/aac'))"
					+ " AND " + MediaStore.Audio.Media.IS_RINGTONE + " = 0"
					+ " AND " + MediaStore.Audio.Media.IS_NOTIFICATION + " = 0"
					+ " AND " + MediaStore.Audio.Media.IS_ALARM + " = 0";

	public static ArrayList<HashMap<String, Object>> getAllSongs(Context context) {
		ArrayList<HashMap<String, Object>> cached = App.localMusicListMap;
		if (cached != null) {
			return cached;
		}
		SharedPreferences theme = context.getSharedPreferences("theme", Context.MODE_PRIVATE);
		boolean onlyWithoutLyrics = theme.contains("showSongsWithoutLyrics");
		ArrayList<HashMap<String, Object>> songListMap = new ArrayList<>();
		ArrayList<String> projList = new ArrayList<>();
		projList.add(MediaStore.Audio.Media._ID);
		projList.add(MediaStore.Audio.Media.TITLE);
		projList.add(MediaStore.Audio.Media.ARTIST);
		projList.add(MediaStore.Audio.Media.ARTIST_ID);
		projList.add(MediaStore.Audio.Media.ALBUM);
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			projList.add(MediaStore.Audio.Media.ALBUM_ARTIST);
		}
		projList.add(MediaStore.Audio.Media.DATA);
		projList.add(MediaStore.Audio.Media.YEAR);
		projList.add(MediaStore.Audio.Media.ALBUM_ID);
		projList.add(MediaStore.Audio.Media.MIME_TYPE);
		projList.add(MediaStore.Audio.Media.TRACK);
		projList.add(MediaStore.Audio.Media.DURATION);
		projList.add(MediaStore.Audio.Media.DATE_ADDED);
		projList.add(MediaStore.Audio.Media.DATE_MODIFIED);
		String[] projection = projList.toArray(new String[0]);
		String orderBy = MediaStore.Audio.Media.TITLE + " COLLATE NOCASE";
		Cursor cursor = context.getContentResolver().query(
				MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
				projection,
				AUDIO_SELECTION,
				null,
				orderBy
		);
		if (cursor == null) {
			App.localMusicListMap = songListMap;
			return songListMap;
		}

		try {
			int idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID);
			int titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE);
			int artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST);
			int artistIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST_ID);
			int albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM);
			int albumArtistCol = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
					? cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ARTIST)
					: -1;
			int dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA);
			int yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR);
			int albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID);
			int mimeTypeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE);
			int trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK);
			int durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION);
			int dateAddedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED);
			int dateModifiedCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED);

			while (cursor.moveToNext()) {
				long songId = cursor.getLong(idCol);
				String title = cursor.getString(titleCol);
				String artist = cursor.getString(artistCol);
				String artistId = cursor.getString(artistIdCol);
				String album = cursor.getString(albumCol);
				String albumArtist = albumArtistCol >= 0 ? cursor.getString(albumArtistCol) : null;
				String data = cursor.getString(dataCol);
				if (data == null || data.isEmpty()) continue;

				int yearInt = cursor.getInt(yearCol);
				String year = cursor.getString(yearCol);
				long albumIdLong = cursor.getLong(albumIdCol);
				String albumId = cursor.getString(albumIdCol);
				String mimeType = cursor.getString(mimeTypeCol);
				String track = cursor.getString(trackCol);
				long duration = cursor.getLong(durationCol);
				long dateAddedLong = cursor.getLong(dateAddedCol);
				long dateModifiedLong = cursor.getLong(dateModifiedCol);
				String dateAdded = cursor.getString(dateAddedCol);
				String dateModified = cursor.getString(dateModifiedCol);
				Uri imgUri = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
						? ContentUris.appendId(
								MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.buildUpon(), songId
						).appendPath("albumart").build()
						: ContentUris.withAppendedId(
								Uri.parse("content://media/external/audio/albumart"), albumIdLong);

				if (onlyWithoutLyrics && hasAnyLocalLyrics(context, data)) {
					continue;
				}

				HashMap<String, Object> map = new HashMap<>();
				map.put("id", songId);
				map.put("title", title != null && !title.isEmpty() ? title : "Unknown Title");
				map.put("author", artist != null && !artist.isEmpty() ? artist : "Unknown Artist");
				map.put("artistId", artistId);
				map.put("album", album);
				map.put("albumArtist", albumArtist);
				map.put("data", data);
				map.put("year", year);
				map.put("yearInt", yearInt);
				map.put("albumId", albumId);
				map.put("mimeType", mimeType);
				map.put("track", track);
				map.put("duration", duration > 0 ? millisecondsToDuration(duration) : "00:00");
				map.put("durationMs", duration);
				map.put("dateAdded", dateAdded);
				map.put("dateAddedLong", dateAddedLong);
				map.put("dateModified", dateModified);
				map.put("dateModifiedLong", dateModifiedLong);
				map.put("thumbnail", imgUri.toString());
				songListMap.add(map);
			}
		} finally {
			cursor.close();
		}

		App.localMusicListMap = songListMap;
		return songListMap;
	}

	public static ArrayList<HashMap<String, Object>> getSongFolders(Context context) {
		ArrayList<HashMap<String, Object>> cached = App.cacheLocalFolders;
		if (cached != null) {
			return cached;
		}
		ArrayList<HashMap<String, Object>> folders = new ArrayList<>();
		HashMap<String, Integer> folderSongCount = new HashMap<>();
		String[] projection = {MediaStore.Audio.Media.DATA};
		Cursor cursor = context.getContentResolver().query(
				MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
				projection,
				AUDIO_SELECTION,
				null,
				null
		);
		if (cursor != null) {
			try {
				int dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA);
				while (cursor.moveToNext()) {
					String path = cursor.getString(dataCol);
					String folder = extractFolderPath(path);
					if (folder != null) {
						folderSongCount.put(folder, folderSongCount.getOrDefault(folder, 0) + 1);
					}
				}
			} finally {
				cursor.close();
			}
		}

		for (Map.Entry<String, Integer> entry : folderSongCount.entrySet()) {
			HashMap<String, Object> folderInfo = new HashMap<>();
			folderInfo.put("folder", entry.getKey());
			folderInfo.put("songCount", entry.getValue());
			folders.add(folderInfo);
		}

		App.cacheLocalFolders = folders;
		return folders;
	}

	public static ArrayList<HashMap<String, Object>> filterSongs() {
		ArrayList<HashMap<String, Object>> blacklist = App.blacklistedFolders;
		if (blacklist == null || blacklist.isEmpty()) {
			return null;
		}
		ArrayList<HashMap<String, Object>> allSongs = App.localMusicListMap;
		if (allSongs == null) {
			return new ArrayList<>();
		}

		Set<String> blacklistedFolderPaths = new HashSet<>();
		for (HashMap<String, Object> map : blacklist) {
			if (map != null && map.get("folder") != null) {
				blacklistedFolderPaths.add(String.valueOf(map.get("folder")));
			}
		}

		ArrayList<HashMap<String, Object>> resultList = new ArrayList<>();
		for (HashMap<String, Object> song : allSongs) {
			if (song == null || song.get("data") == null) continue;
			String folderPath = extractFolderPath(String.valueOf(song.get("data")));
			if (folderPath == null || !blacklistedFolderPaths.contains(folderPath)) {
				resultList.add(song);
			}
		}
		return resultList;
	}

	public static void invalidateLibraryCache() {
		App.localMusicListMap = null;
		App.cacheLocalFolders = null;
	}

	public static boolean isLocalAudioFilePath(String path) {
		if (path == null || path.trim().isEmpty()) return false;
		File file = new File(path);
		return file.isAbsolute() && file.getParentFile() != null && file.exists() && file.isFile();
	}

	public static boolean hasAnyLocalLyrics(Context context, String audioPath) {
		if (audioPath == null || audioPath.isEmpty()) return false;
		if (doesFileExist(toLrcFile(audioPath))) return true;
		if (doesFileExist(toTtmlFile(audioPath))) return true;
		if (doesFileExist(toTxtFile(audioPath))) return true;
		return !getLyricsFromLocal(context, audioPath).isEmpty();
	}

	public static String readSidecarOrEmbeddedLyrics(Context context, String audioPath) {
		if (audioPath == null || audioPath.isEmpty()) return "";
		String[] sidecars = {toTtmlFile(audioPath), toLrcFile(audioPath), toTxtFile(audioPath)};
		for (String sidecar : sidecars) {
			if (sidecar != null && doesFileExist(sidecar)) {
				String content = readTextFile(sidecar);
				if (!content.trim().isEmpty()) return content;
			}
		}
		return getLyricsFromLocal(context, audioPath);
	}

	public static String readTextFile(String path) {
		if (path == null || path.isEmpty()) return "";
		File file = new File(path);
		if (!file.exists() || !file.isFile()) return "";
		StringBuilder sb = new StringBuilder();
		try (BufferedReader reader = new BufferedReader(
				new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8))) {
			String line;
			boolean first = true;
			while ((line = reader.readLine()) != null) {
				if (!first) sb.append('\n');
				sb.append(line);
				first = false;
			}
		} catch (IOException e) {
			Log.e(TAG, "Failed reading text file: " + path, e);
		}
		return sb.toString();
	}

	public static ParcelFileDescriptor getFileDescriptorFromPath(Context context, String filePath, String mode) {
		if (context == null || filePath == null || filePath.isEmpty()) return null;
		ContentResolver resolver = context.getContentResolver();
		Uri uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;

		String[] projection = {MediaStore.Audio.Media._ID};
		String selection = MediaStore.Audio.Media.DATA + "=?";
		String[] selectionArgs = {filePath};

		Cursor cursor = resolver.query(uri, projection, selection, selectionArgs, null);
		if (cursor != null) {
			try {
				if (cursor.moveToFirst()) {
					int idIdx = cursor.getColumnIndex(MediaStore.Audio.Media._ID);
					if (idIdx >= 0) {
						long fileId = cursor.getLong(idIdx);
						if (fileId >= 0) {
							Uri fileUri = ContentUris.withAppendedId(uri, fileId);
							try {
								ParcelFileDescriptor pfd = resolver.openFileDescriptor(fileUri, mode);
								if (pfd != null) return pfd;
							} catch (FileNotFoundException | SecurityException e) {
								Log.w(TAG, "MediaStore openFileDescriptor failed (" + mode + "), trying direct file", e);
							}
						}
					}
				}
			} finally {
				cursor.close();
			}
		}

		try {
			File file = new File(filePath);
			if (file.exists() && file.isFile()) {
				return ParcelFileDescriptor.open(file, parseModeBits(mode));
			}
		} catch (Exception e) {
			Log.e(TAG, "Direct ParcelFileDescriptor.open failed: " + filePath, e);
		}
		return null;
	}

	private static int parseModeBits(String mode) {
		if ("rw".equals(mode)) {
			return ParcelFileDescriptor.MODE_READ_WRITE;
		}
		if ("w".equals(mode)) {
			return ParcelFileDescriptor.MODE_WRITE_ONLY;
		}
		return ParcelFileDescriptor.MODE_READ_ONLY;
	}

	public static String millisecondsToDuration(long milliseconds) {
		long seconds = Math.max(0L, milliseconds) / 1000L;
		long hours = seconds / 3600L;
		long minutes = (seconds % 3600L) / 60L;
		long remainingSeconds = seconds % 60L;

		if (hours > 0) {
			return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, remainingSeconds);
		} else {
			return String.format(Locale.US, "%02d:%02d", minutes, remainingSeconds);
		}
	}

	public static String toLrcFile(String filePath) {
		return replaceExtension(filePath, ".lrc");
	}

	public static String toTtmlFile(String filePath) {
		return replaceExtension(filePath, ".ttml");
	}

	public static String toTxtFile(String filePath) {
		return replaceExtension(filePath, ".txt");
	}

	private static String replaceExtension(String filePath, String ext) {
		if (filePath == null || filePath.isEmpty()) return null;
		int lastSep = filePath.lastIndexOf(File.separatorChar);
		int dot = filePath.lastIndexOf('.');
		String base = (dot > lastSep) ? filePath.substring(0, dot) : filePath;
		return base + ext;
	}

	public static String sanitizeFilename(String input) {
		if (input == null) return "Unknown";
		String sanitized = INVALID_FILENAME_CHARS.matcher(input).replaceAll("_").trim();
		while (sanitized.contains("..")) {
			sanitized = sanitized.replace("..", "_");
		}
		while (sanitized.endsWith(".")) {
			sanitized = sanitized.substring(0, sanitized.length() - 1).trim();
		}
		if (sanitized.isEmpty()) return "Unknown";
		if (sanitized.length() > 120) {
			sanitized = sanitized.substring(0, 120).trim();
		}
		return sanitized;
	}

	private static String resolveOutputFilePath(String title, String artist, String appFolder, String audioPath, String extension) {
		if (audioPath != null && !audioPath.trim().isEmpty()) {
			File audioFile = new File(audioPath);
			if (audioFile.isAbsolute() && audioFile.getParentFile() != null) {
				return replaceExtension(audioPath, extension);
			}
		}
		String safeTitle = sanitizeFilename(title);
		String safeArtist = sanitizeFilename(artist);
		String safeFolder = sanitizeFilename(appFolder != null ? appFolder : "Lyrically");
		File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
		File targetDir = new File(downloadsDir, safeFolder);
		return new File(targetDir, safeTitle + " - " + safeArtist + extension).getAbsolutePath();
	}

	public static boolean writeLrcToFile(Context context, String title, String artist, String lyrics, String generatedUsingString, String path) {
		return writeLrcToFile(context, title, artist, lyrics, generatedUsingString, path, LyricsFormatUtils.extractOffsetMs(lyrics));
	}

	public static boolean writeLrcToFile(Context context, String title, String artist, String lyrics, String generatedUsingString, String path, int offsetMs) {
		if (lyrics == null || lyrics.trim().isEmpty()) return false;
		String content;
		String bodyWithoutOffset = LyricsFormatUtils.stripOffsetTag(lyrics);
		if (HAS_LRC_METADATA_HEADER.matcher(bodyWithoutOffset).find()) {
			content = offsetMs != 0
					? LyricsFormatUtils.applyOffsetTag(bodyWithoutOffset, offsetMs)
					: lyrics;
		} else {
			String safeTitle = title != null ? title : "";
			String safeArtist = artist != null ? artist : "";
			String by = generatedUsingString != null ? generatedUsingString : "Lyrically";
			String offsetTag = LyricsFormatUtils.formatOffsetTag(offsetMs);
			content = "[ti:" + safeTitle + "]\n[ar:" + safeArtist + "]\n" + offsetTag + "\n[by:Generated using " + by + "]\n" + bodyWithoutOffset;
		}
		String targetFile = resolveOutputFilePath(title, artist, generatedUsingString, path, ".lrc");
		boolean ok = writeFile(targetFile, content);
		if (ok && context != null) {
			scanMediaFile(context, targetFile);
		}
		return ok;
	}

	public static boolean writeTtmlToFile(Context context, String title, String artist, String lyrics, String generatedUsingString, String path) {
		if (lyrics == null || lyrics.trim().isEmpty()) return false;
		String targetFile = resolveOutputFilePath(title, artist, generatedUsingString, path, ".ttml");
		boolean ok = writeFile(targetFile, lyrics);
		if (ok && context != null) {
			scanMediaFile(context, targetFile);
		}
		return ok;
	}

	public static boolean writeTxtToFile(Context context, String title, String artist, String lyrics, String generatedUsingString, String path) {
		if (lyrics == null || lyrics.trim().isEmpty()) return false;
		String targetFile = resolveOutputFilePath(title, artist, generatedUsingString, path, ".txt");
		boolean ok = writeFile(targetFile, lyrics);
		if (ok && context != null) {
			scanMediaFile(context, targetFile);
		}
		return ok;
	}

	public static boolean writeFile(String path, String str) {
		if (path == null || path.isEmpty() || str == null) return false;
		File target = new File(path);
		File parent = target.getParentFile();
		if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.exists()) {
			Log.e(TAG, "Failed to create directory: " + parent.getAbsolutePath());
			return false;
		}

		File tempFile = new File(parent, target.getName() + ".tmp");
		try (BufferedWriter writer = new BufferedWriter(
				new OutputStreamWriter(new FileOutputStream(tempFile, false), StandardCharsets.UTF_8))) {
			writer.write(str);
			writer.flush();
		} catch (IOException e) {
			Log.e(TAG, "Failed writing temp file: " + tempFile.getAbsolutePath(), e);
			//noinspection ResultOfMethodCallIgnored
			tempFile.delete();
			return false;
		}

		if (target.exists() && !target.delete()) {
			// Fall back to direct overwrite if rename cannot replace target on some FUSE filesystems
			try (BufferedWriter writer = new BufferedWriter(
					new OutputStreamWriter(new FileOutputStream(target, false), StandardCharsets.UTF_8))) {
				writer.write(str);
				writer.flush();
				//noinspection ResultOfMethodCallIgnored
				tempFile.delete();
				return true;
			} catch (IOException e) {
				Log.e(TAG, "Failed overwriting file: " + target.getAbsolutePath(), e);
				//noinspection ResultOfMethodCallIgnored
				tempFile.delete();
				return false;
			}
		}

		if (!tempFile.renameTo(target)) {
			try (BufferedWriter writer = new BufferedWriter(
					new OutputStreamWriter(new FileOutputStream(target, false), StandardCharsets.UTF_8))) {
				writer.write(str);
				writer.flush();
				return true;
			} catch (IOException e) {
				Log.e(TAG, "Failed finalizing file: " + target.getAbsolutePath(), e);
				return false;
			} finally {
				//noinspection ResultOfMethodCallIgnored
				tempFile.delete();
			}
		}
		return true;
	}

	public static boolean doesFileExist(String filePath) {
		if (filePath == null || filePath.isEmpty()) return false;
		File file = new File(filePath);
		return file.exists();
	}

	public static void makeDir(String path) {
		if (path != null && !path.isEmpty() && !doesFileExist(path)) {
			//noinspection ResultOfMethodCallIgnored
			new File(path).mkdirs();
		}
	}

	public static boolean isTagEmbeddingSupported() {
		return Build.VERSION.SDK_INT >= Build.VERSION_CODES.M;
	}

	public static String getLyricsFromLocal(Context context, String filePath) {
		if (!isTagEmbeddingSupported() || context == null || filePath == null || filePath.isEmpty()) return "";
		try (ParcelFileDescriptor fd = getFileDescriptorFromPath(context, filePath, "r")) {
			if (fd == null) return "";
			int dupFd = fd.dup().detachFd();
			Metadata metadata = TagLib.INSTANCE.getMetadata(dupFd, false);
			if (metadata == null) return "";
			HashMap<String, String[]> propertyMap = metadata.getPropertyMap();
			if (propertyMap == null) return "";

			for (String key : EMBEDDED_LYRICS_KEYS) {
				String[] values = propertyMap.get(key);
				if (values != null && values.length > 0) {
					StringBuilder sb = new StringBuilder();
					for (String value : values) {
						if (value != null && !value.trim().isEmpty()) {
							if (sb.length() > 0) sb.append('\n');
							sb.append(value);
						}
					}
					if (sb.length() > 0) {
						return sb.toString();
					}
				}
			}
			return "";
		} catch (SecurityException e) {
			Log.w(TAG, "Permission denied reading lyrics from " + filePath, e);
			return "";
		} catch (Throwable t) {
			Log.e(TAG, "Error reading embedded lyrics from " + filePath, t);
			return "";
		}
	}

	public static boolean embedLyricsInFile(Context context, String filePath, String lyrics) {
		if (!isTagEmbeddingSupported() || context == null || filePath == null || filePath.isEmpty()
				|| lyrics == null || lyrics.trim().isEmpty()) {
			return false;
		}
		try (ParcelFileDescriptor fd = getFileDescriptorFromPath(context, filePath, "rw")) {
			if (fd == null) {
				Log.e(TAG, "File descriptor is null for " + filePath);
				return false;
			}
			int readDupFd = fd.dup().detachFd();
			Metadata metadata = TagLib.INSTANCE.getMetadata(readDupFd, false);
			if (metadata == null) {
				Log.e(TAG, "Metadata is null for " + filePath);
				return false;
			}
			HashMap<String, String[]> propertyMap = metadata.getPropertyMap();
			if (propertyMap == null) {
				propertyMap = new HashMap<>();
			}
			propertyMap.put("LYRICS", new String[]{lyrics});

			int saveDupFd = fd.dup().detachFd();
			boolean saved = TagLib.INSTANCE.savePropertyMap(saveDupFd, propertyMap);
			if (saved) {
				scanMediaFile(context, filePath);
			}
			return saved;
		} catch (SecurityException e) {
			Log.w(TAG, "Permission denied embedding lyrics into " + filePath, e);
			return false;
		} catch (Throwable t) {
			Log.e(TAG, "Error embedding lyrics into " + filePath, t);
			return false;
		}
	}

	public static void scanMediaFile(Context context, String filePath) {
		if (context == null || filePath == null || filePath.isEmpty()) return;
		try {
			MediaScannerConnection.scanFile(context.getApplicationContext(), new String[]{filePath}, null, null);
		} catch (Exception e) {
			Log.w(TAG, "MediaScannerConnection failed for " + filePath, e);
		}
	}

	private static String extractFolderPath(String filePath) {
		if (filePath == null || filePath.isEmpty()) return null;
		int idx = filePath.lastIndexOf('/');
		if (idx <= 0) return null;
		return filePath.substring(0, idx);
	}
}
