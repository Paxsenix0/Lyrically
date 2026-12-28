package com.paxsenix.lyrically.ui.sheet;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.snackbar.Snackbar;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.ui.activity.LyricsViewActivity;
import com.paxsenix.lyrically.databinding.BottomSheetLocalLyricsBinding;
import com.paxsenix.lyrically.util.LocalUtils;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class LocalLyricsEditorBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "LocalLyricsEditorBottomSheet";

	private static final String ARG_TITLE = "title";
	private static final String ARG_ARTIST = "artist";
	private static final String ARG_FILE_PATH = "file_path";

	private static final Pattern OFFSET_TAG = Pattern.compile("(?im)^\\[offset:([+-]?\\d+)\\]");

	@Nullable
	private BottomSheetLocalLyricsBinding binding;
	private final ExecutorService executor = Executors.newSingleThreadExecutor();
	private final Handler mainHandler = new Handler(Looper.getMainLooper());

	private String title = "";
	private String artist = "";
	private String filePath = "";

	public static LocalLyricsEditorBottomSheet newInstance(String title, String artist, String filePath) {
		LocalLyricsEditorBottomSheet sheet = new LocalLyricsEditorBottomSheet();
		Bundle args = new Bundle();
		args.putString(ARG_TITLE, title);
		args.putString(ARG_ARTIST, artist);
		args.putString(ARG_FILE_PATH, filePath);
		sheet.setArguments(args);
		return sheet;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		binding = BottomSheetLocalLyricsBinding.inflate(inflater, container, false);
		return binding.getRoot();
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		Bundle args = requireArguments();
		title = args.getString(ARG_TITLE, "");
		artist = args.getString(ARG_ARTIST, "");
		filePath = args.getString(ARG_FILE_PATH, "");

		binding.editorTitle.setText(title.isEmpty() ? getString(R.string.edit_local_lyrics_text) : title);
		binding.editorSubtitle.setText(artist);

		if (savedInstanceState == null) {
			Context appCtx = requireContext().getApplicationContext();
			executor.execute(() -> {
				String existing = LocalUtils.readSidecarOrEmbeddedLyrics(appCtx, filePath);
				mainHandler.post(() -> {
					if (binding != null && isAdded()) {
						binding.lyricsEditorInput.setText(existing);
					}
				});
			});
		}

		binding.offsetMinus.setOnClickListener(v -> adjustOffset(-500));
		binding.offsetPlus.setOnClickListener(v -> adjustOffset(500));

		binding.openLiveViewer.setOnClickListener(v -> {
			Intent intent = new Intent(requireContext(), LyricsViewActivity.class);
			intent.putExtra(LyricsViewActivity.EXTRA_TITLE, title);
			intent.putExtra(LyricsViewActivity.EXTRA_ARTIST, artist);
			intent.putExtra(LyricsViewActivity.EXTRA_FILE_PATH, filePath);
			String current = binding.lyricsEditorInput.getText() != null
					? binding.lyricsEditorInput.getText().toString() : "";
			if (!current.trim().isEmpty()) {
				intent.putExtra(LyricsViewActivity.EXTRA_LYRICS, current);
			}
			startActivity(intent);
			dismiss();
		});

		binding.saveSidecarButton.setOnClickListener(v -> saveLocal(false));
		binding.saveEmbedButton.setOnClickListener(v -> saveLocal(true));
	}

	private void adjustOffset(int deltaMs) {
		if (binding == null || binding.lyricsEditorInput.getText() == null) return;
		String text = binding.lyricsEditorInput.getText().toString();
		Matcher m = OFFSET_TAG.matcher(text);
		String updated;
		if (m.find()) {
			int current = 0;
			try {
				current = Integer.parseInt(m.group(1));
			} catch (NumberFormatException ignored) {
			}
			int next = current + deltaMs;
			String replacement = String.format(Locale.US, "[offset:%+d]", next);
			updated = m.replaceFirst(Matcher.quoteReplacement(replacement));
		} else {
			updated = String.format(Locale.US, "[offset:%+d]\n%s", deltaMs, text);
		}
		binding.lyricsEditorInput.setText(updated);
	}

	private void saveLocal(boolean embed) {
		if (binding == null || binding.lyricsEditorInput.getText() == null || !isAdded()) return;
		if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
			if (!Environment.isExternalStorageManager()) {
				try {
					Intent intent = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION);
					intent.setData(Uri.parse("package:" + requireContext().getPackageName()));
					startActivity(intent);
				} catch (Exception e) {
					Snackbar.make(binding.editorRoot, R.string.storage_permission_unavailable, Snackbar.LENGTH_SHORT).show();
				}
				return;
			}
		} else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
			if (requireContext().checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
					!= PackageManager.PERMISSION_GRANTED) {
				Snackbar.make(binding.editorRoot, R.string.storage_permission_unavailable, Snackbar.LENGTH_SHORT).show();
				return;
			}
		}
		String content = binding.lyricsEditorInput.getText().toString();
		if (content.trim().isEmpty()) {
			Snackbar.make(binding.editorRoot, R.string.lyrics_save_failed_message, Snackbar.LENGTH_SHORT).show();
			return;
		}
		Context appCtx = requireContext().getApplicationContext();
		executor.execute(() -> {
			boolean ok = embed
					? LocalUtils.embedLyricsInFile(appCtx, filePath, content)
					: LocalUtils.writeLrcToFile(appCtx, title, artist, content, "Lyrically", filePath);
			mainHandler.post(() -> {
				if (binding != null && isAdded()) {
					Snackbar.make(binding.editorRoot,
							ok ? R.string.lyrics_saved_message : R.string.lyrics_save_failed_message,
							Snackbar.LENGTH_SHORT).show();
				}
			});
		});
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		mainHandler.removeCallbacksAndMessages(null);
		binding = null;
	}

	@Override
	public void onDestroy() {
		super.onDestroy();
		executor.shutdownNow();
	}
}
