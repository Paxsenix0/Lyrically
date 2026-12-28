package com.paxsenix.lyrically.providers.impl;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.NonNull;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.net.ApiClient;
import com.paxsenix.lyrically.net.HttpClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Scrapes and caches Apple Music's public web Bearer JWT token
 */
public class AppleTokenManager {

	private static final String PREFS_TOKEN_CACHE = "apple_music_token_cache";
	private static final String KEY_BEARER = "bearer_token";
	private static final String SCRAPE_USER_AGENT =
			"Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:128.0) Gecko/20100101 Firefox/128.0";

	private static final Pattern INDEX_JS_PATTERN = Pattern.compile("/assets/index~[^/\"'\\s<>]+\\.js");
	private static final Pattern JWT_PATTERN = Pattern.compile("eyJ[A-Za-z0-9_=\\-]+\\.[A-Za-z0-9_=\\-]+\\.[A-Za-z0-9_=\\-]+");

	private String cachedToken = null;
	private boolean fetching = false;
	private final List<TokenCallback> pendingCallbacks = new ArrayList<>();
	private final Object lock = new Object();

	public interface TokenCallback {
		void onTokenReceived(String token);

		void onError(Exception e);
	}

	public AppleTokenManager() {
		this.cachedToken = loadPersistedToken();
	}

	public void getToken(TokenCallback callback) {
		String existing;
		synchronized (lock) {
			if (cachedToken == null) {
				cachedToken = loadPersistedToken();
			}
			existing = cachedToken;
			if (existing == null) {
				pendingCallbacks.add(callback);
				if (fetching) {
					return;
				}
				fetching = true;
			}
		}

		if (existing != null) {
			HttpClient.runOnBackground(() -> callback.onTokenReceived(existing));
			return;
		}

		fetchFromHost("https://music.apple.com", true);
	}

	private void fetchFromHost(String hostUrl, boolean allowBetaFallback) {
		Request mainPageRequest = new Request.Builder()
				.url(hostUrl)
				.header("User-Agent", SCRAPE_USER_AGENT)
				.build();

		ApiClient.getClient().newCall(mainPageRequest).enqueue(new Callback() {
			@Override
			public void onFailure(@NonNull Call call, @NonNull IOException e) {
				if (allowBetaFallback) {
					fetchFromHost("https://beta.music.apple.com", false);
				} else {
					dispatchError(new Exception("Error fetching Apple Music page: " + e.getMessage(), e));
				}
			}

			@Override
			public void onResponse(@NonNull Call call, @NonNull Response response) {
				String mainPageBody;
				try (Response res = response) {
					if (!res.isSuccessful()) {
						if (allowBetaFallback) {
							fetchFromHost("https://beta.music.apple.com", false);
						} else {
							dispatchError(new Exception("Apple Music page failed (HTTP " + res.code() + ")"));
						}
						return;
					}
					ResponseBody body = res.body();
					mainPageBody = body != null ? body.string() : "";
				} catch (IOException e) {
					if (allowBetaFallback) {
						fetchFromHost("https://beta.music.apple.com", false);
					} else {
						dispatchError(new Exception("Error reading Apple Music page: " + e.getMessage(), e));
					}
					return;
				}

				Matcher indexJsMatcher = INDEX_JS_PATTERN.matcher(mainPageBody);
				if (!indexJsMatcher.find()) {
					if (allowBetaFallback) {
						fetchFromHost("https://beta.music.apple.com", false);
					} else {
						dispatchError(new Exception("Could not find Apple Music script bundle URL"));
					}
					return;
				}

				String indexJsUri = indexJsMatcher.group();
				Request indexJsRequest;
				try {
					indexJsRequest = new Request.Builder()
							.url(hostUrl + indexJsUri)
							.header("User-Agent", SCRAPE_USER_AGENT)
							.build();
				} catch (Throwable t) {
					if (allowBetaFallback) {
						fetchFromHost("https://beta.music.apple.com", false);
					} else {
						dispatchError(new Exception("Invalid Apple Music JS URL: " + t.getMessage(), t));
					}
					return;
				}

				ApiClient.getClient().newCall(indexJsRequest).enqueue(new Callback() {
					@Override
					public void onFailure(@NonNull Call call, @NonNull IOException e) {
						if (allowBetaFallback) {
							fetchFromHost("https://beta.music.apple.com", false);
						} else {
							dispatchError(new Exception("Error fetching Apple Music JS: " + e.getMessage(), e));
						}
					}

					@Override
					public void onResponse(@NonNull Call call, @NonNull Response response) {
						try {
							String indexJsBody;
							try (Response res = response) {
								if (!res.isSuccessful()) {
									if (allowBetaFallback) {
										fetchFromHost("https://beta.music.apple.com", false);
									} else {
										dispatchError(new Exception("Apple Music JS failed (HTTP " + res.code() + ")"));
									}
									return;
								}
								ResponseBody body = res.body();
								indexJsBody = body != null ? body.string() : "";
							} catch (IOException e) {
								if (allowBetaFallback) {
									fetchFromHost("https://beta.music.apple.com", false);
								} else {
									dispatchError(new Exception("Error reading Apple Music JS: " + e.getMessage(), e));
								}
								return;
							}

							String chosen = chooseBestJwt(indexJsBody);
							if (chosen == null) {
								if (allowBetaFallback) {
									fetchFromHost("https://beta.music.apple.com", false);
								} else {
									dispatchError(new Exception("Could not find Apple Music bearer token"));
								}
								return;
							}

							dispatchSuccess(chosen);
						} catch (Throwable t) {
							dispatchError(new Exception("Error parsing Apple Music JS: " + t.getMessage(), t));
						}
					}
				});
			}
		});
	}

	private static String chooseBestJwt(String jsBody) {
		Matcher m = JWT_PATTERN.matcher(jsBody);
		String first = null;
		while (m.find()) {
			String candidate = m.group();
			if (first == null) first = candidate;
			String decoded = decodeJwtPayload(candidate);
			if (decoded.contains("AMPWebPlay") || decoded.contains("WebPlayKid")) {
				return candidate;
			}
		}
		return first;
	}

	private static String decodeJwtPayload(String jwt) {
		try {
			String[] parts = jwt.split("\\.");
			if (parts.length < 2) return "";
			byte[] bytes = android.util.Base64.decode(parts[1],
					android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP | android.util.Base64.NO_PADDING);
			return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
		} catch (Throwable ignored) {
			return "";
		}
	}

	private void dispatchSuccess(String token) {
		savePersistedToken(token);
		List<TokenCallback> callbacks;
		synchronized (lock) {
			cachedToken = token;
			fetching = false;
			callbacks = new ArrayList<>(pendingCallbacks);
			pendingCallbacks.clear();
		}
		for (TokenCallback cb : callbacks) {
			HttpClient.runOnBackground(() -> cb.onTokenReceived(token));
		}
	}

	private void dispatchError(Exception e) {
		List<TokenCallback> callbacks;
		synchronized (lock) {
			fetching = false;
			callbacks = new ArrayList<>(pendingCallbacks);
			pendingCallbacks.clear();
		}
		for (TokenCallback cb : callbacks) {
			HttpClient.runOnBackground(() -> cb.onError(e));
		}
	}

	public void clearToken() {
		synchronized (lock) {
			cachedToken = null;
		}
		savePersistedToken("");
	}

	private static String loadPersistedToken() {
		Context ctx = App.getContext();
		if (ctx == null) return null;
		SharedPreferences sp = ctx.getSharedPreferences(PREFS_TOKEN_CACHE, Context.MODE_PRIVATE);
		String val = sp.getString(KEY_BEARER, "");
		return (val != null && !val.trim().isEmpty()) ? val.trim() : null;
	}

	private static void savePersistedToken(String token) {
		Context ctx = App.getContext();
		if (ctx == null) return;
		ctx.getSharedPreferences(PREFS_TOKEN_CACHE, Context.MODE_PRIVATE)
				.edit()
				.putString(KEY_BEARER, token != null ? token : "")
				.apply();
	}
}
