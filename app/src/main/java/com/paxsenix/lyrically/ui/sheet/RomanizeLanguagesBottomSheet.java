package com.paxsenix.lyrically.ui.sheet;

import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.android.material.color.MaterialColors;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class RomanizeLanguagesBottomSheet extends BottomSheetDialogFragment {

    public static final String TAG = "RomanizeLanguagesBottomSheet";
    public static final String RESULT_KEY = "romanize_languages_changed";

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.cloneInContext(requireActivity())
                .inflate(R.layout.bottom_sheet_romanize_languages, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        LinearLayout listContainer = view.findViewById(R.id.romanize_list_container);
        float density = getResources().getDisplayMetrics().density;
        int colorOnSurface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface, -1);

        Set<String> current = AppPreferences.getRomanizeLanguages(requireContext());
        boolean isAll = current.contains(AppPreferences.ROMANIZE_LANG_ALL);

        String[][] choices = LyricsProcessor.ROMANIZE_LANGUAGE_CHOICES;
        List<MaterialCheckBox> boxes = new ArrayList<>(choices.length);

        for (int i = 0; i < choices.length; i++) {
            final int index = i;
            final String code = choices[i][0];
            final String label = choices[i][1];
            boolean checked = (i == 0) ? isAll : (!isAll && current.contains(code));

            LinearLayout row = new LinearLayout(requireActivity());
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setClickable(true);
            row.setFocusable(true);
            int bgRes = (i == 0) ? R.drawable.rv_ripple_top
                    : (i == choices.length - 1) ? R.drawable.rv_ripple_bottom
                    : R.drawable.rv_ripple;
            row.setBackgroundResource(bgRes);
            int padH = Math.round(16f * density);
            int padV = Math.round(10f * density);
            row.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = Math.round(2f * density);
            row.setLayoutParams(lp);

            TextView tv = new TextView(requireActivity());
            tv.setText(label);
            tv.setTextSize(15f);
            tv.setTextColor(colorOnSurface);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            MaterialCheckBox cb = new MaterialCheckBox(requireActivity());
            cb.setChecked(checked);
            cb.setClickable(false);
            cb.setFocusable(false);
            boxes.add(cb);

            row.addView(tv);
            row.addView(cb);

            ExpressiveMotion.attachSpringPress(row);
            row.setOnClickListener(v -> {
                boolean next = !cb.isChecked();
                cb.setChecked(next);
                if (index == 0 && next) {
                    for (int k = 1; k < boxes.size(); k++) boxes.get(k).setChecked(false);
                } else if (index > 0 && next) {
                    boxes.get(0).setChecked(false);
                }
            });
            listContainer.addView(row);
        }

        view.findViewById(R.id.cancel_button).setOnClickListener(v -> dismiss());
        view.findViewById(R.id.save_button).setOnClickListener(v -> {
            Set<String> selected = new LinkedHashSet<>();
            if (boxes.get(0).isChecked()) {
                selected.add(AppPreferences.ROMANIZE_LANG_ALL);
            } else {
                for (int i = 1; i < choices.length; i++) {
                    if (boxes.get(i).isChecked()) {
                        selected.add(choices[i][0]);
                    }
                }
            }
            if (selected.isEmpty()) {
                selected.add(AppPreferences.ROMANIZE_LANG_ALL);
            }
            AppPreferences.setRomanizeLanguages(requireContext(), selected);
            getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
            dismiss();
        });
    }
}
