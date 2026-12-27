package com.paxsenix.lyrically;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.os.Process;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.color.DynamicColors;
import com.google.android.material.color.DynamicColorsOptions;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import com.paxsenix.lyrically.ui.activity.DebugActivity;
import com.paxsenix.lyrically.providers.ProviderRouter;
import com.paxsenix.lyrically.util.ThemeManager;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class App extends Application {

	private static final String TAG = "LyricallyApp";
	private static final Type FOLDER_LIST_TYPE = new TypeToken<ArrayList<HashMap<String, Object>>>() {}.getType();
	private static final AtomicBoolean CRASH_HANDLED = new AtomicBoolean(false);

	private static Context mApplicationContext;
	public static volatile ArrayList<HashMap<String, Object>> localMusicListMap;
	public static volatile ArrayList<HashMap<String, Object>> cacheLocalFolders;
	public static volatile ArrayList<HashMap<String, Object>> blacklistedFolders = new ArrayList<>();

	public static Context getContext() {
		return mApplicationContext;
	}

	@Override
	public void onCreate() {
		super.onCreate();
		mApplicationContext = getApplicationContext();

		ThemeManager.apply(this);
		DynamicColorsOptions dynamicColorsOptions = new DynamicColorsOptions.Builder()
				.setPrecondition((activity, theme) -> ThemeManager.isDynamicColorEnabled(activity))
				.build();
		DynamicColors.applyToActivitiesIfAvailable(this, dynamicColorsOptions);
		registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
			@Override
			public void onActivityPreCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
				ThemeManager.applyPureBlackOverlay(activity);
			}

			@Override
			public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle savedInstanceState) {
				if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
					ThemeManager.applyPureBlackOverlay(activity);
				}
			}

			@Override public void onActivityStarted(@NonNull Activity activity) {}
			@Override public void onActivityResumed(@NonNull Activity activity) {}
			@Override public void onActivityPaused(@NonNull Activity activity) {}
			@Override public void onActivityStopped(@NonNull Activity activity) {}
			@Override public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle outState) {}
			@Override public void onActivityDestroyed(@NonNull Activity activity) {}
		});
		ProviderRouter.init();

		loadExcludedFoldersSafely();

		if (BuildConfig.DEBUG) {
			final Thread.UncaughtExceptionHandler defaultHandler = Thread.getDefaultUncaughtExceptionHandler();
			Thread.setDefaultUncaughtExceptionHandler((thread, throwable) -> {
				if (CRASH_HANDLED.compareAndSet(false, true)) {
					try {
						String trace = Log.getStackTraceString(throwable);
						if (trace.length() > 32_000) {
							trace = trace.substring(0, 32_000) + "\n... [truncated]";
						}
						Intent intent = new Intent(getApplicationContext(), DebugActivity.class);
						intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
						intent.putExtra(DebugActivity.EXTRA_ERROR, trace);
						startActivity(intent);
					} catch (Throwable ignored) {
					}
				}
				if (defaultHandler != null) {
					defaultHandler.uncaughtException(thread, throwable);
				} else {
					Process.killProcess(Process.myPid());
					System.exit(1);
				}
			});
		}
	}

	private void loadExcludedFoldersSafely() {
		try {
			SharedPreferences folders = getSharedPreferences("folders", Context.MODE_PRIVATE);
			ArrayList<HashMap<String, Object>> parsed = new Gson().fromJson(folders.getString("excluded", "[]"), FOLDER_LIST_TYPE);
			blacklistedFolders = parsed != null ? parsed : new ArrayList<>();
		} catch (Exception e) {
			Log.e(TAG, "Failed to parse excluded folders preference", e);
			blacklistedFolders = new ArrayList<>();
		}
	}
}
