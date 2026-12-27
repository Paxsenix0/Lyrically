package com.paxsenix.lyrically.ui.sheet;

import android.app.Dialog;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsAnimationCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;
import com.google.android.material.color.MaterialColors;
import com.google.android.material.textfield.TextInputEditText;
import com.paxsenix.lyrically.R;
import com.paxsenix.lyrically.translation.LyricsProcessor;
import com.paxsenix.lyrically.data.prefs.AppPreferences;
import com.paxsenix.lyrically.util.ExpressiveMotion;
import com.paxsenix.lyrically.util.ThemeManager;

import java.util.List;

public class TargetLanguageBottomSheet extends BottomSheetDialogFragment {

    public static final String TAG = "TargetLanguageBottomSheet";
    public static final String RESULT_KEY = "target_language_changed";

    @Override
    public int getTheme() {
        return ThemeManager.getInputBottomSheetDialogTheme(getContext());
    }

    @NonNull
    @Override
    public Dialog onCreateDialog(@Nullable Bundle savedInstanceState) {
        BottomSheetDialog dialog = (BottomSheetDialog) super.onCreateDialog(savedInstanceState);
        dialog.setOnShowListener(d -> {
            BottomSheetDialog bsd = (BottomSheetDialog) d;
            Window window = bsd.getWindow();
            if (window != null) {
                WindowCompat.setDecorFitsSystemWindows(window, false);
                View container = window.findViewById(com.google.android.material.R.id.container);
                if (container != null) container.setFitsSystemWindows(false);
                View coordinator = window.findViewById(com.google.android.material.R.id.coordinator);
                if (coordinator != null) coordinator.setFitsSystemWindows(false);
            }
            BottomSheetBehavior<?> behavior = bsd.getBehavior();
            behavior.setSkipCollapsed(true);
            behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        return dialog;
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        return inflater.cloneInContext(requireActivity())
                .inflate(R.layout.bottom_sheet_target_language, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        final int baseLeft = view.getPaddingLeft();
        final int baseTop = view.getPaddingTop();
        final int baseRight = view.getPaddingRight();
        final int baseBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
            Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
            v.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + Math.max(bars.bottom, ime.bottom));
            return WindowInsetsCompat.CONSUMED;
        });
        ViewCompat.setWindowInsetsAnimationCallback(view,
                new WindowInsetsAnimationCompat.Callback(WindowInsetsAnimationCompat.Callback.DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
                    @NonNull
                    @Override
                    public WindowInsetsCompat onProgress(@NonNull WindowInsetsCompat insets,
                                                         @NonNull List<WindowInsetsAnimationCompat> running) {
                        Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars());
                        Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
                        view.setPadding(baseLeft + bars.left, baseTop, baseRight + bars.right, baseBottom + Math.max(bars.bottom, ime.bottom));
                        return insets;
                    }
                });

        String current = AppPreferences.getTargetTranslationLang(requireContext());
        TextInputEditText customInput = view.findViewById(R.id.custom_lang_input);
        customInput.setText(current);

        Runnable saveCustom = () -> {
            String val = customInput.getText() == null ? "" : customInput.getText().toString().trim();
            if (!val.isEmpty()) {
                AppPreferences.setTargetTranslationLang(requireContext(), val);
                getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
                dismiss();
            }
        };
        customInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                saveCustom.run();
                return true;
            }
            return false;
        });
        view.findViewById(R.id.save_custom_lang_btn).setOnClickListener(v -> saveCustom.run());

        LinearLayout listContainer = view.findViewById(R.id.language_list_container);
        float density = getResources().getDisplayMetrics().density;
        int colorOnSurface = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurface, -1);
        int colorOnSurfaceVariant = MaterialColors.getColor(view, com.google.android.material.R.attr.colorOnSurfaceVariant, -1);

        String[][] choices = LyricsProcessor.TARGET_LANGUAGE_CHOICES;
        for (int i = 0; i < choices.length; i++) {
            final String code = choices[i][0];
            final String name = choices[i][1];
            boolean selected = code.equalsIgnoreCase(current);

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
            int padV = Math.round(12f * density);
            row.setPadding(padH, padV, padH, padV);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.topMargin = Math.round(2f * density);
            row.setLayoutParams(lp);

            LinearLayout textCol = new LinearLayout(requireActivity());
            textCol.setOrientation(LinearLayout.VERTICAL);
            textCol.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView tvName = new TextView(requireActivity());
            tvName.setText(name);
            tvName.setTextSize(15f);
            tvName.setTextColor(colorOnSurface);

            TextView tvCode = new TextView(requireActivity());
            tvCode.setText(code);
            tvCode.setTextSize(12f);
            tvCode.setTextColor(colorOnSurfaceVariant);

            textCol.addView(tvName);
            textCol.addView(tvCode);

            RadioButton rb = new RadioButton(requireActivity());
            rb.setChecked(selected);
            rb.setClickable(false);
            rb.setFocusable(false);

            row.addView(textCol);
            row.addView(rb);

            ExpressiveMotion.attachSpringPress(row);
            row.setOnClickListener(v -> {
                AppPreferences.setTargetTranslationLang(requireContext(), code);
                getParentFragmentManager().setFragmentResult(RESULT_KEY, new Bundle());
                dismiss();
            });
            listContainer.addView(row);
        }
    }
}
