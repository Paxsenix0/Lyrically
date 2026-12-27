package com.paxsenix.lyrically.net;

import android.content.Context;

import com.paxsenix.lyrically.App;
import com.paxsenix.lyrically.BuildConfig;

import java.io.File;
import java.util.concurrent.TimeUnit;

import okhttp3.Cache;
import okhttp3.Interceptor;
import okhttp3.OkHttpClient;

public final class ApiClient {

	private static final long CACHE_SIZE_BYTES = 16L * 1024L * 1024L;
	private static volatile OkHttpClient client;

	private ApiClient() {
	}

	public static OkHttpClient getClient() {
		OkHttpClient existing = client;
		if (existing != null) return existing;
		synchronized (ApiClient.class) {
			if (client == null) {
				OkHttpClient.Builder builder = new OkHttpClient.Builder()
						.connectTimeout(15, TimeUnit.SECONDS)
						.readTimeout(20, TimeUnit.SECONDS)
						.writeTimeout(15, TimeUnit.SECONDS)
						.callTimeout(30, TimeUnit.SECONDS);

				Context ctx = App.getContext();
				if (ctx != null) {
					File cacheDir = new File(ctx.getCacheDir(), "http_cache");
					builder.cache(new Cache(cacheDir, CACHE_SIZE_BYTES));
				}

				if (BuildConfig.DEBUG) {
					attachDebugLoggingInterceptor(builder);
				}

				client = builder.build();
			}
			return client;
		}
	}

	private static void attachDebugLoggingInterceptor(OkHttpClient.Builder builder) {
		try {
			Class<?> cls = Class.forName("okhttp3.logging.HttpLoggingInterceptor");
			Object logging = cls.getDeclaredConstructor().newInstance();
			Class<?> levelCls = Class.forName("okhttp3.logging.HttpLoggingInterceptor$Level");
			Object headersLevel = levelCls.getMethod("valueOf", String.class).invoke(null, "HEADERS");
			cls.getMethod("setLevel", levelCls).invoke(logging, headersLevel);
			java.lang.reflect.Method redact = cls.getMethod("redactHeader", String.class);
			redact.invoke(logging, "Authorization");
			redact.invoke(logging, "Cookie");
			redact.invoke(logging, "Media-User-Token");
			redact.invoke(logging, "X-Signature");
			if (logging instanceof Interceptor) {
				builder.addInterceptor((Interceptor) logging);
			}
		} catch (Throwable ignored) {
		}
	}
}
