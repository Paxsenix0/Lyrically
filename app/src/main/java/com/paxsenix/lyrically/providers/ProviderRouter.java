package com.paxsenix.lyrically.providers;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import com.paxsenix.lyrically.providers.impl.AppleMusicProvider;
import com.paxsenix.lyrically.providers.impl.DeezerProvider;
import com.paxsenix.lyrically.providers.impl.GeniusProvider;
import com.paxsenix.lyrically.providers.impl.KugouProvider;
import com.paxsenix.lyrically.providers.impl.LrcRedProvider;
import com.paxsenix.lyrically.providers.impl.LrclibProvider;
import com.paxsenix.lyrically.providers.impl.MusixmatchProvider;
import com.paxsenix.lyrically.providers.impl.NeteaseProvider;
import com.paxsenix.lyrically.providers.impl.QQProvider;
import com.paxsenix.lyrically.providers.impl.YoutubeMusicProvider;

public class ProviderRouter {

	public static final String DEFAULT_PROVIDER = "am";

	private static final Map<String, LyricsProvider> providers = new LinkedHashMap<>();
	private static final Map<String, String> displayNames = new LinkedHashMap<>();

	public static synchronized void init() {
		if (!providers.isEmpty()) return;
		register("am", "Apple Music", new AppleMusicProvider());
		register("lrcred", "lrc.red", new LrcRedProvider());
		register("mxm", "Musixmatch", new MusixmatchProvider());
		register("lrclib", "LRCLIB", new LrclibProvider());
		register("dzr", "Deezer", new DeezerProvider());
		register("ytm", "YouTube Music", new YoutubeMusicProvider());
		register("netease", "NetEase Cloud", new NeteaseProvider());
		register("qq", "QQ Music", new QQProvider());
		register("k", "KuGou", new KugouProvider());
		register("g", "Genius", new GeniusProvider());
	}

	private static void register(String key, String displayName, LyricsProvider provider) {
		providers.put(key, provider);
		displayNames.put(key, displayName);
	}

	@NonNull
	public static LyricsProvider getProvider(@Nullable String src) {
		if (providers.isEmpty()) init();
		LyricsProvider p = src != null ? providers.get(src) : null;
		return p != null ? p : providers.get(DEFAULT_PROVIDER);
	}

	@Nullable
	public static LyricsProvider findProvider(@Nullable String src) {
		if (providers.isEmpty()) init();
		return src != null ? providers.get(src) : null;
	}

	public static String getDisplayName(@Nullable String key) {
		if (displayNames.isEmpty()) init();
		String name = key != null ? displayNames.get(key) : null;
		return name != null ? name : (key != null ? key : "");
	}

	public static List<String> getAllProviderKeys() {
		if (providers.isEmpty()) init();
		return Collections.unmodifiableList(new ArrayList<>(providers.keySet()));
	}
}
