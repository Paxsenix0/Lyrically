package com.paxsenix.lyrically.ui.sheet;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentResultListener;
import androidx.lifecycle.LifecycleOwner;

import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.ui.widget.CheckableLinearLayout;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.radiobutton.MaterialRadioButton;

public class SortBottomSheet extends BottomSheetDialogFragment {

	public static final String TAG = "SortBottomSheet";

	public static final String PREFS_NAME = "theme";
	public static final String KEY_SORT_TYPE = "sortType";
	public static final String KEY_SORT_DIR = "sortT";

	public static final String DEFAULT_SORT_TYPE = "title";
	public static final String DIR_ASCENDING = "ascending";
	public static final String DIR_DESCENDING = "descending";

	public static final String RESULT_KEY = "sort_changed";

	public static boolean isAscending(@Nullable String persistedDir) {
		return !DIR_DESCENDING.equals(persistedDir);
	}

	public static void listenForChanges(FragmentManager fm, LifecycleOwner owner, Runnable onChanged) {
		fm.setFragmentResultListener(RESULT_KEY, owner, new FragmentResultListener() {
			@Override
			public void onFragmentResult(@NonNull String requestKey, @NonNull Bundle bundle) {
				onChanged.run();
			}
		});
	}

	private SharedPreferences prefs;

	private final int[] keyLabels = {
		R.string.title_text,
		R.string.artist_text,
		R.string.album_text,
		R.string.year_text,
		R.string.duration_text,
		R.string.date_added_text,
		R.string.date_modified_text
	};
	private final String[] keyValues = {
		"title",
		"author",
		"album",
		"year",
		"duration",
		"dateAdded",
		"dateModified"
	};

	private final CheckableLinearLayout[] keyRows = new CheckableLinearLayout[keyValues.length];
	private final MaterialRadioButton[] keyRadios = new MaterialRadioButton[keyValues.length];

	@Nullable
	@Override
	public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
		return inflater.inflate(R.layout.bottom_sheet_sort, container, false);
	}

	@Override
	public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
		super.onViewCreated(view, savedInstanceState);
		prefs = requireContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);

		LayoutInflater inflater = LayoutInflater.from(requireContext());
		LinearLayout keysContainer = view.findViewById(R.id.sort_keys);

		String currentType = prefs.getString(KEY_SORT_TYPE, DEFAULT_SORT_TYPE);

		for (int i = 0; i < keyValues.length; i++) {
			final int idx = i;
			CheckableLinearLayout row = (CheckableLinearLayout) inflater.inflate(R.layout.item_choice_row, keysContainer, false);
			row.setBackgroundResource(groupedBackground(i, keyValues.length));
			((TextView) row.findViewById(R.id.choice_text)).setText(keyLabels[i]);
			keyRows[i] = row;
			keyRadios[i] = row.findViewById(R.id.choice_radio);
			row.setOnClickListener(v -> selectKey(idx));
			keysContainer.addView(row);
		}

		reflectKeyState(currentType);
	}

	private void reflectKeyState(String currentType) {
		int match = 0;
		boolean found = false;
		for (int i = 0; i < keyValues.length; i++) {
			if (keyValues[i].equals(currentType)) {
				match = i;
				found = true;
				break;
			}
		}
		for (int i = 0; i < keyValues.length; i++) {
			boolean sel = i == match && found || (!found && i == 0);
			keyRows[i].setChecked(sel);
			keyRadios[i].setChecked(sel);
		}
	}

	private void selectKey(int selectedIdx) {
		for (int i = 0; i < keyRows.length; i++) {
			boolean sel = i == selectedIdx;
			keyRows[i].setChecked(sel);
			keyRadios[i].setChecked(sel);
		}
		prefs.edit().putString(KEY_SORT_TYPE, keyValues[selectedIdx]).apply();
		notifyHost();
	}

	private void notifyHost() {
		Fragment host = getParentFragment();
		FragmentManager fm = (host != null) ? host.getParentFragmentManager() : requireActivity().getSupportFragmentManager();
		fm.setFragmentResult(RESULT_KEY, new Bundle());
	}

	private static int groupedBackground(int position, int total) {
		if (total <= 1) return R.drawable.rv_ripple_single;
		if (position == 0) return R.drawable.rv_ripple_top;
		if (position == total - 1) return R.drawable.rv_ripple_bottom;
		return R.drawable.rv_ripple;
	}
}
