package com.paxsenix.lyrically.net;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import okhttp3.Call;
import okhttp3.Dispatcher;
import okhttp3.Headers;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class HttpClient {

	private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");
	private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
	private static final ExecutorService WORKER_EXECUTOR = Executors.newCachedThreadPool();

	private HttpClient() {
	}

	public interface Callback {
		void onResponse(String body);

		void onFailure(String message);

		default void onHttpError(int statusCode, String body) {
			onFailure("HTTP " + statusCode);
		}
	}

	@Nullable
	public static Call get(String url, Map<String, String> headers, Callback callback) {
		return get(url, headers, null, callback);
	}

	@Nullable
	public static Call get(String url, Map<String, String> headers, @Nullable Object tag, Callback callback) {
		try {
			Request.Builder builder = new Request.Builder()
					.url(url)
					.headers(toHeaders(headers))
					.get();
			if (tag != null) builder.tag(tag);
			return enqueue(builder.build(), callback);
		} catch (IllegalArgumentException e) {
			deliverFailure(callback, safeMessage(e, "Invalid request URL"));
			return null;
		}
	}

	@Nullable
	public static Call postJson(String url, Map<String, String> headers, String jsonBody, Callback callback) {
		return postJson(url, headers, jsonBody, null, callback);
	}

	@Nullable
	public static Call postJson(String url, Map<String, String> headers, String jsonBody, @Nullable Object tag, Callback callback) {
		try {
			Request.Builder builder = new Request.Builder()
					.url(url)
					.headers(toHeaders(headers))
					.post(RequestBody.create(jsonBody != null ? jsonBody : "{}", JSON));
			if (tag != null) builder.tag(tag);
			return enqueue(builder.build(), callback);
		} catch (IllegalArgumentException e) {
			deliverFailure(callback, safeMessage(e, "Invalid request URL"));
			return null;
		}
	}

	public static void cancelByTag(@Nullable Object tag) {
		if (tag == null) return;
		Dispatcher dispatcher = ApiClient.getClient().dispatcher();
		for (Call call : dispatcher.queuedCalls()) {
			if (tag.equals(call.request().tag())) {
				call.cancel();
			}
		}
		for (Call call : dispatcher.runningCalls()) {
			if (tag.equals(call.request().tag())) {
				call.cancel();
			}
		}
	}

	public static void runOnMain(Runnable action) {
		if (action == null) return;
		if (Looper.myLooper() == Looper.getMainLooper()) {
			action.run();
		} else {
			MAIN_HANDLER.post(action);
		}
	}

	public static void runOnBackground(Runnable action) {
		if (action != null) {
			WORKER_EXECUTOR.execute(action);
		}
	}

	private static Call enqueue(Request request, final Callback callback) {
		Call call = ApiClient.getClient().newCall(request);
		call.enqueue(new okhttp3.Callback() {
			@Override
			public void onFailure(@NonNull Call c, @NonNull final IOException e) {
				if (c.isCanceled()) return;
				deliverFailure(callback, safeMessage(e, "Network request failed"));
			}

			@Override
			public void onResponse(@NonNull Call c, @NonNull final Response response) {
				if (c.isCanceled()) {
					response.close();
					return;
				}
				final int code = response.code();
				final boolean successful = response.isSuccessful();
				final String body;
				try (Response res = response) {
					ResponseBody rb = res.body();
					body = rb != null ? rb.string().trim() : "";
				} catch (IOException e) {
					if (c.isCanceled()) return;
					deliverFailure(callback, safeMessage(e, "Failed reading response"));
					return;
				}
				if (c.isCanceled()) return;
				WORKER_EXECUTOR.execute(() -> {
					if (c.isCanceled()) return;
					if (successful) {
						callback.onResponse(body);
					} else {
						callback.onHttpError(code, body);
					}
				});
			}
		});
		return call;
	}

	private static void deliverFailure(final Callback callback, final String message) {
		WORKER_EXECUTOR.execute(() -> callback.onFailure(message));
	}

	private static String safeMessage(Throwable e, String fallback) {
		if (e == null) return fallback;
		String msg = e.getMessage();
		return (msg != null && !msg.trim().isEmpty()) ? msg : fallback;
	}

	private static Headers toHeaders(Map<String, String> headers) {
		Headers.Builder builder = new Headers.Builder();
		if (headers != null) {
			for (Map.Entry<String, String> entry : headers.entrySet()) {
				String key = entry.getKey();
				String val = entry.getValue();
				if (key != null && !key.isEmpty() && val != null) {
					builder.add(key, val);
				}
			}
		}
		return builder.build();
	}
}
