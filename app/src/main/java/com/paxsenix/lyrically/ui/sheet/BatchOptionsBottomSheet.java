package com.paxsenix.lyrically.ui.sheet;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.button.MaterialButtonToggleGroup;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.LyricsFormatUtils;

public class BatchOptionsBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "BatchOptionsBottomSheet";

	public static final String RESULT_KEY = "batch_options_result";
	public static final String KEY_TYPE = "type";
	public static final String KEY_FORMAT = "format";
	public static final String KEY_EMBED = "embed";
	public static final String KEY_SKIP_EXISTING = "skip_existing";

	public static final String FORMAT_LRC = "LRC";
	public static final String FORMAT_TTML = "TTML";

	private static final String ARG_COUNT = "count";

	public static BatchOptionsBottomSheet newInstance(int songCount) {
		BatchOptionsBottomSheet sheet = new BatchOptionsBottomSheet();
		Bundle args = new Bundle();
		args.putInt(ARG_COUNT, songCount);
		sheet.setArguments(args);
		return sheet;
	}

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.bottom_sheet_batch_options, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);

		int count = requireArguments().getInt(ARG_COUNT, 0);
		((TextView) view.findViewById(R.id.batch_desc)).setText(getString(R.string.batch_options_desc, count));

		MaterialButtonToggleGroup typeGroup = view.findViewById(R.id.type_group);
		MaterialButtonToggleGroup formatGroup = view.findViewById(R.id.format_group);
		MaterialButtonToggleGroup modeGroup = view.findViewById(R.id.mode_group);
		MaterialSwitch skipExistingSwitch = view.findViewById(R.id.skip_existing_switch);
		View skipRow = view.findViewById(R.id.skip_existing_row);

		typeGroup.check(R.id.type_synced);
		formatGroup.check(R.id.format_lrc);
		modeGroup.check(R.id.mode_download);
		skipExistingSwitch.setChecked(AppPreferences.isSkipExistingInBatch(requireContext()));
		skipRow.setOnClickListener(v -> skipExistingSwitch.toggle());

		Runnable updateEnabledStates = () -> {
			boolean ttmlSelected = formatGroup.getCheckedButtonId() == R.id.format_ttml;
			setGroupEnabled(typeGroup, !ttmlSelected);
		};

		formatGroup.addOnButtonCheckedListener((group, checkedId, isChecked) -> {
			if (isChecked) updateEnabledStates.run();
		});
		updateEnabledStates.run();

		MaterialButton start = view.findViewById(R.id.start_button);
		start.setOnClickListener(v -> {
			boolean skipExisting = skipExistingSwitch.isChecked();
			AppPreferences.setSkipExistingInBatch(requireContext(), skipExisting);

			boolean embed = modeGroup.getCheckedButtonId() == R.id.mode_embed;
			String format = formatGroup.getCheckedButtonId() == R.id.format_ttml
					? FORMAT_TTML : FORMAT_LRC;

			Bundle result = new Bundle();
			result.putString(KEY_TYPE, typeFor(typeGroup.getCheckedButtonId()));
			result.putString(KEY_FORMAT, format);
			result.putBoolean(KEY_EMBED, embed);
			result.putBoolean(KEY_SKIP_EXISTING, skipExisting);
			requireActivity().getSupportFragmentManager().setFragmentResult(RESULT_KEY, result);
			dismiss();
		});
	}

	private static String typeFor(int checkedButtonId) {
		if (checkedButtonId == R.id.type_unsynced) return LyricsFormatUtils.TYPE_UNSYNCED;
		if (checkedButtonId == R.id.type_syllable) return LyricsFormatUtils.TYPE_SYLLABLE;
		return LyricsFormatUtils.TYPE_SYNCED;
	}

	private static void setGroupEnabled(MaterialButtonToggleGroup group, boolean enabled) {
		group.setAlpha(enabled ? 1f : 0.4f);
		for (int i = 0; i < group.getChildCount(); i++) {
			group.getChildAt(i).setEnabled(enabled);
		}
	}
}
