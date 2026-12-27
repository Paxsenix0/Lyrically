package com.paxsenix.lyrically.ui.sheet;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.databinding.BottomSheetBatchBinding;
import com.paxsenix.lyrically.service.BatchDownloadService;

import java.util.ArrayList;

public class BatchProgressBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "BatchProgressBottomSheet";

	@Nullable
	private BottomSheetBatchBinding binding;

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		binding = BottomSheetBatchBinding.inflate(inflater, container, false);
		return binding.getRoot();
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		setCancelable(false);

		binding.cancel.setOnClickListener(v -> {
			BatchDownloadService.BatchState state = BatchDownloadService.getState().getValue();
			if (state != null && state.running) {
				BatchDownloadService.cancelBatch(requireContext());
			} else {
				dismissAllowingStateLoss();
			}
		});

		binding.retryFailed.setOnClickListener(v -> {
			BatchDownloadService.BatchState state = BatchDownloadService.getState().getValue();
			if (state != null && !state.failedSongs.isEmpty() && state.options != null) {
				BatchDownloadService.startBatch(requireContext(), new ArrayList<>(state.failedSongs), state.options);
			}
		});

		BatchDownloadService.getState().observe(getViewLifecycleOwner(), this::renderState);
	}

	private void renderState(@Nullable BatchDownloadService.BatchState state) {
		if (binding == null || state == null) return;

		int percent = state.percent();
		binding.progressBar.setProgressCompat(percent, true);
		binding.progress.setText(getString(R.string.progress_text, state.completed, state.total, percent));
		binding.successFailed.setText(getString(R.string.success_failed_progress_text,
				state.success, state.noLyrics, state.failed));

		if (state.running) {
			setCancelable(false);
			binding.title.setText(R.string.downloading_lyrics_text);
			binding.songName.setVisibility(View.VISIBLE);
			binding.songName.setText(getString(R.string.song_name_text, state.currentSongTitle));
			binding.info.setVisibility(View.VISIBLE);
			binding.retryFailed.setVisibility(View.GONE);
			binding.cancel.setText(R.string.cancel_text);
		} else if (state.cancelled) {
			dismissAllowingStateLoss();
		} else if (state.finished) {
			setCancelable(true);
			binding.title.setText(R.string.download_complete_text);
			binding.songName.setVisibility(View.GONE);
			binding.info.setVisibility(View.GONE);
			binding.progressBar.setProgressCompat(100, true);
			binding.cancel.setText(R.string.close_text);
			binding.retryFailed.setVisibility(state.failedSongs.isEmpty() ? View.GONE : View.VISIBLE);
		}
	}

	@Override
	public void onDestroyView() {
		super.onDestroyView();
		binding = null;
	}
}
