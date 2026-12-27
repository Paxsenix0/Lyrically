package com.paxsenix.lyrically.service;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.fragment.app.FragmentManager;

import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import com.paxsenix.lyrically.ui.sheet.BatchOptionsBottomSheet;
import com.paxsenix.lyrically.ui.sheet.BatchProgressBottomSheet;

public class BatchDownloader {

	private static List<HashMap<String, Object>> pendingSongsHolder;

	private final AppCompatActivity activity;

	public BatchDownloader(@NonNull AppCompatActivity activity) {
		this.activity = activity;

		activity.getSupportFragmentManager().setFragmentResultListener(
				BatchOptionsBottomSheet.RESULT_KEY,
				activity,
				(requestKey, bundle) -> {
					BatchDownloadService.BatchOptions opts = new BatchDownloadService.BatchOptions(
							bundle.getString(BatchOptionsBottomSheet.KEY_TYPE, LyricsFormatUtils.TYPE_SYNCED),
							bundle.getString(BatchOptionsBottomSheet.KEY_FORMAT, BatchOptionsBottomSheet.FORMAT_LRC),
							bundle.getBoolean(BatchOptionsBottomSheet.KEY_EMBED, false),
							bundle.getBoolean(BatchOptionsBottomSheet.KEY_SKIP_EXISTING, false)
					);
					List<HashMap<String, Object>> songs = pendingSongsHolder;
					pendingSongsHolder = null;
					if (songs != null && !songs.isEmpty()) {
						start(songs, opts);
					}
				}
		);
	}

	public void promptAndStart(@Nullable List<HashMap<String, Object>> songs) {
		if (songs == null || songs.isEmpty()) return;
		if (BatchDownloadService.isRunning()) {
			showProgressSheetIfNeeded();
			return;
		}
		if (!ensureStoragePermission()) {
			return;
		}
		pendingSongsHolder = new ArrayList<>(songs);
		BatchOptionsBottomSheet.newInstance(songs.size())
				.show(activity.getSupportFragmentManager(), BatchOptionsBottomSheet.TAG);
	}

	public void start(@NonNull List<HashMap<String, Object>> songs, @NonNull BatchDownloadService.BatchOptions options) {
		if (!ensureStoragePermission()) {
			return;
		}
		requestNotificationPermission();
		BatchDownloadService.startBatch(activity, songs, options);
		showProgressSheetIfNeeded();
	}

	public void showProgressSheetIfNeeded() {
		FragmentManager fm = activity.getSupportFragmentManager();
		if (fm.isStateSaved()) return;
		if (fm.findFragmentByTag(BatchProgressBottomSheet.TAG) == null) {
			new BatchProgressBottomSheet().show(fm, BatchProgressBottomSheet.TAG);
		}
	}

	private boolean ensureStoragePermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			if (!Environment.isExternalStorageManager()) {
				try {
					Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
					intent.setData(Uri.parse("package:" + activity.getApplicationContext().getPackageName()));
					activity.startActivity(intent);
				} catch (ActivityNotFoundException e) {
					try {
						activity.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
					} catch (ActivityNotFoundException ignored) {
						Toast.makeText(activity, R.string.storage_permission_unavailable, Toast.LENGTH_SHORT).show();
					}
				}
				return false;
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			if (ActivityCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
					!= PackageManager.PERMISSION_GRANTED) {
				ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 5006);
				return false;
			}
		}
		return true;
	}

	private void requestNotificationPermission() {
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
				&& ActivityCompat.checkSelfPermission(activity, Manifest.permission.POST_NOTIFICATIONS)
				!= PackageManager.PERMISSION_GRANTED) {
			ActivityCompat.requestPermissions(activity, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5005);
		}
	}
}
