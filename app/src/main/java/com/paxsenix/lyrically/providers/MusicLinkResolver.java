package com.paxsenix.lyrically.providers;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.BuildConfig;
import com.paxsenix.lyrically.net.ApiClient;
import com.paxsenix.lyrically.net.HttpClient;
import com.paxsenix.lyrically.data.prefs.AppPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import com.paxsenix.lyrically.providers.impl.AppleTokenManager;

/**
 * Resolves pasted or shared music URLs (Apple Music, lrc.red, Spotify, Deezer,
 * YouTube / YouTube Music, and generic OpenGraph music pages) into track identifiers
 * and/or title + artist metadata for instant lyrics lookup.
 */
public final class MusicLinkResolver {

	private static final String BROWSER_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
	private static final String LRCRED_UA = "Lyrically/" + BuildConfig.VERSION_NAME + " (https://lyrics.paxsenix.org; alex24dzn@proton.me)";
	private static final AppleTokenManager APPLE_TOKEN_MANAGER = new AppleTokenManager();

	private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s<>\"'\\)\\]]+", Pattern.CASE_INSENSITIVE);
	private static final Pattern DIGITS_ONLY = Pattern.compile("^[0-9]{4,20}$");
	private static final Pattern TWO_LETTER_COUNTRY = Pattern.compile("^[a-zA-Z]{2}$");
	private static final Pattern OG_TITLE_PATTERN = Pattern.compile(
			"<meta[^>]+(?:property|name)=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern OG_TITLE_REV_PATTERN = Pattern.compile(
			"<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']og:title[\"']",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern OG_DESC_PATTERN = Pattern.compile(
			"<meta[^>]+(?:property|name)=[\"']og:description[\"'][^>]+content=[\"']([^\"']+)[\"']",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern OG_DESC_REV_PATTERN = Pattern.compile(
			"<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']og:description[\"']",
			Pattern.CASE_INSENSITIVE);
	private static final Pattern HTML_TITLE_PATTERN = Pattern.compile(
			"<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE);

	public static final class ResolvedLink {
		/** Direct provider key when the URL maps to an exact track ID ("am", "lrcred"), or null for metadata search. */
		@Nullable public final String directProvider;
		@Nullable public final String trackId;
		@Nullable public final String storefront;
		@NonNull public final String title;
		@NonNull public final String artist;

		public ResolvedLink(@Nullable String directProvider,
							@Nullable String trackId,
							@Nullable String storefront,
							@NonNull String title,
							@NonNull String artist) {
			this.directProvider = directProvider;
			this.trackId = trackId;
			this.storefront = storefront;
			this.title = title;
			this.artist = artist;
		}

		public boolean hasQuery() {
			return !title.trim().isEmpty();
		}

		@NonNull
		public String buildSearchQuery() {
			if (!title.trim().isEmpty() && !artist.trim().isEmpty()) {
				return (title.trim() + " " + artist.trim()).trim();
			}
			return !title.trim().isEmpty() ? title.trim() : artist.trim();
		}
	}

	public interface Callback {
		void onResolved(@NonNull ResolvedLink result);

		void onError(@NonNull String message);
	}

	private MusicLinkResolver() {
	}

	/** Extracts the first http(s) URL from pasted or shared text, or null if none is present. */
	@Nullable
	public static String extractFirstUrl(@Nullable String text) {
		if (text == null || text.trim().isEmpty()) return null;
		Matcher m = URL_PATTERN.matcher(text);
		if (!m.find()) return null;
		String url = m.group();
		while (url.length() > 8 && (url.endsWith(".") || url.endsWith(",") || url.endsWith(";") || url.endsWith("!"))) {
			url = url.substring(0, url.length() - 1);
		}
		return url;
	}

	public static void resolve(@NonNull String rawUrl, @NonNull Callback callback) {
		HttpClient.runOnBackground(() -> {
			try {
				ResolvedLink resolved = resolveBlocking(rawUrl.trim());
				if (resolved != null) {
					HttpClient.runOnMain(() -> callback.onResolved(resolved));
				} else {
					HttpClient.runOnMain(() -> callback.onError("Could not recognize song from this link"));
				}
			} catch (Exception e) {
				String msg = e.getMessage() != null ? e.getMessage() : "Could not resolve music link";
				HttpClient.runOnMain(() -> callback.onError(msg));
			}
		});
	}

	@Nullable
	private static ResolvedLink resolveBlocking(@NonNull String rawUrl) {
		Uri uri = Uri.parse(rawUrl);
		String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.US) : "";

		// Follow short redirect links (spotify.link, deezer.page.link, link.deezer.com, music.apple.com shorteners)
		if (host.equals("spotify.link")
				|| host.equals("spoti.fi")
				|| host.equals("deezer.page.link")
				|| host.equals("link.deezer.com")
				|| host.equals("apple.co")) {
			String redirected = resolveRedirectUrl(rawUrl);
			if (redirected != null && !redirected.isEmpty()) {
				rawUrl = redirected;
				uri = Uri.parse(rawUrl);
				host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.US) : "";
			}
		}

		// 1. Apple Music (music.apple.com / beta.music.apple.com / geo.music.apple.com / itunes.apple.com)
		if (host.endsWith("music.apple.com") || host.equals("itunes.apple.com")) {
			return resolveAppleMusic(uri);
		}

		// 2. lrc.red (https://lrc.red/s/GBAYE9200070 or .ttml)
		if (host.equals("lrc.red") || host.endsWith(".lrc.red")) {
			return resolveLrcRed(uri);
		}

		// 3. Deezer (deezer.com/track/{id} or deezer.com/{cc}/track/{id})
		if (host.endsWith("deezer.com")) {
			return resolveDeezer(uri);
		}

		// 4. Spotify (open.spotify.com/track/{id})
		if (host.endsWith("spotify.com")) {
			return resolveSpotify(rawUrl);
		}

		// 5. YouTube Music / YouTube
		if (host.endsWith("youtube.com") || host.equals("youtu.be")) {
			return resolveYouTube(uri, rawUrl);
		}

		// 6. Generic fallback: inspect page OpenGraph tags
		return resolveGenericPage(rawUrl);
	}

	@Nullable
	private static ResolvedLink resolveAppleMusic(@NonNull Uri uri) {
		List<String> segments = uri.getPathSegments();
		String storefront = null;
		if (segments != null && !segments.isEmpty() && TWO_LETTER_COUNTRY.matcher(segments.get(0)).matches()) {
			storefront = AppPreferences.sanitizeStorefront(segments.get(0));
		}

		// Track ID can be in ?i=6762757738 (album track link) or last path segment on /song/.../6762757738
		String trackId = uri.getQueryParameter("i");
		if (trackId != null) {
			trackId = trackId.trim();
			if (!DIGITS_ONLY.matcher(trackId).matches()) {
				trackId = null;
			}
		}
		if (trackId == null && segments != null && !segments.isEmpty()) {
			boolean isSongPath = false;
			for (String seg : segments) {
				if ("song".equalsIgnoreCase(seg) || "music-video".equalsIgnoreCase(seg)) {
					isSongPath = true;
					break;
				}
			}
			String last = segments.get(segments.size() - 1);
			if (last.startsWith("id") && last.length() > 2) {
				last = last.substring(2);
			}
			if (isSongPath && DIGITS_ONLY.matcher(last).matches()) {
				trackId = last;
			}
		}

		if (trackId == null) {
			// Might be an album URL without ?i= — fall back to generic OpenGraph metadata
			return resolveGenericPage(uri.toString());
		}

		String title = "";
		String artist = "";
		String lookupCountry = storefront != null ? storefront : AppPreferences.getAppleStorefront(App.getContext());
		String lookupJson = fetchString("https://itunes.apple.com/lookup?id="
				+ ProviderUtils.urlEncode(trackId) + "&country=" + ProviderUtils.urlEncode(lookupCountry), BROWSER_UA);
		if (lookupJson != null) {
			try {
				JSONObject root = new JSONObject(lookupJson);
				JSONArray results = root.optJSONArray("results");
				if (results != null && results.length() > 0) {
					JSONObject first = results.optJSONObject(0);
					if (first != null) {
						title = first.optString("trackName", "").trim();
						artist = first.optString("artistName", "").trim();
					}
				}
			} catch (Exception ignored) {
			}
		}

		// Secondary fallback: Apple Music catalog API (handles Apple-Music-only IDs or iTunes Lookup rate limits)
		if (title.isEmpty()) {
			String[] catalogMeta = fetchAppleCatalogTrackInfo(trackId, lookupCountry, false);
			if (catalogMeta != null) {
				if (!catalogMeta[0].isEmpty()) title = catalogMeta[0];
				if (!catalogMeta[1].isEmpty()) artist = catalogMeta[1];
			}
		}

		// Fallback slug title if both metadata lookups failed
		if (title.isEmpty() && segments != null) {
			for (int i = 0; i < segments.size() - 1; i++) {
				if (("song".equalsIgnoreCase(segments.get(i)) || "album".equalsIgnoreCase(segments.get(i)))
						&& i + 1 < segments.size()
						&& !DIGITS_ONLY.matcher(segments.get(i + 1)).matches()) {
					title = slugToTitle(segments.get(i + 1));
					break;
				}
			}
		}

		return new ResolvedLink("am", trackId, storefront, title, artist);
	}

	@Nullable
	private static String[] fetchAppleCatalogTrackInfo(@NonNull String trackId, @NonNull String storefront, boolean isRetry) {
		String bearer = getAppleBearerSync();
		if (bearer == null || bearer.isEmpty()) return null;

		String url = "https://amp-api.music.apple.com/v1/catalog/"
				+ ProviderUtils.urlEncode(storefront)
				+ "/songs/"
				+ ProviderUtils.urlEncode(trackId);
		try {
			Request req = new Request.Builder()
					.url(url)
					.header("Authorization", "Bearer " + bearer)
					.header("Origin", "https://music.apple.com")
					.header("Referer", "https://music.apple.com/")
					.header("User-Agent", BROWSER_UA)
					.header("Accept", "application/json")
					.build();
			try (Response res = ApiClient.getClient().newCall(req).execute()) {
				int code = res.code();
				if ((code == 401 || code == 403) && !isRetry) {
					APPLE_TOKEN_MANAGER.clearToken();
					return fetchAppleCatalogTrackInfo(trackId, storefront, true);
				}
				if (!res.isSuccessful()) return null;
				ResponseBody body = res.body();
				if (body == null) return null;
				JSONObject root = new JSONObject(body.string());
				JSONArray data = root.optJSONArray("data");
				if (data == null || data.length() == 0) return null;
				JSONObject first = data.optJSONObject(0);
				JSONObject attrs = first != null ? first.optJSONObject("attributes") : null;
				if (attrs == null) return null;
				String name = attrs.optString("name", "").trim();
				String artist = attrs.optString("artistName", "").trim();
				if (!name.isEmpty()) {
					return new String[]{name, artist};
				}
			}
		} catch (Exception ignored) {
		}
		return null;
	}

	@Nullable
	private static String getAppleBearerSync() {
		CountDownLatch latch = new CountDownLatch(1);
		AtomicReference<String> tokenRef = new AtomicReference<>(null);
		APPLE_TOKEN_MANAGER.getToken(new AppleTokenManager.TokenCallback() {
			@Override
			public void onTokenReceived(String token) {
				tokenRef.set(token);
				latch.countDown();
			}

			@Override
			public void onError(Exception e) {
				latch.countDown();
			}
		});
		try {
			latch.await(10, TimeUnit.SECONDS);
		} catch (InterruptedException ignored) {
			Thread.currentThread().interrupt();
		}
		return tokenRef.get();
	}

	@Nullable
	private static ResolvedLink resolveLrcRed(@NonNull Uri uri) {
		List<String> segments = uri.getPathSegments();
		if (segments == null || segments.size() < 2 || !"s".equalsIgnoreCase(segments.get(0))) {
			return null;
		}
		String rawIsrc = segments.get(1);
		int dot = rawIsrc.indexOf('.');
		if (dot > 0) rawIsrc = rawIsrc.substring(0, dot);
		String isrc = rawIsrc.trim();
		if (isrc.isEmpty()) return null;

		String title = "";
		String artist = "";
		String json = fetchString("https://lrc.red/search.json?q=" + ProviderUtils.urlEncode(isrc), LRCRED_UA);
		if (json != null) {
			try {
				JSONObject root = new JSONObject(json);
				JSONArray hits = root.optJSONArray("hits");
				if (hits != null && hits.length() > 0) {
					JSONObject first = hits.optJSONObject(0);
					if (first != null) {
						title = first.optString("title", "").trim();
						artist = first.optString("artist", "").trim();
					}
				}
			} catch (Exception ignored) {
			}
		}

		return new ResolvedLink("lrcred", isrc, null, title, artist);
	}

	@Nullable
	private static ResolvedLink resolveDeezer(@NonNull Uri uri) {
		List<String> segments = uri.getPathSegments();
		String trackId = null;
		if (segments != null) {
			for (int i = 0; i < segments.size() - 1; i++) {
				if ("track".equalsIgnoreCase(segments.get(i)) && DIGITS_ONLY.matcher(segments.get(i + 1)).matches()) {
					trackId = segments.get(i + 1);
					break;
				}
			}
		}
		if (trackId == null) return resolveGenericPage(uri.toString());

		String json = fetchString("https://api.deezer.com/track/" + ProviderUtils.urlEncode(trackId), BROWSER_UA);
		if (json != null) {
			try {
				JSONObject obj = new JSONObject(json);
				String title = obj.optString("title", "").trim();
				JSONObject artistObj = obj.optJSONObject("artist");
				String artist = artistObj != null ? artistObj.optString("name", "").trim() : "";
				if (!title.isEmpty()) {
					return new ResolvedLink(null, trackId, null, title, artist);
				}
			} catch (Exception ignored) {
			}
		}
		return null;
	}

	@Nullable
	private static ResolvedLink resolveSpotify(@NonNull String rawUrl) {
		String html = fetchString(rawUrl, BROWSER_UA);
		if (html != null) {
			String ogTitle = extractMeta(html, OG_TITLE_PATTERN, OG_TITLE_REV_PATTERN);
			String ogDesc = extractMeta(html, OG_DESC_PATTERN, OG_DESC_REV_PATTERN);
			String artist = "";
			if (ogDesc != null && !ogDesc.isEmpty()) {
				// Format: "Radiohead · Pablo Honey · Song · 1993"
				String[] parts = ogDesc.split("\\s*[·•]\\s*");
				if (parts.length > 0) {
					artist = parts[0].trim();
				}
			}
			if (ogTitle != null && !ogTitle.isEmpty()) {
				return new ResolvedLink(null, null, null, unescapeHtml(ogTitle), unescapeHtml(artist));
			}
			String pageTitle = extractHtmlTitle(html);
			if (pageTitle != null && !pageTitle.isEmpty()) {
				// Format: "Creep - Song, Lyrics, and Music Video by Radiohead | Spotify"
				String cleaned = pageTitle.replaceAll("\\s*\\|\\s*Spotify\\s*$", "").trim();
				int byIdx = cleaned.toLowerCase(Locale.US).lastIndexOf(" by ");
				int dashIdx = cleaned.indexOf(" - ");
				if (dashIdx > 0 && byIdx > dashIdx) {
					String t = cleaned.substring(0, dashIdx).trim();
					String a = cleaned.substring(byIdx + 4).trim();
					if (!t.isEmpty()) {
						return new ResolvedLink(null, null, null, t, a);
					}
				}
			}
		}

		// Fallback to Spotify oEmbed
		String oembed = fetchString("https://open.spotify.com/oembed?url=" + ProviderUtils.urlEncode(rawUrl), BROWSER_UA);
		if (oembed != null) {
			try {
				JSONObject obj = new JSONObject(oembed);
				String title = obj.optString("title", "").trim();
				if (!title.isEmpty()) {
					return new ResolvedLink(null, null, null, title, "");
				}
			} catch (Exception ignored) {
			}
		}
		return null;
	}

	@Nullable
	private static ResolvedLink resolveYouTube(@NonNull Uri uri, @NonNull String rawUrl) {
		String videoId = uri.getQueryParameter("v");
		if ((videoId == null || videoId.isEmpty()) && "youtu.be".equalsIgnoreCase(uri.getHost())) {
			List<String> segs = uri.getPathSegments();
			if (segs != null && !segs.isEmpty()) videoId = segs.get(0);
		}
		String watchUrl = (videoId != null && !videoId.isEmpty())
				? "https://www.youtube.com/watch?v=" + ProviderUtils.urlEncode(videoId)
				: rawUrl;
		String json = fetchString("https://www.youtube.com/oembed?url=" + ProviderUtils.urlEncode(watchUrl) + "&format=json", BROWSER_UA);
		if (json != null) {
			try {
				JSONObject obj = new JSONObject(json);
				String rawTitle = obj.optString("title", "").trim();
				String rawAuthor = obj.optString("author_name", "").trim();
				rawAuthor = rawAuthor.replaceAll("(?i)\\s*-\\s*Topic\\s*$", "").trim();
				rawAuthor = rawAuthor.replaceAll("(?i)VEVO$", "").trim();

				String title = rawTitle;
				String artist = rawAuthor;
				// Many YT videos are titled "Artist - Song Title (Official Video)"
				title = title.replaceAll("(?i)\\s*[\\(\\[](?:official\\s*)?(?:music\\s*)?(?:video|audio|lyric(?:s)?\\s*video|visualizer|hd|4k|mv)[\\)\\]]", "").trim();
				int sep = title.indexOf(" - ");
				if (sep > 0 && sep + 3 < title.length()) {
					artist = title.substring(0, sep).trim();
					title = title.substring(sep + 3).trim();
				}
				if (!title.isEmpty()) {
					return new ResolvedLink(null, videoId, null, title, artist);
				}
			} catch (Exception ignored) {
			}
		}
		return null;
	}

	@Nullable
	private static ResolvedLink resolveGenericPage(@NonNull String rawUrl) {
		String html = fetchString(rawUrl, BROWSER_UA);
		if (html == null) return null;
		String ogTitle = extractMeta(html, OG_TITLE_PATTERN, OG_TITLE_REV_PATTERN);
		if (ogTitle == null || ogTitle.isEmpty()) {
			ogTitle = extractHtmlTitle(html);
		}
		if (ogTitle == null || ogTitle.trim().isEmpty()) return null;
		String clean = unescapeHtml(ogTitle).trim();
		clean = clean.replaceAll("(?i)\\s*[\\|\\-–—]\\s*(?:Apple Music|Spotify|YouTube Music|Deezer|TIDAL|SoundCloud).*$", "").trim();
		int sep = clean.indexOf(" - ");
		if (sep > 0 && sep + 3 < clean.length()) {
			return new ResolvedLink(null, null, null, clean.substring(sep + 3).trim(), clean.substring(0, sep).trim());
		}
		int by = clean.toLowerCase(Locale.US).lastIndexOf(" by ");
		if (by > 0 && by + 4 < clean.length()) {
			return new ResolvedLink(null, null, null, clean.substring(0, by).trim(), clean.substring(by + 4).trim());
		}
		return new ResolvedLink(null, null, null, clean, "");
	}

	@Nullable
	private static String resolveRedirectUrl(@NonNull String url) {
		try {
			Request req = new Request.Builder()
					.url(url)
					.header("User-Agent", BROWSER_UA)
					.build();
			try (Response res = ApiClient.getClient().newCall(req).execute()) {
				return res.request().url().toString();
			}
		} catch (Exception ignored) {
			return null;
		}
	}

	private static final int MAX_PAGE_BYTES = 512 * 1024;

	@Nullable
	private static String fetchString(@NonNull String url, @NonNull String userAgent) {
		try {
			Request req = new Request.Builder()
					.url(url)
					.header("User-Agent", userAgent)
					.header("Accept", "text/html,application/json,application/xml,*/*;q=0.5")
					.build();
			try (Response res = ApiClient.getClient().newCall(req).execute()) {
				if (!res.isSuccessful()) return null;
				String ct = res.header("Content-Type", "");
				if (ct != null) {
					String lower = ct.toLowerCase(Locale.US);
					if (lower.startsWith("audio/") || lower.startsWith("video/")
							|| lower.startsWith("image/") || lower.startsWith("application/octet-stream")) {
						return null;
					}
				}
				ResponseBody body = res.body();
				if (body == null) return null;
				try (java.io.InputStream is = body.byteStream();
					 java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream()) {
					byte[] buf = new byte[8192];
					int total = 0;
					int n;
					while ((n = is.read(buf)) > 0) {
						int take = Math.min(n, MAX_PAGE_BYTES - total);
						if (take > 0) {
							baos.write(buf, 0, take);
							total += take;
						}
						if (total >= MAX_PAGE_BYTES) break;
					}
					return baos.toString(java.nio.charset.StandardCharsets.UTF_8.name());
				}
			}
		} catch (Throwable ignored) {
			return null;
		}
	}

	@Nullable
	private static String extractMeta(@NonNull String html, @NonNull Pattern p1, @NonNull Pattern p2) {
		Matcher m1 = p1.matcher(html);
		if (m1.find()) return m1.group(1);
		Matcher m2 = p2.matcher(html);
		if (m2.find()) return m2.group(1);
		return null;
	}

	@Nullable
	private static String extractHtmlTitle(@NonNull String html) {
		Matcher m = HTML_TITLE_PATTERN.matcher(html);
		return m.find() ? unescapeHtml(m.group(1)).trim() : null;
	}

	@NonNull
	private static String slugToTitle(@NonNull String slug) {
		String[] parts = slug.replace('-', ' ').trim().split("\\s+");
		StringBuilder sb = new StringBuilder();
		for (String p : parts) {
			if (p.isEmpty()) continue;
			if (sb.length() > 0) sb.append(' ');
			sb.append(Character.toUpperCase(p.charAt(0)));
			if (p.length() > 1) sb.append(p.substring(1));
		}
		return sb.toString();
	}

	@NonNull
	private static String unescapeHtml(@Nullable String s) {
		if (s == null || s.isEmpty()) return "";
		return s.replace("&amp;", "&")
				.replace("&quot;", "\"")
				.replace("&#39;", "'")
				.replace("&#x27;", "'")
				.replace("&apos;", "'")
				.replace("&lt;", "<")
				.replace("&gt;", ">");
	}
}
