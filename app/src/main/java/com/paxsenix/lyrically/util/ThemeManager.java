package com.paxsenix.lyrically.util;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import androidx.annotation.IntDef;
import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.color.DynamicColors;
import com.paxsenix.lyrically.R;

import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;

public final class ThemeManager {

	public static final String PREFS_NAME = "theme";
	public static final String KEY_THEME_MODE = "theme_mode";
	public static final String KEY_DYNAMIC_COLOR = "dynamic_color_enabled";
	public static final String KEY_PURE_BLACK = "pure_black_enabled";

	@Retention(RetentionPolicy.SOURCE)
	@IntDef({MODE_SYSTEM, MODE_LIGHT, MODE_DARK})
	public @interface ThemeMode {
	}

	public static final int MODE_SYSTEM = 0;
	public static final int MODE_LIGHT = 1;
	public static final int MODE_DARK = 2;

	private static volatile int dynamicColorVersion = 0;

	private ThemeManager() {
	}

	@ThemeMode
	public static int getMode(Context context) {
		SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		return prefs.getInt(KEY_THEME_MODE, MODE_SYSTEM);
	}

	public static void setMode(Context context, @ThemeMode int mode) {
		context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
				.edit()
				.putInt(KEY_THEME_MODE, mode)
				.apply();
		AppCompatDelegate.setDefaultNightMode(toNightMode(mode));
	}

	public static boolean isDynamicColorAvailable() {
		return DynamicColors.isDynamicColorAvailable();
	}

	public static boolean isDynamicColorEnabled(Context context) {
		SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		return prefs.getBoolean(KEY_DYNAMIC_COLOR, true);
	}

	public static void setDynamicColorEnabled(Context context, boolean enabled) {
		SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		boolean previous = prefs.getBoolean(KEY_DYNAMIC_COLOR, true);
		prefs.edit()
				.putBoolean(KEY_DYNAMIC_COLOR, enabled)
				.apply();
		if (previous != enabled) {
			dynamicColorVersion++;
		}
	}

	public static boolean isPureBlackEnabled(Context context) {
		if (context == null) return false;
		SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		return prefs.getBoolean(KEY_PURE_BLACK, false);
	}

	public static void setPureBlackEnabled(Context context, boolean enabled) {
		if (context == null) return;
		SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
		boolean previous = prefs.getBoolean(KEY_PURE_BLACK, false);
		prefs.edit()
				.putBoolean(KEY_PURE_BLACK, enabled)
				.apply();
		if (previous != enabled) {
			dynamicColorVersion++;
		}
	}

	public static boolean isNightModeActive(Context context) {
		if (context == null) return false;
		int nightMask = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
		return nightMask == Configuration.UI_MODE_NIGHT_YES;
	}

	public static boolean isPureBlackActive(Context context) {
		return context != null && isPureBlackEnabled(context) && isNightModeActive(context);
	}

	public static int getBottomSheetDialogTheme(Context context) {
		return isPureBlackActive(context)
				? R.style.ThemeOverlay_App_BottomSheetDialog_PureBlack
				: R.style.ThemeOverlay_App_BottomSheetDialog;
	}

	public static int getInputBottomSheetDialogTheme(Context context) {
		return isPureBlackActive(context)
				? R.style.ThemeOverlay_App_BottomSheetDialog_Input_PureBlack
				: R.style.ThemeOverlay_App_BottomSheetDialog_Input;
	}

	public static void applyPureBlackOverlay(Activity activity) {
		if (activity == null) return;
		if (isPureBlackActive(activity)) {
			activity.getTheme().applyStyle(R.style.ThemeOverlay_App_PureBlack, true);
		}
	}

	public static int getDynamicColorVersion() {
		return dynamicColorVersion;
	}

	public static void apply(Context context) {
		AppCompatDelegate.setDefaultNightMode(toNightMode(getMode(context)));
	}

	private static int toNightMode(@ThemeMode int mode) {
		switch (mode) {
			case MODE_LIGHT:
				return AppCompatDelegate.MODE_NIGHT_NO;
			case MODE_DARK:
				return AppCompatDelegate.MODE_NIGHT_YES;
			case MODE_SYSTEM:
			default:
				return AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
		}
	}
}
